package org.novrin.kids.rules

import java.time.Duration
import java.time.Instant

enum class GradeStatus(val wire: String) {
    OK("ok"),
    BAD_ANSWERS("bad_answers"),
}

/** [score], [mastered], [activeMinutes] and [earnedMinutes] are set only when [status] is OK. */
data class TopicTestGrade(
    val status: GradeStatus,
    val score: Int? = null,
    val mastered: Boolean? = null,
    val activeMinutes: Int? = null,
    val earnedMinutes: Int? = null,
)

/** SHARED_RULES.md section 2.1: grading a topic test. */
object StudyGrading {
    const val MAX_ACTIVE_MINUTES = 60
    private val LETTERS = setOf("A", "B", "C", "D")

    /** [answers] holds the child's letters, null for unanswered, in the same order as the answer key [correct]. */
    fun gradeTopicTest(
        correct: List<String>,
        answers: List<String?>,
        startedAt: Instant,
        submittedAt: Instant,
        earnRate: Double = Rewards.DEFAULT_EARN_RATE,
    ): TopicTestGrade {
        if (correct.isEmpty() || answers.size != correct.size) return TopicTestGrade(GradeStatus.BAD_ANSWERS)
        val total = correct.size
        val right = correct.indices.count { i ->
            val a = answers[i]?.trim()?.uppercase()
            a != null && a in LETTERS && a == correct[i].trim().uppercase()
        }
        // round(100 * right / total), halves up, in integers so every platform agrees.
        val score = (200 * right + total) / (2 * total)
        val seconds = Duration.between(startedAt, submittedAt).seconds
        val active = Math.floorDiv(seconds, 60L).coerceIn(0L, MAX_ACTIVE_MINUTES.toLong()).toInt()
        return TopicTestGrade(GradeStatus.OK, score, score >= Rewards.PASS_MARK, active, Rewards.earnedMinutes(active, score, earnRate))
    }
}
