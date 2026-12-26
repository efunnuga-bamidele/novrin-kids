using System.Text.Json;
using Novrin.Rules;

namespace Novrin.Agent.Core;

/// <summary>
/// Answers Novrin Study's requests (STUDY_APP.md section 6) from the agent's <see cref="StudyCache"/>. The agent notes
/// when each session starts and grades topic tests itself, so neither a score nor active minutes can come from the
/// study app; topic-test answers and explanations never leave the agent. Earning follows STUDY_APP.md 6.1
/// (<see cref="AgentEngine.CreditTopicTest"/>).
/// </summary>
/// <param name="log">Told about a local cache file that could not be written; the result is still returned.</param>
public sealed class StudyService(StudyCache cache, AgentEngine engine, TimeProvider time, Action<Exception>? log = null)
{
    /// <summary>A problem report's note is cut to this many characters.</summary>
    public const int MaxNoteLength = 1000;

    /// <summary>A session started longer ago than this is dropped; its test can no longer be submitted.</summary>
    public static readonly TimeSpan SessionMaxAge = TimeSpan.FromHours(2);
    /// <summary>A session with no practice answer must last this long before its test earns anything (STUDY_APP.md 6.1).</summary>
    public static readonly TimeSpan MinNotesTime = TimeSpan.FromMinutes(2);
    public const double MaxEarnRate = 2.0;

    /// <param name="testIds">The topic test's question ids, in the order served when the session started.</param>
    private sealed class Session(string id, string topicId, DateTimeOffset startedAt, IReadOnlyList<string> testIds)
    {
        public string Id { get; } = id;
        public string TopicId { get; } = topicId;
        public DateTimeOffset StartedAt { get; } = startedAt;
        public IReadOnlyList<string> TestIds { get; } = testIds;
        public bool Practiced { get; set; }
    }

    private readonly object _lock = new();
    private readonly List<Session> _sessions = [];

    public StudyResponse Handle(StudyRequest? request)
    {
        if (request is null) return Error("bad_request");
        // STUDY_APP.md 6.1: a parent's BLOCKED Novrin Study gets no answer and earns nothing.
        if (engine.Rules.CategoryOf(StudyProtocol.StudyFileName) == AppCategory.Blocked) return Error("blocked");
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
        // STUDY_APP.md 6.1: one open session per child (the device's child); any other is closed and earns nothing.
        _sessions.Clear();
        // The test is pinned to the questions served now: a cache refresh before the submit cannot change its key or order.
        var testIds = Questions(c, topic.Id, test: true).Select(q => q.Id).ToList();
        var session = new Session(Guid.NewGuid().ToString(), topic.Id, time.GetUtcNow(), testIds);
        _sessions.Add(session);
        return new(true, SessionId: session.Id);
    }

    /// <summary>Practice questions of the session's topic only: a topic-test question id is not_found, so its answer cannot be probed.</summary>
    private StudyResponse RecordAttempt(StudyContent c, StudyRequest request)
    {
        if (FindSession(request.SessionId) is not { } session) return Error("no_session");
        if (Questions(c, session.TopicId, test: false).FirstOrDefault(q => q.Id == request.QuestionId) is not { Answer: not null } question) return Error("not_found");
        bool correct = Matches(request.Chosen, question.Answer);
        var now = time.GetUtcNow();
        session.Practiced = true;
        Persist(() => cache.Enqueue([AttemptRow(c, question.Id, correct, now)]));
        return new(true, Correct: correct, Explanation: question.Explanation);
    }

    private StudyResponse SubmitTest(StudyContent c, StudyRequest request)
    {
        if (FindSession(request.SessionId) is not { } session) return Error("no_session");
        // Graded against the questions pinned at start_session, in that order; one gone from the cache since is not_found.
        var test = new List<CachedQuestion>(session.TestIds.Count);
        foreach (var id in session.TestIds)
        {
            if (c.Questions.FirstOrDefault(q => q.Id == id) is not { } question) return Error("not_found");
            test.Add(question);
        }
        if (test.Any(q => q.Answer is null)) return Error("not_found");   // a cached question without its answer cannot be graded
        var answers = request.Answers ?? [];
        var now = time.GetUtcNow();
        double rate = double.IsNaN(c.EarnRate) ? 0 : Math.Clamp(c.EarnRate, 0, MaxEarnRate);
        // STUDY_APP.md 6.1: time already credited to an earlier session is not counted again.
        var activeFrom = engine.StudyActiveFrom(session.StartedAt, now);
        var grade = StudyGrading.GradeTopicTest(test.Select(q => q.Answer).ToList(), answers, activeFrom, now, rate);
        if (grade.Result != TopicTestGrade.Ok) return Error("bad_answers");   // the session stays open for another try
        // STUDY_APP.md 6.1: at most 3 graded submits per topic per day, so the score cannot be used to find the answer key.
        if (!engine.TryCountTopicTestSubmit(session.TopicId, now)) return Error("try_tomorrow");
        _sessions.Remove(session);
        int score = grade.Score!.Value;
        bool mastered = grade.Mastered!.Value;
        int active = grade.ActiveMinutes!.Value;
        // STUDY_APP.md 6.1. Credited before anything else is saved, so a later failure cannot lose earned minutes.
        bool engaged = session.Practiced || now - session.StartedAt >= MinNotesTime;
        var old = c.Progress.FirstOrDefault(p => p.TopicId == session.TopicId);
        int earned = engine.CreditTopicTest(session.TopicId, mastered, engaged, old?.MasteredAt is not null, grade.EarnedMinutes!.Value, now);

        var rows = test.Select((q, i) => AttemptRow(c, q.Id, Matches(answers[i], q.Answer), now)).ToList();
        string? subjectId = c.Topics.FirstOrDefault(t => t.Id == session.TopicId)?.SubjectId;
        rows.Add(Upload("study_session", new
        {
            id = session.Id, child_id = c.ChildId, subject_id = subjectId is { Length: > 0 } ? subjectId : null, device_id = Nullable(c.DeviceId),
            started_at = Commands.FormatUtc(session.StartedAt), ended_at = Commands.FormatUtc(now),
            active_minutes = active, quiz_score = score, earned_minutes = earned,
        }, Guid.TryParse(session.Id, out var sid) ? sid : Guid.NewGuid()));

        // STUDY_APP.md 6.2: the server merges this result; the cache may be hours old, so only this result is sent.
        rows.Add(Upload(StudyUpload.RecordTopicProgress, new
        {
            p_child = c.ChildId, p_enrolment = c.EnrolmentId, p_topic = session.TopicId, p_minutes = active, p_score = score, p_mastered = mastered,
            p_session = session.Id,   // the server records each session once, so a resent call adds nothing
        }, Guid.NewGuid()));
        Persist(() => cache.Enqueue(rows));
        // For display only: the server copy comes back with the next refresh.
        var progress = new CachedProgress(session.TopicId, (old?.Minutes ?? 0) + active, Math.Max(old?.BestScore ?? score, score),
            old?.MasteredAt ?? (mastered ? Commands.FormatUtc(now) : null));
        Persist(() => cache.SetProgress(progress));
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
        Persist(() => cache.Enqueue([Upload("request", new
        {
            id, child_id = c.ChildId, kind = "content_report", status = "pending",
            detail = new { topic_id = topic.Id, question_id = questionId, note },
        }, id)]));
        return new(true);
    }

    private Session? FindSession(string? id)
    {
        PruneSessions();
        return _sessions.FirstOrDefault(s => s.Id == id);
    }

    private void PruneSessions()
    {
        var cutoff = time.GetUtcNow() - SessionMaxAge;
        _sessions.RemoveAll(s => s.StartedAt < cutoff);
    }

    /// <summary>A local cache file that cannot be written is logged, never thrown out of the service.</summary>
    private void Persist(Action save)
    {
        try { save(); }
        catch (Exception ex) when (ex is IOException or UnauthorizedAccessException)
        {
            try { log?.Invoke(ex); }
            catch (Exception) { }
        }
    }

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

    private static StudyUpload Upload(string table, object row, Guid id)
        => new(id, table, JsonSerializer.SerializeToElement(row));

    private static string? Nullable(string s) => s.Length > 0 ? s : null;

    private static StudyResponse Error(string error) => new(false, error);
}
