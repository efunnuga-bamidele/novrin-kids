package org.novrin.study.ui

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.novrin.study.contract.Kind
import org.novrin.study.contract.PracticeQuestion
import org.novrin.study.contract.RecordAttemptResponse
import org.novrin.study.contract.StudyContract
import org.novrin.study.contract.StudyError
import org.novrin.study.contract.SubjectRef
import org.novrin.study.contract.SubmitTestResponse
import org.novrin.study.contract.TestAnswer
import org.novrin.study.contract.TestQuestion
import org.novrin.study.contract.TopicResponse
import org.novrin.study.contract.TopicSummary
import org.novrin.study.data.StudyClient
import org.novrin.study.data.StudyUnavailable
import org.novrin.study.domain.Quiz

/**
 * The child's path (docs/specs/STUDY_APP.md §2): Home -> Subject -> Topic notes -> Practice -> Topic test -> Result.
 * Any failure of Novrin Kids shows [Screen.Unavailable] ("Please wait, Novrin is updating"), never a crash; a parent's
 * block shows [Screen.Blocked].
 */
class StudyState(private val client: StudyClient, private val scope: CoroutineScope) {
    data class SubjectLine(val subject: SubjectRef, val progress: Quiz.Progress)

    sealed interface Screen {
        data object Loading : Screen
        data object Unavailable : Screen
        /** The parent switched Novrin Study off ([StudyError.BLOCKED]). */
        data object Blocked : Screen
        data class Home(val firstName: String, val subjects: List<SubjectLine>) : Screen
        data class Subject(val subject: SubjectRef, val weeks: List<Pair<Int, List<TopicSummary>>>) : Screen

        /** The screens inside one topic, with the session Novrin Kids started for it. */
        sealed interface InTopic : Screen {
            val subject: SubjectRef
            val topic: TopicResponse
            val sessionId: String
        }

        data class Notes(override val subject: SubjectRef, override val topic: TopicResponse, override val sessionId: String) : InTopic

        /**
         * One practice question at a time; [index] equal to the number of questions means practice is finished.
         * [feedback] is Novrin Kids' verdict on an objective answer; theory questions are self-checked ([revealed]).
         */
        data class Practice(
            override val subject: SubjectRef,
            override val topic: TopicResponse,
            override val sessionId: String,
            val index: Int = 0,
            val chosen: String? = null,
            val checking: Boolean = false,
            val feedback: RecordAttemptResponse? = null,
            val theoryText: String = "",
            val revealed: Boolean = false,
        ) : InTopic {
            val done get() = index >= topic.practice.size
            val question: PracticeQuestion? get() = topic.practice.getOrNull(index)
            /** Whether the child may move on: an objective answer has its feedback, or a theory answer is revealed. */
            val answered get() = when (question?.kind) {
                null -> true
                Kind.THEORY -> revealed
                else -> feedback != null
            }
        }

        /** The topic test: no feedback until all answers are submitted together. */
        data class Test(
            override val subject: SubjectRef,
            override val topic: TopicResponse,
            override val sessionId: String,
            val index: Int = 0,
            val answers: Map<String, String> = emptyMap(),
            val submitting: Boolean = false,
        ) : InTopic {
            val question: TestQuestion get() = topic.test[index]
            val answeredCount get() = topic.test.count { it.id in answers }
            val canSubmit get() = !submitting && topic.test.size == Quiz.TEST_LENGTH && answeredCount == Quiz.TEST_LENGTH
        }

        data class Result(
            override val subject: SubjectRef,
            override val topic: TopicResponse,
            override val sessionId: String,
            val result: SubmitTestResponse,
        ) : InTopic {
            val message get() = Quiz.resultMessage(result)
        }
    }

    data class State(val screen: Screen = Screen.Loading, val message: String? = null)

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()
    private var nav: Job? = null
    private var subjects: List<SubjectRef> = emptyList()

    private val screen get() = _state.value.screen

    private fun show(s: Screen) = _state.update { it.copy(screen = s) }

    /** Runs a load that replaces the screen; a newer one cancels it. Any failure shows [Screen.Unavailable] or [Screen.Blocked]. */
    private fun navigate(block: suspend () -> Unit): Job {
        nav?.cancel()
        return scope.launch { guard(block) }.also { nav = it }
    }

    private suspend fun guard(block: suspend () -> Unit) {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            show(if ((e as? StudyUnavailable)?.code == StudyError.BLOCKED) Screen.Blocked else Screen.Unavailable)
        }
    }

    /** Checks Novrin Kids' version, then shows Home with each subject's term-1 progress. Also "Try again". */
    fun start(): Job = navigate {
        show(Screen.Loading)
        if (client.apiVersion() < StudyContract.API_VERSION) {
            show(Screen.Unavailable)
            return@navigate
        }
        val profile = client.profile()
        subjects = profile.subjects
        val lines = profile.subjects.map { SubjectLine(it, Quiz.termProgress(client.topics(it.code))) }
        show(Screen.Home(profile.firstName, lines))
    }

    /** When the app comes back to the front: Novrin Kids may have finished updating, or the parent switched Study back on. */
    fun retryIfUnavailable(): Job? = if (screen == Screen.Unavailable || screen == Screen.Blocked) start() else null

    fun openSubject(code: String): Job = navigate {
        val subject = subjects.firstOrNull { it.code == code } ?: SubjectRef(code, code)
        show(Screen.Subject(subject, Quiz.byWeek(client.topics(code))))
    }

    /** Loads the topic and starts its session (Novrin Kids times it), then shows the notes. */
    fun openTopic(topicId: String): Job? {
        val subject = (screen as? Screen.Subject)?.subject ?: return null
        return navigate {
            val topic = client.topic(topicId)
            val session = client.startSession(topicId)
            show(Screen.Notes(subject, topic, session))
        }
    }

    fun openNotes() {
        val s = screen as? Screen.InTopic ?: return
        if (s is Screen.Practice) show(Screen.Notes(s.subject, s.topic, s.sessionId))
    }

    fun startPractice() {
        val s = screen as? Screen.InTopic ?: return
        show(Screen.Practice(s.subject, s.topic, s.sessionId))
    }

    /** An objective practice answer: Novrin Kids says whether it is right and why. Only one answer per question. */
    fun choose(letter: String): Job? {
        val p = screen as? Screen.Practice ?: return null
        val q = p.question ?: return null
        if (q.kind != Kind.OBJECTIVE || p.checking || p.feedback != null) return null
        show(p.copy(chosen = letter, checking = true))
        return scope.launch {
            guard {
                val verdict = client.recordAttempt(p.sessionId, q.id, letter)
                _state.update { st ->
                    val now = st.screen
                    if (now is Screen.Practice && now.sessionId == p.sessionId && now.index == p.index) {
                        st.copy(screen = now.copy(checking = false, feedback = verdict))
                    } else {
                        st
                    }
                }
            }
        }
    }

    fun typeTheory(text: String) {
        val p = screen as? Screen.Practice ?: return
        if (!p.revealed) show(p.copy(theoryText = text))
    }

    fun revealAnswer() {
        val p = screen as? Screen.Practice ?: return
        if (p.question?.kind == Kind.THEORY) show(p.copy(revealed = true))
    }

    fun nextQuestion() {
        val p = screen as? Screen.Practice ?: return
        if (p.done || !p.answered) return
        show(Screen.Practice(p.subject, p.topic, p.sessionId, index = p.index + 1))
    }

    fun startTest() {
        val s = screen as? Screen.InTopic ?: return
        if (s is Screen.Test || s is Screen.Result) return
        show(Screen.Test(s.subject, s.topic, s.sessionId))
    }

    fun answerTest(letter: String) {
        val t = screen as? Screen.Test ?: return
        if (t.submitting) return
        show(t.copy(answers = t.answers + (t.question.id to letter)))
    }

    fun goToTestQuestion(index: Int) {
        val t = screen as? Screen.Test ?: return
        if (index in t.topic.test.indices && !t.submitting) show(t.copy(index = index))
    }

    /** Sends all ten answers; Novrin Kids grades them and returns the score, mastery and earned minutes. */
    fun submitTest(): Job? {
        val t = screen as? Screen.Test ?: return null
        if (!t.canSubmit) return null
        show(t.copy(submitting = true))
        val answers = t.topic.test.map { TestAnswer(it.id, t.answers.getValue(it.id)) }
        return navigate {
            val result = try {
                client.submitTest(t.sessionId, answers)
            } catch (e: StudyUnavailable) {
                if (e.code != StudyError.TRY_TOMORROW) throw e
                // Three tries today: back to practice (same session), with a calm note.
                show(Screen.Practice(t.subject, t.topic, t.sessionId))
                _state.update { it.copy(message = TRY_TOMORROW) }
                return@navigate
            }
            show(Screen.Result(t.subject, t.topic, t.sessionId, result))
        }
    }

    /** "Try the practice again": a new session, since the last one ended with the test. */
    fun retryPractice(): Job? {
        val r = screen as? Screen.Result ?: return null
        return navigate {
            val session = client.startSession(r.topic.id)
            show(Screen.Practice(r.subject, r.topic, session))
        }
    }

    /** "This looks wrong": a short note to the parent about a lesson page ([questionId] null) or a question. */
    fun reportProblem(questionId: String?, note: String): Job? {
        val s = screen as? Screen.InTopic ?: return null
        val text = note.trim()
        if (text.isEmpty()) return null
        return scope.launch {
            val message = try {
                client.reportProblem(s.topic.id, questionId, text)
                REPORT_SENT
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                REPORT_FAILED
            }
            _state.update { it.copy(message = message) }
        }
    }

    fun clearMessage() = _state.update { it.copy(message = null) }

    /** Back: topic screens go to their subject, a subject to Home. Returns false where the app should close. */
    fun back(): Boolean {
        when (val s = screen) {
            is Screen.InTopic -> openSubject(s.subject.code)
            is Screen.Subject -> start()
            else -> return false
        }
        return true
    }

    companion object {
        const val REPORT_SENT = "Thank you. Your parent will look at it."
        const val REPORT_FAILED = "Could not send it now. Please try again later."
        const val TRY_TOMORROW = "You have tried this test 3 times today. Practise again and try tomorrow."
        const val BLOCKED = "Study is switched off by your parent."
    }
}
