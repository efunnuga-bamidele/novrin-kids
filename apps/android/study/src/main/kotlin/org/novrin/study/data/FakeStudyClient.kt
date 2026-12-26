package org.novrin.study.data

import org.novrin.study.contract.Kind
import org.novrin.study.contract.Lesson
import org.novrin.study.contract.PracticeQuestion
import org.novrin.study.contract.ProfileResponse
import org.novrin.study.contract.RecordAttemptResponse
import org.novrin.study.contract.SubjectRef
import org.novrin.study.contract.SubmitTestResponse
import org.novrin.study.contract.TestAnswer
import org.novrin.study.contract.TestQuestion
import org.novrin.study.contract.TopicResponse
import org.novrin.study.contract.TopicSummary

/**
 * A stand-in for Novrin Kids' study service with a little made-up sample content: used by the unit tests, and by a
 * debug build made with -Pnovrin.studySample=true so the screens can be tried without the service. It grades the way
 * the service does (contract: 60% pass mark), with 12 earned minutes for a pass.
 */
class FakeStudyClient : StudyClient {
    var version = 1
    /** When set, every call throws it, as when Novrin Kids is missing or refuses. */
    var failure: StudyUnavailable? = null
    val calls = mutableListOf<String>()
    val reports = mutableListOf<Triple<String, String?, String>>()
    var submitted: List<TestAnswer>? = null
    private var sessions = 0

    val profile = ProfileResponse("Tolu", "JSS1", listOf(SubjectRef("MTH", "Mathematics"), SubjectRef("ENG", "English")), "2026-09-14")

    val topicList = mapOf(
        "MTH" to listOf(
            TopicSummary("mth-1-1", 1, 1, 1, "Whole numbers: counting and place value", mastered = true, bestScore = 80),
            TopicSummary("mth-1-2", 1, 2, 1, "Factors and multiples", mastered = false, bestScore = 40),
            TopicSummary("mth-1-3", 1, 3, 1, "Fractions", mastered = false),
            TopicSummary("mth-2-1", 2, 1, 1, "Algebraic expressions", mastered = true, bestScore = 90),
        ),
        "ENG" to listOf(
            TopicSummary("eng-1-1", 1, 1, 1, "Speech work: vowels", mastered = false),
            TopicSummary("eng-1-2", 1, 1, 2, "Grammar: nouns", mastered = false),
        ),
    )

    /** The test answers only the service knows: question i's answer is [testKey][i]. */
    val testKey = listOf("A", "B", "C", "D", "A", "B", "C", "D", "A", "B")

    private fun check(call: String) {
        calls += call
        failure?.let { throw it }
    }

    override suspend fun apiVersion(): Int {
        check("apiVersion")
        return version
    }

    override suspend fun profile(): ProfileResponse {
        check("profile")
        return profile
    }

    override suspend fun topics(subjectCode: String): List<TopicSummary> {
        check("topics:$subjectCode")
        return topicList[subjectCode].orEmpty()
    }

    override suspend fun topic(topicId: String): TopicResponse {
        check("topic:$topicId")
        return content(topicId)
    }

    private fun content(topicId: String): TopicResponse {
        val summary = topicList.values.flatten().first { it.id == topicId }
        return TopicResponse(
            id = topicId, subjectCode = topicId.substringBefore('-').uppercase(), term = summary.term, week = summary.week,
            title = summary.title,
            lessons = listOf(
                Lesson("$topicId-l1", 1, "Place value", SAMPLE_NOTES),
                Lesson("$topicId-l2", 2, "Worked examples", SAMPLE_EXAMPLES),
            ),
            practice = listOf(
                PracticeQuestion("$topicId-p1", Kind.OBJECTIVE, "What is the place value of 7 in 3,742?",
                    listOf("A 7", "B 70", "C 700", "D 7,000"), "C", "7 is in the hundreds column, so it is worth 700."),
                PracticeQuestion("$topicId-p2", Kind.OBJECTIVE, "Which number is the largest?",
                    listOf("A 9,999", "B 10,001", "C 1,999", "D 10,000"), "B", "10,001 has five digits and is one more than 10,000."),
                PracticeQuestion("$topicId-p3", Kind.THEORY, "Write 2,050,300 in words.", answer = "Two million, fifty thousand, three hundred.",
                    explanation = "Read the millions, then the thousands, then the rest."),
            ),
            test = List(10) { i ->
                TestQuestion("$topicId-t${i + 1}", "Test question ${i + 1}: which letter is ${testKey[i]}?", listOf("A", "B", "C", "D"))
            },
        )
    }

    override suspend fun startSession(topicId: String): String {
        check("startSession:$topicId")
        sessions++
        return "session-$sessions"
    }

    override suspend fun recordAttempt(sessionId: String, questionId: String, chosen: String): RecordAttemptResponse {
        check("recordAttempt:$sessionId:$questionId:$chosen")
        val q = content(questionId.substringBeforeLast('-')).practice.first { it.id == questionId }
        return RecordAttemptResponse(chosen == q.answer, q.answer, q.explanation)
    }

    override suspend fun submitTest(sessionId: String, answers: List<TestAnswer>): SubmitTestResponse {
        check("submitTest:$sessionId")
        submitted = answers
        val right = answers.count { a -> testKey.getOrNull(a.questionId.substringAfterLast("-t").toInt() - 1) == a.chosen }
        val score = right * 100 / testKey.size
        val mastered = score >= 60
        return SubmitTestResponse(score, mastered, if (mastered) 12 else 0)
    }

    override suspend fun reportProblem(topicId: String, questionId: String?, note: String) {
        check("reportProblem:$topicId")
        reports += Triple(topicId, questionId, note)
    }

    private companion object {
        val SAMPLE_NOTES = """
            # Place value

            Every digit in a number has a **place value**. In *3,742* the digit 7 is in the hundreds column.

            | Thousands | Hundreds | Tens | Units |
            |---|---|---|---|
            | 3 | 7 | 4 | 2 |

            Remember:

            - Read numbers from the left.
            - Group digits in threes with commas.

            1. Find the column.
            2. Multiply the digit by the column's value.
        """.trimIndent()

        val SAMPLE_EXAMPLES = """
            ## Example 1

            Write 4,506 in expanded form.

            ```
            4,506 = 4000 + 500 + 0 + 6
            ```

            ## Example 2

            Adaeze has ₦12,500. What is the value of the digit 2? **Answer:** 2,000 naira.
        """.trimIndent()
    }
}
