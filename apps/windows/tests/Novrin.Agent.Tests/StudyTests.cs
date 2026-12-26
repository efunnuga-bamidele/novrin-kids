using System.Text.Json;
using Novrin.Agent.Core;
using Novrin.Rules;

namespace Novrin.Agent.Tests;

internal sealed class MemoryStudyStore : IStudyStore
{
    public StudyContent? Content { get; set; }
    public List<StudyUpload> Outbox { get; set; } = [];
    public StudyContent? LoadContent() => Content;
    public void SaveContent(StudyContent content) => Content = content;
    public List<StudyUpload> LoadOutbox() => Outbox.ToList();
    public void SaveOutbox(IReadOnlyList<StudyUpload> outbox) => Outbox = outbox.ToList();
}

public class StudyServiceTests
{
    private const string ChildId = "22222222-2222-4222-8222-222222222222";
    private const string DeviceId = "11111111-1111-4111-8111-111111111111";
    private const string EnrolmentId = "33333333-3333-4333-8333-333333333333";
    private static readonly DateTimeOffset T0 = new(2027, 3, 10, 10, 0, 0, TimeSpan.Zero);

    private readonly MemoryStudyStore _studyStore = new() { Content = NewContent() };
    private readonly FixedTime _time = new(T0);
    private readonly AgentEngine _engine = new(AgentRules.Parse("{}"), new FunLedger { Day = "2027-03-10", Balance = 30 }, Array.Empty<TimeRequest>(), null, new MemoryStore(), new FakeExeInfo());
    private readonly StudyCache _cache;
    private readonly StudyService _service;

    public StudyServiceTests()
    {
        _cache = new StudyCache(_studyStore);
        _service = new StudyService(_cache, _engine, _time);
    }

    internal static StudyContent NewContent() => new()
    {
        ChildId = ChildId, DeviceId = DeviceId, EnrolmentId = EnrolmentId, FirstName = "Ada", ClassLevel = "JSS1", EarnRate = 0.5,
        Subjects = [new("s1", "MTH", "Mathematics")],
        Topics = [new("t1", "s1", 1, 1, 1, "Whole numbers")],
        Lessons = [new("t1", 1, "Place value", "# Place value")],
        Questions = [new("p1", "t1", "mcq", "2+2?", ["3", "4", "5", "6"], "B", "Two and two make four.", false, 1),
            .. Enumerable.Range(0, 10).Select(i => new CachedQuestion($"q{i}", "t1", "mcq", $"Test {i}", ["a", "b", "c", "d"], "A", $"Secret {i}", true, i))],
    };

    private string Start() => _service.Handle(new("start_session", TopicId: "t1")).SessionId!;

    [Fact]
    public void Topic_hides_test_answers_and_explanations()
    {
        var r = _service.Handle(new("topic", TopicId: "t1"));
        Assert.True(r.Ok);
        Assert.Equal("B", r.Topic!.Practice.Single().Answer);
        Assert.Equal(10, r.Topic.Test.Count);
        Assert.All(r.Topic.Test, q => { Assert.Null(q.Answer); Assert.Null(q.Explanation); });
        string json = JsonSerializer.Serialize(r, AgentRules.Json);
        Assert.DoesNotContain("Secret", json);
    }

    [Fact]
    public void Practice_attempt_is_graded_and_queued_and_test_question_is_refused()
    {
        string session = Start();
        var r = _service.Handle(new("record_attempt", SessionId: session, QuestionId: "p1", Chosen: " b "));
        Assert.True(r.Ok);
        Assert.True(r.Correct);
        Assert.Equal("Two and two make four.", r.Explanation);
        var row = _cache.Pending().Single();
        Assert.Equal("attempt", row.Table);
        Assert.Equal("p1", row.Row.GetProperty("question_id").GetString());
        Assert.True(row.Row.GetProperty("correct").GetBoolean());
        Assert.Equal(EnrolmentId, row.Row.GetProperty("enrolment_id").GetString());

        var test = _service.Handle(new("record_attempt", SessionId: session, QuestionId: "q0", Chosen: "A"));
        Assert.Equal("not_found", test.Error);
        Assert.Null(test.Explanation);
        Assert.Single(_cache.Pending());
        Assert.Equal("no_session", _service.Handle(new("record_attempt", SessionId: "nope", QuestionId: "p1", Chosen: "B")).Error);
    }

    [Fact]
    public void Submit_test_is_graded_on_the_agent_clock_and_credits_earned_minutes()
    {
        string session = Start();
        _time.Now = T0.AddMinutes(20);
        var answers = Enumerable.Repeat<string?>("a", 10).ToList();
        var r = _service.Handle(new("submit_test", SessionId: session, Answers: answers));
        Assert.True(r.Ok);
        Assert.Equal(100, r.Score);
        Assert.True(r.Mastered);
        Assert.Equal(10, r.EarnedMinutes);
        Assert.Equal(40, _engine.Ledger.Balance);
        var earn = _engine.PendingUploads().Ledger.Single();
        Assert.Equal(("earn", 10), (earn.Kind, earn.Minutes));

        var rows = _cache.Pending();
        Assert.Equal(10, rows.Count(u => u.Table == "attempt"));
        var s = rows.Single(u => u.Table == "study_session").Row;
        Assert.Equal(session, s.GetProperty("id").GetString());
        Assert.Equal("s1", s.GetProperty("subject_id").GetString());
        Assert.Equal(20, s.GetProperty("active_minutes").GetInt32());
        Assert.Equal(100, s.GetProperty("quiz_score").GetInt32());
        Assert.Equal(10, s.GetProperty("earned_minutes").GetInt32());
        Assert.Equal("2027-03-10T10:00:00Z", s.GetProperty("started_at").GetString());
        var p = rows.Single(u => u.Table == "topic_progress");
        Assert.Equal("enrolment_id,topic_id", p.OnConflict);
        Assert.Equal(20, p.Row.GetProperty("minutes").GetInt32());
        Assert.Equal(100, p.Row.GetProperty("best_score").GetInt32());
        Assert.Equal("2027-03-10T10:20:00Z", p.Row.GetProperty("mastered_at").GetString());
        Assert.True(_service.Handle(new("topics", SubjectCode: "MTH")).Topics!.Single().Mastered);

        Assert.Equal("no_session", _service.Handle(new("submit_test", SessionId: session, Answers: answers)).Error);
        Assert.Single(_engine.PendingUploads().Ledger);
    }

    [Fact]
    public void Second_test_adds_minutes_keeps_best_score_and_first_mastery()
    {
        _service.Handle(new("submit_test", SessionId: Start(), Answers: Enumerable.Repeat<string?>("A", 10).ToList()));
        _time.Now = T0.AddMinutes(30);
        string session = Start();
        _time.Now = T0.AddMinutes(45);
        var r = _service.Handle(new("submit_test", SessionId: session, Answers: Enumerable.Repeat<string?>("B", 10).ToList()));
        Assert.Equal((0, false, 0), (r.Score!.Value, r.Mastered!.Value, r.EarnedMinutes!.Value));
        var p = _cache.Pending().Single(u => u.Table == "topic_progress").Row;
        Assert.Equal(15, p.GetProperty("minutes").GetInt32());
        Assert.Equal(100, p.GetProperty("best_score").GetInt32());
        Assert.Equal("2027-03-10T10:00:00Z", p.GetProperty("mastered_at").GetString());
    }

    [Fact]
    public void Wrong_answer_count_keeps_the_session_open()
    {
        string session = Start();
        Assert.Equal("bad_answers", _service.Handle(new("submit_test", SessionId: session, Answers: ["A"])).Error);
        Assert.True(_service.Handle(new("submit_test", SessionId: session, Answers: Enumerable.Repeat<string?>("A", 10).ToList())).Ok);
    }

    [Fact]
    public void Report_problem_queues_a_pending_content_report()
    {
        Assert.True(_service.Handle(new("report_problem", TopicId: "t1", QuestionId: "p1", Note: " typo ")).Ok);
        var row = _cache.Pending().Single();
        Assert.Equal("request", row.Table);
        Assert.Equal("content_report", row.Row.GetProperty("kind").GetString());
        Assert.Equal("pending", row.Row.GetProperty("status").GetString());
        Assert.Equal(ChildId, row.Row.GetProperty("child_id").GetString());
        var detail = row.Row.GetProperty("detail");
        Assert.Equal(("t1", "p1", "typo"), (detail.GetProperty("topic_id").GetString(), detail.GetProperty("question_id").GetString(), detail.GetProperty("note").GetString()));
        Assert.Equal("not_found", _service.Handle(new("report_problem", TopicId: "zz", Note: "x")).Error);
    }

    [Fact]
    public void Unknown_op_is_bad_request_and_no_content_is_not_enrolled()
    {
        Assert.Equal("bad_request", _service.Handle(new("delete_everything")).Error);
        Assert.Equal(StudyProtocol.ApiVersion, _service.Handle(new("api_version")).ApiVersion);
        var empty = new StudyService(new StudyCache(new MemoryStudyStore()), _engine, _time);
        Assert.Equal("not_enrolled", empty.Handle(new("profile")).Error);
    }
}

public class StudySyncTests
{
    private const string DeviceId = "11111111-1111-4111-8111-111111111111";
    private const string ChildId = "22222222-2222-4222-8222-222222222222";
    private static readonly DateTimeOffset T0 = new(2027, 3, 10, 10, 0, 0, TimeSpan.Zero);

    private readonly FakeServer _server = new();
    private readonly MemorySyncStore _syncStore = new()
    {
        Secrets = new()
        {
            DeviceId = DeviceId, ChildId = ChildId, Email = "d@devices.novrin.invalid", Password = "pw",
            CommandKeyHex = Convert.ToHexStringLower(Enumerable.Range(1, 32).Select(i => (byte)i).ToArray()),
            AccessToken = "tok0", RefreshToken = "ref0", ExpiresAt = T0.ToUnixTimeSeconds() + 3600 * 24,
        },
    };
    private readonly FixedTime _time = new(T0);
    private readonly AgentEngine _engine = new(AgentRules.Parse("{}"), new FunLedger { Day = "2027-03-10" }, Array.Empty<TimeRequest>(), null, new MemoryStore(), new FakeExeInfo());
    private string _classLevel = "JSS1";

    public StudySyncTests()
    {
        _server.Bodies = c => c.Path.Split('?')[0] switch
        {
            "/rest/v1/child" => "[{\"name\":\"Ada Obi\"}]",
            "/rest/v1/enrolment" => $"[{{\"id\":\"e1\",\"class_level\":\"{_classLevel}\",\"session\":\"2026/2027\"}}]",
            "/rest/v1/term_calendar" or "/rest/v1/child_subject" or "/rest/v1/topic_progress" when c.Method == "GET" => "[]",
            _ => null,
        };
    }

    private int Downloads() => _server.To("/rest/v1/child").Count();

    [Fact]
    public async Task Study_content_downloads_when_empty_then_at_most_every_6_hours_or_on_class_change()
    {
        var cache = new StudyCache(new MemoryStudyStore());
        using var sync = new SyncEngine(_engine, _syncStore, _server, _time, null, cache);
        Assert.Equal(SyncOutcome.Done, await sync.RunCycleAsync());
        Assert.Equal(1, Downloads());
        Assert.Equal(("Ada", "JSS1", "e1"), (cache.Content!.FirstName, cache.Content.ClassLevel, cache.Content.EnrolmentId));
        Assert.Equal<DateTimeOffset?>(T0, _syncStore.State.StudyRefreshedAt);

        _time.Now = T0.AddHours(5);
        await sync.RunCycleAsync();
        await sync.RunCycleAsync();
        Assert.Equal(1, Downloads());

        _time.Now = T0.AddHours(6);
        await sync.RunCycleAsync();
        Assert.Equal(2, Downloads());

        _time.Now = T0.AddHours(7);
        _classLevel = "JSS2";
        await sync.RunCycleAsync();
        Assert.Equal(3, Downloads());
        Assert.Equal("JSS2", cache.Content!.ClassLevel);
    }

    [Fact]
    public async Task Queued_study_rows_upload_and_topic_progress_is_an_upsert()
    {
        var studyStore = new MemoryStudyStore { Content = StudyServiceTests.NewContent() };
        var cache = new StudyCache(studyStore);
        var service = new StudyService(cache, _engine, _time);
        service.Handle(new("submit_test", SessionId: service.Handle(new("start_session", TopicId: "t1")).SessionId, Answers: Enumerable.Repeat<string?>("A", 10).ToList()));
        _syncStore.SaveState(new SyncState { StudyRefreshedAt = T0 });
        using var sync = new SyncEngine(_engine, _syncStore, _server, _time, null, cache);
        _server.Bodies = c => c.Path.StartsWith("/rest/v1/enrolment") ? $"[{{\"id\":\"{cache.Content!.EnrolmentId}\",\"class_level\":\"JSS1\"}}]" : null;

        Assert.Equal(SyncOutcome.Done, await sync.RunCycleAsync());
        Assert.Empty(_server.To("/rest/v1/child"));
        var progress = _server.To("/rest/v1/topic_progress").Single(c => c.Method == "POST");
        Assert.Contains("on_conflict=enrolment_id,topic_id", progress.Path);
        Assert.Equal("resolution=merge-duplicates", progress.Prefer);
        Assert.Equal("resolution=ignore-duplicates", _server.To("/rest/v1/attempt").Single().Prefer);
        Assert.Single(_server.To("/rest/v1/study_session"));
        Assert.Empty(cache.Pending());
        Assert.Empty(studyStore.Outbox);
        Assert.Empty(_engine.PendingUploads().Ledger);
    }
}
