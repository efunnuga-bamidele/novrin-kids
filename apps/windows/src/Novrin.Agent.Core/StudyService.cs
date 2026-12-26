using System.Text.Json;
using Novrin.Rules;

namespace Novrin.Agent.Core;

/// <summary>
/// Answers Novrin Study's requests (STUDY_APP.md section 6) from the agent's <see cref="StudyCache"/>. The agent notes
/// when each session starts and grades topic tests itself, so neither a score nor active minutes can come from the
/// study app; topic-test answers and explanations never leave the agent.
/// </summary>
public sealed class StudyService(StudyCache cache, AgentEngine engine, TimeProvider time)
{
    /// <summary>Open sessions kept in memory; starting one more forgets the oldest.</summary>
    public const int MaxSessions = 60;
    /// <summary>A problem report's note is cut to this many characters.</summary>
    public const int MaxNoteLength = 1000;

    private sealed record Session(string Id, string TopicId, DateTimeOffset StartedAt);

    private readonly object _lock = new();
    private readonly List<Session> _sessions = [];

    public StudyResponse Handle(StudyRequest? request)
    {
        if (request is null) return Error("bad_request");
        if (request.Op == "api_version") return new(true, ApiVersion: StudyProtocol.ApiVersion);
        if (request.Op is not ("profile" or "topics" or "topic" or "start_session" or "record_attempt" or "submit_test" or "report_problem"))
            return Error("bad_request");
        if (cache.Content is not { } c || c.EnrolmentId.Length == 0) return Error("not_enrolled");
        lock (_lock)
        {
            return request.Op switch
            {
                "profile" => new(true, Profile: new StudyProfile(c.FirstName, c.ClassLevel, c.Subjects.Select(s => s.Code).ToList(), c.Term1Start)),
                "topics" => Topics(c, request.SubjectCode),
                "topic" => Topic(c, request.TopicId),
                "start_session" => StartSession(c, request.TopicId),
                "record_attempt" => RecordAttempt(c, request),
                "submit_test" => SubmitTest(c, request),
                _ => ReportProblem(c, request),
            };
        }
    }

    private static StudyResponse Topics(StudyContent c, string? subjectCode)
    {
        if (c.Subjects.FirstOrDefault(s => s.Code == subjectCode) is not { } subject) return Error("not_found");
        var topics = c.Topics.Where(t => t.SubjectId == subject.Id).OrderBy(t => t.Term).ThenBy(t => t.Week).ThenBy(t => t.Ord)
            .Select(t =>
            {
                var p = c.Progress.FirstOrDefault(x => x.TopicId == t.Id);
                return new StudyTopicSummary(t.Id, t.Term, t.Week, t.Ord, t.Title, p?.MasteredAt is not null, p?.BestScore);
            }).ToList();
        return new(true, Topics: topics);
    }

    private static StudyResponse Topic(StudyContent c, string? topicId)
    {
        if (c.Topics.FirstOrDefault(t => t.Id == topicId) is not { } topic) return Error("not_found");
        var lessons = c.Lessons.Where(l => l.TopicId == topic.Id).OrderBy(l => l.Ord).Select(l => new StudyLesson(l.Ord, l.Title, l.Body)).ToList();
        var practice = Questions(c, topic.Id, test: false).Select(q => new StudyQuestion(q.Id, q.Kind, q.Body, q.Options, q.Answer, q.Explanation)).ToList();
        var test = Questions(c, topic.Id, test: true).Select(q => new StudyQuestion(q.Id, q.Kind, q.Body, q.Options, null, null)).ToList();
        return new(true, Topic: new StudyTopic(topic.Id, topic.Title, lessons, practice, test));
    }

    private StudyResponse StartSession(StudyContent c, string? topicId)
    {
        if (c.Topics.FirstOrDefault(t => t.Id == topicId) is not { } topic) return Error("not_found");
        var session = new Session(Guid.NewGuid().ToString(), topic.Id, time.GetUtcNow());
        _sessions.Add(session);
        if (_sessions.Count > MaxSessions) _sessions.RemoveAt(0);
        return new(true, SessionId: session.Id);
    }

    /// <summary>Practice questions of the session's topic only: a topic-test question id is not_found, so its answer cannot be probed.</summary>
    private StudyResponse RecordAttempt(StudyContent c, StudyRequest request)
    {
        if (FindSession(request.SessionId) is not { } session) return Error("no_session");
        if (Questions(c, session.TopicId, test: false).FirstOrDefault(q => q.Id == request.QuestionId) is not { } question) return Error("not_found");
        bool correct = Matches(request.Chosen, question.Answer);
        var now = time.GetUtcNow();
        cache.Enqueue([AttemptRow(c, question.Id, correct, now)]);
        return new(true, Correct: correct, Explanation: question.Explanation);
    }

    private StudyResponse SubmitTest(StudyContent c, StudyRequest request)
    {
        if (FindSession(request.SessionId) is not { } session) return Error("no_session");
        var test = Questions(c, session.TopicId, test: true).ToList();
        var answers = request.Answers ?? [];
        var now = time.GetUtcNow();
        var grade = StudyGrading.GradeTopicTest(test.Select(q => q.Answer).ToList(), answers, session.StartedAt, now, c.EarnRate);
        if (grade.Result != TopicTestGrade.Ok) return Error("bad_answers");   // the session stays open for another try
        _sessions.Remove(session);
        int score = grade.Score!.Value;
        bool mastered = grade.Mastered!.Value;
        int active = grade.ActiveMinutes!.Value;
        int earned = grade.EarnedMinutes!.Value;

        var rows = test.Select((q, i) => AttemptRow(c, q.Id, Matches(answers[i], q.Answer), now)).ToList();
        string? subjectId = c.Topics.FirstOrDefault(t => t.Id == session.TopicId)?.SubjectId;
        rows.Add(Upload("study_session", new
        {
            id = session.Id, child_id = c.ChildId, subject_id = subjectId is { Length: > 0 } ? subjectId : null, device_id = Nullable(c.DeviceId),
            started_at = Commands.FormatUtc(session.StartedAt), ended_at = Commands.FormatUtc(now),
            active_minutes = active, quiz_score = score, earned_minutes = earned,
        }, Guid.TryParse(session.Id, out var sid) ? sid : Guid.NewGuid()));

        var old = c.Progress.FirstOrDefault(p => p.TopicId == session.TopicId);
        var progress = new CachedProgress(session.TopicId, (old?.Minutes ?? 0) + active, Math.Max(old?.BestScore ?? score, score),
            old?.MasteredAt ?? (mastered ? Commands.FormatUtc(now) : null));
        rows.Add(Upload("topic_progress", new
        {
            child_id = c.ChildId, enrolment_id = c.EnrolmentId, topic_id = progress.TopicId, minutes = progress.Minutes,
            best_score = progress.BestScore, mastered_at = progress.MasteredAt, updated_at = Commands.FormatUtc(now),
        }, Guid.NewGuid(), "enrolment_id,topic_id"));
        cache.SetProgress(progress);
        cache.Enqueue(rows);
        if (earned > 0) engine.AddEarned(earned, now);
        return new(true, Score: score, Mastered: mastered, EarnedMinutes: earned);
    }

    private StudyResponse ReportProblem(StudyContent c, StudyRequest request)
    {
        if (c.Topics.FirstOrDefault(t => t.Id == request.TopicId) is not { } topic) return Error("not_found");
        string? questionId = null;
        if (request.QuestionId is { Length: > 0 } q)
        {
            if (!c.Questions.Any(x => x.Id == q && x.TopicId == topic.Id)) return Error("not_found");
            questionId = q;
        }
        string note = (request.Note ?? "").Trim();
        if (note.Length > MaxNoteLength) note = note[..MaxNoteLength];
        var id = Guid.NewGuid();
        cache.Enqueue([Upload("request", new
        {
            id, child_id = c.ChildId, kind = "content_report", status = "pending",
            detail = new { topic_id = topic.Id, question_id = questionId, note },
        }, id)]);
        return new(true);
    }

    private Session? FindSession(string? id) => _sessions.FirstOrDefault(s => s.Id == id);

    private static IEnumerable<CachedQuestion> Questions(StudyContent c, string topicId, bool test)
        => c.Questions.Where(q => q.TopicId == topicId && q.IsTopicTest == test).OrderBy(q => q.Ord);

    /// <summary>The same comparison as <see cref="StudyGrading"/>: a trimmed letter, any case.</summary>
    private static bool Matches(string? chosen, string answer)
    {
        string? a = chosen?.Trim().ToUpperInvariant();
        return a is "A" or "B" or "C" or "D" && a == answer.Trim().ToUpperInvariant();
    }

    private static StudyUpload AttemptRow(StudyContent c, string questionId, bool correct, DateTimeOffset at)
    {
        var id = Guid.NewGuid();
        return Upload("attempt", new
        {
            id, child_id = c.ChildId, enrolment_id = c.EnrolmentId, question_id = questionId, correct,
            answered_at = Commands.FormatUtc(at), device_id = Nullable(c.DeviceId),
        }, id);
    }

    private static StudyUpload Upload(string table, object row, Guid id, string? onConflict = null)
        => new(id, table, JsonSerializer.SerializeToElement(row), onConflict);

    private static string? Nullable(string s) => s.Length > 0 ? s : null;

    private static StudyResponse Error(string error) => new(false, error);
}
