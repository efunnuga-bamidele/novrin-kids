using System.Windows.Input;
using Novrin.Agent.Core;

namespace Novrin.Study;

public enum TopicPhase { Notes, Practice, Test, Result }

public sealed class OptionItem(int index, string text, ICommand choose) : ObservableObject
{
    private bool _selected;
    public int Index { get; } = index;
    public string Text { get; } = text;
    public ICommand Choose { get; } = choose;
    public bool IsSelected { get => _selected; set => Set(ref _selected, value); }
}

/// <summary>
/// One topic: Notes (lessons in order) → Practice (record_attempt feedback for objective questions; theory is a self-check,
/// nothing sent) → Topic test (no feedback; submit only once every question is answered) → Result. STUDY_APP.md §2, §6.
/// </summary>
public sealed class TopicViewModel : ObservableObject
{
    private readonly AppViewModel _app;
    private StudyTopic _topic;
    private string?[] _testAnswers;
    private string _session;
    private TopicPhase _phase;
    private int _lesson, _practice, _test;
    private bool _answered, _sending;
    private string _theoryAnswer = "";

    public TopicViewModel(AppViewModel app, StudyTopic topic, string sessionId)
    {
        _app = app;
        _topic = topic;
        _session = sessionId;
        _testAnswers = new string?[topic.Test.Count];
        NextLessonCommand = new RelayCommand(NextLesson);
        PreviousLessonCommand = new RelayCommand(() => { if (_lesson > 0) { _lesson--; RaiseAll(); } });
        NextQuestionCommand = new RelayCommand(NextQuestion);
        ShowAnswerCommand = new RelayCommand(ShowAnswer);
        TestNextCommand = new RelayCommand(() => MoveTest(+1));
        TestBackCommand = new RelayCommand(() => MoveTest(-1));
        SubmitCommand = new RelayCommand(SubmitAsync);
        PracticeAgainCommand = new RelayCommand(PracticeAgainAsync);
        BackCommand = new RelayCommand(app.BackToSubjectAsync);
        Options = [];
        if (topic.Lessons.Count == 0) StartPractice();
        else RaiseAll();
    }

    public string Title => _topic.Title;
    public TopicPhase Phase => _phase;
    public bool IsNotes => _phase == TopicPhase.Notes;
    public bool IsPractice => _phase == TopicPhase.Practice;
    public bool IsTest => _phase == TopicPhase.Test;
    public bool IsResult => _phase == TopicPhase.Result;
    /// <summary>"This looks wrong" is offered on notes and practice.</summary>
    public bool CanReport => IsNotes || IsPractice;

    // Notes
    public StudyLesson? CurrentLesson => _topic.Lessons.ElementAtOrDefault(_lesson);
    public string LessonPosition => $"Lesson {_lesson + 1} of {_topic.Lessons.Count}";
    public bool HasPreviousLesson => _lesson > 0;
    public string NextLessonLabel => _lesson + 1 < _topic.Lessons.Count ? "Next" : "Start practice";

    // Practice and test: the question showing
    public StudyQuestion? Question => IsPractice ? _topic.Practice.ElementAtOrDefault(_practice) : IsTest ? _topic.Test.ElementAtOrDefault(_test) : null;
    public bool IsObjective => Question is { Options.Count: > 0 };
    public bool IsTheory => IsPractice && Question is not null && !IsObjective;
    public IReadOnlyList<OptionItem> Options { get; private set; }
    public string PracticePosition => $"Practice question {_practice + 1} of {_topic.Practice.Count}";

    public bool Answered => _answered;
    public bool CanShowAnswer => IsTheory && !_answered;
    public bool? IsCorrect { get; private set; }
    public string FeedbackText { get; private set; } = "";
    public string ModelAnswer { get; private set; } = "";
    public string Explanation { get; private set; } = "";
    public string TheoryAnswer { get => _theoryAnswer; set => Set(ref _theoryAnswer, value); }

    // Test
    public string TestPosition => $"Test question {_test + 1} of {_topic.Test.Count} · {AnsweredCount} answered";
    public int AnsweredCount => _testAnswers.Count(a => a is not null);
    public bool CanSubmit => IsTest && _testAnswers.Length > 0 && _testAnswers.All(a => a is not null) && !_sending;
    public bool ShowSubmitHint => IsTest && !CanSubmit;
    public bool HasPreviousTest => _test > 0;
    public bool HasNextTest => _test + 1 < _topic.Test.Count;

    // Result
    public int? Score { get; private set; }
    public bool Mastered { get; private set; }
    public int EarnedMinutes { get; private set; }
    public string ResultText { get; private set; } = "";

    public ICommand NextLessonCommand { get; }
    public ICommand PreviousLessonCommand { get; }
    public ICommand NextQuestionCommand { get; }
    public ICommand ShowAnswerCommand { get; }
    public ICommand TestNextCommand { get; }
    public ICommand TestBackCommand { get; }
    public ICommand SubmitCommand { get; }
    public ICommand PracticeAgainCommand { get; }
    public ICommand BackCommand { get; }

    private void NextLesson()
    {
        if (!IsNotes) return;
        if (_lesson + 1 < _topic.Lessons.Count) { _lesson++; RaiseAll(); }
        else StartPractice();
    }

    private void StartPractice()
    {
        if (_topic.Practice.Count == 0) { StartTest(); return; }
        _phase = TopicPhase.Practice;
        _practice = 0;
        ShowQuestion();
    }

    private void StartTest()
    {
        _phase = TopicPhase.Test;
        _test = 0;
        ShowQuestion();
    }

    private void ShowQuestion()
    {
        _answered = false;
        IsCorrect = null;
        FeedbackText = ModelAnswer = Explanation = "";
        _theoryAnswer = "";
        string? chosen = IsTest ? _testAnswers.ElementAtOrDefault(_test) : null;
        Options = (Question?.Options ?? []).Select((text, i) => new OptionItem(i, text, new RelayCommand(() => PressOption(i)))
            { IsSelected = chosen == StudyText.Letter(i) }).ToList();
        RaiseAll();
    }

    /// <summary>Option <paramref name="index"/> (0 = A) by button or keyboard: a practice answer, or the test answer for this question.</summary>
    public Task PressOption(int index)
    {
        if (index < 0 || index >= Options.Count) return Task.CompletedTask;
        if (IsTest) { SelectTestOption(index); return Task.CompletedTask; }
        return IsPractice ? ChooseAsync(index) : Task.CompletedTask;
    }

    /// <summary>Practice objective answer: the agent says whether it is right and explains.</summary>
    public async Task ChooseAsync(int index)
    {
        if (!IsPractice || !IsObjective || _answered || _sending || Question is not { } q) return;
        _sending = true;
        try
        {
            var r = await _app.CallAsync(new StudyRequest("record_attempt", SessionId: _session, QuestionId: q.Id, Chosen: StudyText.Letter(index)));
            if (r is null) return;
            foreach (var o in Options) o.IsSelected = o.Index == index;
            _answered = true;
            IsCorrect = r.Correct == true;
            FeedbackText = IsCorrect == true ? "Correct!" : q.Answer is { Length: > 0 } a ? $"Not quite. The answer is {a.Trim()}." : "Not quite.";
            Explanation = r.Explanation ?? "";
            RaiseAll();
        }
        finally { _sending = false; }
    }

    /// <summary>Theory self-check: the model answer and explanation are shown; nothing is sent.</summary>
    public void ShowAnswer()
    {
        if (!IsTheory || _answered || Question is not { } q) return;
        _answered = true;
        ModelAnswer = q.Answer ?? "";
        Explanation = q.Explanation ?? "";
        RaiseAll();
    }

    public void NextQuestion()
    {
        if (!IsPractice || !_answered) return;
        if (_practice + 1 < _topic.Practice.Count) { _practice++; ShowQuestion(); }
        else StartTest();
    }

    public void SelectTestOption(int index)
    {
        if (!IsTest || _test >= _testAnswers.Length) return;
        _testAnswers[_test] = StudyText.Letter(index);
        foreach (var o in Options) o.IsSelected = o.Index == index;
        RaiseAll();
    }

    private void MoveTest(int delta)
    {
        int next = _test + delta;
        if (!IsTest || next < 0 || next >= _topic.Test.Count) return;
        _test = next;
        ShowQuestion();
    }

    /// <summary>Only once every test question has an answer; the agent grades.</summary>
    public async Task SubmitAsync()
    {
        if (!CanSubmit) return;
        _sending = true;
        RaiseAll();
        try
        {
            var r = await _app.CallAsync(new StudyRequest("submit_test", SessionId: _session, Answers: _testAnswers.ToList()));
            if (r is null) return;
            Score = r.Score ?? 0;
            Mastered = r.Mastered == true;
            EarnedMinutes = r.EarnedMinutes ?? 0;
            ResultText = StudyText.Result(Score.Value, Mastered, EarnedMinutes);
            _phase = TopicPhase.Result;
            Options = [];
        }
        finally
        {
            _sending = false;
            RaiseAll();
        }
    }

    /// <summary>
    /// The submitted session is closed by the agent, so practice again starts a new one. The agent pins the test
    /// questions when the session starts, so the topic is fetched again after that: the questions shown are the ones
    /// that will be graded, even if the lessons were refreshed since the topic was opened.
    /// </summary>
    public async Task PracticeAgainAsync()
    {
        if (!IsResult) return;
        if (await _app.CallAsync(new StudyRequest("start_session", TopicId: _topic.Id)) is not { SessionId: { } session }) return;
        if (await _app.CallAsync(new StudyRequest("topic", TopicId: _topic.Id)) is not { Topic: { } topic }) return;
        _session = session;
        _topic = topic;
        _testAnswers = new string?[topic.Test.Count];
        StartPractice();
    }

    /// <summary>"This looks wrong": the note goes to the parent, with the practice question showing, if any.</summary>
    public async Task<bool> ReportAsync(string note)
    {
        if (!CanReport || string.IsNullOrWhiteSpace(note)) return false;
        string? questionId = IsPractice ? Question?.Id : null;
        return await _app.CallAsync(new StudyRequest("report_problem", TopicId: _topic.Id, QuestionId: questionId, Note: note.Trim())) is not null;
    }

    private void RaiseAll() => Raise();
}
