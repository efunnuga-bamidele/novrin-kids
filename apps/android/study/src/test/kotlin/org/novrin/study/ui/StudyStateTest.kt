package org.novrin.study.ui

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.novrin.study.contract.StudyError
import org.novrin.study.contract.SubmitTestResponse
import org.novrin.study.data.FakeStudyClient
import org.novrin.study.data.StudyUnavailable
import org.novrin.study.domain.Quiz
import org.novrin.study.ui.StudyState.Screen

class StudyStateTest {
    private val fake = FakeStudyClient()

    private suspend fun CoroutineScope.atTopic(): StudyState {
        val s = StudyState(fake, this)
        s.start().join()
        s.openSubject("MTH").join()
        s.openTopic("mth-1-2")!!.join()
        return s
    }

    private val StudyState.screen get() = state.value.screen

    @Test fun `home shows the first name and term-1 progress per subject`() = runBlocking {
        val s = StudyState(fake, this)
        s.start().join()
        val home = s.screen as Screen.Home
        assertEquals("Tolu", home.firstName)
        assertEquals(listOf("MTH" to Quiz.Progress(1, 3), "ENG" to Quiz.Progress(0, 2)), home.subjects.map { it.subject.code to it.progress })
    }

    @Test fun `a missing or refusing service shows the updating screen, and retry recovers`() = runBlocking {
        fake.failure = StudyUnavailable("not installed")
        val s = StudyState(fake, this)
        s.start().join()
        assertEquals(Screen.Unavailable, s.screen)
        fake.failure = null
        s.retryIfUnavailable()!!.join()
        assertTrue(s.screen is Screen.Home)
        assertNull(s.retryIfUnavailable())
    }

    @Test fun `a service older than version 1 shows the updating screen`() = runBlocking {
        fake.version = 0
        val s = StudyState(fake, this)
        s.start().join()
        assertEquals(Screen.Unavailable, s.screen)
        assertFalse("profile" in fake.calls)
    }

    @Test fun `a failure inside a topic shows the updating screen`() = runBlocking {
        val s = atTopic()
        s.startTest()
        repeat(10) { i -> s.goToTestQuestion(i); s.answerTest("A") }
        fake.failure = StudyUnavailable("died")
        s.submitTest()!!.join()
        assertEquals(Screen.Unavailable, s.screen)
    }

    @Test fun `subject lists term-1 topics by week, and a topic opens its notes with a session`() = runBlocking {
        val s = atTopic()
        val notes = s.screen as Screen.Notes
        assertEquals("mth-1-2", notes.topic.id)
        assertEquals("session-1", notes.sessionId)
        assertTrue(s.back())
        kotlinx.coroutines.yield()
        val subject = s.screen as Screen.Subject
        assertEquals(listOf(1, 2, 3), subject.weeks.map { it.first })
    }

    @Test fun `objective practice shows the service's feedback before moving on`() = runBlocking {
        val s = atTopic()
        s.startPractice()
        s.nextQuestion()
        assertEquals(0, (s.screen as Screen.Practice).index, "cannot skip an unanswered question")
        s.choose("B")!!.join()
        val p = s.screen as Screen.Practice
        assertEquals("B", p.chosen)
        assertFalse(p.feedback!!.correct)
        assertEquals("C", p.feedback!!.answer)
        assertEquals("7 is in the hundreds column, so it is worth 700.", p.feedback!!.explanation)
        assertTrue("recordAttempt:session-1:mth-1-2-p1:B" in fake.calls)
        assertNull(s.choose("C"), "one answer per question")
        s.nextQuestion()
        val next = s.screen as Screen.Practice
        assertEquals(1, next.index)
        assertNull(next.feedback)
        assertNull(next.chosen)
        s.choose("B")!!.join()
        assertTrue((s.screen as Screen.Practice).feedback!!.correct)
    }

    @Test fun `theory practice is self-checked with show answer, then practice finishes`() = runBlocking {
        val s = atTopic()
        s.startPractice()
        s.choose("C")!!.join(); s.nextQuestion()
        s.choose("B")!!.join(); s.nextQuestion()
        assertNull(s.choose("A"), "theory has no options")
        s.typeTheory("two million")
        s.nextQuestion()
        assertEquals(2, (s.screen as Screen.Practice).index)
        s.revealAnswer()
        val p = s.screen as Screen.Practice
        assertTrue(p.revealed)
        assertEquals("two million", p.theoryText)
        s.nextQuestion()
        assertTrue((s.screen as Screen.Practice).done)
    }

    @Test fun `the test cannot be submitted until all 10 questions are answered`() = runBlocking {
        val s = atTopic()
        s.startTest()
        for (i in 0 until 9) {
            s.goToTestQuestion(i)
            s.answerTest(fake.testKey[i])
        }
        assertFalse((s.screen as Screen.Test).canSubmit)
        assertNull(s.submitTest())
        assertNull(fake.submitted)
        s.goToTestQuestion(9)
        s.answerTest("A")
        s.answerTest(fake.testKey[9])
        assertTrue((s.screen as Screen.Test).canSubmit)
        s.submitTest()!!.join()
        assertEquals(fake.testKey, fake.submitted!!.map { it.chosen })
        assertEquals((1..10).map { "mth-1-2-t$it" }, fake.submitted!!.map { it.questionId })
        val r = s.screen as Screen.Result
        assertEquals(SubmitTestResponse(100, true, 12), r.result)
        assertEquals("You scored 100% — topic learnt! +12 minutes of fun time", r.message)
    }

    @Test fun `a failed test offers the practice again in a new session`() = runBlocking {
        val s = atTopic()
        s.startTest()
        repeat(10) { i -> s.goToTestQuestion(i); s.answerTest("D") }
        s.submitTest()!!.join()
        val r = s.screen as Screen.Result
        assertEquals("Not yet — 20%. Try the practice again.", r.message)
        s.retryPractice()!!.join()
        val p = s.screen as Screen.Practice
        assertEquals(0, p.index)
        assertEquals("session-2", p.sessionId)
    }

    @Test fun `result messages`() {
        assertEquals("You scored 80% — topic learnt! +12 minutes of fun time", Quiz.resultMessage(SubmitTestResponse(80, true, 12)))
        assertEquals("You scored 60% — topic learnt! +1 minute of fun time", Quiz.resultMessage(SubmitTestResponse(60, true, 1)))
        assertEquals("You scored 90% — topic learnt!", Quiz.resultMessage(SubmitTestResponse(90, true, 0)))
        assertEquals("Not yet — 50%. Try the practice again.", Quiz.resultMessage(SubmitTestResponse(50, false, 0)))
    }

    @Test fun `this looks wrong sends a note for the page or the question`() = runBlocking {
        val s = atTopic()
        assertNull(s.reportProblem(null, "   "))
        s.reportProblem(null, " typo in table ")!!.join()
        s.startPractice()
        s.reportProblem("mth-1-2-p1", "answer looks wrong")!!.join()
        assertEquals(listOf(Triple("mth-1-2", null, "typo in table"), Triple("mth-1-2", "mth-1-2-p1", "answer looks wrong")), fake.reports)
        assertEquals(StudyState.REPORT_SENT, s.state.value.message)
        assertTrue(s.screen is Screen.Practice, "a report never leaves the screen")
    }

    @Test fun `a blocked Novrin Study says the parent switched it off, and retry recovers`() = runBlocking {
        fake.failure = StudyUnavailable("blocked", code = StudyError.BLOCKED)
        val s = StudyState(fake, this)
        s.start().join()
        assertEquals(Screen.Blocked, s.screen)
        fake.failure = null
        s.retryIfUnavailable()!!.join()
        assertTrue(s.screen is Screen.Home)
    }

    @Test fun `a fourth test try today goes back to practice with a calm message`() = runBlocking {
        val s = atTopic()
        s.startTest()
        repeat(10) { i -> s.goToTestQuestion(i); s.answerTest("A") }
        fake.failure = StudyUnavailable("submitTest refused", code = StudyError.TRY_TOMORROW)
        s.submitTest()!!.join()
        val practice = s.screen as Screen.Practice
        assertEquals("session-1", practice.sessionId)
        assertEquals("You have tried this test 3 times today. Practise again and try tomorrow.", s.state.value.message)
    }
}
