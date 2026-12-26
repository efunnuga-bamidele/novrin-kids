using System.IO.Pipes;
using System.Security.AccessControl;
using System.Security.Principal;
using Novrin.Agent.Core;

namespace Novrin.Agent;

/// <summary>
/// Named pipe \\.\pipe\NovrinStudy for Novrin Study (STUDY_APP.md section 6), built like <see cref="PipeServer"/>: the
/// same ACL, the first instance created with <see cref="PipeOptions.FirstPipeInstance"/> so a squatted name is never
/// joined, and the next listening instance created before a connected client is served. A client is answered only
/// when it is the installed study app in a child's session (<see cref="StudyProtocol.IsAllowedCaller"/>); anything
/// else is closed without a reply. Nothing a client does can stop the worker: every failure is logged and the loop goes on.
/// </summary>
public sealed class StudyWorker(AgentHost host, ILogger<StudyWorker> log) : BackgroundService
{
    /// <summary>A client that sends nothing for this long is closed.</summary>
    public static readonly TimeSpan IdleTimeout = TimeSpan.FromSeconds(30);
    /// <summary>At most one refused-caller log line per this interval.</summary>
    public static readonly TimeSpan RefusalLogInterval = TimeSpan.FromMinutes(1);

    private int _open;
    /// <summary>At most <see cref="StudyProtocol.MaxConcurrentClients"/> clients are served at once; the next connection waits for a slot.</summary>
    private readonly SemaphoreSlim _slots = new(StudyProtocol.MaxConcurrentClients);
    private long _lastRefusalLog = long.MinValue;
    private int _refusedSinceLog;

    protected override async Task ExecuteAsync(CancellationToken ct)
    {
        var security = new PipeSecurity();
        security.AddAccessRule(new PipeAccessRule(new SecurityIdentifier(WellKnownSidType.LocalSystemSid, null), PipeAccessRights.FullControl, AccessControlType.Allow));
        security.AddAccessRule(new PipeAccessRule(new SecurityIdentifier(WellKnownSidType.BuiltinAdministratorsSid, null), PipeAccessRights.FullControl, AccessControlType.Allow));
        // Interactive users may read and write, but not create server instances (no pipe squatting while the service runs).
        security.AddAccessRule(new PipeAccessRule(new SecurityIdentifier(WellKnownSidType.InteractiveSid, null), PipeAccessRights.ReadWrite, AccessControlType.Allow));
        var installedStudy = StudyProtocol.InstalledStudyPath(AppContext.BaseDirectory);

        NamedPipeServerStream? listening = null;
        bool squatReported = false;
        try
        {
            while (!ct.IsCancellationRequested)
            {
                bool first = Volatile.Read(ref _open) == 0;
                try
                {
                    listening ??= Create(security, first);
                    squatReported = false;
                }
                catch (Exception ex) when (first && ex is UnauthorizedAccessException or IOException)
                {
                    log.LogWarning(ex, "Pipe {Pipe} is already taken by another program; retrying in {Delay}", StudyProtocol.PipeName, PipeServer.SquatRetryInterval);
                    if (!squatReported)
                    {
                        squatReported = true;
                        try { host.Engine.RecordEvent(new AgentEvent(DateTimeOffset.Now, "tamper", $"pipe {StudyProtocol.PipeName} was created by another program; Novrin Study cannot reach the service until it is closed")); }
                        catch (Exception rex) { log.LogError(rex, "Could not record the tamper event"); }
                    }
                    await Task.Delay(PipeServer.SquatRetryInterval, ct);
                    continue;
                }
                catch (Exception ex) when (ex is not OperationCanceledException)
                {
                    log.LogError(ex, "Could not create a study pipe instance; retrying");
                    await Task.Delay(1000, ct);
                    continue;
                }

                await _slots.WaitAsync(ct);
                try
                {
                    await listening.WaitForConnectionAsync(ct);
                }
                catch (OperationCanceledException) { _slots.Release(); break; }
                catch (Exception ex)
                {
                    _slots.Release();
                    log.LogError(ex, "Study pipe server error");
                    Close(listening);
                    listening = null;
                    await Task.Delay(1000, ct);
                    continue;
                }

                var connected = listening;
                listening = null;
                try { listening = Create(security, first: false); }
                catch (Exception ex) { log.LogError(ex, "Could not create the next study pipe instance; retrying after serving the client"); }
                _ = Task.Run(() => ServeAsync(connected, installedStudy, ct), CancellationToken.None);
            }
        }
        catch (OperationCanceledException) { }
        finally
        {
            if (listening is not null) Close(listening);
        }
    }

    private NamedPipeServerStream Create(PipeSecurity security, bool first)
    {
        var options = PipeOptions.Asynchronous | (first ? PipeOptions.FirstPipeInstance : PipeOptions.None);
        var server = NamedPipeServerStreamAcl.Create(StudyProtocol.PipeName, PipeDirection.InOut, NamedPipeServerStream.MaxAllowedServerInstances,
            PipeTransmissionMode.Byte, options, 0, 0, security);
        Interlocked.Increment(ref _open);
        return server;
    }

    private void Close(NamedPipeServerStream server)
    {
        try { server.Dispose(); }
        catch (Exception ex) { log.LogDebug(ex, "Closing a study pipe instance failed"); }
        Interlocked.Decrement(ref _open);
    }

    /// <summary>The caller check, before anything is read or written: the client's image path and its session's account.</summary>
    private bool CallerAllowed(NamedPipeServerStream server, string installedStudy, out string? image, out string? user)
    {
        image = Native.PipeClientProcess(server.SafePipeHandle) is { } pid ? Native.ImagePath(pid) : null;
        user = null;
        if (!StudyProtocol.IsInstalledStudy(image, installedStudy)) return false;
        user = Native.PipeClientSession(server.SafePipeHandle) is { } session ? Native.SessionUser(session) : null;
        return StudyProtocol.IsAllowedCaller(image, installedStudy, host.Engine.Rules, user, string.IsNullOrEmpty(user) ? null : Native.IsLocalAdmin(user));
    }

    private void LogRefusal(string? image, string? user)
    {
        Interlocked.Increment(ref _refusedSinceLog);
        long now = Environment.TickCount64;
        long last = Interlocked.Read(ref _lastRefusalLog);
        if (last != long.MinValue && now - last < (long)RefusalLogInterval.TotalMilliseconds) return;
        if (Interlocked.CompareExchange(ref _lastRefusalLog, now, last) != last) return;
        int count = Interlocked.Exchange(ref _refusedSinceLog, 0);
        log.LogWarning("Study pipe refused a client ({Image}, user {User}); {Count} refused since the last note", image ?? "unknown program", user ?? "unknown", count);
    }

    /// <summary>Requests and responses in turn until the client closes, goes quiet for <see cref="IdleTimeout"/> or sends an unreadable request.</summary>
    private async Task ServeAsync(NamedPipeServerStream server, string installedStudy, CancellationToken ct)
    {
        try
        {
            if (!CallerAllowed(server, installedStudy, out var image, out var user))
            {
                LogRefusal(image, user);
                return;
            }
            while (!ct.IsCancellationRequested && server.IsConnected)
            {
                using var timeout = CancellationTokenSource.CreateLinkedTokenSource(ct);
                timeout.CancelAfter(IdleTimeout);
                var request = await StudyProtocol.ReadAsync(server, timeout.Token);
                if (request is null && !server.IsConnected) break;
                var response = host.StudyService.Handle(request);
                await StudyProtocol.WriteAsync(server, response, timeout.Token);
                // Null is end of stream, a line over the limit or bad JSON: after the bad_request reply the framing is lost.
                if (request is null) break;
            }
        }
        catch (Exception ex) when (ex is IOException or OperationCanceledException or ObjectDisposedException)
        {
            log.LogDebug(ex, "Study pipe client dropped");
        }
        catch (Exception ex)
        {
            log.LogError(ex, "Study pipe request failed");
        }
        finally
        {
            Close(server);
            _slots.Release();
        }
    }
}
