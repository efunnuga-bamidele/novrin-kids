using System.Text.Json;
using Novrin.Agent.Core;

namespace Novrin.Study;

/// <summary>The Novrin Agent's study service (\\.\pipe\NovrinStudy, <see cref="StudyProtocol"/>), one request per call.</summary>
public interface IStudyClient
{
    /// <summary>The agent's response, or null when the agent cannot be reached, refuses, times out or answers garbage.</summary>
    Task<StudyResponse?> SendAsync(StudyRequest request, CancellationToken ct = default);
}

/// <summary>Line-JSON framing of <see cref="StudyProtocol"/>, read in chunks (a topic can be close to 1 MB).</summary>
public static class StudyWire
{
    /// <summary>Calls taking longer than this (connect, send and read together) count as "agent unreachable".</summary>
    public static readonly TimeSpan Timeout = TimeSpan.FromSeconds(10);

    public static Task WriteRequestAsync(Stream s, StudyRequest request, CancellationToken ct) => PipeProtocol.WriteAsync(s, request, ct);

    /// <summary>The first line of <paramref name="s"/> as a response; null on end of stream, a line over
    /// <see cref="StudyProtocol.MaxMessageBytes"/> or invalid JSON.</summary>
    public static async Task<StudyResponse?> ReadResponseAsync(Stream s, CancellationToken ct)
    {
        var buffer = new byte[64 * 1024];
        using var line = new MemoryStream();
        while (true)
        {
            int n = await s.ReadAsync(buffer, ct);
            if (n == 0) return null;
            int newline = Array.IndexOf(buffer, (byte)'\n', 0, n);
            line.Write(buffer, 0, newline < 0 ? n : newline);
            if (line.Length > StudyProtocol.MaxMessageBytes) return null;
            if (newline < 0) continue;
            try { return JsonSerializer.Deserialize<StudyResponse>(line.GetBuffer().AsSpan(0, (int)line.Length), AgentRules.Json); }
            catch (JsonException) { return null; }
        }
    }
}
