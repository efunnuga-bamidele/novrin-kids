package org.novrin.study.data

import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerializationException
import org.novrin.study.contract.NoArgs
import org.novrin.study.contract.ProfileResponse
import org.novrin.study.contract.RecordAttemptResponse
import org.novrin.study.contract.StudyContract
import org.novrin.study.contract.SubmitTestResponse
import org.novrin.study.contract.TestAnswer
import org.novrin.study.contract.TopicResponse
import org.novrin.study.contract.TopicSummary

/**
 * Novrin Kids is missing, too old, or refused or failed a call. The child sees "Please wait, Novrin is updating", unless
 * [code] is one of [org.novrin.study.contract.StudyError] (the refusal reason), which has its own calm message.
 */
class StudyUnavailable(reason: String, cause: Throwable? = null, val code: String? = null) : Exception(reason, cause)

/** The study calls of the contract (contract/StudyContract.kt). Every call throws [StudyUnavailable] on failure. */
interface StudyClient {
    suspend fun apiVersion(): Int
    suspend fun profile(): ProfileResponse
    suspend fun topics(subjectCode: String): List<TopicSummary>
    suspend fun topic(topicId: String): TopicResponse
    suspend fun startSession(topicId: String): String
    suspend fun recordAttempt(sessionId: String, questionId: String, chosen: String): RecordAttemptResponse
    suspend fun submitTest(sessionId: String, answers: List<TestAnswer>): SubmitTestResponse
    suspend fun reportProblem(topicId: String, questionId: String?, note: String)
}

/** Encoding requests and reading replies, apart from the Android transport so it can be tested on the JVM. */
object StudyWire {
    val NO_ARGS: String = StudyContract.json.encodeToString(NoArgs.serializer(), NoArgs())

    fun <T> encode(serializer: KSerializer<T>, request: T): String = StudyContract.json.encodeToString(serializer, request)

    /** A reply's [json] or [error] (the two reply keys) as the response, or [StudyUnavailable]. */
    fun <T> decode(op: String, serializer: KSerializer<T>, json: String?, error: String?): T {
        if (error != null) throw StudyUnavailable("$op refused: $error", code = error)
        if (json == null) throw StudyUnavailable("$op: empty reply")
        return try {
            StudyContract.json.decodeFromString(serializer, json)
        } catch (e: SerializationException) {
            throw StudyUnavailable("$op: unreadable reply", e)
        } catch (e: IllegalArgumentException) {
            throw StudyUnavailable("$op: unreadable reply", e)
        }
    }
}
