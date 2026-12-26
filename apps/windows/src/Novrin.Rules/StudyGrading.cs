namespace Novrin.Rules;

/// <summary>Result of grading a topic test. Score, Mastered, ActiveMinutes and EarnedMinutes are set only when Result is "ok".</summary>
public sealed record TopicTestGrade(string Result, int? Score = null, bool? Mastered = null, int? ActiveMinutes = null, int? EarnedMinutes = null)
{
    public const string Ok = "ok";
    public const string BadAnswers = "bad_answers";
}

/// <summary>SHARED_RULES.md section 2.1: grading a topic test.</summary>
public static class StudyGrading
{
    public const int MaxActiveMinutes = 60;

    /// <summary><paramref name="answers"/> holds the child's letters, null for unanswered, in the same order as the answer key <paramref name="correct"/>.</summary>
    public static TopicTestGrade GradeTopicTest(IReadOnlyList<string> correct, IReadOnlyList<string?> answers,
        DateTimeOffset startedAt, DateTimeOffset submittedAt, double earnRate = Rewards.DefaultEarnRate)
    {
        if (correct.Count == 0 || answers.Count != correct.Count) return new(TopicTestGrade.BadAnswers);
        int total = correct.Count;
        int right = 0;
        for (int i = 0; i < total; i++)
        {
            string? a = answers[i]?.Trim().ToUpperInvariant();
            if (a is "A" or "B" or "C" or "D" && a == correct[i].Trim().ToUpperInvariant()) right++;
        }
        // round(100 * right / total), halves up, in integers so every platform agrees (Math.Round would round halves to even).
        int score = (200 * right + total) / (2 * total);
        // Division truncates toward zero rather than flooring, which differs only for negative durations, and those clamp to 0.
        long minutes = (submittedAt - startedAt).Ticks / TimeSpan.TicksPerMinute;
        int active = (int)Math.Clamp(minutes, 0L, MaxActiveMinutes);
        return new(TopicTestGrade.Ok, score, score >= Rewards.PassMark, active, Rewards.EarnedMinutes(active, score, earnRate));
    }
}
