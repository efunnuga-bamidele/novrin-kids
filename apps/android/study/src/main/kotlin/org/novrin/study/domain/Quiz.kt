package org.novrin.study.domain

import org.novrin.study.contract.SubmitTestResponse
import org.novrin.study.contract.TopicSummary

/** What the screens show about topics and results. All grading is done by Novrin Kids; nothing here scores answers. */
object Quiz {
    /** The term the first version covers (docs/specs/STUDY_APP.md §1). */
    const val TERM = 1

    /** The topic-test length in the contract: the test can be submitted only with this many answers. */
    const val TEST_LENGTH = 10

    val LETTERS = listOf("A", "B", "C", "D")

    /** "A"-"D" for option 0-3. */
    fun letter(index: Int): String = LETTERS[index]

    data class Progress(val mastered: Int, val total: Int)

    /** Mastered and total topics of term 1, for a subject's line on Home. */
    fun termProgress(topics: List<TopicSummary>): Progress {
        val term = topics.filter { it.term == TERM }
        return Progress(term.count { it.mastered }, term.size)
    }

    /** Term 1's topics grouped by week (in week order), each week's topics in order. */
    fun byWeek(topics: List<TopicSummary>): List<Pair<Int, List<TopicSummary>>> =
        topics.filter { it.term == TERM }
            .sortedWith(compareBy({ it.week }, { it.ord }))
            .groupBy { it.week }
            .toList()

    /** The result screen's headline. */
    fun resultMessage(r: SubmitTestResponse): String =
        if (r.mastered) {
            val minutes = if (r.earnedMinutes > 0) " +${r.earnedMinutes} ${if (r.earnedMinutes == 1) "minute" else "minutes"} of fun time" else ""
            "You scored ${r.score}% — topic learnt!$minutes"
        } else {
            "Not yet — ${r.score}%. Try the practice again."
        }
}
