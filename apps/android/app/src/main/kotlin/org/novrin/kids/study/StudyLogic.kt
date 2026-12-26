package org.novrin.kids.study

import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import org.novrin.kids.rules.AppCategory
import org.novrin.kids.rules.GradeStatus
import org.novrin.kids.rules.Rewards
import org.novrin.kids.rules.Schedules
import org.novrin.kids.rules.StudyGrading
import org.novrin.kids.study.contract.ApiVersionResponse
import org.novrin.kids.study.contract.Kind
import org.novrin.kids.study.contract.Lesson
import org.novrin.kids.study.contract.NoArgs
import org.novrin.kids.study.contract.Op
import org.novrin.kids.study.contract.PracticeQuestion
import org.novrin.kids.study.contract.ProfileResponse
import org.novrin.kids.study.contract.RecordAttemptRequest
import org.novrin.kids.study.contract.RecordAttemptResponse
import org.novrin.kids.study.contract.ReportProblemRequest
import org.novrin.kids.study.contract.ReportProblemResponse
import org.novrin.kids.study.contract.StartSessionRequest
import org.novrin.kids.study.contract.StartSessionResponse
import org.novrin.kids.study.contract.StudyContract
import org.novrin.kids.study.contract.StudyError
import org.novrin.kids.study.contract.SubjectRef
import org.novrin.kids.study.contract.SubmitTestRequest
import org.novrin.kids.study.contract.SubmitTestResponse
import org.novrin.kids.study.contract.TestQuestion
import org.novrin.kids.study.contract.TopicRequest
import org.novrin.kids.study.contract.TopicResponse
import org.novrin.kids.study.contract.TopicSummary
import org.novrin.kids.study.contract.TopicsRequest
import org.novrin.kids.study.contract.TopicsResponse
import org.novrin.kids.data.DataDecisions
import org.novrin.kids.policy.NovrinStudyTrust
import org.novrin.kids.store.Settings
import org.novrin.kids.sync.Clock
import java.io.IOException
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.UUID

/** A call [StudyLogic] refused; [message] is the short reason sent back as [StudyContract.KEY_ERROR]. */
class StudyRefused(message: String) : Exception(message)

/** One reply: exactly one of [json] and [error] is set. */
data class StudyReply(val json: String?, val error: String?)

/**
 * The calls of the Novrin Study contract (docs/specs/STUDY_APP.md §6), without Android: the service hands each request
 * here. All grading, session timing and earned-minute arithmetic happen here (SHARED_RULES §2.1); Novrin Study only
 * shows results.
 *
 * Sessions live in memory: a session whose process died is simply gone, and its test can no longer be submitted. A
 * session older than [SESSION_MAX_MS] is dropped, and starting one closes any other. Earning follows STUDY_APP.md 6.1;
 * the per-day passes and submits, the paid mastery bonuses and `last_credit_end` are kept in [settings].
 */
class StudyLogic(
    private val cache: StudyCache,
    private val settings: Settings,
    private val clock: Clock,
    /** Records to upload: (PostgREST path, body). A path under `/rest/v1/rpc/` is a function call. Called once per record. */
    private val enqueue: (path: String, body: JsonObject) -> Unit,
    /** The child's earn rate from the cached rules (SHARED_RULES §2). */
    private val earnRate: () -> Double,
    /** Adds earned minutes to today's fun time on this phone, re-applying the schedule. */
    private val credit: (minutes: Int) -> Unit,
    private val childId: () -> String?,
    private val deviceId: () -> String?,
    /** Whether the parent set Novrin Study to BLOCKED: then every call is refused with [StudyError.BLOCKED]. */
    private val blocked: () -> Boolean,
    private val newId: () -> String = { UUID.randomUUID().toString() },
) {
    /** [testIds]: the topic test's question ids as served when the session started; the submit is graded on these. */
    private class Session(val topicId: String, val startedAt: Instant, val testIds: List<String>) {
        var submitted = false
        var practiced = false
    }

    private val sessions = HashMap<String, Session>()

    /** Answers one request. Never throws: a refusal or bad input becomes [StudyReply.error]. */
    @Synchronized
    fun handle(op: String?, json: String?): StudyReply = try {
        if (blocked()) throw StudyRefused(StudyError.BLOCKED)
        StudyReply(dispatch(op, json ?: "{}"), null)
    } catch (e: StudyRefused) {
        StudyReply(null, e.message)
    } catch (e: SerializationException) {
        StudyReply(null, "bad request")
    } catch (e: IllegalArgumentException) {
        StudyReply(null, "bad request")
    }

    private fun dispatch(op: String?, json: String): String = when (op) {
        Op.API_VERSION -> { decode(NoArgs.serializer(), json); encode(ApiVersionResponse.serializer(), ApiVersionResponse(StudyContract.API_VERSION)) }
        Op.PROFILE -> { decode(NoArgs.serializer(), json); encode(ProfileResponse.serializer(), profile()) }
        Op.TOPICS -> encode(TopicsResponse.serializer(), topics(decode(TopicsRequest.serializer(), json)))
        Op.TOPIC -> encode(TopicResponse.serializer(), topic(decode(TopicRequest.serializer(), json).topicId))
        Op.START_SESSION -> encode(StartSessionResponse.serializer(), startSession(decode(StartSessionRequest.serializer(), json)))
        Op.RECORD_ATTEMPT -> encode(RecordAttemptResponse.serializer(), recordAttempt(decode(RecordAttemptRequest.serializer(), json)))
        Op.SUBMIT_TEST -> encode(SubmitTestResponse.serializer(), submitTest(decode(SubmitTestRequest.serializer(), json)))
        Op.REPORT_PROBLEM -> encode(ReportProblemResponse.serializer(), reportProblem(decode(ReportProblemRequest.serializer(), json)))
        else -> throw StudyRefused("unknown op")
    }

    private fun content(): StudyContent = cache.load()?.takeIf { it.enrolmentId != null } ?: throw StudyRefused("no content yet")

    private fun profile(): ProfileResponse {
        val c = content()
        return ProfileResponse(c.firstName, c.classLevel, c.subjects.map { SubjectRef(it.text("code") ?: "", it.text("name") ?: "") }, c.term1Start ?: "")
    }

    private fun topics(req: TopicsRequest): TopicsResponse {
        val c = content()
        val subjectId = c.subjects.firstOrNull { it.text("code") == req.subjectCode }?.text("id") ?: throw StudyRefused("unknown subject")
        val progress = c.progress.associateBy { it.text("topic_id") }
        return TopicsResponse(c.topics.filter { it.text("subject_id") == subjectId }.map { t ->
            val p = progress[t.text("id")]
            TopicSummary(t.text("id") ?: "", t.int("term") ?: 0, t.int("week") ?: 0, t.int("ord") ?: 1, t.text("title") ?: "",
                mastered = p?.text("mastered_at") != null, bestScore = p?.int("best_score"))
        })
    }

    private fun findTopic(c: StudyContent, topicId: String): JsonObject =
        c.topics.firstOrNull { it.text("id") == topicId } ?: throw StudyRefused("unknown topic")

    private fun questions(c: StudyContent, topicId: String, test: Boolean) =
        c.questions.filter { it.text("topic_id") == topicId && (it.bool("is_topic_test") == true) == test }

    /** Never includes a topic-test answer or explanation. */
    private fun topic(topicId: String): TopicResponse {
        val c = content()
        val t = findTopic(c, topicId)
        val code = c.subjects.firstOrNull { it.text("id") == t.text("subject_id") }?.text("code") ?: ""
        return TopicResponse(
            id = topicId, subjectCode = code, term = t.int("term") ?: 0, week = t.int("week") ?: 0, title = t.text("title") ?: "",
            lessons = c.lessons.filter { it.text("topic_id") == topicId }.sortedBy { it.int("ord") ?: 0 }
                .map { Lesson(it.text("id") ?: "", it.int("ord") ?: 0, it.text("title") ?: "", it.text("body") ?: "") },
            practice = questions(c, topicId, test = false).map { q ->
                val kind = q.text("kind") ?: Kind.OBJECTIVE
                PracticeQuestion(q.text("id") ?: "", kind, q.text("body") ?: "",
                    if (kind == Kind.OBJECTIVE) q["options"].strings() else emptyList(), q.text("answer") ?: "", q.text("explanation") ?: "")
            },
            test = questions(c, topicId, test = true).map { q -> TestQuestion(q.text("id") ?: "", q.text("body") ?: "", q["options"].strings()) },
        )
    }

    private fun startSession(req: StartSessionRequest): StartSessionResponse {
        val c = content()
        findTopic(c, req.topicId)
        // One open session per child (STUDY_APP.md 6.1): the others close and earn nothing.
        sessions.clear()
        val id = newId()
        // The test is pinned to the questions served now, so a cache refresh before the submit cannot change it.
        sessions[id] = Session(req.topicId, now(), questions(c, req.topicId, test = true).mapNotNull { it.text("id") })
        return StartSessionResponse(id)
    }

    private fun session(id: String): Session {
        pruneSessions()
        return sessions[id] ?: throw StudyRefused("unknown session")
    }

    /** Drops sessions started more than [SESSION_MAX_MS] ago. */
    private fun pruneSessions() {
        val cutoff = now().minusMillis(SESSION_MAX_MS)
        sessions.values.removeAll { it.startedAt.isBefore(cutoff) }
    }

    private fun recordAttempt(req: RecordAttemptRequest): RecordAttemptResponse {
        val s = session(req.sessionId)
        val c = content()
        val q = questions(c, s.topicId, test = false).firstOrNull { it.text("id") == req.questionId } ?: throw StudyRefused("unknown question")
        if (q.text("kind") != Kind.OBJECTIVE) throw StudyRefused("not an objective question")
        val answer = q.text("answer") ?: ""
        val correct = req.chosen.trim().uppercase() == answer.trim().uppercase()
        enqueue(ATTEMPT, attemptRow(c, req.questionId, correct))
        s.practiced = true
        return RecordAttemptResponse(correct, answer, q.text("explanation") ?: "")
    }

    private fun submitTest(req: SubmitTestRequest): SubmitTestResponse {
        val s = session(req.sessionId)
        if (s.submitted) throw StudyRefused("test already submitted")
        val c = content()
        val submittedAt = now()
        val today = submittedAt.atZone(DataDecisions.LAGOS).toLocalDate()
        // STUDY_APP.md 6.1: at most MAX_SUBMITS_PER_DAY per topic, so the score cannot find the answer key by trial.
        if (settings.studySubmits(today, s.topicId) >= MAX_SUBMITS_PER_DAY) throw StudyRefused(StudyError.TRY_TOMORROW)
        // Graded on the questions pinned at startSession; one gone from the cache since cannot be graded.
        val byId = c.questions.associateBy { it.text("id") }
        val test = s.testIds.map { byId[it] ?: throw StudyRefused("unknown question") }
        val chosen = req.answers.associate { it.questionId to it.chosen }
        val ids = test.map { it.text("id") }
        if (chosen.keys.any { it !in ids }) throw StudyRefused("bad answers")
        // No time is credited twice: active time runs from the later of the start and last_credit_end. A last_credit_end
        // after now (the clock went back) counts as now, so that time is not credited again.
        val creditFrom = maxOf(s.startedAt, Instant.ofEpochMilli(minOf(settings.studyLastCreditEnd, submittedAt.toEpochMilli())))
        val rate = earnRate().let { if (it.isNaN()) 0.0 else it.coerceIn(0.0, MAX_EARN_RATE) }
        val grade = StudyGrading.gradeTopicTest(test.map { it.text("answer") ?: "" }, ids.map { chosen[it] }, creditFrom, submittedAt, rate)
        if (grade.status != GradeStatus.OK) throw StudyRefused("bad answers")
        val score = grade.score!!
        val mastered = grade.mastered!!
        val active = grade.activeMinutes!!
        // STUDY_APP.md 6.1: only the first pass of a topic in a day earns, only from a session with a practice answer or
        // two minutes of notes, and the mastery bonus is paid once ever (not when the server already had it mastered).
        val firstPassToday = mastered && s.topicId !in settings.studyPassedTopics(today)
        val engaged = s.practiced || submittedAt.toEpochMilli() - s.startedAt.toEpochMilli() >= MIN_NOTES_MS
        val masteredBefore = c.progress.any { it.text("topic_id") == s.topicId && it.text("mastered_at") != null } ||
            s.topicId in settings.studyMasteryPaid
        val bonus = if (mastered && engaged && !masteredBefore) MASTERY_BONUS else 0
        val earned = (if (firstPassToday && engaged) grade.earnedMinutes!! else 0) + bonus
        // Credit first: a failure later (queue, cache) must never lose minutes already earned. The session is marked
        // submitted straight after, so no retry can earn them twice.
        if (earned > 0) credit(earned)
        s.submitted = true
        settings.addStudySubmit(today, s.topicId)
        settings.studyLastCreditEnd = submittedAt.toEpochMilli()
        if (mastered) settings.addStudyPassedTopic(today, s.topicId)
        if (bonus > 0) settings.studyMasteryPaid = settings.studyMasteryPaid + s.topicId
        test.forEach { q -> enqueue(ATTEMPT, attemptRow(c, q.text("id")!!, (chosen[q.text("id")]?.trim()?.uppercase()) == q.text("answer")?.trim()?.uppercase())) }
        val subjectId = findTopic(c, s.topicId).text("subject_id")
        enqueue(STUDY_SESSION, buildJsonObject {
            put("id", newId()); put("child_id", childId()); put("subject_id", subjectId); put("device_id", deviceId())
            put("started_at", iso(s.startedAt)); put("ended_at", iso(submittedAt)); put("active_minutes", active)
            put("quiz_score", score); put("earned_minutes", earned)
        })
        // The server merges (STUDY_APP.md 6.2): this phone's cache may be hours old, so it sends only this result.
        enqueue(RECORD_TOPIC_PROGRESS, buildJsonObject {
            put("p_child", childId()); put("p_enrolment", c.enrolmentId); put("p_topic", s.topicId)
            put("p_minutes", active); put("p_score", score); put("p_mastered", mastered)
            put("p_session", req.sessionId) // the server records each session once, so a resent call adds nothing
        })
        // For display only, best effort: the server copy comes back with the next refresh.
        try {
            cache.putProgress(s.topicId, active, score, if (mastered) iso(submittedAt) else null)
        } catch (e: IOException) {
            // Keep going: the minutes are credited and the result is queued.
        }
        return SubmitTestResponse(score, mastered, earned)
    }

    private fun reportProblem(req: ReportProblemRequest): ReportProblemResponse {
        findTopic(content(), req.topicId)
        enqueue(REQUEST, buildJsonObject {
            put("child_id", childId()); put("kind", "content_report"); put("status", "pending")
            put("detail", buildJsonObject { put("topic_id", req.topicId); put("question_id", req.questionId); put("note", req.note.take(MAX_NOTE)) })
        })
        return ReportProblemResponse(true)
    }

    private fun attemptRow(c: StudyContent, questionId: String, correct: Boolean) = buildJsonObject {
        put("id", newId()); put("child_id", childId()); put("enrolment_id", c.enrolmentId); put("question_id", questionId)
        put("correct", correct); put("answered_at", iso(now())); put("device_id", deviceId())
    }

    private fun now(): Instant = Instant.ofEpochMilli(clock.nowMillis())

    private fun iso(i: Instant) = i.truncatedTo(ChronoUnit.SECONDS).toString()

    private fun <T> decode(serializer: KSerializer<T>, json: String): T = StudyContract.json.decodeFromString(serializer, json)

    private fun <T> encode(serializer: KSerializer<T>, value: T): String = StudyContract.json.encodeToString(serializer, value)

    companion object {
        const val ATTEMPT = "/rest/v1/attempt"
        const val STUDY_SESSION = "/rest/v1/study_session"
        const val RECORD_TOPIC_PROGRESS = "/rest/v1/rpc/record_topic_progress"
        const val REQUEST = "/rest/v1/request"
        const val MAX_NOTE = 1000
        /** Sessions older than this are dropped (their test can no longer be submitted). */
        const val SESSION_MAX_MS = 2 * 60 * 60 * 1000L
        /** A session with no practice answer must last this long before its test earns anything. */
        const val MIN_NOTES_MS = 2 * 60 * 1000L
        /** The "topic mastered" bonus (SHARED_RULES §2), paid once per topic. */
        const val MASTERY_BONUS = 10
        const val MAX_EARN_RATE = 2.0
        /** Topic-test submits allowed per topic per Africa/Lagos day (STUDY_APP.md 6.1). */
        const val MAX_SUBMITS_PER_DAY = 3

        /** Whether the cached `rule_set` (an array with the child's row, or that row alone) sets Novrin Study to BLOCKED. */
        fun studyBlocked(ruleSetJson: String?): Boolean {
            val json = ruleSetJson ?: return false
            val row = runCatching { (Json.parseToJsonElement(json) as? JsonArray)?.firstOrNull()?.toString() }.getOrNull() ?: json
            return Schedules.parse(row).appCategories[NovrinStudyTrust.PACKAGE] == AppCategory.BLOCKED
        }

        /** `earn_rate` of the cached `rule_set` rows (SHARED_RULES §2); the default 0.5 when absent or unreadable. */
        fun earnRate(ruleSetJson: String?): Double = try {
            val row = ruleSetJson?.let { Json.parseToJsonElement(it).jsonArray.firstOrNull()?.jsonObject }
            (row?.get("earn_rate") as? JsonPrimitive)?.doubleOrNull?.takeIf { it >= 0.0 } ?: Rewards.DEFAULT_EARN_RATE
        } catch (e: RuntimeException) {
            Rewards.DEFAULT_EARN_RATE
        }
    }
}
