using System.Diagnostics;
using System.Runtime.InteropServices;
using System.Text;

namespace Integrator;

/// <summary>Finds StarCitizen.exe when the config doesn't pin a path.</summary>
internal static class GameLocator
{
    private static readonly string[] Channels = { "LIVE", "PTU", "EPTU", "TECH-PREVIEW", "HOTFIX" };

    private static readonly string[] CommonRoots =
    {
        @"{0}:\Program Files\Roberts Space Industries\StarCitizen",
        @"{0}:\Roberts Space Industries\StarCitizen",
        @"{0}:\Games\Roberts Space Industries\StarCitizen",
        @"{0}:\StarCitizen",
        @"{0}:\Games\StarCitizen",
    };

    /// <summary>Running game first, then the usual install folders on every drive.</summary>
    public static string? Find()
    {
        string? running = FromRunningProcess();
        if (running != null) return running;

        foreach (char drive in "CDEFGHIJKLMNOPQRSTUVWXYZ")
            foreach (var pattern in CommonRoots)
            {
                string root = string.Format(pattern, drive);
                foreach (var channel in Channels)
                {
                    string exe = Path.Combine(root, channel, "Bin64", "StarCitizen.exe");
                    if (File.Exists(exe)) return exe;
                }
            }
        return null;
    }

    private static string? FromRunningProcess()
    {
        try
        {
            foreach (var p in Process.GetProcessesByName("StarCitizen"))
            {
                try
                {
                    // QueryFullProcessImageName works across elevation (SC runs behind
                    // anti-cheat); MainModule throws "access denied" there and would make
                    // us fall through to the disk scan, which wrongly prefers LIVE.
                    string? path = ImagePath(p.Id);
                    if (path == null) { try { path = p.MainModule?.FileName; } catch { } }
                    if (path != null && File.Exists(path)) return path;
                }
                catch { /* ignore this process */ }
                finally { p.Dispose(); }
            }
        }
        catch { /* process enumeration can fail; fall back to disk scan */ }
        return null;
    }

    private const int ProcessQueryLimitedInformation = 0x1000;

    [DllImport("kernel32.dll", SetLastError = true)]
    private static extern IntPtr OpenProcess(int access, bool inheritHandle, int processId);

    [DllImport("kernel32.dll", SetLastError = true)]
    [return: MarshalAs(UnmanagedType.Bool)]
    private static extern bool CloseHandle(IntPtr handle);

    [DllImport("kernel32.dll", SetLastError = true, CharSet = CharSet.Unicode)]
    [return: MarshalAs(UnmanagedType.Bool)]
    private static extern bool QueryFullProcessImageNameW(IntPtr handle, int flags, StringBuilder buffer, ref int size);

    /// <summary>Full image path for a pid, or null — using limited-info access so it also
    /// works when the target runs elevated.</summary>
    private static string? ImagePath(int pid)
    {
        IntPtr h = OpenProcess(ProcessQueryLimitedInformation, false, pid);
        if (h == IntPtr.Zero) return null;
        try
        {
            var sb = new StringBuilder(1024);
            int size = sb.Capacity;
            return QueryFullProcessImageNameW(h, 0, sb, ref size) ? sb.ToString() : null;
        }
        finally { CloseHandle(h); }
    }
}
