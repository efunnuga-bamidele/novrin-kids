using System.ComponentModel;
using System.Runtime.CompilerServices;
using System.Windows.Input;
using Novrin.Agent.Core;

namespace Novrin.Study;

public abstract class ObservableObject : INotifyPropertyChanged
{
    public event PropertyChangedEventHandler? PropertyChanged;

    protected void Set<T>(ref T field, T value, [CallerMemberName] string? name = null)
    {
        field = value;
        Raise(name);
    }

    /// <summary>Raises for <paramref name="names"/>; with none, for every property.</summary>
    protected void Raise(params string?[] names)
    {
        if (names.Length == 0) PropertyChanged?.Invoke(this, new PropertyChangedEventArgs(null));
        foreach (var name in names) PropertyChanged?.Invoke(this, new PropertyChangedEventArgs(name));
    }
}

/// <summary>Buttons are enabled through bindings (IsEnabled), not CanExecute.</summary>
public sealed class RelayCommand(Func<Task> run) : ICommand
{
    public RelayCommand(Action run) : this(() => { run(); return Task.CompletedTask; }) { }

    public event EventHandler? CanExecuteChanged { add { } remove { } }
    public bool CanExecute(object? parameter) => true;
    public async void Execute(object? parameter) => await run();
}

public static class StudyText
{
    private static readonly Dictionary<string, string> SubjectNames = new()
    {
        ["BUS"] = "Business Studies", ["CCA"] = "Cultural & Creative Arts", ["CRS"] = "Christian Religious Studies",
        ["DGT"] = "Digital Technologies", ["ENG"] = "English Studies", ["IRS"] = "Islamic Studies", ["ISC"] = "Intermediate Science",
        ["MTH"] = "Mathematics", ["NHS"] = "Nigerian History", ["PHE"] = "Physical & Health Education", ["SCS"] = "Social and Citizenship Studies",
    };

    /// <summary>curriculum/nerdc-2025 subject names; an unknown code is shown as it is.</summary>
    public static string SubjectName(string code) => SubjectNames.GetValueOrDefault(code, code);

    public static string Result(int score, bool mastered, int earnedMinutes) => !mastered
        ? $"Not yet — {score}%. Try the practice again."
        : earnedMinutes > 0
            ? $"You scored {score}% — topic learnt! +{earnedMinutes} minute{(earnedMinutes == 1 ? "" : "s")} of fun time"
            : $"You scored {score}% — topic learnt!";

    /// <summary>What the message screen says for a refused call: the agent's reason when the child can act on it, otherwise "updating".</summary>
    public static string Refusal(string? error) => error switch
    {
        "try_tomorrow" => "You have tried this test 3 times today. Practise again and try tomorrow.",
        "blocked" => "Study is switched off by your parent.",
        _ => "Please wait, Novrin is updating",
    };

    public static string Letter(int index) => ((char)('A' + index)).ToString();
}

/// <summary>Shown when the agent is missing, refuses or is older than API version 1; <see cref="StudyText.Refusal"/> words it.</summary>
public sealed class UpdatingViewModel(AppViewModel app, string? error = null)
{
    public string Message => StudyText.Refusal(error);
    public ICommand Retry { get; } = new RelayCommand(app.StartAsync);
}

/// <summary>The window's state: which screen is showing. Every agent call goes through <see cref="CallAsync"/>.</summary>
public sealed class AppViewModel(IStudyClient client) : ObservableObject
{
    private object? _current;
    private bool _busy;
    private string? _subjectCode;

    public object? Current { get => _current; private set => Set(ref _current, value); }
    public bool IsBusy { get => _busy; private set => Set(ref _busy, value); }

    public async Task StartAsync()
    {
        if (IsBusy) return;
        IsBusy = true;
        try
        {
            var version = await client.SendAsync(new StudyRequest("api_version"));
            if (version is not { Ok: true, ApiVersion: >= 1 }) { ShowUpdating(version?.Error); return; }
            await LoadHomeAsync();
        }
        finally { IsBusy = false; }
    }

    public void ShowUpdating(string? error = null) => Current = new UpdatingViewModel(this, error);

    /// <summary>The response when it is ok; otherwise the updating screen is shown and null returned.</summary>
    internal async Task<StudyResponse?> CallAsync(StudyRequest request)
    {
        var response = await client.SendAsync(request);
        if (response is { Ok: true }) return response;
        ShowUpdating(response?.Error);
        return null;
    }

    public Task OpenHomeAsync() => Navigate(LoadHomeAsync);
    public Task OpenSubjectAsync(string code) => Navigate(() => LoadSubjectAsync(code));
    public Task OpenTopicAsync(string topicId) => Navigate(() => LoadTopicAsync(topicId));
    public Task BackToSubjectAsync() => _subjectCode is { } code ? OpenSubjectAsync(code) : OpenHomeAsync();

    private async Task Navigate(Func<Task> load)
    {
        if (IsBusy) return;   // a second click while loading
        IsBusy = true;
        try { await load(); }
        finally { IsBusy = false; }
    }

    private async Task LoadHomeAsync()
    {
        if (await CallAsync(new StudyRequest("profile")) is not { Profile: { } profile }) return;
        var subjects = new List<SubjectItem>();
        foreach (var code in profile.SubjectCodes)
        {
            if (await CallAsync(new StudyRequest("topics", SubjectCode: code)) is not { } r) return;
            var term1 = (r.Topics ?? []).Where(t => t.Term == 1).ToList();
            subjects.Add(new SubjectItem(code, StudyText.SubjectName(code), term1.Count(t => t.Mastered), term1.Count,
                new RelayCommand(() => OpenSubjectAsync(code))));
        }
        Current = new HomeViewModel(profile.FirstName, subjects);
    }

    private async Task LoadSubjectAsync(string code)
    {
        if (await CallAsync(new StudyRequest("topics", SubjectCode: code)) is not { } r) return;
        _subjectCode = code;
        var weeks = (r.Topics ?? []).GroupBy(t => (t.Term, t.Week)).OrderBy(g => g.Key)
            .Select(g => new WeekGroup($"Term {g.Key.Term} · Week {g.Key.Week}", g.OrderBy(t => t.Ord)
                .Select(t => new TopicItem(t.Id, t.Title, t.Mastered, t.BestScore is { } b ? $"Best score: {b}%" : "", new RelayCommand(() => OpenTopicAsync(t.Id))))
                .ToList()))
            .ToList();
        Current = new SubjectViewModel(StudyText.SubjectName(code), weeks, new RelayCommand(OpenHomeAsync));
    }

    private async Task LoadTopicAsync(string topicId)
    {
        // Session first: the agent pins the test questions when the session starts, so the topic fetched after it shows
        // the same questions that will be graded.
        if (await CallAsync(new StudyRequest("start_session", TopicId: topicId)) is not { SessionId: { } session }) return;
        if (await CallAsync(new StudyRequest("topic", TopicId: topicId)) is not { Topic: { } topic }) return;
        Current = new TopicViewModel(this, topic, session);
    }
}

public sealed record SubjectItem(string Code, string Name, int Mastered, int Total, ICommand Open)
{
    public string ProgressText => $"{Mastered} of {Total} topics learnt";
}

public sealed record HomeViewModel(string FirstName, IReadOnlyList<SubjectItem> Subjects)
{
    public string Greeting => $"Hello, {FirstName}!";
}

public sealed record TopicItem(string Id, string Title, bool Mastered, string BestText, ICommand Open);

public sealed record WeekGroup(string Header, IReadOnlyList<TopicItem> Topics);

public sealed record SubjectViewModel(string Name, IReadOnlyList<WeekGroup> Weeks, ICommand Back);
