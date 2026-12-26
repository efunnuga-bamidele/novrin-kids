package org.novrin.kids.study.contract

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * The Novrin Kids <-> Novrin Study contract, version 1 (docs/specs/STUDY_APP.md §6, docs/ADR/0001).
 *
 * This file is the whole wire format. It uses only kotlinx.serialization, so Novrin Kids can copy it verbatim
 * (keeping the package name, so both sides read the same file).
 *
 * **Transport.** Novrin Kids exports a bound service for the intent action [ACTION] in package [PACKAGE], guarded by
 * [PERMISSION] (`protectionLevel="signature"`, declared by Novrin Kids). Binding returns a `android.os.Messenger`
 * binder; there is no AIDL.
 *
 * - **Request:** a `Message` with `what` = [WHAT_REQUEST], `arg1` = a request id chosen by Novrin Study, `replyTo` =
 *   Novrin Study's reply `Messenger`, and a data `Bundle` holding two strings: [KEY_OP] (one of [Op]) and [KEY_JSON]
 *   (the request below, encoded with [json]; `{}` for calls without arguments).
 * - **Reply:** a `Message` with `what` = [WHAT_REPLY], the same `arg1`, and a data `Bundle` holding either [KEY_JSON]
 *   (the response below) or [KEY_ERROR] (a short reason the call was refused). The reasons in [StudyError] get their
 *   own calm message; any other reason is for logs only, and the child sees "Please wait, Novrin is updating".
 *
 * **Who decides what.** Novrin Kids only serves topics the parent approved. It holds the topic-test answers and does
 * all grading, session timing and earned-minute arithmetic (SHARED_RULES §2); Novrin Study only shows results.
 *
 * **Versions.** [API_VERSION] goes up only for changes an older side cannot read. New optional fields with defaults
 * may be added within a version; both sides ignore unknown fields ([json]).
 */
object StudyContract {
    const val API_VERSION = 1

    const val ACTION = "org.novrin.kids.STUDY"
    const val PACKAGE = "org.novrin.kids"
    const val PERMISSION = "org.novrin.kids.permission.STUDY"

    const val WHAT_REQUEST = 1
    const val WHAT_REPLY = 2

    const val KEY_OP = "op"
    const val KEY_JSON = "json"
    const val KEY_ERROR = "error"

    /** The encoding both sides use: unknown fields are ignored and defaults are written out. */
    val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = true
    }
}

/** The [StudyContract.KEY_ERROR] reasons Novrin Study shows the child (docs/specs/STUDY_APP.md 6.1). */
object StudyError {
    /** `submitTest`: this topic's test was already submitted 3 times today. */
    const val TRY_TOMORROW = "try_tomorrow"
    /** Every call: the parent BLOCKED Novrin Study, so nothing is served or credited. */
    const val BLOCKED = "blocked"
}

/** The calls, by their [StudyContract.KEY_OP] name. Each lists its request and response class. */
object Op {
    /** [NoArgs] -> [ApiVersionResponse]. */
    const val API_VERSION = "apiVersion"
    /** [NoArgs] -> [ProfileResponse]. */
    const val PROFILE = "profile"
    /** [TopicsRequest] -> [TopicsResponse]. */
    const val TOPICS = "topics"
    /** [TopicRequest] -> [TopicResponse]. */
    const val TOPIC = "topic"
    /** [StartSessionRequest] -> [StartSessionResponse]. */
    const val START_SESSION = "startSession"
    /** [RecordAttemptRequest] -> [RecordAttemptResponse]. */
    const val RECORD_ATTEMPT = "recordAttempt"
    /** [SubmitTestRequest] -> [SubmitTestResponse]. */
    const val SUBMIT_TEST = "submitTest"
    /** [ReportProblemRequest] -> [ReportProblemResponse]. */
    const val REPORT_PROBLEM = "reportProblem"

    val ALL = listOf(API_VERSION, PROFILE, TOPICS, TOPIC, START_SESSION, RECORD_ATTEMPT, SUBMIT_TEST, REPORT_PROBLEM)
}

/** The request of calls that take no arguments (`{}` on the wire). */
@Serializable
class NoArgs {
    override fun equals(other: Any?) = other is NoArgs
    override fun hashCode() = 0
}

/** `apiVersion()`: the contract version the service speaks. Novrin Study needs at least 1. */
@Serializable
data class ApiVersionResponse(val version: Int)

/** A subject the child studies: its code in the curriculum (e.g. "MTH") and its display name ("Mathematics"). */
@Serializable
data class SubjectRef(val code: String, val name: String)

/**
 * `profile()`: the child using this phone.
 *
 * @property firstName first name only, never the full name.
 * @property classLevel "JSS1", "JSS2" or "JSS3".
 * @property subjects the subjects the parent chose for the child, in display order.
 * @property term1Start the first day of term 1, ISO date ("2026-09-14").
 */
@Serializable
data class ProfileResponse(
    val firstName: String,
    val classLevel: String,
    val subjects: List<SubjectRef>,
    val term1Start: String,
)

/** `topics(subjectCode)`. */
@Serializable
data class TopicsRequest(val subjectCode: String)

/**
 * One approved topic of the child's class.
 *
 * @property ord the topic's order within its week (English has two a week).
 * @property mastered true once a topic test scored at least the pass mark.
 * @property bestScore best topic-test score in percent (0-100), or null if never taken.
 */
@Serializable
data class TopicSummary(
    val id: String,
    val term: Int,
    val week: Int,
    val ord: Int,
    val title: String,
    val mastered: Boolean,
    val bestScore: Int? = null,
)

/** `topics(subjectCode)`: the approved topics of that subject for the child's class, any order. */
@Serializable
data class TopicsResponse(val topics: List<TopicSummary>)

/** `topic(topicId)`. */
@Serializable
data class TopicRequest(val topicId: String)

/** A lesson page: [body] is markdown (headings, lists, tables, bold/italic, fenced code). Shown in [ord] order. */
@Serializable
data class Lesson(val id: String, val ord: Int, val title: String, val body: String)

/** Question kinds. */
object Kind {
    /** Four options; the answer is a letter "A"-"D" (the option at index 0-3). */
    const val OBJECTIVE = "objective"
    /** Free text; [PracticeQuestion.answer] is a model answer the child compares with their own. */
    const val THEORY = "theory"
}

/**
 * A practice question, with its answer and explanation (practice is for learning, not marks).
 *
 * @property kind [Kind.OBJECTIVE] or [Kind.THEORY].
 * @property options for objective questions, exactly four, shown as written; empty for theory.
 * @property answer the correct letter "A"-"D" for objective questions; the model answer for theory.
 */
@Serializable
data class PracticeQuestion(
    val id: String,
    val kind: String,
    val body: String,
    val options: List<String> = emptyList(),
    val answer: String,
    val explanation: String,
)

/** A topic-test question **without its answer**: always objective, four options. */
@Serializable
data class TestQuestion(val id: String, val body: String, val options: List<String>)

/**
 * `topic(topicId)`: an approved topic's lessons, practice questions and topic test (10 questions).
 */
@Serializable
data class TopicResponse(
    val id: String,
    val subjectCode: String,
    val term: Int,
    val week: Int,
    val title: String,
    val lessons: List<Lesson>,
    val practice: List<PracticeQuestion>,
    val test: List<TestQuestion>,
)

/** `startSession(topicId)`: the service notes the start time itself. */
@Serializable
data class StartSessionRequest(val topicId: String)

@Serializable
data class StartSessionResponse(val sessionId: String)

/** `recordAttempt(sessionId, questionId, chosen)`: a practice answer; [chosen] is the letter "A"-"D". */
@Serializable
data class RecordAttemptRequest(val sessionId: String, val questionId: String, val chosen: String)

/** Whether the practice answer was right, the right letter, and why. The service queues an `attempt` row. */
@Serializable
data class RecordAttemptResponse(val correct: Boolean, val answer: String, val explanation: String)

/** One topic-test answer: the question and the chosen letter "A"-"D". */
@Serializable
data class TestAnswer(val questionId: String, val chosen: String)

/** `submitTest(sessionId, answers)`: all ten answers at once. */
@Serializable
data class SubmitTestRequest(val sessionId: String, val answers: List<TestAnswer>)

/**
 * The service's grading of a topic test.
 *
 * @property score percent, 0-100.
 * @property mastered true when [score] reached the pass mark (60%).
 * @property earnedMinutes fun-time minutes added on this phone (0 when not mastered).
 */
@Serializable
data class SubmitTestResponse(val score: Int, val mastered: Boolean, val earnedMinutes: Int)

/** `reportProblem(topicId, questionId?, note)`: "This looks wrong"; [questionId] is null for a lesson page. */
@Serializable
data class ReportProblemRequest(val topicId: String, val questionId: String? = null, val note: String)

/** The report was queued for the parent (a `request` of kind `content_report`). */
@Serializable
data class ReportProblemResponse(val queued: Boolean)
