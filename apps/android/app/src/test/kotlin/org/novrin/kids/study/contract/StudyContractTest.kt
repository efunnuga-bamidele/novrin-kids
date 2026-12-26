package org.novrin.kids.study.contract

import kotlinx.serialization.KSerializer
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/** Every request and response of the Novrin Study contract survives encode -> decode with [StudyContract.json]. */
class StudyContractTest {
    private fun <T> roundTrip(serializer: KSerializer<T>, value: T) {
        val json = StudyContract.json.encodeToString(serializer, value)
        assertEquals(value, StudyContract.json.decodeFromString(serializer, json), json)
    }

    @Test fun `every request and response round-trips`() {
        roundTrip(NoArgs.serializer(), NoArgs())
        roundTrip(ApiVersionResponse.serializer(), ApiVersionResponse(StudyContract.API_VERSION))
        roundTrip(ProfileResponse.serializer(), ProfileResponse("Tolu", "JSS3", listOf(SubjectRef("MTH", "Mathematics")), "2026-09-14"))
        roundTrip(TopicsRequest.serializer(), TopicsRequest("MTH"))
        roundTrip(TopicsResponse.serializer(), TopicsResponse(listOf(
            TopicSummary("t1", 1, 2, 1, "Fractions", mastered = true, bestScore = 80),
            TopicSummary("t2", 1, 3, 2, "Decimals", mastered = false),
        )))
        roundTrip(TopicRequest.serializer(), TopicRequest("t1"))
        roundTrip(TopicResponse.serializer(), TopicResponse(
            id = "t1", subjectCode = "MTH", term = 1, week = 2, title = "Fractions",
            lessons = listOf(Lesson("l1", 1, "Notes", "# Fractions\n\n| a | b |\n|---|---|")),
            practice = listOf(
                PracticeQuestion("p1", Kind.OBJECTIVE, "1/2 + 1/4?", listOf("1/4", "3/4", "1", "2/6"), "B", "Common denominator."),
                PracticeQuestion("p2", Kind.THEORY, "Explain.", answer = "Model answer", explanation = "Why."),
            ),
            test = listOf(TestQuestion("q1", "2/4 = ?", listOf("1/2", "1/4", "2", "4"))),
        ))
        roundTrip(StartSessionRequest.serializer(), StartSessionRequest("t1"))
        roundTrip(StartSessionResponse.serializer(), StartSessionResponse("s1"))
        roundTrip(RecordAttemptRequest.serializer(), RecordAttemptRequest("s1", "p1", "B"))
        roundTrip(RecordAttemptResponse.serializer(), RecordAttemptResponse(false, "B", "Common denominator."))
        roundTrip(SubmitTestRequest.serializer(), SubmitTestRequest("s1", listOf(TestAnswer("q1", "A"), TestAnswer("q2", "C"))))
        roundTrip(SubmitTestResponse.serializer(), SubmitTestResponse(70, true, 15))
        roundTrip(ReportProblemRequest.serializer(), ReportProblemRequest("t1", "q1", "Option C is wrong"))
        roundTrip(ReportProblemRequest.serializer(), ReportProblemRequest("t1", note = "Typo in the notes"))
        roundTrip(ReportProblemResponse.serializer(), ReportProblemResponse(true))
    }
}
