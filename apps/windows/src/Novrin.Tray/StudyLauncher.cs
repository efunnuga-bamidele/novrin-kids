using System.ComponentModel;
using System.Diagnostics;
using System.Runtime.InteropServices;
using Novrin.Agent.Core;

namespace Novrin.Tray;

/// <summary>
/// Opens Novrin Study: <c>&lt;version folder&gt;\Study\Novrin.Study.exe</c>, the only copy the agent answers
/// (<see cref="StudyProtocol.InstalledStudyPath"/>; the tray sits in the same version folder as the agent). It runs as
/// the signed-in (child) user, like the tray, and opens full screen by itself. Novrin.Study also holds a named mutex,
/// so a second copy started any other way closes at once.
/// </summary>
internal static class StudyLauncher
{
    public static string StudyPath { get; } = StudyProtocol.InstalledStudyPath(AppContext.BaseDirectory);

    public static bool IsInstalled => File.Exists(StudyPath);

    /// <summary>Brings the running copy to the front, or starts one. Never throws.</summary>
    public static void Open()
    {
        try
        {
            var running = FindRunning();
            if (running is not null)
            {
                using (running)
                {
                    var window = running.MainWindowHandle;
                    if (window != IntPtr.Zero)
                    {
                        ShowWindow(window, SwRestore);
                        SetForegroundWindow(window);
                    }
                }
                return;
            }
            if (!IsInstalled) return;
            using var _ = Process.Start(new ProcessStartInfo(StudyPath)
            {
                UseShellExecute = false,
                WorkingDirectory = Path.GetDirectoryName(StudyPath)!,
            });
        }
        catch (Exception ex) when (ex is Win32Exception or InvalidOperationException or IOException) { }
    }

    /// <summary>A running Novrin.Study whose image is exactly <see cref="StudyPath"/>; the others are disposed.</summary>
    private static Process? FindRunning()
    {
        Process? found = null;
        foreach (var p in Process.GetProcessesByName(Path.GetFileNameWithoutExtension(StudyProtocol.StudyFileName)))
        {
            string? image = null;
            try { image = p.MainModule?.FileName; }
            catch (Exception ex) when (ex is Win32Exception or InvalidOperationException) { }
            if (found is null && StudyProtocol.IsInstalledStudy(image, StudyPath)) found = p;
            else p.Dispose();
        }
        return found;
    }

    private const int SwRestore = 9;

    [DllImport("user32.dll")]
    private static extern bool ShowWindow(IntPtr hWnd, int nCmdShow);

    [DllImport("user32.dll")]
    private static extern bool SetForegroundWindow(IntPtr hWnd);
}
