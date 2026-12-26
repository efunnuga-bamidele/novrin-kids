using System.Text;
using Novrin.Agent.Core;
using Novrin.Study;

namespace Novrin.Study.Tests;

internal sealed class FakeStudyClient : IStudyClient
{
    public Func<StudyRequest, StudyResponse?> Handler { get; set; } = _ => null;
    public List<StudyRequest> Sent { get; } = [];

    public Task<StudyResponse?> SendAsync(StudyRequest request, CancellationToken ct = default)
    {
        Sent.Add(request);
        return Task.FromResult(Handler(request));
    }
}

public class ViewModelTests
{
    private static StudyQuestion Objective(string id, string answer = "B") => new(id, "objective", $"Question {id}?", ["A one", "B two", "C three", "D four"], answer, $"Because {id}");
    private static StudyQuestion TestQ(string id) => new(id, "objective", $"Test {id}?", ["A one", "B two", "C three", "D four"], null, null);

    private static readonly StudyTopic Topic = new("t1", "Fractions",
        [new StudyLesson(1, "What is a fraction", "# Fractions"), new StudyLesson(2, "Adding", "Add them.")],
        [Objective("p1"), new StudyQuestion("p2", "theory", "Explain halves.", null, "Two equal parts.", "A half is one of two equal parts.")],
        Enumerable.Range(1, 10).Select(i => TestQ($"q{i}")).ToList());

    /// <summary>A healthy agent: api v1, child Ada with MTH (term-1 topics t1 mastered, t2 not; a term-2 topic ignored) and ENG.</summary>
    private static FakeStudyClient Agent(Func<StudyRequest, StudyResponse?>? overrides = null) => new()
    {
        Handler = r => overrides?.Invoke(r) ?? r.Op switch
        {
            "api_version" => new StudyResponse(true, ApiVersion: 1),
            "profile" => new StudyResponse(true, Profile: new StudyProfile("Ada", "JSS1", ["MTH", "ENG"], "2026-09-14")),
            "topics" when r.SubjectCode == "MTH" => new StudyResponse(true, Topics:
            [
                new StudyTopicSummary("t1", 1, 1, 1, "Fractions", true, 80),
                new StudyTopicSummary("t2", 1, 2, 1, "Decimals", false, null),
                new StudyTopicSummary("t9", 2, 1, 1, "Algebra", false, null),
            ]),
            "topics" => new StudyResponse(true, Topics: []),
            "topic" => new StudyResponse(true, Topic: Topic),
            "start_session" => new StudyResponse(true, SessionId: "s1"),
            "record_attempt" => new StudyResponse(true, Correct: r.Chosen == "B", Explanation: "From the agent"),
            "submit_test" => new StudyResponse(true, Score: 80, Mastered: true, EarnedMinutes: 12),
            "report_problem" => new StudyResponse(true),
            _ => new StudyResponse(false, "bad_request"),
        },
    };

    private static async Task<(AppViewModel App, TopicViewModel Topic, FakeStudyClient Client)> OpenTopic(Func<StudyRequest, StudyResponse?>? overrides = null)
    {
        var client = Agent(overrides);
        var app = new AppViewModel(client);
        await app.StartAsync();
        await app.OpenSubjectAsync("MTH");
        await app.OpenTopicAsync("t1");
        return (app, Assert.IsType<TopicViewModel>(app.Current), client);
    }

    [Fact]
    public async Task Home_shows_first_name_and_term1_mastered_of_total_per_subject()
    {
        var app = new AppViewModel(Agent());
        await app.StartAsync();
        var home = Assert.IsType<HomeViewModel>(app.Current);
        Assert.Equal("Ada", home.FirstName);
        Assert.Equal(["Mathematics", "English Studies"], home.Subjects.Select(s => s.Name));
        Assert.Equal("1 of 2 topics learnt", home.Subjects[0].ProgressText);
        Assert.Equal(0, home.Subjects[1].Total);
    }

    [Fact]
    public async Task Subject_groups_topics_by_week_with_tick_and_best_score()
    {
        var app = new AppViewModel(Agent());
        await app.StartAsync();
        await app.OpenSubjectAsync("MTH");
        var subject = Assert.IsType<SubjectViewModel>(app.Current);
        Assert.Equal(["Term 1 · Week 1", "Term 1 · Week 2", "Term 2 · Week 1"], subject.Weeks.Select(w => w.Header));
        Assert.True(subject.Weeks[0].Topics[0].Mastered);
        Assert.Equal("Best score: 80%", subject.Weeks[0].Topics[0].BestText);
        Assert.Equal("", subject.Weeks[1].Topics[0].BestText);
    }

    [Fact]
    public async Task Missing_pipe_shows_updating_then_retry_recovers()
    {
        bool down = true;
        var client = Agent();
        var healthy = client.Handler;
        client.Handler = r => down ? null : healthy(r);
        var app = new AppViewModel(client);
        await app.StartAsync();
        var updating = Assert.IsType<UpdatingViewModel>(app.Current);
        Assert.Equal("Please wait, Novrin is updating", updating.Message);
        down = false;
        await app.StartAsync();
        Assert.IsType<HomeViewModel>(app.Current);
    }

    [Theory]
    [InlineData(0)]
    [InlineData(null)]
    public async Task Old_or_unknown_api_version_shows_updating(int? version)
    {
        var app = new AppViewModel(Agent(r => r.Op == "api_version" ? new StudyResponse(true, ApiVersion: version) : null));
        await app.StartAsync();
        Assert.IsType<UpdatingViewModel>(app.Current);
    }

    [Fact]
    public async Task A_fourth_test_submit_in_a_day_shows_try_tomorrow()
    {
        var (app, topic, _) = await OpenTopic(r => r.Op == "submit_test" ? new StudyResponse(false, "try_tomorrow") : null);
        topic.NextLessonCommand.Execute(null);
        topic.NextLessonCommand.Execute(null);
        await topic.ChooseAsync(1);
        topic.NextQuestion();
        topic.ShowAnswer();
        topic.NextQuestion();
        for (int i = 0; i < 10; i++)
        {
            await topic.PressOption(0);
            topic.TestNextCommand.Execute(null);
        }
        await topic.SubmitAsync();
        var shown = Assert.IsType<UpdatingViewModel>(app.Current);
        Assert.Equal("You have tried this test 3 times today. Practise again and try tomorrow.", shown.Message);
    }

    [Fact]
    public async Task Study_blocked_by_the_parent_says_so()
    {
        var app = new AppViewModel(Agent(r => new StudyResponse(false, "blocked")));
        await app.StartAsync();
        Assert.Equal("Study is switched off by your parent.", Assert.IsType<UpdatingViewModel>(app.Current).Message);
    }

    [Fact]
    public async Task Refused_call_mid_topic_shows_updating()
    {
        var (app, topic, _) = await OpenTopic(r => r.Op == "record_attempt" ? new StudyResponse(false, "no_session") : null);
        topic.NextLessonCommand.Execute(null);
        topic.NextLessonCommand.Execute(null);
        await topic.ChooseAsync(1);
        Assert.IsType<UpdatingViewModel>(app.Current);
        Assert.False(topic.Answered);
    }

    [Fact]
    public async Task Notes_go_through_lessons_in_order_then_practice()
    {
        var (_, topic, _) = await OpenTopic();
        Assert.True(topic.IsNotes);
        Assert.Equal("What is a fraction", topic.CurrentLesson!.Title);
        Assert.Equal("Next", topic.NextLessonLabel);
        topic.NextLessonCommand.Execute(null);
        Assert.Equal("Adding", topic.CurrentLesson!.Title);
        Assert.Equal("Start practice", topic.NextLessonLabel);
        topic.PreviousLessonCommand.Execute(null);
        Assert.Equal("What is a fraction", topic.CurrentLesson!.Title);
        topic.NextLessonCommand.Execute(null);
        topic.NextLessonCommand.Execute(null);
        Assert.True(topic.IsPractice);
        Assert.Equal(4, topic.Options.Count);
    }

    [Fact]
    public async Task Practice_objective_sends_letter_and_shows_agent_feedback()
    {
        var (_, topic, client) = await OpenTopic(r => r.Op == "record_attempt" ? new StudyResponse(true, Correct: false, Explanation: "From the agent") : null);
        topic.NextLessonCommand.Execute(null);
        topic.NextLessonCommand.Execute(null);
        topic.NextQuestion();   // not answered yet: stays
        Assert.Equal("p1", topic.Question!.Id);

        await topic.ChooseAsync(2);
        var sent = client.Sent.Last();
        Assert.Equal(("record_attempt", "s1", "p1", "C"), (sent.Op, sent.SessionId, sent.QuestionId, sent.Chosen));
        Assert.True(topic.Answered);
        Assert.False(topic.IsCorrect);
        Assert.Equal("Not quite. The answer is B.", topic.FeedbackText);
        Assert.Equal("From the agent", topic.Explanation);
        Assert.True(topic.Options[2].IsSelected);

        await topic.ChooseAsync(1);   // a second answer to the same question is ignored
        Assert.Single(client.Sent, r => r.Op == "record_attempt");
    }

    [Fact]
    public async Task Practice_correct_answer_says_correct()
    {
        var (_, topic, _) = await OpenTopic();
        topic.NextLessonCommand.Execute(null);
        topic.NextLessonCommand.Execute(null);
        await topic.PressOption(1);
        Assert.True(topic.IsCorrect);
        Assert.Equal("Correct!", topic.FeedbackText);
    }

    [Fact]
    public async Task Theory_show_answer_reveals_model_answer_and_sends_nothing()
    {
        var (_, topic, client) = await OpenTopic();
        topic.NextLessonCommand.Execute(null);
        topic.NextLessonCommand.Execute(null);
        await topic.ChooseAsync(1);
        topic.NextQuestion();
        Assert.True(topic.IsTheory);
        int before = client.Sent.Count;
        topic.TheoryAnswer = "Two parts";
        topic.ShowAnswer();
        Assert.Equal(before, client.Sent.Count);
        Assert.Equal("Two equal parts.", topic.ModelAnswer);
        Assert.Equal("A half is one of two equal parts.", topic.Explanation);
        topic.NextQuestion();
        Assert.True(topic.IsTest);
    }

    [Fact]
    public async Task Test_cannot_submit_until_every_question_is_answered_and_gives_no_feedback()
    {
        var (_, topic, client) = await OpenTopic();
        topic.NextLessonCommand.Execute(null);
        topic.NextLessonCommand.Execute(null);
        await topic.ChooseAsync(1);
        topic.NextQuestion();
        topic.ShowAnswer();
        topic.NextQuestion();
        Assert.True(topic.IsTest);

        for (int i = 0; i < 9; i++)
        {
            await topic.PressOption(i % 4);
            Assert.Equal("", topic.FeedbackText);
            topic.TestNextCommand.Execute(null);
        }
        Assert.Equal(9, topic.AnsweredCount);
        Assert.False(topic.CanSubmit);
        await topic.SubmitAsync();
        Assert.DoesNotContain(client.Sent, r => r.Op == "submit_test");
        Assert.True(topic.IsTest);

        topic.SelectTestOption(3);
        Assert.True(topic.CanSubmit);
        topic.TestBackCommand.Execute(null);
        Assert.True(topic.Options[0].IsSelected);   // the earlier answer is kept

        await topic.SubmitAsync();
        var sent = Assert.Single(client.Sent, r => r.Op == "submit_test");
        Assert.Equal("s1", sent.SessionId);
        Assert.Equal(["A", "B", "C", "D", "A", "B", "C", "D", "A", "D"], sent.Answers!);
        Assert.True(topic.IsResult);
        Assert.Equal("You scored 80% — topic learnt! +12 minutes of fun time", topic.ResultText);
    }

    [Fact]
    public async Task Practice_again_after_a_failed_test_starts_a_new_session()
    {
        int sessions = 0;
        var (_, topic, client) = await OpenTopic(r => r.Op switch
        {
            "start_session" => new StudyResponse(true, SessionId: $"s{++sessions}"),
            "submit_test" => new StudyResponse(true, Score: 50, Mastered: false, EarnedMinutes: 0),
            _ => null,
        });
        topic.NextLessonCommand.Execute(null);
        topic.NextLessonCommand.Execute(null);
        await topic.ChooseAsync(1);
        topic.NextQuestion();
        topic.ShowAnswer();
        topic.NextQuestion();
        for (int i = 0; i < 10; i++) { topic.SelectTestOption(0); topic.TestNextCommand.Execute(null); }
        await topic.SubmitAsync();
        Assert.Equal("Not yet — 50%. Try the practice again.", topic.ResultText);

        await topic.PracticeAgainAsync();
        Assert.True(topic.IsPractice);
        Assert.Equal("p1", topic.Question!.Id);
        await topic.ChooseAsync(0);
        Assert.Equal("s2", client.Sent.Last(r => r.Op == "record_attempt").SessionId);
        Assert.Equal(0, topic.AnsweredCount);
    }

    [Fact]
    public async Task Opening_a_topic_starts_the_session_before_fetching_the_questions()
    {
        var (_, _, client) = await OpenTopic();
        var ops = client.Sent.Select(r => r.Op).ToList();
        Assert.True(ops.LastIndexOf("start_session") < ops.LastIndexOf("topic"));
    }

    [Fact]
    public async Task Practice_again_shows_the_test_questions_of_the_new_session()
    {
        int topics = 0;
        var refreshed = Topic with { Test = Enumerable.Range(1, 10).Select(i => TestQ($"r{i}")).ToList() };
        var (_, topic, client) = await OpenTopic(r => r.Op switch
        {
            "topic" => new StudyResponse(true, Topic: ++topics == 1 ? Topic : refreshed),
            "submit_test" => new StudyResponse(true, Score: 50, Mastered: false, EarnedMinutes: 0),
            _ => null,
        });
        topic.NextLessonCommand.Execute(null);
        topic.NextLessonCommand.Execute(null);
        await topic.ChooseAsync(1);
        topic.NextQuestion();
        topic.ShowAnswer();
        topic.NextQuestion();
        for (int i = 0; i < 10; i++) { topic.SelectTestOption(0); topic.TestNextCommand.Execute(null); }
        await topic.SubmitAsync();

        await topic.PracticeAgainAsync();
        var ops = client.Sent.Select(r => r.Op).ToList();
        Assert.True(ops.LastIndexOf("start_session") < ops.LastIndexOf("topic"));
        await topic.ChooseAsync(1);
        topic.NextQuestion();
        topic.ShowAnswer();
        topic.NextQuestion();
        Assert.True(topic.IsTest);
        Assert.Equal("r1", topic.Question!.Id);
    }

    [Theory]
    [InlineData(80, true, 12, "You scored 80% — topic learnt! +12 minutes of fun time")]
    [InlineData(60, true, 1, "You scored 60% — topic learnt! +1 minute of fun time")]
    [InlineData(100, true, 0, "You scored 100% — topic learnt!")]
    [InlineData(50, false, 0, "Not yet — 50%. Try the practice again.")]
    public void Result_text(int score, bool mastered, int earned, string expected) => Assert.Equal(expected, StudyText.Result(score, mastered, earned));

    [Fact]
    public async Task Report_problem_sends_topic_question_and_note()
    {
        var (_, topic, client) = await OpenTopic();
        Assert.True(await topic.ReportAsync("  The picture is missing "));
        var onNotes = client.Sent.Last();
        Assert.Equal(("report_problem", "t1", null, "The picture is missing"), (onNotes.Op, onNotes.TopicId, onNotes.QuestionId, onNotes.Note));

        topic.NextLessonCommand.Execute(null);
        topic.NextLessonCommand.Execute(null);
        Assert.True(await topic.ReportAsync("Answer looks wrong"));
        Assert.Equal("p1", client.Sent.Last().QuestionId);
        Assert.False(await topic.ReportAsync("   "));
    }
}

public class MarkdownModelTests
{
    [Fact]
    public void Headings_paragraphs_and_emphasis()
    {
        var blocks = MarkdownModel.Parse("# Fractions\n\n## Parts\n\nA **half** is *one* of ***two*** parts with `1/2`.");
        var h1 = Assert.IsType<MdHeading>(blocks[0]);
        Assert.Equal((1, "Fractions"), (h1.Level, h1.Runs.Single().Text));
        Assert.Equal(2, Assert.IsType<MdHeading>(blocks[1]).Level);
        var p = Assert.IsType<MdParagraph>(blocks[2]);
        Assert.Contains(p.Runs, r => r is { Text: "half", Bold: true, Italic: false });
        Assert.Contains(p.Runs, r => r is { Text: "one", Bold: false, Italic: true });
        Assert.Contains(p.Runs, r => r is { Text: "two", Bold: true, Italic: true });
        Assert.Contains(p.Runs, r => r is { Text: "1/2", Code: true });
        Assert.Equal("A half is one of two parts with 1/2.", string.Concat(p.Runs.Select(r => r.Text)));
    }

    [Fact]
    public void Bullet_numbered_and_nested_lists()
    {
        var blocks = MarkdownModel.Parse("- apple\n- mango\n  1. ripe\n  2. raw\n\n3. three\n4. four\n");
        var bullets = Assert.IsType<MdList>(blocks[0]);
        Assert.False(bullets.Ordered);
        Assert.Equal(2, bullets.Items.Count);
        Assert.Equal("apple", Assert.IsType<MdParagraph>(bullets.Items[0][0]).Runs.Single().Text);
        var nested = Assert.IsType<MdList>(bullets.Items[1][1]);
        Assert.True(nested.Ordered);
        Assert.Equal(2, nested.Items.Count);
        var numbered = Assert.IsType<MdList>(blocks[1]);
        Assert.Equal((true, 3), (numbered.Ordered, numbered.Start));
    }

    [Fact]
    public void Simple_table_with_header()
    {
        var blocks = MarkdownModel.Parse("| Word | Meaning |\n|---|---|\n| big | **large** |\n| tiny | small |\n");
        var table = Assert.IsType<MdTable>(Assert.Single(blocks));
        Assert.Equal(3, table.Rows.Count);
        Assert.True(table.Rows[0].IsHeader);
        Assert.False(table.Rows[1].IsHeader);
        Assert.Equal(["Word", "Meaning"], table.Rows[0].Cells.Select(c => string.Concat(c.Select(r => r.Text))));
        Assert.Contains(table.Rows[1].Cells[1], r => r is { Text: "large", Bold: true });
    }

    [Fact]
    public void Fenced_code_block_keeps_lines()
    {
        var code = Assert.IsType<MdCode>(Assert.Single(MarkdownModel.Parse("```\nPRINT 1\nPRINT 2\n```\n")));
        Assert.Equal("PRINT 1\nPRINT 2", code.Text);
    }

    [Fact]
    public void Raw_html_is_shown_as_text_never_interpreted()
    {
        var blocks = MarkdownModel.Parse("<script>alert(1)</script>\n\nHi <b>there</b>");
        var all = string.Concat(blocks.OfType<MdParagraph>().SelectMany(p => p.Runs).Select(r => r.Text));
        Assert.Contains("<script>", all);
        Assert.Contains("<b>there</b>", all);
    }
}

public class StudyWireTests
{
    [Fact]
    public async Task Reads_one_snake_case_line_and_rejects_over_long_lines()
    {
        var ok = new MemoryStream(Encoding.UTF8.GetBytes("{\"ok\":true,\"api_version\":1,\"session_id\":\"s\"}\n{\"ok\":false}\n"));
        var r = await StudyWire.ReadResponseAsync(ok, default);
        Assert.Equal((true, 1, "s"), (r!.Ok, r.ApiVersion, r.SessionId));

        var big = new MemoryStream(Encoding.UTF8.GetBytes("{\"note\":\"" + new string('x', StudyProtocol.MaxMessageBytes) + "\"}\n"));
        Assert.Null(await StudyWire.ReadResponseAsync(big, default));
        Assert.Null(await StudyWire.ReadResponseAsync(new MemoryStream(Encoding.UTF8.GetBytes("not json\n")), default));
        Assert.Null(await StudyWire.ReadResponseAsync(new MemoryStream(), default));
    }

    [Fact]
    public async Task Request_is_one_snake_case_line()
    {
        var s = new MemoryStream();
        await StudyWire.WriteRequestAsync(s, new StudyRequest("record_attempt", SessionId: "s1", QuestionId: "q", Chosen: "B"), default);
        var text = Encoding.UTF8.GetString(s.ToArray());
        Assert.EndsWith("}\n", text);
        Assert.Single(text.Split('\n', StringSplitOptions.RemoveEmptyEntries));
        Assert.Matches("\"session_id\":\\s*\"s1\"", text);
    }
}
