using System.Globalization;
using System.Security.Cryptography;
using System.Text.Json;
using Novrin.Rules;

namespace Novrin.Agent.Core;

public sealed record CachedSubject(string Id, string Code, string Name);
public sealed record CachedTopic(string Id, string SubjectId, int Term, int Week, int Ord, string Title);
public sealed record CachedLesson(string TopicId, int Ord, string Title, string Body);
/// <param name="Answer">Kept only in the agent's cache; topic-test answers never leave the agent.</param>
public sealed record CachedQuestion(string Id, string TopicId, string Kind, string Body, List<string>? Options, string Answer, string? Explanation, bool IsTopicTest, int Ord);
/// <param name="MasteredAt">UTC, <see cref="Commands.FormatUtc"/>; null until first mastered.</param>
public sealed record CachedProgress(string TopicId, int Minutes, int? BestScore, string? MasteredAt);

/// <summary>Study content (bundled lessons joined to the server's topic rows) and progress for the enrolled child (study\content.json).</summary>
public sealed class StudyContent
{
    public string ChildId { get; set; } = "";
    public string DeviceId { get; set; } = "";
    public string EnrolmentId { get; set; } = "";
    public string FirstName { get; set; } = "";
    public string ClassLevel { get; set; } = "";
    public string? Term1Start { get; set; }
    public double EarnRate { get; set; } = Rewards.DefaultEarnRate;
    public List<CachedSubject> Subjects { get; set; } = [];
    public List<CachedTopic> Topics { get; set; } = [];
    public List<CachedLesson> Lessons { get; set; } = [];
    public List<CachedQuestion> Questions { get; set; } = [];
    public List<CachedProgress> Progress { get; set; } = [];
    /// <summary>SHA-256 (lower-case hex) of the bundled lessons file this content was built from; see <see cref="StudyCache.BundleFingerprint"/>.</summary>
    public string? BundleSha256 { get; set; }
}

/// <summary>
/// A row queued for upload: an insert into <paramref name="Table"/> that ignores duplicates of <paramref name="Id"/>, or,
/// when <paramref name="Table"/> starts with <see cref="RpcPrefix"/>, a call of that database function with
/// <paramref name="Row"/> as its arguments, sent unchanged (<paramref name="Id"/> is local only).
/// </summary>
public sealed record StudyUpload(Guid Id, string Table, JsonElement Row)
{
    public const string RpcPrefix = "rpc/";
    /// <summary>STUDY_APP.md 6.2: the server merges a topic-test result into topic_progress; devices never write it directly.</summary>
    public const string RecordTopicProgress = RpcPrefix + "record_topic_progress";
}

public interface IStudyStore
{
    StudyContent? LoadContent();
    void SaveContent(StudyContent content);
    List<StudyUpload> LoadOutbox();
    void SaveOutbox(IReadOnlyList<StudyUpload> outbox);
}

/// <summary>
/// The study folder inside the agent's data folder (%ProgramData%\Novrin\study). The data folder's protected ACL
/// (SYSTEM and Administrators only, inherited by everything created inside it; see FolderSecurity) covers this folder
/// and its files, so topic-test answers cannot be read by the child.
/// </summary>
public sealed class StudyFileStore(string dir) : IStudyStore
{
    public string ContentPath => Path.Combine(dir, "content.json");
    public string OutboxPath => Path.Combine(dir, "outbox.json");

    public StudyContent? LoadContent() => JsonFile.Read<StudyContent>(ContentPath, AgentRules.Json, out _);

    public void SaveContent(StudyContent content) => JsonFile.Write(ContentPath, content, AgentRules.Json);

    public List<StudyUpload> LoadOutbox() => JsonFile.Read<List<StudyUpload>>(OutboxPath, AgentRules.Json, out _) ?? [];

    public void SaveOutbox(IReadOnlyList<StudyUpload> outbox) => JsonFile.Write(OutboxPath, outbox, AgentRules.Json);
}

/// <summary>
/// The agent's copy of study content, refreshed each sync cycle (<see cref="RefreshAsync"/>), and the queue of
/// study rows waiting for upload. A refresh that fails part-way keeps the last good content.
/// </summary>
public sealed class StudyCache
{
    public const int PageSize = 1000;

    private readonly IStudyStore _store;
    private readonly object _lock = new();
    private StudyContent? _content;
    private readonly List<StudyUpload> _outbox;

    /// <summary>The bundled lessons file inside an agent folder (copied there by Novrin.Agent.csproj).</summary>
    public static string BundlePath(string agentBaseDir) => Path.Combine(agentBaseDir, "study", "study-lessons.json");

    private readonly string? _bundlePath;
    private string? _lastUnmatched;
    /// <summary>The bundle file's length and last write time when <see cref="_bundleHash"/> was taken.</summary>
    private (long Length, DateTime WrittenUtc)? _bundleStamp;
    private string? _bundleHash;

    /// <param name="bundlePath">The bundled lessons file (<see cref="BundlePath"/>); without it no refresh succeeds.</param>
    public StudyCache(IStudyStore store, string? bundlePath = null)
    {
        _store = store;
        _bundlePath = bundlePath;
        _content = store.LoadContent();
        _outbox = store.LoadOutbox();
    }

    /// <summary>Raised when the cache or the queue cannot be saved; it is kept in memory.</summary>
    public event Action<Exception>? StoreError;

    /// <summary>Raised when the bundled lessons file is missing or unreadable (the last good content is kept), or does not cover every topic.</summary>
    public event Action<string>? BundleWarning;

    /// <summary>Null before the first successful refresh.</summary>
    public StudyContent? Content { get { lock (_lock) return _content; } }

    /// <summary>
    /// Fetches the child's class, chosen subjects, their topic rows, progress and earn rate, and joins the topics to the
    /// lessons and questions bundled with the agent (STUDY_APP.md "Bundled lessons"): a topic row matches a bundled topic
    /// of the same class (any case), subject code, term, week and ord. Rows with no bundled content are left out, and so
    /// are bundled topics with no row (there is no id to record progress against; reported once through <see cref="BundleWarning"/>).
    /// <paramref name="getJson"/> GETs a "rest/v1/..." path and returns the body, or null when the server refused it.
    /// </summary>
    /// <returns>
    /// Whether the content was replaced; false keeps the last good content. A missing or unreadable bundle file is
    /// false (before anything is fetched), so a quarantined or damaged file never wipes the child's offline lessons.
    /// </returns>
    public async Task<bool> RefreshAsync(Func<string, CancellationToken, Task<string?>> getJson, string childId, string deviceId, CancellationToken ct)
    {
        if (ReadBundle() is not { } bundleFile) return false;
        string child = Uri.EscapeDataString(childId);
        var childRow = First(await getJson($"rest/v1/child?id=eq.{child}&select=name", ct));
        var enrolment = First(await getJson($"rest/v1/enrolment?child_id=eq.{child}&status=eq.active&select=id,class_level,session&order=created_at.desc&limit=1", ct));
        if (childRow is not { } c || enrolment is not { } e) return false;
        var content = new StudyContent
        {
            ChildId = childId,
            DeviceId = deviceId,
            EnrolmentId = Str(e, "id"),
            FirstName = Str(c, "name").Trim().Split(' ', StringSplitOptions.RemoveEmptyEntries).FirstOrDefault() ?? "",
            ClassLevel = Str(e, "class_level"),
            BundleSha256 = bundleFile.Sha256,
        };
        if (content.EnrolmentId.Length == 0) return false;
        string enrol = Uri.EscapeDataString(content.EnrolmentId);
        string session = Uri.EscapeDataString(Str(e, "session"));

        var rules = await getJson($"rest/v1/rule_set?child_id=eq.{child}&select=earn_rate", ct);
        if (rules is null) return false;
        if (First(rules) is { } r && r.TryGetProperty("earn_rate", out var rate) && rate.ValueKind == JsonValueKind.Number) content.EarnRate = rate.GetDouble();

        var calendar = await getJson($"rest/v1/term_calendar?child_id=eq.{child}&session=eq.{session}&term=eq.1&select=resumption", ct);
        if (calendar is null) return false;
        if (First(calendar) is { } cal && Str(cal, "resumption") is { Length: > 0 } start) content.Term1Start = start;

        var chosen = await PagesAsync(getJson, $"rest/v1/child_subject?enrolment_id=eq.{enrol}&hidden=eq.false&select=subject_id&order=subject_id", ct);
        if (chosen is null) return false;
        var classOf = new Dictionary<string, string>();
        var subjectIds = chosen.Select(x => Str(x, "subject_id")).Where(x => x.Length > 0).ToList();
        if (subjectIds.Count > 0)
        {
            var subjects = await PagesAsync(getJson, $"rest/v1/subject?id=in.({In(subjectIds)})&select=id,code,name,class_level&order=code,id", ct);
            if (subjects is null) return false;
            content.Subjects = subjects.Select(x => new CachedSubject(Str(x, "id"), Str(x, "code"), Str(x, "name"))).ToList();
            foreach (var x in subjects) classOf[Str(x, "id")] = Str(x, "class_level");
        }

        var bundle = ClassTopics(bundleFile.File, content.ClassLevel);
        var matched = new HashSet<(string, int, int, int)>();
        foreach (var subject in content.Subjects)
        {
            // Every topic row, whatever its status: the lessons are bundled, the row only gives the topic its id.
            var topics = await PagesAsync(getJson, $"rest/v1/topic?subject_id=eq.{Uri.EscapeDataString(subject.Id)}&select=id,subject_id,term,week,ord,title&order=term,week,ord,id", ct);
            if (topics is null) return false;
            // A subject of another class gets no bundled content.
            bool sameClass = string.Equals(classOf.GetValueOrDefault(subject.Id), content.ClassLevel, StringComparison.OrdinalIgnoreCase);
            foreach (var x in topics)
            {
                var key = (subject.Code.ToUpperInvariant(), Int(x, "term"), Int(x, "week"), Int(x, "ord"));
                if (!sameClass || !bundle.TryGetValue(key, out var b)) continue;   // nothing to study
                if (!matched.Add(key)) continue;
                string id = Str(x, "id");
                content.Topics.Add(new CachedTopic(id, Str(x, "subject_id"), key.Item2, key.Item3, key.Item4, Str(x, "title") is { Length: > 0 } title ? title : b.Title ?? ""));
                content.Lessons.AddRange((b.Lessons ?? []).Select(l => new CachedLesson(id, l.Ord, l.Title ?? "", l.Body ?? "")));
                content.Questions.AddRange((b.Questions ?? []).Where(q => q.Id is { Length: > 0 }).Select(q =>
                    new CachedQuestion(q.Id!, id, q.Kind ?? "", q.Body ?? "", q.Options, q.Answer ?? "", q.Explanation, q.IsTopicTest, q.Ord)));
            }
        }
        var unmatched = bundle.Keys.Where(k => !matched.Contains(k)).Select(k => $"{k.Item1} {k.Item2}-{k.Item3}-{k.Item4}").ToList();
        if (unmatched.Count > 0 && content.Subjects.Count > 0)
        {
            string report = $"{unmatched.Count} bundled {content.ClassLevel} topic(s) have no topic row on the server (or their subject is not chosen) and are left out: {string.Join(", ", unmatched)}";
            if (report != _lastUnmatched) { _lastUnmatched = report; Warn(report); }
        }

        var progress = await PagesAsync(getJson, $"rest/v1/topic_progress?enrolment_id=eq.{enrol}&select=topic_id,minutes,best_score,mastered_at&order=topic_id", ct);
        if (progress is null) return false;
        content.Progress = progress.Select(x => new CachedProgress(Str(x, "topic_id"), Int(x, "minutes"),
            x.TryGetProperty("best_score", out var b) && b.ValueKind == JsonValueKind.Number ? b.GetInt32() : null,
            Str(x, "mastered_at") is { Length: > 0 } m ? m : null)).ToList();

        lock (_lock)
        {
            // Progress this device recorded but has not uploaded yet is merged into the server's copy (display only).
            foreach (var mine in _content?.Progress ?? new List<CachedProgress>())
            {
                if (!_outbox.Any(u => u.Table == StudyUpload.RecordTopicProgress && u.Row.TryGetProperty("p_topic", out var id) && id.GetString() == mine.TopicId)) continue;
                var server = content.Progress.FirstOrDefault(p => p.TopicId == mine.TopicId);
                content.Progress.RemoveAll(p => p.TopicId == mine.TopicId);
                content.Progress.Add(server is null ? mine : Merge(server, mine));
            }
            _content = content;
            Save(() => _store.SaveContent(content));
        }
        return true;
    }

    /// <summary>Replaces the cached progress of one topic (after a topic test).</summary>
    public void SetProgress(CachedProgress progress)
    {
        lock (_lock)
        {
            if (_content is not { } c) return;
            c.Progress.RemoveAll(p => p.TopicId == progress.TopicId);
            c.Progress.Add(progress);
            Save(() => _store.SaveContent(c));
        }
    }

    /// <summary>
    /// Two copies of a topic's progress as one: the larger minutes and best score, and the earlier mastery date
    /// (the same keep-the-best merge the server does, STUDY_APP.md 6.2).
    /// </summary>
    public static CachedProgress Merge(CachedProgress a, CachedProgress b)
    {
        int? best = a.BestScore is null ? b.BestScore : b.BestScore is null ? a.BestScore : Math.Max(a.BestScore.Value, b.BestScore.Value);
        string? mastered = a.MasteredAt is null ? b.MasteredAt : b.MasteredAt is null ? a.MasteredAt
            : string.CompareOrdinal(a.MasteredAt, b.MasteredAt) <= 0 ? a.MasteredAt : b.MasteredAt;
        return new(a.TopicId, Math.Max(a.Minutes, b.Minutes), best, mastered);
    }

    /// <summary>Queues rows in order; each record_topic_progress call carries only its own result, so none replaces another.</summary>
    public void Enqueue(IEnumerable<StudyUpload> rows)
    {
        lock (_lock)
        {
            _outbox.AddRange(rows);
            var copy = _outbox.ToList();
            Save(() => _store.SaveOutbox(copy));
        }
    }

    /// <summary>Queued rows, oldest first.</summary>
    public IReadOnlyList<StudyUpload> Pending() { lock (_lock) return _outbox.ToList(); }

    /// <summary>Removes an uploaded (or dropped) row from the queue; unknown ids are ignored.</summary>
    public void MarkUploaded(Guid id)
    {
        lock (_lock)
        {
            if (_outbox.RemoveAll(u => u.Id == id) == 0) return;
            var copy = _outbox.ToList();
            Save(() => _store.SaveOutbox(copy));
        }
    }

    private void Save(Action save)
    {
        try { save(); }
        catch (Exception ex) when (ex is IOException or UnauthorizedAccessException)
        {
            try { StoreError?.Invoke(ex); }
            catch (Exception) { }
        }
    }

    private void Warn(string message)
    {
        try { BundleWarning?.Invoke(message); }
        catch (Exception) { }
    }

    private sealed record BundleFile(int Format, List<BundleTopic>? Topics);
    private sealed record BundleTopic(string? ClassLevel, string? SubjectCode, int Term, int Week, int Ord, string? Title, List<BundleLesson>? Lessons, List<BundleQuestion>? Questions);
    private sealed record BundleLesson(int Ord, string? Title, string? Body);
    private sealed record BundleQuestion(string? Id, string? Kind, string? Body, List<string>? Options, string? Answer, string? Explanation, bool IsTopicTest, int Ord);

    private static readonly JsonSerializerOptions BundleJson = new() { PropertyNamingPolicy = JsonNamingPolicy.SnakeCaseLower };

    /// <summary>
    /// The bundled lessons file and its SHA-256, read once per refresh; null when it is missing or unreadable (reported
    /// through <see cref="BundleWarning"/>).
    /// </summary>
    private (BundleFile File, string Sha256)? ReadBundle()
    {
        try
        {
            if (_bundlePath is null || !File.Exists(_bundlePath)) { Warn($"The bundled lessons file is missing ({_bundlePath ?? "no path"}); the last good lessons are kept"); return null; }
            var info = new FileInfo(_bundlePath);
            var stamp = (info.Length, info.LastWriteTimeUtc);
            byte[] bytes = File.ReadAllBytes(_bundlePath);
            var file = JsonSerializer.Deserialize<BundleFile>(bytes, BundleJson) ?? throw new JsonException("the file is empty (null)");
            string hash = Convert.ToHexStringLower(SHA256.HashData(bytes));
            lock (_lock) { _bundleStamp = stamp; _bundleHash = hash; }
            return (file, hash);
        }
        catch (Exception ex) when (ex is IOException or UnauthorizedAccessException or JsonException)
        {
            Warn($"The bundled lessons file {_bundlePath} could not be read ({ex.Message}); the last good lessons are kept");
            return null;
        }
    }

    /// <summary>
    /// SHA-256 (lower-case hex) of the bundled lessons file as it is now, or null when it is missing or unreadable. The
    /// file is hashed again only when its length or last write time changed, so this is cheap to call every sync cycle.
    /// Compared with <see cref="StudyContent.BundleSha256"/> so an app update that changes the lessons is picked up at once.
    /// </summary>
    public string? BundleFingerprint()
    {
        try
        {
            if (_bundlePath is null || !File.Exists(_bundlePath)) return null;
            var info = new FileInfo(_bundlePath);
            var stamp = (info.Length, info.LastWriteTimeUtc);
            lock (_lock) if (_bundleStamp == stamp) return _bundleHash;
            string hash;
            using (var stream = File.OpenRead(_bundlePath)) hash = Convert.ToHexStringLower(SHA256.HashData(stream));
            lock (_lock) { _bundleStamp = stamp; _bundleHash = hash; }
            return hash;
        }
        catch (Exception ex) when (ex is IOException or UnauthorizedAccessException) { return null; }
    }

    /// <summary>The bundled topics of one class, by (subject code in upper case, term, week, ord).</summary>
    private static Dictionary<(string, int, int, int), BundleTopic> ClassTopics(BundleFile file, string classLevel)
    {
        var topics = new Dictionary<(string, int, int, int), BundleTopic>();
        foreach (var t in file.Topics ?? [])
        {
            if (!string.Equals(t.ClassLevel, classLevel, StringComparison.OrdinalIgnoreCase) || t.SubjectCode is not { Length: > 0 } code) continue;
            topics.TryAdd((code.ToUpperInvariant(), t.Term, t.Week, t.Ord), t);
        }
        return topics;
    }

    /// <summary>Every page of a PostgREST list (limit/offset, <see cref="PageSize"/> rows each); null when one is refused.</summary>
    private static async Task<List<JsonElement>?> PagesAsync(Func<string, CancellationToken, Task<string?>> getJson, string path, CancellationToken ct)
    {
        var all = new List<JsonElement>();
        for (int offset = 0; ; offset += PageSize)
        {
            var body = await getJson($"{path}&limit={PageSize}&offset={offset}", ct);
            if (body is null) return null;
            var rows = Rows(body);
            all.AddRange(rows);
            if (rows.Count < PageSize) return all;
        }
    }

    private static List<JsonElement> Rows(string body)
    {
        try
        {
            using var doc = JsonDocument.Parse(body);
            return doc.RootElement.ValueKind == JsonValueKind.Array
                ? doc.RootElement.EnumerateArray().Where(x => x.ValueKind == JsonValueKind.Object).Select(x => x.Clone()).ToList()
                : [];
        }
        catch (JsonException) { return []; }
    }

    private static JsonElement? First(string? body) => body is null ? null : Rows(body) is { Count: > 0 } rows ? rows[0] : null;

    private static string In(IEnumerable<string> ids) => string.Join(",", ids.Select(Uri.EscapeDataString));

    private static string Str(JsonElement row, string name) => row.TryGetProperty(name, out var v) && v.ValueKind == JsonValueKind.String ? v.GetString()! : "";

    private static int Int(JsonElement row, string name)
        => row.TryGetProperty(name, out var v) && v.ValueKind == JsonValueKind.Number && v.TryGetInt32(out int i) ? i
            : int.TryParse(Str(row, name), NumberStyles.Integer, CultureInfo.InvariantCulture, out i) ? i : 0;
}
