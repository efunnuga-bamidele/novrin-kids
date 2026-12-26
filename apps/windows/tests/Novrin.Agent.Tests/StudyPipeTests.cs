using System.Text;
using Novrin.Agent.Core;

namespace Novrin.Agent.Tests;

public class StudyPipeTests
{
    private const string Install = @"C:\Program Files\Novrin";
    private static readonly string Installed = StudyProtocol.InstalledStudyPath(Install + @"\Agent\");
    private static readonly AgentRules Kids = AgentRules.Parse("""{ "child_accounts": ["tobi"] }""");
    private static readonly SystemPaths Paths = new(@"C:\Windows", @"C:\Program Files", @"C:\Program Files (x86)", Install);
    private static readonly byte[] Secret = Encoding.ASCII.GetBytes("12345678901234567890");
    private static readonly DateTimeOffset Wed5pm = new(2027, 3, 10, 17, 0, 0, TimeSpan.FromHours(1));

    [Fact]
    public void InstalledStudyIsInTheStudyFolderBesideTheAgentsFolder()
    {
        Assert.Equal(@"C:\Program Files\Novrin\Study\Novrin.Study.exe", Installed);
        // After a self-update the agent runs from <root>\vX.Y.Z\agent and the zip's study folder sits beside it.
        Assert.Equal(@"C:\Program Files\Novrin\v1.4.0\Study\Novrin.Study.exe", StudyProtocol.InstalledStudyPath(@"C:\Program Files\Novrin\v1.4.0\agent"));
    }

    [Theory]
    [InlineData(@"C:\Program Files\Novrin\Study\Novrin.Study.exe")]
    [InlineData(@"c:\program files\novrin\study\NOVRIN.STUDY.EXE")]
    [InlineData(@"\\?\C:\Program Files\Novrin\Study\Novrin.Study.exe")]
    public void TheInstalledStudyAppInAChildsSessionIsAnswered(string image)
        => Assert.True(StudyProtocol.IsAllowedCaller(image, Installed, Kids, "tobi", false));

    [Theory]
    [InlineData(@"C:\Users\tobi\Downloads\Novrin.Study.exe")]
    [InlineData(@"C:\Program Files\Novrin\v1.2.0\study\Novrin.Study.exe")]
    [InlineData(@"C:\Program Files\Novrin\Study\Novrin.Study2.exe")]
    [InlineData(@"C:\Program Files\Novrin\Study\Novrin.Study.exe.exe")]
    [InlineData(@"C:\Program Files\Novrin\Tray\Novrin.Study.exe")]
    [InlineData("")]
    [InlineData(null)]
    public void AnyOtherProgramIsRefused(string? image)
        => Assert.False(StudyProtocol.IsAllowedCaller(image, Installed, Kids, "tobi", false));

    [Theory]
    [InlineData("parent", true)]
    [InlineData("parent", false)]
    [InlineData(null, false)]
    public void TheInstalledStudyAppOutsideAChildsSessionIsRefused(string? user, bool? admin)
        => Assert.False(StudyProtocol.IsAllowedCaller(Installed, Installed, Kids, user, admin));

    [Fact]
    public void WithoutAChildListOnlyAKnownStandardAccountIsAnswered()
    {
        var none = new AgentRules();
        Assert.True(StudyProtocol.IsAllowedCaller(Installed, Installed, none, "tobi", false));
        Assert.False(StudyProtocol.IsAllowedCaller(Installed, Installed, none, "tobi", null));
        Assert.False(StudyProtocol.IsAllowedCaller(Installed, Installed, none, "mum", true));
    }

    private static ProcessInfo P(string path, int pid = 100) => new(pid, Path.GetFileNameWithoutExtension(path), 1, path, "tobi", false);

    [Theory]
    [InlineData(@"C:\Program Files\Novrin\Study\Novrin.Study.exe")]
    [InlineData(@"C:\PROGRAM FILES\NOVRIN\STUDY\novrin.study.exe")]
    public void TheInstalledStudyAppIsAStudyProgram(string path)
        => Assert.Equal(AppCategory.Study, ProcessPolicy.Classify(P(path), Kids, 999, Paths, new FakeExeInfo()));

    [Fact]
    public void ACopyOfTheStudyAppElsewhereFollowsTheUsualRules()
    {
        // A user-writable folder: an unlisted program there is fun.
        Assert.Equal(AppCategory.Fun, ProcessPolicy.Classify(P(@"C:\Users\tobi\Downloads\Novrin.Study.exe"), Kids, 999, Paths, new FakeExeInfo()));
        // An older version folder or another admin folder: just an unlisted program an administrator placed.
        Assert.Equal(AppCategory.Unlisted, ProcessPolicy.Classify(P(@"C:\Program Files\Novrin\v1.2.0\study\Novrin.Study.exe"), Kids, 999, Paths, new FakeExeInfo()));
        Assert.Equal(AppCategory.Unlisted, ProcessPolicy.Classify(P(@"C:\Program Files\Other\Novrin.Study.exe"), Kids, 999, Paths, new FakeExeInfo()));
    }

    [Fact]
    public void TheInstalledStudyAppIsBlockedWhenTheParentBlocksIt()
    {
        var rules = AgentRules.Parse("""{ "apps": { "blocked": ["Novrin.Study.exe"] }, "child_accounts": ["tobi"] }""");
        var study = new ProcessInfo(100, "Novrin.Study", 1, Installed, "tobi", false);
        Assert.Equal(AppCategory.Blocked, ProcessPolicy.Classify(study, rules, 999, Paths, new FakeExeInfo()));
        Assert.Equal(ProcessAction.KillBlocked, ProcessPolicy.Decide(study, rules, true, 999, Paths, new FakeExeInfo()));
    }

    [Fact]
    public void ALockStillClosesTheStudyApp()
    {
        var e = new AgentEngine(Kids, new FunLedger { Day = "2027-03-10", Balance = 0 }, [], Secret, new MemoryStore(), new FakeExeInfo());
        ProcessInfo[] study = [P(Installed)];
        // Open: allowed even with no fun time left.
        Assert.Equal(new[] { ProcessAction.Allow }, e.Tick(Wed5pm, AgentEngine.TickInterval, study, 999, Paths));
        e.Lock(Wed5pm);
        Assert.Equal(new[] { ProcessAction.KillLocked }, e.Tick(Wed5pm, AgentEngine.TickInterval, study, 999, Paths));
        e.RemoteUnlock(Wed5pm);
        e.SetBedtime(true, Wed5pm);
        Assert.Equal(new[] { ProcessAction.KillLocked }, e.Tick(Wed5pm, AgentEngine.TickInterval, study, 999, Paths));
    }
}
