using System.IO;
using System.IO.Pipes;
using System.Text.Json;
using Novrin.Agent.Core;
using Novrin.Tray;

namespace Novrin.Study;

/// <summary>\\.\pipe\NovrinStudy: one request and one response per connection, all within <see cref="StudyWire.Timeout"/>.</summary>
internal sealed class PipeStudyClient : IStudyClient
{
    public async Task<StudyResponse?> SendAsync(StudyRequest request, CancellationToken ct = default)
    {
        try
        {
            using var cts = CancellationTokenSource.CreateLinkedTokenSource(ct);
            cts.CancelAfter(StudyWire.Timeout);
            await using var pipe = new NamedPipeClientStream(".", StudyProtocol.PipeName, PipeDirection.InOut, PipeOptions.Asynchronous);
            await pipe.ConnectAsync(2000, cts.Token);
            // Only the Novrin service's lessons are shown, never those of a program that took the pipe name first.
            if (!ServerCheck.IsNovrinService(pipe)) return null;
            await StudyWire.WriteRequestAsync(pipe, request, cts.Token);
            return await StudyWire.ReadResponseAsync(pipe, cts.Token);
        }
        catch (Exception ex) when (ex is IOException or TimeoutException or OperationCanceledException or UnauthorizedAccessException or JsonException)
        {
            return null;
        }
    }
}
