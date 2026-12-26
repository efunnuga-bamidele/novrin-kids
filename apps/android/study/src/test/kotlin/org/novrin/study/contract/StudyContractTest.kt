package org.novrin.study.contract

import kotlinx.serialization.KSerializer
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import org.novrin.study.data.StudyUnavailable
import org.novrin.study.data.StudyWire

class StudyContractTest {
    private fun <T> roundTrip(serializer: KSerializer<T>, value: T) {
        val json = StudyContract.json.encodeToString(serializer, value)
        assertEquals(value, StudyContract.json.decodeFromString(serializer, json), json)
    }

    @Test fun `every message survives a round trip`() {
        roundTrip(NoArgs.serializer(), NoArgs())
        roundTrip(ApiVersionResponse.serializer(), ApiVersionResponse(1))
        roundTrip(ProfileResponse.serializer(), ProfileResponse("Tolu", "JSS1", listOf(SubjectRef("MTH", "Mathematics")), "2026-09-14"))
        roundTrip(TopicsRequest.serializer(), TopicsRequest("MTH"))
        roundTrip(TopicsResponse.serializer(), TopicsResponse(listOf(TopicSummary("t", 1, 2, 1, "Fractions", true, 80), TopicSummary("u", 1, 3, 1, "x", false))))
        roundTrip(TopicRequest.serializer(), TopicRequest("t"))
        roundTrip(
            TopicResponse.serializer(),
            TopicResponse(
                "t", "MTH", 1, 2, "Fractions", listOf(Lesson("l", 1, "Notes", "# Hi\n\n**bold**")),
                listOf(
                    PracticeQuestion("p1", Kind.OBJECTIVE, "Q?", listOf("A 1", "B 2", "C 3", "D 4"), "B", "Because."),
                    PracticeQuestion("p2", Kind.THEORY, "Explain.", answer = "Model", explanation = "Why."),
                ),
                listOf(TestQuestion("q1", "Q?", listOf("A", "B", "C", "D"))),
            ),
        )
        roundTrip(StartSessionRequest.serializer(), StartSessionRequest("t"))
        roundTrip(StartSessionResponse.serializer(), StartSessionResponse("s"))
        roundTrip(RecordAttemptRequest.serializer(), RecordAttemptRequest("s", "p1", "B"))
        roundTrip(RecordAttemptResponse.serializer(), RecordAttemptResponse(false, "B", "Because."))
        roundTrip(SubmitTestRequest.serializer(), SubmitTestRequest("s", listOf(TestAnswer("q1", "A"))))
        roundTrip(SubmitTestResponse.serializer(), SubmitTestResponse(80, true, 12))
        roundTrip(ReportProblemRequest.serializer(), ReportProblemRequest("t", null, "typo"))
        roundTrip(ReportProblemRequest.serializer(), ReportProblemRequest("t", "p1", "wrong answer"))
        roundTrip(ReportProblemResponse.serializer(), ReportProblemResponse(true))
    }

    @Test fun `the wire names are the contract's`() {
        assertEquals(listOf("apiVersion", "profile", "topics", "topic", "startSession", "recordAttempt", "submitTest", "reportProblem"), Op.ALL)
        assertEquals("org.novrin.kids.STUDY", StudyContract.ACTION)
        assertEquals("org.novrin.kids", StudyContract.PACKAGE)
        assertEquals("org.novrin.kids.permission.STUDY", StudyContract.PERMISSION)
        assertEquals("json", StudyContract.KEY_JSON)
        assertEquals("op", StudyContract.KEY_OP)
        assertEquals(1, StudyContract.API_VERSION)
        assertEquals("{}", StudyWire.NO_ARGS)
        assertEquals("""{"topicId":"t","questionId":null,"note":"n"}""", StudyWire.encode(ReportProblemRequest.serializer(), ReportProblemRequest("t", null, "n")))
    }

    @Test fun `replies from a newer service with extra fields still read`() {
        val r = StudyWire.decode(Op.SUBMIT_TEST, SubmitTestResponse.serializer(), """{"score":50,"mastered":false,"earnedMinutes":0,"streak":3}""", null)
        assertEquals(SubmitTestResponse(50, false, 0), r)
    }

    @Test fun `a refusal, an empty or an unreadable reply is unavailable`() {
        assertThrows(StudyUnavailable::class.java) { StudyWire.decode(Op.PROFILE, ProfileResponse.serializer(), null, "not allowed") }
        assertThrows(StudyUnavailable::class.java) { StudyWire.decode(Op.PROFILE, ProfileResponse.serializer(), null, null) }
        assertThrows(StudyUnavailable::class.java) { StudyWire.decode(Op.PROFILE, ProfileResponse.serializer(), "{not json", null) }
        assertThrows(StudyUnavailable::class.java) { StudyWire.decode(Op.PROFILE, ProfileResponse.serializer(), """{"firstName":"x"}""", null) }
    }

    @Test fun `the try_tomorrow and blocked refusals reach the app as their codes`() {
        assertEquals("try_tomorrow", StudyError.TRY_TOMORROW)
        assertEquals("blocked", StudyError.BLOCKED)
        val e = assertThrows(StudyUnavailable::class.java) { StudyWire.decode(Op.SUBMIT_TEST, SubmitTestResponse.serializer(), null, StudyError.TRY_TOMORROW) }
        assertEquals(StudyError.TRY_TOMORROW, e.code)
        assertEquals(null, assertThrows(StudyUnavailable::class.java) { StudyWire.decode(Op.PROFILE, ProfileResponse.serializer(), null, null) }.code)
    }
}
