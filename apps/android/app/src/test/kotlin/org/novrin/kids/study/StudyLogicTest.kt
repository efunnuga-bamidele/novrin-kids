package org.novrin.kids.study

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.novrin.kids.study.contract.Op
import org.novrin.kids.study.contract.StudyContract
import org.novrin.kids.study.contract.StudyError
import org.novrin.kids.study.contract.SubmitTestResponse
import org.novrin.kids.study.contract.TopicResponse
import org.novrin.kids.sync.Backend
import org.novrin.kids.store.Settings
import org.novrin.kids.testing.FakeHttp
import org.novrin.kids.testing.MemoryStore
import java.time.Instant

class StudyLogicTest {
    private class MemoryFile(var text: String? = null) : TextFile {
        override fun read() = text
        override fun write(text: String) { this.text = text }
    }

    private val content = """{"first_name":"Tolu","class_level":"JSS1","enrolment_id":"e1","term1_start":"2026-09-14",
        "subjects":[{"id":"s1","code":"MTH","name":"Mathematics"}],
        "topics":[{"id":"t1","subject_id":"s1","term":1,"week":2,"ord":1,"title":"Fractions"}],
        "lessons":[{"id":"l1","topic_id":"t1","ord":1,"title":"Notes","body":"# Hi"}],
        "questions":[{"id":"p1","topic_id":"t1","kind":"objective","body":"P?","options":["A 1","B 2","C 3","D 4"],"answer":"B","explanation":"Because.","is_topic_test":false},
          ${(1..10).joinToString(",") { """{"id":"q$it","topic_id":"t1","kind":"objective","body":"Q$it?","options":["A","B","C","D"],"answer":"C","explanation":"SECRET$it","is_topic_test":true}""" }}],
        "progress":[]}"""
    private val start = Instant.parse("2027-03-10T12:00:00Z").toEpochMilli()
    private var now = start
    private val queued = mutableListOf<Pair<String, JsonObject>>()
    private val credited = mutableListOf<Int>()
    private var ids = 0
    private var blocked = false
    private val file = MemoryFile(content)
    private val settings = Settings(MemoryStore())
    private val logic = logic(file)

    private fun logic(f: TextFile) = StudyLogic(StudyCache(f, { error("no bundle in this test") }), settings, { now }, { p, r -> queued += p to r }, { 0.5 }, { credited += it },
        { "child-1" }, { "device-1" }, { blocked }, { "id-${++ids}" })

    private fun session(l: StudyLogic = logic, topic: String = "t1"): String =
        StudyContract.json.parseToJsonElement(l.handle(Op.START_SESSION, """{"topicId":"$topic"}""").json!!).jsonObject.getValue("sessionId").jsonPrimitive.content

    private fun submit(sid: String, right: Int, l: StudyLogic = logic, q: String = "q"): SubmitTestResponse =
        StudyContract.json.decodeFromString(SubmitTestResponse.serializer(), l.handle(Op.SUBMIT_TEST, """{"sessionId":"$sid","answers":${answers(right, q)}}""").json!!)

    private fun ok(op: String, json: String = "{}"): String {
        val r = logic.handle(op, json)
        assertNull(r.error, r.error)
        return r.json!!
    }

    private fun answers(right: Int, q: String = "q") = (1..10).joinToString(",", "[", "]") { """{"questionId":"$q$it","chosen":"${if (it <= right) "C" else "A"}"}""" }

    /** [content] with a second topic, t2, whose test questions are r1..r10 (answer C). */
    private fun withSecondTopic() {
        file.text = content
            .replace("\"title\":\"Fractions\"}]", "\"title\":\"Fractions\"},{\"id\":\"t2\",\"subject_id\":\"s1\",\"term\":1,\"week\":3,\"ord\":1,\"title\":\"Decimals\"}]")
            .replace("],\n        \"progress\"", "," + (1..10).joinToString(",") { """{"id":"r$it","topic_id":"t2","kind":"objective","body":"R$it?","options":["A","B","C","D"],"answer":"C","explanation":"x","is_topic_test":true}""" } + "],\n        \"progress\"")
        check(file.text!!.contains("\"r10\"") && file.text!!.contains("Decimals"))
    }

    @Test fun `topic hides every topic-test answer and explanation`() {
        val json = ok(Op.TOPIC, """{"topicId":"t1"}""")
        assertFalse(json.contains("SECRET"), json)
        val t = StudyContract.json.decodeFromString(TopicResponse.serializer(), json)
        assertEquals(10, t.test.size)
        assertEquals("MTH", t.subjectCode)
        assertEquals("B", t.practice.single().answer)
        assertFalse(Regex("\"answer\":\"C\"").containsMatchIn(json), json)
    }

    // Bundled question ids are not rows of `question`: an attempt row would fail in the upload queue forever.
    @Test fun `practice is graded and queues no attempt row`() {
        val sid = StudyContract.json.parseToJsonElement(ok(Op.START_SESSION, """{"topicId":"t1"}""")).jsonObject.getValue("sessionId").jsonPrimitive.content
        val r = ok(Op.RECORD_ATTEMPT, """{"sessionId":"$sid","questionId":"p1","chosen":"b"}""")
        assertTrue(r.contains("\"correct\":true"), r)
        assertTrue(queued.isEmpty(), queued.toString())
    }

    @Test fun `a passed test after 20 minutes earns 10 at 0_5, queues its rows and cannot be submitted twice`() {
        val sid = StudyContract.json.parseToJsonElement(ok(Op.START_SESSION, """{"topicId":"t1"}""")).jsonObject.getValue("sessionId").jsonPrimitive.content
        now = start + 20 * 60_000L
        val r = StudyContract.json.decodeFromString(SubmitTestResponse.serializer(), ok(Op.SUBMIT_TEST, """{"sessionId":"$sid","answers":${answers(6)}}"""))
        assertEquals(SubmitTestResponse(60, true, 20), r) // 10 earned + the first-mastery bonus of 10
        assertEquals(listOf(20), credited)
        assertEquals(setOf(StudyLogic.STUDY_SESSION, StudyLogic.RECORD_TOPIC_PROGRESS), queued.map { it.first }.toSet())
        val session = queued.single { it.first == StudyLogic.STUDY_SESSION }.second
        assertEquals(20, session.int("active_minutes"))
        assertEquals(60, session.int("quiz_score"))
        assertEquals(20, session.int("earned_minutes"))
        assertEquals("s1", session.text("subject_id"))
        assertEquals("2027-03-10T12:00:00Z", session.text("started_at"))
        val progress = queued.single { it.first == StudyLogic.RECORD_TOPIC_PROGRESS }.second
        assertEquals(listOf("child-1", "e1", "t1"), listOf(progress.text("p_child"), progress.text("p_enrolment"), progress.text("p_topic")))
        assertEquals(listOf(20, 60), listOf(progress.int("p_minutes"), progress.int("p_score")))
        assertEquals(true, progress.bool("p_mastered"))
        assertEquals(sid, progress.text("p_session")) // the server ignores a resent call for a session already recorded
        assertEquals("2027-03-10T12:20:00Z", file.text!!.let { StudyContent(StudyContract.json.parseToJsonElement(it).jsonObject) }.progress.single().text("mastered_at"))
        assertTrue(ok(Op.TOPICS, """{"subjectCode":"MTH"}""").contains("\"mastered\":true"))
        assertNotNull(logic.handle(Op.SUBMIT_TEST, """{"sessionId":"$sid","answers":${answers(10)}}""").error)
        assertEquals(listOf(20), credited)
    }

    @Test fun `below the pass mark nothing is earned or mastered`() {
        val sid = StudyContract.json.parseToJsonElement(ok(Op.START_SESSION, """{"topicId":"t1"}""")).jsonObject.getValue("sessionId").jsonPrimitive.content
        now = start + 20 * 60_000L
        val r = StudyContract.json.decodeFromString(SubmitTestResponse.serializer(), ok(Op.SUBMIT_TEST, """{"sessionId":"$sid","answers":${answers(5)}}"""))
        assertEquals(SubmitTestResponse(50, false, 0), r)
        assertTrue(credited.isEmpty())
        assertEquals(false, queued.single { it.first == StudyLogic.RECORD_TOPIC_PROGRESS }.second.bool("p_mastered"))
    }

    @Test fun `a problem report queues a pending content_report request`() {
        ok(Op.REPORT_PROBLEM, """{"topicId":"t1","questionId":"p1","note":"typo"}""")
        val (path, row) = queued.single()
        assertEquals(StudyLogic.REQUEST, path)
        assertEquals("content_report", row.text("kind"))
        assertEquals("pending", row.text("status"))
        val detail = row.getValue("detail").jsonObject
        assertEquals(listOf("t1", "p1", "typo"), listOf(detail.text("topic_id"), detail.text("question_id"), detail.text("note")))
    }

    @Test fun `an unknown topic, session or op is refused`() {
        assertEquals("unknown topic", logic.handle(Op.TOPIC, """{"topicId":"nope"}""").error)
        assertEquals("unknown session", logic.handle(Op.SUBMIT_TEST, """{"sessionId":"nope","answers":[]}""").error)
        assertEquals("unknown op", logic.handle("nope", "{}").error)
        assertEquals("1", StudyContract.json.parseToJsonElement(ok(Op.API_VERSION)).jsonObject.getValue("version").jsonPrimitive.content)
    }

    @Test fun `the earn rate comes from the cached rule_set, 0_5 by default`() {
        assertEquals(0.75, StudyLogic.earnRate("""[{"earn_rate":0.75}]"""))
        assertEquals(0.5, StudyLogic.earnRate(null))
        assertEquals(0.5, StudyLogic.earnRate("not json"))
    }

    @Test fun `a failed refresh keeps the last good cache`() {
        val settings = Settings(MemoryStore()).apply { deviceEmail = "d@devices.novrin.invalid"; devicePassword = "pw" }
        val http = FakeHttp()
        http.on("POST", "/auth/v1/token?grant_type=password", 200, """{"access_token":"at","refresh_token":"rt","expires_in":3600}""")
        http.on("GET", "/rest/v1/child", 200, """[{"id":"c","name":"Tolu Ade","current_class_level":"JSS1"}]""")
        http.on("GET", "/rest/v1/enrolment", 200, """[{"id":"e2","class_level":"JSS1","session":"2026/2027"}]""")
        http.on("GET", "/rest/v1/child_subject", 503, "down")
        val cache = StudyCache(file, { bundle(bundledTopic("JSS1", "MTH", 1, 1, 1)).byteInputStream() })
        val backend = Backend(FakeHttp.BASE, "pk", http, { now }, settings)
        assertTrue(runCatching { cache.refresh(backend, "c") }.isFailure)
        assertEquals(content, file.text)
        http.on("GET", "/rest/v1/child_subject", 200, """[{"subject_id":"s1"}]""")
        http.on("GET", "/rest/v1/subject", 200, """[{"id":"s1","code":"MTH","name":"Mathematics"},{"id":"s2","code":"ENG","name":"English"}]""")
        http.on("GET", "/rest/v1/term_calendar", 200, """[{"resumption":"2026-09-14"}]""")
        http.on("GET", "/rest/v1/topic?", 200, """[{"id":"t9","subject_id":"s1","term":1,"week":1,"ord":1,"title":"Whole numbers"}]""")
        http.on("GET", "/rest/v1/topic_progress", 200, "[]")
        cache.refresh(backend, "c")
        val c = cache.load()!!
        assertEquals(listOf("Tolu", "e2", "2026-09-14"), listOf(c.firstName, c.enrolmentId, c.term1Start))
        assertEquals(listOf("MTH"), c.subjects.map { it.text("code") })
        assertEquals(listOf("t9"), c.topics.map { it.text("id") })
        assertTrue(http.paths("GET").any { it.startsWith("/rest/v1/topic?subject_id=in.(s1)&select=") && it.endsWith("&limit=1000&offset=0") })
        assertEquals(listOf("JSS1-MTH-1-1-1-p01", "JSS1-MTH-1-1-1-t01", "JSS1-MTH-1-1-1-t02"), c.questions.map { it.text("id") })
    }

    @Test fun `a refresh between start and submit does not change the test being graded`() {
        val sid = session()
        // The cache refresh adds an eleventh test question the child was never served.
        val q11 = """{"id":"q11","topic_id":"t1","kind":"objective","body":"Q11?","options":["A","B","C","D"],"answer":"C","explanation":"x","is_topic_test":true}"""
        file.text = content.replace("],\n        \"progress\"", ",$q11],\n        \"progress\"")
        check(file.text!!.contains("\"q11\""))
        now = start + 20 * 60_000L
        assertEquals(100, submit(sid, 10).score)
        assertTrue(queued.none { it.first == "/rest/v1/attempt" })
    }

    @Test fun `a pinned test question gone from the cache is refused and credits nothing`() {
        val sid = session()
        file.text = content.replace("""{"id":"q10",""", """{"id":"q10x",""")
        check(!file.text!!.contains("\"q10\""))
        now = start + 20 * 60_000L
        assertEquals("unknown question", logic.handle(Op.SUBMIT_TEST, """{"sessionId":"$sid","answers":${answers(10)}}""").error)
        assertEquals(emptyList<Int>(), credited)
    }

    @Test fun `a topic-test question cannot be answered as practice and its answer is never returned`() {
        val r = logic.handle(Op.RECORD_ATTEMPT, """{"sessionId":"${session()}","questionId":"q1","chosen":"C"}""")
        assertEquals("unknown question", r.error)
        assertNull(r.json)
        assertTrue(queued.isEmpty())
    }

    @Test fun `only the first pass of a topic in a day earns, the next day earns again, the bonus is paid once`() {
        var sid = session(); now += 20 * 60_000L
        assertEquals(20, submit(sid, 6).earnedMinutes)
        sid = session(); now += 20 * 60_000L
        assertEquals(SubmitTestResponse(100, true, 0), submit(sid, 10))
        now = Instant.parse("2027-03-11T12:00:00Z").toEpochMilli()
        sid = session(); now += 20 * 60_000L
        assertEquals(10, submit(sid, 6).earnedMinutes)
        assertEquals(listOf(20, 10), credited)
        assertEquals(setOf("t1"), settings.studyMasteryPaid)
    }

    @Test fun `no bonus when the server already has the topic mastered`() {
        file.text = content.replace("\"progress\":[]", "\"progress\":[{\"topic_id\":\"t1\",\"minutes\":5,\"best_score\":70,\"mastered_at\":\"2027-01-01T00:00:00Z\"}]")
        val sid = session(); now += 20 * 60_000L
        assertEquals(10, submit(sid, 6).earnedMinutes)
    }

    @Test fun `a session with no practice answer and under 2 minutes earns nothing, a practised one does`() {
        var sid = session(); now += 2 * 60_000L - 1
        assertEquals(SubmitTestResponse(60, true, 0), submit(sid, 6))
        assertTrue(credited.isEmpty())
        now = Instant.parse("2027-03-11T12:00:00Z").toEpochMilli()
        sid = session()
        ok(Op.RECORD_ATTEMPT, """{"sessionId":"$sid","questionId":"p1","chosen":"A"}""")
        now += 60_000L
        assertEquals(0, submit(sid, 6).earnedMinutes) // 1 active minute at 0.5 earns 0; no bonus: already mastered
        now = Instant.parse("2027-03-12T12:00:00Z").toEpochMilli()
        sid = session(); now += 2 * 60_000L
        assertEquals(1, submit(sid, 6).earnedMinutes)
    }

    @Test fun `sessions older than 2 hours are dropped`() {
        val sid = session()
        now += 2 * 60 * 60_000L + 1
        assertEquals("unknown session", logic.handle(Op.SUBMIT_TEST, """{"sessionId":"$sid","answers":${answers(6)}}""").error)
    }

    @Test fun `a failing cache write still credits and answers`() {
        val broken = object : TextFile {
            override fun read() = content
            override fun write(text: String) { throw java.io.IOException("disk full") }
        }
        val l = logic(broken)
        val sid = session(l); now += 20 * 60_000L
        assertEquals(SubmitTestResponse(60, true, 20), submit(sid, 6, l))
        assertEquals(listOf(20), credited)
        assertTrue(queued.any { it.first == StudyLogic.RECORD_TOPIC_PROGRESS })
    }

    // STUDY_APP.md 6.1: one open session per child.
    @Test fun `two sessions open for an hour earn one session's worth, not two`() {
        withSecondTopic()
        val a = session(topic = "t1")
        val b = session(topic = "t2") // closes a
        now += 60 * 60_000L
        assertEquals("unknown session", logic.handle(Op.SUBMIT_TEST, """{"sessionId":"$a","answers":${answers(6)}}""").error)
        assertEquals(40, submit(b, 6, q = "r").earnedMinutes) // 60 active minutes at 0.5 = 30, + the first-mastery bonus 10
        assertEquals(listOf(40), credited) // before the rule: 40 + 40
    }

    // STUDY_APP.md 6.1: no time is credited twice (last_credit_end).
    @Test fun `time already credited is not credited again after the clock goes back`() {
        withSecondTopic()
        val a = session(topic = "t1"); now += 60 * 60_000L
        assertEquals(40, submit(a, 6).earnedMinutes)
        assertEquals(start + 60 * 60_000L, settings.studyLastCreditEnd)
        now = start // the clock is set back an hour
        val b = session(topic = "t2"); now += 60 * 60_000L
        assertEquals(10, submit(b, 6, q = "r").earnedMinutes) // only t2's first-mastery bonus: that hour was already credited
        assertEquals(0, queued.last { it.first == StudyLogic.STUDY_SESSION }.second.int("active_minutes"))
        assertEquals(listOf(40, 10), credited)
    }

    // STUDY_APP.md 6.1: at most 3 topic-test submits per topic per calendar day.
    @Test fun `a fourth submit of a topic in a day is refused with try_tomorrow, the next day is allowed`() {
        repeat(3) { val sid = session(); now += 5 * 60_000L; assertEquals(50, submit(sid, 5).score) }
        val sid = session(); now += 5 * 60_000L
        val r = logic.handle(Op.SUBMIT_TEST, """{"sessionId":"$sid","answers":${answers(10)}}""")
        assertEquals(StudyError.TRY_TOMORROW, r.error)
        assertNull(r.json)
        assertTrue(credited.isEmpty())
        assertEquals(3, queued.count { it.first == StudyLogic.STUDY_SESSION })
        now = Instant.parse("2027-03-10T23:30:00Z").toEpochMilli() // 00:30 on 11 March in Lagos
        val next = session(); now += 5 * 60_000L
        assertEquals(100, submit(next, 10).score)
    }

    // STUDY_APP.md 6.1: when Novrin Study is BLOCKED every op is refused with blocked and nothing is credited.
    @Test fun `a blocked Novrin Study is refused every op and credits nothing`() {
        val sid = session(); now += 20 * 60_000L
        blocked = true
        for (op in Op.ALL) assertEquals(StudyError.BLOCKED, logic.handle(op, "{}").error, op)
        assertEquals(StudyError.BLOCKED, logic.handle(Op.SUBMIT_TEST, """{"sessionId":"$sid","answers":${answers(10)}}""").error)
        assertTrue(credited.isEmpty())
        assertTrue(queued.isEmpty())
    }

    @Test fun `Novrin Study is blocked only when the cached rule_set says so`() {
        assertTrue(StudyLogic.studyBlocked("""[{"app_categories":{"org.novrin.study":"blocked"}}]"""))
        assertTrue(StudyLogic.studyBlocked("""{"app_categories":{"org.novrin.study":"blocked"}}"""))
        assertFalse(StudyLogic.studyBlocked("""[{"app_categories":{"org.novrin.study":"study","com.game":"blocked"}}]"""))
        assertFalse(StudyLogic.studyBlocked(null))
        assertFalse(StudyLogic.studyBlocked("not json"))
    }

    @Test fun `a topic test of bundled string ids is pinned and graded`() {
        val settings = Settings(MemoryStore()).apply { deviceEmail = "d@devices.novrin.invalid"; devicePassword = "pw" }
        val http = FakeHttp()
        http.on("POST", "/auth/v1/token?grant_type=password", 200, """{"access_token":"at","refresh_token":"rt","expires_in":3600}""")
        http.on("GET", "/rest/v1/child", 200, """[{"id":"c","name":"Tolu Ade","current_class_level":"JSS1"}]""")
        http.on("GET", "/rest/v1/enrolment", 200, """[{"id":"e2","class_level":"JSS1","session":"2026/2027"}]""")
        http.on("GET", "/rest/v1/child_subject", 200, """[{"subject_id":"s1"}]""")
        http.on("GET", "/rest/v1/subject", 200, """[{"id":"s1","code":"MTH","name":"Mathematics"}]""")
        http.on("GET", "/rest/v1/term_calendar", 200, "[]")
        http.on("GET", "/rest/v1/topic?", 200, """[{"id":"t9","subject_id":"s1","term":1,"week":1,"ord":1,"title":"Whole numbers"}]""")
        http.on("GET", "/rest/v1/topic_progress", 200, "[]")
        val f = MemoryFile()
        StudyCache(f, { bundle(bundledTopic("JSS1", "MTH", 1, 1, 1)).byteInputStream() }).refresh(Backend(FakeHttp.BASE, "pk", http, { now }, settings), "c")
        val l = logic(f)
        val t = StudyContract.json.decodeFromString(TopicResponse.serializer(), l.handle(Op.TOPIC, """{"topicId":"t9"}""").json!!)
        assertEquals(listOf("JSS1-MTH-1-1-1-t01", "JSS1-MTH-1-1-1-t02"), t.test.map { it.id })
        val sid = session(l, "t9")
        assertEquals(true, StudyContract.json.parseToJsonElement(l.handle(Op.RECORD_ATTEMPT,
            """{"sessionId":"$sid","questionId":"JSS1-MTH-1-1-1-p01","chosen":"B"}""").json!!).jsonObject.getValue("correct").jsonPrimitive.content.toBoolean())
        now += 20 * 60_000L
        val r = StudyContract.json.decodeFromString(SubmitTestResponse.serializer(), l.handle(Op.SUBMIT_TEST,
            """{"sessionId":"$sid","answers":[{"questionId":"JSS1-MTH-1-1-1-t01","chosen":"C"},{"questionId":"JSS1-MTH-1-1-1-t02","chosen":"A"}]}""").json!!)
        assertEquals(50, r.score)
        assertEquals(false, r.mastered)
        assertEquals(setOf(StudyLogic.STUDY_SESSION, StudyLogic.RECORD_TOPIC_PROGRESS), queued.map { it.first }.toSet())
        assertEquals("t9", queued.single { it.first == StudyLogic.RECORD_TOPIC_PROGRESS }.second.text("p_topic"))
    }
}
