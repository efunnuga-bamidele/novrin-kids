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

/// <summary>A study store whose files cannot be written, like a file another process holds open.</summary>
internal sealed class BrokenStudyStore(StudyContent content) : IStudyStore
{
    public StudyContent? LoadContent() => content;
    public void SaveContent(StudyContent saved) => throw new IOException("in use");
    public List<StudyUpload> LoadOutbox() => [];
    public void SaveOutbox(IReadOnlyList<StudyUpload> outbox) => throw new IOException("in use");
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
    public void Practice_attempt_is_graded_but_not_uploaded_and_test_question_is_refused()
    {
        string session = Start();
        var r = _service.Handle(new("record_attempt", SessionId: session, QuestionId: "p1", Chosen: " b "));
        Assert.True(r.Ok);
        Assert.True(r.Correct);
        Assert.Equal("Two and two make four.", r.Explanation);
        // Bundled question ids are not rows of public.question, so an attempt row would be refused forever.
        Assert.Empty(_cache.Pending());

        var test = _service.Handle(new("record_attempt", SessionId: session, QuestionId: "q0", Chosen: "A"));
        Assert.Equal("not_found", test.Error);
        Assert.Null(test.Explanation);
        Assert.Empty(_cache.Pending());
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
        Assert.Equal(10 + AgentEngine.MasteryBonus, r.EarnedMinutes);   // first mastery: +10 once
        Assert.Equal(50, _engine.Ledger.Balance);
        var earn = _engine.PendingUploads().Ledger.Single();
        Assert.Equal(("earn", 20), (earn.Kind, earn.Minutes));

        var rows = _cache.Pending();
        Assert.DoesNotContain(rows, u => u.Table == "attempt");
        var s = rows.Single(u => u.Table == "study_session").Row;
        Assert.Equal(session, s.GetProperty("id").GetString());
        Assert.Equal("s1", s.GetProperty("subject_id").GetString());
        Assert.Equal(20, s.GetProperty("active_minutes").GetInt32());
        Assert.Equal(100, s.GetProperty("quiz_score").GetInt32());
        Assert.Equal(20, s.GetProperty("earned_minutes").GetInt32());
        Assert.Equal("2027-03-10T10:00:00Z", s.GetProperty("started_at").GetString());
        Assert.DoesNotContain(rows, u => u.Table == "topic_progress");
        var p = rows.Single(u => u.Table == "rpc/record_topic_progress").Row;
        Assert.Equal(new[] { "p_child", "p_enrolment", "p_topic", "p_minutes", "p_score", "p_mastered", "p_session" }, p.EnumerateObject().Select(x => x.Name));
        Assert.Equal(session, p.GetProperty("p_session").GetString());   // the server ignores a resent call for a session already recorded
        Assert.Equal((ChildId, EnrolmentId, "t1"), (p.GetProperty("p_child").GetString(), p.GetProperty("p_enrolment").GetString(), p.GetProperty("p_topic").GetString()));
        Assert.Equal((20, 100, true), (p.GetProperty("p_minutes").GetInt32(), p.GetProperty("p_score").GetInt32(), p.GetProperty("p_mastered").GetBoolean()));
        Assert.Equal(new CachedProgress("t1", 20, 100, "2027-03-10T10:20:00Z"), _cache.Content!.Progress.Single());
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
        // Each call carries only its own result; the server adds minutes, keeps the best score and the first mastery.
        var calls = _cache.Pending().Where(u => u.Table == "rpc/record_topic_progress").Select(u => u.Row).ToList();
        Assert.Equal(new[] { (0, 100, true), (15, 0, false) }, calls.Select(p => (p.GetProperty("p_minutes").GetInt32(), p.GetProperty("p_score").GetInt32(), p.GetProperty("p_mastered").GetBoolean())));
        Assert.Equal(new CachedProgress("t1", 15, 100, "2027-03-10T10:00:00Z"), _cache.Content!.Progress.Single());
    }

    private int Pass(DateTimeOffset start, TimeSpan length, bool practice = false)
    {
        _time.Now = start;
        string session = Start();
        if (practice) _service.Handle(new("record_attempt", SessionId: session, QuestionId: "p1", Chosen: "B"));
        _time.Now = start + length;
        var r = _service.Handle(new("submit_test", SessionId: session, Answers: Enumerable.Repeat<string?>("A", 10).ToList()));
        Assert.True(r.Mastered);
        return r.EarnedMinutes!.Value;
    }

    [Fact]
    public void Only_the_first_pass_of_a_topic_in_a_Lagos_day_earns_and_the_mastery_bonus_is_paid_once()
    {
        Assert.Equal(10 + AgentEngine.MasteryBonus, Pass(T0, TimeSpan.FromMinutes(20)));
        Assert.Equal(0, Pass(T0.AddHours(1), TimeSpan.FromMinutes(20)));
        // 22:30 UTC is 23:30 in Lagos: still the same day.
        Assert.Equal(0, Pass(new(2027, 3, 10, 22, 30, 0, TimeSpan.Zero), TimeSpan.FromMinutes(20)));
        // 23:30 UTC is 00:30 the next day in Lagos: earns again, without the bonus.
        Assert.Equal(10, Pass(new(2027, 3, 10, 23, 10, 0, TimeSpan.Zero), TimeSpan.FromMinutes(20)));
        Assert.Equal(30 + 20 + 10, _engine.Ledger.Balance);
    }

    [Fact]
    public void Mastery_bonus_is_not_paid_when_the_topic_was_already_mastered()
    {
        _studyStore.Content!.Progress = [new("t1", 30, 80, "2027-03-01T10:00:00Z")];
        Assert.Equal(10, Pass(T0, TimeSpan.FromMinutes(20)));
    }

    [Fact]
    public void A_short_session_with_no_practice_earns_nothing_but_practice_makes_it_count()
    {
        _studyStore.Content!.EarnRate = 2;   // one active minute would earn 2
        Assert.Equal(0, Pass(T0, TimeSpan.FromSeconds(90)));
        Assert.Equal(30, _engine.Ledger.Balance);
        Assert.Empty(_engine.PendingUploads().Ledger);
        // The topic was mastered by the first test (it counts for mastery), so no bonus here, as on Android.
        Assert.Equal(2, Pass(T0.AddDays(1), TimeSpan.FromSeconds(90), practice: true));
    }

    [Fact]
    public void Earn_rate_is_clamped_to_two()
    {
        _studyStore.Content!.EarnRate = 50;
        Assert.Equal(40 + AgentEngine.MasteryBonus, Pass(T0, TimeSpan.FromMinutes(20)));
    }

    [Fact]
    public void Sessions_older_than_two_hours_are_dropped()
    {
        string session = Start();
        _time.Now = T0.AddHours(2).AddMinutes(1);
        Assert.Equal("no_session", _service.Handle(new("submit_test", SessionId: session, Answers: Enumerable.Repeat<string?>("A", 10).ToList())).Error);
    }

    [Fact]
    public void A_cache_that_cannot_be_written_still_credits_and_returns_the_result()
    {
        var logged = new List<Exception>();
        var cache = new StudyCache(new BrokenStudyStore(NewContent()));
        var service = new StudyService(cache, _engine, _time, logged.Add);
        string session = service.Handle(new("start_session", TopicId: "t1")).SessionId!;
        _time.Now = T0.AddMinutes(20);
        var r = service.Handle(new("submit_test", SessionId: session, Answers: Enumerable.Repeat<string?>("A", 10).ToList()));
        Assert.True(r.Ok);
        Assert.Equal(20, r.EarnedMinutes);
        Assert.Equal(50, _engine.Ledger.Balance);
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

    // STUDY_APP.md 6.1 rules below. A second topic, both already mastered so no bonus muddles the sums (rate 0.5: 60 min earns 30).
    private void AddSecondTopicAndMasterBoth()
    {
        var c = _studyStore.Content!;
        c.Topics = [.. c.Topics, new("t2", "s1", 1, 1, 2, "Fractions")];
        c.Questions = [.. c.Questions, .. Enumerable.Range(0, 10).Select(i => new CachedQuestion($"r{i}", "t2", "mcq", $"Test {i}", ["a", "b", "c", "d"], "A", null, true, i))];
        c.Progress = [new("t1", 0, 80, "2027-03-01T10:00:00Z"), new("t2", 0, 80, "2027-03-01T10:00:00Z")];
    }

    private static readonly List<string?> AllRight = Enumerable.Repeat<string?>("A", 10).ToList();

    private StudyResponse Submit(StudyService service, string? session) => service.Handle(new("submit_test", SessionId: session, Answers: AllRight));

    [Fact]
    public void Two_sessions_open_at_once_credit_one_sessions_time()
    {
        AddSecondTopicAndMasterBoth();
        string first = _service.Handle(new("start_session", TopicId: "t1")).SessionId!;
        string second = _service.Handle(new("start_session", TopicId: "t2")).SessionId!;
        _time.Now = T0.AddMinutes(60);
        int credited = new[] { Submit(_service, first), Submit(_service, second) }.Sum(r => r.EarnedMinutes ?? 0);
        Assert.Equal(30, credited);
        Assert.Equal(30 + 30, _engine.Ledger.Balance);
    }

    [Fact]
    public void Starting_a_session_closes_the_open_one_which_earns_nothing()
    {
        string first = Start();
        _time.Now = T0.AddMinutes(30);
        Start();
        Assert.Equal("no_session", Submit(_service, first).Error);
        Assert.Equal(30, _engine.Ledger.Balance);
    }

    [Fact]
    public void Time_already_credited_is_not_credited_again_even_after_the_clock_goes_back()
    {
        AddSecondTopicAndMasterBoth();
        // Two services on one engine, so the one-open-session rule does not hide the overlap.
        var other = new StudyService(_cache, _engine, _time);
        string a = _service.Handle(new("start_session", TopicId: "t1")).SessionId!;
        string b = other.Handle(new("start_session", TopicId: "t2")).SessionId!;
        _time.Now = T0.AddMinutes(60);
        Assert.Equal(30, Submit(_service, a).EarnedMinutes);
        Assert.Equal(0, Submit(other, b).EarnedMinutes);

        // The clock is put back an hour: 10:00-11:00 was already credited.
        var c = _studyStore.Content!;
        c.Topics = [.. c.Topics, new("t3", "s1", 1, 1, 3, "Decimals")];
        c.Questions = [.. c.Questions, .. Enumerable.Range(0, 10).Select(i => new CachedQuestion($"u{i}", "t3", "mcq", $"Test {i}", ["a", "b", "c", "d"], "A", null, true, i))];
        c.Progress = [new("t3", 0, 80, "2027-03-01T10:00:00Z")];
        _time.Now = T0;
        string again = _service.Handle(new("start_session", TopicId: "t3")).SessionId!;
        _time.Now = T0.AddMinutes(60);
        Assert.Equal(0, Submit(_service, again).EarnedMinutes);
        Assert.Equal(T0.AddMinutes(60), _engine.StudyActiveFrom(T0, T0.AddMinutes(90)));
        // A remembered end in the future (clock put back) counts as now.
        Assert.Equal(T0.AddMinutes(30), _engine.StudyActiveFrom(T0, T0.AddMinutes(30)));
    }

    [Fact]
    public void A_fourth_test_submit_of_a_topic_in_a_Lagos_day_is_try_tomorrow()
    {
        for (int i = 0; i < 3; i++) Assert.True(Submit(_service, Start()).Ok);
        string fourth = Start();
        var r = Submit(_service, fourth);
        Assert.Equal("try_tomorrow", r.Error);
        Assert.Null(r.Score);
        Assert.Equal(3, _cache.Pending().Count(u => u.Table == "study_session"));
        // 23:10 UTC is 00:10 the next day in Lagos.
        _time.Now = new(2027, 3, 10, 23, 10, 0, TimeSpan.Zero);
        Assert.True(Submit(_service, Start()).Ok);
    }

    [Fact]
    public void Submit_counts_and_last_credit_end_survive_a_restart()
    {
        var dir = Path.Combine(Path.GetTempPath(), "novrin-earn-" + Guid.NewGuid().ToString("N"));
        Directory.CreateDirectory(dir);
        try
        {
            AgentEngine NewEngine() => new(AgentRules.Parse("{}"), new FunLedger { Day = "2027-03-10" }, Array.Empty<TimeRequest>(), null, new JsonAgentStore(dir), new FakeExeInfo());
            var service = new StudyService(_cache, NewEngine(), _time);
            for (int i = 0; i < 3; i++)
            {
                string s = service.Handle(new("start_session", TopicId: "t1")).SessionId!;
                _time.Now = _time.Now.AddMinutes(10);
                Assert.True(Submit(service, s).Ok);
            }
            var restarted = NewEngine();
            Assert.Equal(T0.AddMinutes(30), restarted.StudyActiveFrom(T0, T0.AddMinutes(45)));
            var again = new StudyService(_cache, restarted, _time);
            Assert.Equal("try_tomorrow", Submit(again, again.Handle(new("start_session", TopicId: "t1")).SessionId).Error);
        }
        finally { Directory.Delete(dir, recursive: true); }
    }

    [Fact]
    public void A_parent_blocked_Novrin_Study_gets_blocked_for_every_op_and_earns_nothing()
    {
        string session = Start();
        _time.Now = T0.AddMinutes(20);
        _engine.Rules = AgentRules.Parse("""{ "apps": { "blocked": ["Novrin.Study.exe"] } }""");
        foreach (var op in new[] { "api_version", "profile", "topics", "topic", "start_session", "record_attempt", "report_problem" })
            Assert.Equal("blocked", _service.Handle(new(op, SubjectCode: "MTH", TopicId: "t1", SessionId: session, QuestionId: "p1", Chosen: "B")).Error);
        Assert.Equal("blocked", Submit(_service, session).Error);
        Assert.Equal(30, _engine.Ledger.Balance);
        Assert.Empty(_cache.Pending());
    }

    [Fact]
    public void A_cached_question_without_an_answer_is_not_found_not_an_exception()
    {
        var c = _studyStore.Content!;
        c.Questions = c.Questions.Select(q => q.Id is "p1" or "q3" ? q with { Answer = null! } : q).ToList();
        string session = Start();
        Assert.Equal("not_found", _service.Handle(new("record_attempt", SessionId: session, QuestionId: "p1", Chosen: "B")).Error);
        _time.Now = T0.AddMinutes(20);
        Assert.Equal("not_found", Submit(_service, session).Error);
        Assert.Equal(30, _engine.Ledger.Balance);
    }

    [Fact]
    public void A_refresh_between_start_and_submit_does_not_change_the_test_being_graded()
    {
        var c = _studyStore.Content!;
        // q0..q4 answer A, q5..q9 answer B; the child answers in the order served at start_session.
        c.Questions = c.Questions.Select(q => q.IsTopicTest && q.Ord >= 5 ? q with { Answer = "B" } : q).ToList();
        string session = Start();
        // The cache refresh reverses the test order and adds a question.
        c.Questions = [.. c.Questions.Select(q => q.IsTopicTest ? q with { Ord = 9 - q.Ord } : q),
            new CachedQuestion("q10", "t1", "mcq", "Test 10", ["a", "b", "c", "d"], "C", "Secret 10", true, 10)];
        _time.Now = T0.AddMinutes(20);
        var answers = Enumerable.Range(0, 10).Select(i => (string?)(i < 5 ? "A" : "B")).ToList();
        var r = _service.Handle(new("submit_test", SessionId: session, Answers: answers));
        Assert.True(r.Ok, r.Error);
        Assert.Equal(100, r.Score);
    }

    [Fact]
    public void Bundled_string_question_ids_are_pinned_and_graded()
    {
        var c = _studyStore.Content!;
        c.Questions = c.Questions.Select(q => q with { Id = q.IsTopicTest ? $"JSS1-MTH-1-1-1-t{q.Ord + 1:00}" : "JSS1-MTH-1-1-1-p01" }).ToList();
        string session = Start();
        Assert.True(_service.Handle(new("record_attempt", SessionId: session, QuestionId: "JSS1-MTH-1-1-1-p01", Chosen: "B")).Correct);
        // A refresh reverses the test order; the test pinned at start is graded in its own order.
        c.Questions = c.Questions.Select(q => q.IsTopicTest ? q with { Ord = 9 - q.Ord, Answer = q.Ord < 5 ? "A" : "C" } : q).ToList();
        _time.Now = T0.AddMinutes(20);
        var answers = Enumerable.Range(0, 10).Select(i => (string?)(i < 5 ? "A" : "C")).ToList();
        var r = _service.Handle(new("submit_test", SessionId: session, Answers: answers));
        Assert.True(r.Ok, r.Error);
        Assert.Equal(100, r.Score);
        Assert.DoesNotContain(_cache.Pending(), u => u.Table == "attempt");
        Assert.Equal("t1", _cache.Pending().Single(u => u.Table == "rpc/record_topic_progress").Row.GetProperty("p_topic").GetString());
    }

    [Fact]
    public void A_pinned_test_question_gone_from_the_cache_is_not_found()
    {
        string session = Start();
        var c = _studyStore.Content!;
        c.Questions = c.Questions.Where(q => q.Id != "q4").ToList();
        _time.Now = T0.AddMinutes(20);
        Assert.Equal("not_found", Submit(_service, session).Error);
        Assert.Equal(30, _engine.Ledger.Balance);
    }
}

public class StudySyncTests : IDisposable
{
    private readonly string _dir = Path.Combine(Path.GetTempPath(), "novrin-studysync-" + Guid.NewGuid().ToString("N"));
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

    public void Dispose() { if (Directory.Exists(_dir)) Directory.Delete(_dir, recursive: true); }

    /// <summary>A bundled lessons file with no topics; <paramref name="curriculum"/> changes its content.</summary>
    private string WriteBundle(string curriculum = "NERDC-2025")
    {
        var path = StudyCache.BundlePath(_dir);
        Directory.CreateDirectory(Path.GetDirectoryName(path)!);
        File.WriteAllText(path, JsonSerializer.Serialize(new { format = 1, curriculum, topics = Array.Empty<object>() }));
        return path;
    }

    [Fact]
    public async Task Study_content_downloads_when_empty_then_at_most_every_6_hours_or_on_class_change()
    {
        var cache = new StudyCache(new MemoryStudyStore(), WriteBundle());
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
    public async Task A_new_bundled_lessons_file_is_picked_up_on_the_next_sync_not_after_6_hours()
    {
        var path = WriteBundle();
        var cache = new StudyCache(new MemoryStudyStore(), path);
        using var sync = new SyncEngine(_engine, _syncStore, _server, _time, null, cache);
        await sync.RunCycleAsync();
        Assert.Equal(1, Downloads());
        var first = cache.Content!.BundleSha256;
        Assert.Equal(64, first?.Length);

        _time.Now = T0.AddMinutes(30);
        await sync.RunCycleAsync();
        Assert.Equal(1, Downloads());

        // An app update replaces the file (same length, a later write time, different lessons).
        WriteBundle("NERDC-2026");
        File.SetLastWriteTimeUtc(path, File.GetLastWriteTimeUtc(path).AddMinutes(1));
        _time.Now = T0.AddMinutes(40);
        await sync.RunCycleAsync();
        Assert.Equal(2, Downloads());
        Assert.NotEqual(first, cache.Content!.BundleSha256);
        Assert.Equal(cache.BundleFingerprint(), cache.Content.BundleSha256);

        _time.Now = T0.AddMinutes(50);
        await sync.RunCycleAsync();
        Assert.Equal(2, Downloads());
    }

    [Fact]
    public async Task Queued_study_rows_upload_and_topic_progress_is_a_server_merge_call()
    {
        var studyStore = new MemoryStudyStore { Content = StudyServiceTests.NewContent() };
        var cache = new StudyCache(studyStore);
        var service = new StudyService(cache, _engine, _time);
        string session = service.Handle(new("start_session", TopicId: "t1")).SessionId!;
        service.Handle(new("submit_test", SessionId: session, Answers: Enumerable.Repeat<string?>("A", 10).ToList()));
        _syncStore.SaveState(new SyncState { StudyRefreshedAt = T0 });
        using var sync = new SyncEngine(_engine, _syncStore, _server, _time, null, cache);
        _server.Bodies = c => c.Path.StartsWith("/rest/v1/enrolment") ? $"[{{\"id\":\"{cache.Content!.EnrolmentId}\",\"class_level\":\"JSS1\"}}]" : null;

        Assert.Equal(SyncOutcome.Done, await sync.RunCycleAsync());
        Assert.Empty(_server.To("/rest/v1/child"));
        Assert.DoesNotContain(_server.Calls, c => c.Method == "POST" && c.Path.StartsWith("/rest/v1/topic_progress"));
        Assert.DoesNotContain(_server.Calls, c => c.Prefer == "resolution=merge-duplicates");
        var progress = _server.To("/rest/v1/rpc/record_topic_progress").Single();
        Assert.Equal("/rest/v1/rpc/record_topic_progress", progress.Path);
        Assert.Null(progress.Prefer);
        Assert.Equal($"{{\"p_child\":\"{ChildId}\",\"p_enrolment\":\"33333333-3333-4333-8333-333333333333\",\"p_topic\":\"t1\",\"p_minutes\":0,\"p_score\":100,\"p_mastered\":true,\"p_session\":\"{session}\"}}", progress.Body);
        Assert.Empty(_server.To("/rest/v1/attempt"));
        Assert.Single(_server.To("/rest/v1/study_session"));
        Assert.Empty(cache.Pending());
        Assert.Empty(studyStore.Outbox);
        Assert.Empty(_engine.PendingUploads().Ledger);
    }
}
