using System.Text;
using System.Text.Json;

namespace Novrin.Agent.Core;

/// <summary>
/// Op: "api_version", "profile", "topics" (SubjectCode), "topic" (TopicId), "start_session" (TopicId),
/// "record_attempt" (SessionId, QuestionId, Chosen), "submit_test" (SessionId, Answers), "report_problem" (TopicId,
/// QuestionId optional, Note). STUDY_APP.md section 6.
/// </summary>
public sealed record StudyRequest(string Op, string? SubjectCode = null, string? TopicId = null, string? SessionId = null,
    string? QuestionId = null, string? Chosen = null, IReadOnlyList<string?>? Answers = null, string? Note = null);

/// <param name="Term1Start">Resumption date of term 1 of the current session (yyyy-MM-dd), when the parent has set it.</param>
public sealed record StudyProfile(string FirstName, string ClassLevel, IReadOnlyList<string> SubjectCodes, string? Term1Start);

/// <param name="BestScore">Best topic-test score so far, null before the first test.</param>
public sealed record StudyTopicSummary(string Id, int Term, int Week, int Ord, string Title, bool Mastered, int? BestScore);

/// <param name="Body">Markdown.</param>
public sealed record StudyLesson(int Ord, string Title, string Body);

/// <param name="Answer">Practice questions only; always null for topic-test questions, whose answers only the agent holds.</param>
/// <param name="Explanation">Practice questions only, as <paramref name="Answer"/>.</param>
public sealed record StudyQuestion(string Id, string Kind, string Body, IReadOnlyList<string>? Options, string? Answer, string? Explanation);

public sealed record StudyTopic(string Id, string Title, IReadOnlyList<StudyLesson> Lessons, IReadOnlyList<StudyQuestion> Practice, IReadOnlyList<StudyQuestion> Test);

/// <param name="Error">bad_request, not_enrolled, not_found, no_session, bad_answers, too_large, try_tomorrow (a 4th topic-test
/// submit of a topic on one day), blocked (the parent blocked Novrin Study).</param>
public sealed record StudyResponse(bool Ok, string? Error = null, int? ApiVersion = null, StudyProfile? Profile = null,
    IReadOnlyList<StudyTopicSummary>? Topics = null, StudyTopic? Topic = null, string? SessionId = null, bool? Correct = null,
    string? Explanation = null, int? Score = null, bool? Mastered = null, int? EarnedMinutes = null);

/// <summary>
/// \\.\pipe\NovrinStudy between Novrin Study and the agent: the same line-JSON framing as <see cref="PipeProtocol"/>,
/// one request and one response per connection, each at most <see cref="MaxMessageBytes"/> bytes.
/// </summary>
public static class StudyProtocol
{
    public const string PipeName = "NovrinStudy";
    public const int ApiVersion = 1;
    public const int MaxMessageBytes = 1024 * 1024;
    /// <summary>Pipe clients served at the same time; a further client waits until one is done.</summary>
    public const int MaxConcurrentClients = 8;
    /// <summary>The installed study app, in the same version folder as the agent: &lt;version folder&gt;\Study\Novrin.Study.exe.</summary>
    public const string StudyFileName = "Novrin.Study.exe";

    /// <summary>A response that would not fit in one message is replaced by a too_large error.</summary>
    public static async Task WriteAsync(Stream s, StudyResponse message, CancellationToken ct)
    {
        var bytes = Line(message);
        if (bytes.Length > MaxMessageBytes) bytes = Line(new StudyResponse(false, "too_large"));
        await s.WriteAsync(bytes, ct);
        await s.FlushAsync(ct);
    }

    public static Task<StudyRequest?> ReadAsync(Stream s, CancellationToken ct) => PipeProtocol.ReadAsync<StudyRequest>(s, MaxMessageBytes, ct);

    private static byte[] Line(StudyResponse message)
        => Encoding.UTF8.GetBytes(JsonSerializer.Serialize(message, AgentRules.Json).Replace("\r", "").Replace("\n", "") + "\n");

    /// <summary>
    /// The only study app the agent answers: Novrin.Study.exe in the Study folder next to the agent's own folder
    /// (&lt;InstallDir&gt;\Agent or &lt;InstallDir&gt;\vX.Y.Z\agent after a self-update), which a standard account cannot write to.
    /// </summary>
    public static string InstalledStudyPath(string agentBaseDir) => SystemPaths.Normalise(agentBaseDir + @"\..\Study\" + StudyFileName);

    /// <summary>
    /// Whether a pipe client's process image is exactly <paramref name="installedStudyPath"/> (Windows-style, case-insensitive):
    /// never by file name alone, so a copy elsewhere or in another (older) version folder is refused. Unknown image: refused.
    /// </summary>
    public static bool IsInstalledStudy(string? clientImagePath, string installedStudyPath)
        => clientImagePath is { Length: > 0 } && string.Equals(SystemPaths.Normalise(clientImagePath), SystemPaths.Normalise(installedStudyPath), StringComparison.OrdinalIgnoreCase);

    /// <summary>
    /// Whether the agent answers a pipe client at all: it is the installed study app (<see cref="IsInstalledStudy"/>) and
    /// the account signed in to its session is positively a child (<see cref="AgentRules.IsChildAccount"/>, as for the
    /// tray's lock). Anything else is closed without a reply.
    /// </summary>
    public static bool IsAllowedCaller(string? clientImagePath, string installedStudyPath, AgentRules rules, string? sessionUser, bool? sessionUserIsAdmin)
        => IsInstalledStudy(clientImagePath, installedStudyPath) && rules.IsChildAccount(sessionUser, sessionUserIsAdmin);
}
