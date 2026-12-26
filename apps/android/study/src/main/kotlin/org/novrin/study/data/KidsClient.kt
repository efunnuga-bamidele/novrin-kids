package org.novrin.study.data

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.RemoteException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.KSerializer
import org.novrin.study.contract.ApiVersionResponse
import org.novrin.study.contract.Op
import org.novrin.study.contract.ProfileResponse
import org.novrin.study.contract.RecordAttemptRequest
import org.novrin.study.contract.RecordAttemptResponse
import org.novrin.study.contract.ReportProblemRequest
import org.novrin.study.contract.ReportProblemResponse
import org.novrin.study.contract.StartSessionRequest
import org.novrin.study.contract.StartSessionResponse
import org.novrin.study.contract.StudyContract
import org.novrin.study.contract.SubmitTestRequest
import org.novrin.study.contract.SubmitTestResponse
import org.novrin.study.contract.TestAnswer
import org.novrin.study.contract.TopicRequest
import org.novrin.study.contract.TopicResponse
import org.novrin.study.contract.TopicSummary
import org.novrin.study.contract.TopicsRequest
import org.novrin.study.contract.TopicsResponse
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * The study service of Novrin Kids over a `Messenger` (contract/StudyContract.kt). Binds on the first call and stays
 * bound until [close]. A missing service, a refused permission, a dead binder or a slow reply is [StudyUnavailable].
 */
class KidsClient(context: Context, private val timeoutMs: Long = 15_000) : StudyClient {
    private class Reply(val json: String?, val error: String?)

    private val context = context.applicationContext
    private val lock = Mutex()
    @Volatile private var service: Messenger? = null
    private var connection: ServiceConnection? = null
    private val pending = ConcurrentHashMap<Int, CompletableDeferred<Reply>>()
    private val nextId = AtomicInteger(1)
    private val replies = Messenger(Handler(Looper.getMainLooper()) { msg ->
        if (msg.what == StudyContract.WHAT_REPLY) {
            val data = msg.data
            pending.remove(msg.arg1)?.complete(Reply(data.getString(StudyContract.KEY_JSON), data.getString(StudyContract.KEY_ERROR)))
        }
        true
    })

    override suspend fun apiVersion() = call(Op.API_VERSION, StudyWire.NO_ARGS, ApiVersionResponse.serializer()).version
    override suspend fun profile() = call(Op.PROFILE, StudyWire.NO_ARGS, ProfileResponse.serializer())
    override suspend fun topics(subjectCode: String): List<TopicSummary> =
        call(Op.TOPICS, StudyWire.encode(TopicsRequest.serializer(), TopicsRequest(subjectCode)), TopicsResponse.serializer()).topics
    override suspend fun topic(topicId: String): TopicResponse =
        call(Op.TOPIC, StudyWire.encode(TopicRequest.serializer(), TopicRequest(topicId)), TopicResponse.serializer())
    override suspend fun startSession(topicId: String): String =
        call(Op.START_SESSION, StudyWire.encode(StartSessionRequest.serializer(), StartSessionRequest(topicId)), StartSessionResponse.serializer()).sessionId
    override suspend fun recordAttempt(sessionId: String, questionId: String, chosen: String): RecordAttemptResponse = call(
        Op.RECORD_ATTEMPT, StudyWire.encode(RecordAttemptRequest.serializer(), RecordAttemptRequest(sessionId, questionId, chosen)),
        RecordAttemptResponse.serializer(),
    )
    override suspend fun submitTest(sessionId: String, answers: List<TestAnswer>): SubmitTestResponse = call(
        Op.SUBMIT_TEST, StudyWire.encode(SubmitTestRequest.serializer(), SubmitTestRequest(sessionId, answers)), SubmitTestResponse.serializer(),
    )
    override suspend fun reportProblem(topicId: String, questionId: String?, note: String) {
        call(
            Op.REPORT_PROBLEM, StudyWire.encode(ReportProblemRequest.serializer(), ReportProblemRequest(topicId, questionId, note)),
            ReportProblemResponse.serializer(),
        )
    }

    private suspend fun <T> call(op: String, json: String, serializer: KSerializer<T>): T {
        val target = connect()
        val id = nextId.getAndIncrement()
        val reply = CompletableDeferred<Reply>()
        pending[id] = reply
        try {
            val msg = Message.obtain(null, StudyContract.WHAT_REQUEST, id, 0).apply {
                data = Bundle().apply {
                    putString(StudyContract.KEY_OP, op)
                    putString(StudyContract.KEY_JSON, json)
                }
                replyTo = replies
            }
            try {
                target.send(msg)
            } catch (e: RemoteException) {
                disconnect()
                throw StudyUnavailable("$op: service died", e)
            }
            val r = withTimeoutOrNull(timeoutMs) { reply.await() } ?: throw StudyUnavailable("$op: no reply")
            return StudyWire.decode(op, serializer, r.json, r.error)
        } finally {
            pending.remove(id)
        }
    }

    private suspend fun connect(): Messenger {
        lock.withLock {
            service?.let { return it }
            try {
                return withTimeout(timeoutMs) { bind() }
            } catch (e: TimeoutCancellationException) {
                disconnect()
                throw StudyUnavailable("service did not connect", e)
            }
        }
    }

    private suspend fun bind(): Messenger = suspendCancellableCoroutine { cont ->
        val conn = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName, binder: IBinder) {
                val m = Messenger(binder)
                service = m
                if (cont.isActive) cont.resume(m)
            }
            override fun onServiceDisconnected(name: ComponentName) {
                service = null
            }
            override fun onBindingDied(name: ComponentName) {
                disconnect()
            }
            override fun onNullBinding(name: ComponentName) {
                disconnect()
                if (cont.isActive) cont.resumeWithException(StudyUnavailable("service returned no binder"))
            }
        }
        val intent = Intent(StudyContract.ACTION).setPackage(StudyContract.PACKAGE)
        val bound = try {
            context.bindService(intent, conn, Context.BIND_AUTO_CREATE)
        } catch (e: SecurityException) {
            false
        }
        if (bound) {
            connection = conn
        } else {
            try {
                context.unbindService(conn)
            } catch (_: IllegalArgumentException) {
            }
            cont.resumeWithException(StudyUnavailable("Novrin Kids study service not found or not allowed"))
        }
    }

    private fun disconnect() {
        service = null
        connection?.let {
            try {
                context.unbindService(it)
            } catch (_: IllegalArgumentException) {
            }
        }
        connection = null
        for (id in pending.keys.toList()) pending.remove(id)?.complete(Reply(null, "disconnected"))
    }

    fun close() = disconnect()
}
