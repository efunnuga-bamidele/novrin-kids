using System.Text.Json;
using Novrin.Agent.Core;

namespace Novrin.Agent.Tests;

/// <summary>STUDY_APP.md "Bundled lessons": topic rows from the server joined to the lessons shipped with the agent.</summary>
public sealed class StudyBundleTests : IDisposable
{
    private readonly string _dir = Path.Combine(Path.GetTempPath(), "novrin-bundle-" + Guid.NewGuid().ToString("N"));
    private readonly List<string> _paths = [];
    private readonly List<string> _warnings = [];
    private string _subjectClass = "jss1";
    private string _topics = "[]";

    public StudyBundleTests() => Directory.CreateDirectory(_dir);

    public void Dispose() => Directory.Delete(_dir, recursive: true);

    private static object Topic(string cls, string code, int term, int week, int ord, string title) => new
    {
        class_level = cls, subject_code = code, term, week, ord, title,
        lessons = new[] { new { ord = 1, title = $"{title} lesson", body = "# Body" } },
        questions = new object[]
        {
            new { id = $"{cls}-{code}-{term}-{week}-{ord}-p01", kind = "objective", body = "Practice?", options = new[] { "A x", "B y", "C z", "D w" }, answer = "B", explanation = "Because.", difficulty = 2, is_topic_test = false, ord = 1 },
            new { id = $"{cls}-{code}-{term}-{week}-{ord}-p02", kind = "theory", body = "Explain.", options = (string[]?)null, answer = "An essay.", explanation = "Model answer.", difficulty = 2, is_topic_test = false, ord = 2 },
            new { id = $"{cls}-{code}-{term}-{week}-{ord}-t01", kind = "objective", body = "Test?", options = new[] { "A x", "B y", "C z", "D w" }, answer = "C", explanation = "Secret.", difficulty = 2, is_topic_test = true, ord = 101 },
        },
    };

    private string WriteBundle(params object[] topics)
    {
        var agentDir = Path.Combine(_dir, "agent");
        var path = StudyCache.BundlePath(agentDir);
        Directory.CreateDirectory(Path.GetDirectoryName(path)!);
        File.WriteAllText(path, JsonSerializer.Serialize(new { format = 1, curriculum = "NERDC-2025", topics }));
        return path;
    }

    private Task<string?> Get(string path, CancellationToken ct)
    {
        _paths.Add(path);
        string table = path.Split('?')[0];
        return Task.FromResult<string?>(table switch
        {
            "rest/v1/child" => "[{\"name\":\"Ada Obi\"}]",
            "rest/v1/enrolment" => "[{\"id\":\"e1\",\"class_level\":\"JSS1\",\"session\":\"2026/2027\"}]",
            "rest/v1/rule_set" or "rest/v1/term_calendar" or "rest/v1/topic_progress" => "[]",
            "rest/v1/child_subject" => "[{\"subject_id\":\"s1\"}]",
            "rest/v1/subject" => $"[{{\"id\":\"s1\",\"code\":\"MTH\",\"name\":\"Mathematics\",\"class_level\":\"{_subjectClass}\"}}]",
            "rest/v1/topic" => _topics,
            _ => null,
        });
    }

    private async Task<StudyContent> Refresh(string? bundlePath)
    {
        var cache = new StudyCache(new MemoryStudyStore(), bundlePath);
        cache.BundleWarning += _warnings.Add;
        Assert.True(await cache.RefreshAsync(Get, "c1", "d1", CancellationToken.None));
        return cache.Content!;
    }

    [Fact]
    public async Task Draft_topic_rows_join_bundled_lessons_by_class_any_case_subject_term_week_and_ord()
    {
        // Mostly status=draft on the server: no status filter is asked for, and the stored rows carry none.
        _topics = """
            [{"id":"t1","subject_id":"s1","term":1,"week":1,"ord":1,"title":"Whole numbers","status":"draft"},
             {"id":"t2","subject_id":"s1","term":1,"week":2,"ord":1,"title":"","status":"draft"}]
            """;
        var path = WriteBundle(Topic("JSS1", "MTH", 1, 1, 1, "Bundle title 1"), Topic("JSS1", "MTH", 1, 2, 1, "Bundle title 2"),
            Topic("JSS2", "MTH", 1, 1, 1, "Another class"));
        var c = await Refresh(path);

        Assert.DoesNotContain(_paths, p => p.Contains("status=eq.approved") || p.StartsWith("rest/v1/lesson") || p.StartsWith("rest/v1/question"));
        Assert.Equal(new[] { ("t1", "Whole numbers"), ("t2", "Bundle title 2") }, c.Topics.Select(t => (t.Id, t.Title)));
        Assert.Equal(new[] { "t1", "t2" }, c.Lessons.Select(l => l.TopicId));
        Assert.Equal("Bundle title 1 lesson", c.Lessons[0].Title);
        Assert.Equal(6, c.Questions.Count);
        var test = c.Questions.Single(q => q.Id == "JSS1-MTH-1-1-1-t01");
        Assert.Equal(("t1", true, 101, "C"), (test.TopicId, test.IsTopicTest, test.Ord, test.Answer));
        var theory = c.Questions.Single(q => q.Id == "JSS1-MTH-1-1-1-p02");
        Assert.Equal(("theory", (List<string>?)null), (theory.Kind, theory.Options));
        Assert.DoesNotContain(c.Questions, q => q.Id.StartsWith("JSS2"));
        Assert.Empty(_warnings);
    }

    [Fact]
    public async Task A_topic_row_without_bundled_content_is_left_out()
    {
        _topics = """
            [{"id":"t1","subject_id":"s1","term":1,"week":1,"ord":1,"title":"Whole numbers"},
             {"id":"t9","subject_id":"s1","term":3,"week":9,"ord":1,"title":"Nothing written yet"}]
            """;
        var c = await Refresh(WriteBundle(Topic("JSS1", "MTH", 1, 1, 1, "Whole numbers")));
        Assert.Equal("t1", c.Topics.Single().Id);
        Assert.DoesNotContain(c.Questions, q => q.TopicId == "t9");
    }

    [Fact]
    public async Task A_bundled_topic_without_a_topic_row_is_left_out_and_reported_once()
    {
        _topics = """[{"id":"t1","subject_id":"s1","term":1,"week":1,"ord":1,"title":"Whole numbers"}]""";
        var path = WriteBundle(Topic("JSS1", "MTH", 1, 1, 1, "Whole numbers"), Topic("JSS1", "MTH", 2, 4, 1, "No row"));
        var cache = new StudyCache(new MemoryStudyStore(), path);
        cache.BundleWarning += _warnings.Add;
        Assert.True(await cache.RefreshAsync(Get, "c1", "d1", CancellationToken.None));
        Assert.True(await cache.RefreshAsync(Get, "c1", "d1", CancellationToken.None));
        Assert.Equal("t1", cache.Content!.Topics.Single().Id);
        Assert.DoesNotContain(cache.Content.Questions, q => q.Id.StartsWith("JSS1-MTH-2-4-1"));
        Assert.Contains("MTH 2-4-1", Assert.Single(_warnings));
    }

    [Fact]
    public async Task A_subject_of_another_class_gets_no_bundled_content()
    {
        _subjectClass = "JSS2";
        _topics = """[{"id":"t1","subject_id":"s1","term":1,"week":1,"ord":1,"title":"Whole numbers"}]""";
        var c = await Refresh(WriteBundle(Topic("JSS1", "MTH", 1, 1, 1, "Whole numbers")));
        Assert.Empty(c.Topics);
    }

    [Theory]
    [InlineData(false)]
    [InlineData(true)]
    public async Task A_missing_or_broken_bundle_keeps_the_last_good_cache_with_a_clear_warning_not_a_crash(bool broken)
    {
        _topics = """[{"id":"t1","subject_id":"s1","term":1,"week":1,"ord":1,"title":"Whole numbers"}]""";
        var path = WriteBundle(Topic("JSS1", "MTH", 1, 1, 1, "Whole numbers"));
        var store = new MemoryStudyStore();
        var cache = new StudyCache(store, path);
        cache.BundleWarning += _warnings.Add;
        Assert.True(await cache.RefreshAsync(Get, "c1", "d1", CancellationToken.None));
        var good = store.Content!;
        Assert.Equal("t1", good.Topics.Single().Id);

        // Quarantined by antivirus, or a damaged version folder.
        if (broken) File.WriteAllText(path, "{\"topics\":[{");
        else File.Delete(path);
        _paths.Clear();
        Assert.False(await cache.RefreshAsync(Get, "c1", "d1", CancellationToken.None));
        Assert.Same(good, store.Content);
        Assert.Same(good, cache.Content);
        Assert.Equal("t1", cache.Content!.Topics.Single().Id);
        Assert.Equal(3, cache.Content.Questions.Count);
        Assert.Empty(_paths);   // nothing fetched
        Assert.Contains("bundled lessons file", Assert.Single(_warnings));
    }
}
