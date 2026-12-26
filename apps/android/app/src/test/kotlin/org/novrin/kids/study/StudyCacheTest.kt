package org.novrin.kids.study

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.novrin.kids.store.Settings
import org.novrin.kids.sync.Backend
import org.novrin.kids.testing.FakeHttp
import org.novrin.kids.testing.MemoryStore

/** A bundle in the shipped format: a header line, one topic per line, then the closing line. */
internal fun bundle(vararg topics: String) = "{\"format\":1,\"curriculum\":\"NERDC-2025\",\"topics\":[\n" + topics.joinToString(",\n") + "\n]}\n"

/** One bundled topic with a lesson, a practice question and two topic-test questions, ids as the bundle builds them. */
internal fun bundledTopic(cls: String, code: String, term: Int, week: Int, ord: Int, title: String = "Bundled $code $week"): String {
    val id = "$cls-$code-$term-$week-$ord"
    return """{"class_level":"$cls","subject_code":"$code","term":$term,"week":$week,"ord":$ord,"title":"$title",""" +
        """"lessons":[{"ord":1,"title":"Notes $id","body":"# $id"}],"questions":[""" +
        """{"id":"$id-p01","kind":"objective","body":"P?","options":["A 1","B 2","C 3","D 4"],"answer":"B","explanation":"Because.","difficulty":2,"is_topic_test":false,"ord":1},""" +
        """{"id":"$id-t01","kind":"objective","body":"T1?","options":["A","B","C","D"],"answer":"C","explanation":"x","difficulty":2,"is_topic_test":true,"ord":101},""" +
        """{"id":"$id-t02","kind":"objective","body":"T2?","options":["A","B","C","D"],"answer":"D","explanation":"y","difficulty":2,"is_topic_test":true,"ord":102}]}"""
}

/** The study cache refreshes at most every 6 hours on any network, at once when empty, the class changed or the bundle is new. */
class StudyCacheTest {
    private class MemoryFile(var text: String? = null) : TextFile {
        override fun read() = text
        override fun write(text: String) { this.text = text }
    }

    private val t0 = 1_800_000_000_000L
    private val hour = 60 * 60 * 1000L
    private val settings = Settings(MemoryStore()).apply { deviceEmail = "d@devices.novrin.invalid"; devicePassword = "pw" }
    private val http = FakeHttp().apply {
        on("POST", "/auth/v1/token?grant_type=password", 200, """{"access_token":"at","refresh_token":"rt","expires_in":3600}""")
        on("GET", "/rest/v1/child", 200, """[{"id":"c","name":"Tolu Ade","current_class_level":"JSS1"}]""")
        on("GET", "/rest/v1/enrolment", 200, """[{"id":"e1","class_level":"JSS1","session":"2026/2027"}]""")
        on("GET", "/rest/v1/child_subject", 200, """[{"subject_id":"s1"}]""")
        on("GET", "/rest/v1/subject", 200, """[{"id":"s1","code":"MTH","name":"Mathematics"}]""")
        on("GET", "/rest/v1/term_calendar", 200, "[]")
        on("GET", "/rest/v1/topic?", 200, """[{"id":"t1","subject_id":"s1","term":1,"week":1,"ord":1,"title":"Whole numbers"}]""")
        on("GET", "/rest/v1/topic_progress", 200, "[]")
    }
    private val backend = Backend(FakeHttp.BASE, "pk", http, { t0 }, settings)
    private val file = MemoryFile()
    private val logged = mutableListOf<String>()
    private var bundle = bundle(bundledTopic("JSS1", "MTH", 1, 1, 1))
    private val cache = StudyCache(file, { bundle.byteInputStream() }, { logged += it })

    private fun topicFetches() = http.paths("GET").count { it.startsWith("/rest/v1/topic?") }

    @Test fun `an empty cache is refreshed at once`() {
        assertTrue(cache.refreshIfDue(backend, "c", nowMillis = t0))
        assertEquals(1, topicFetches())
        assertEquals(listOf("t1"), cache.load()!!.topics.map { it.text("id") })
        assertEquals(t0, cache.load()!!.refreshedAt)
    }

    @Test fun `not refreshed twice within 6 hours, then refreshed`() {
        assertTrue(cache.refreshIfDue(backend, "c", t0))
        assertFalse(cache.refreshIfDue(backend, "c", t0 + 6 * hour - 1))
        assertEquals(1, topicFetches())
        assertTrue(cache.refreshIfDue(backend, "c", t0 + 6 * hour))
        assertEquals(2, topicFetches())
    }

    @Test fun `a changed enrolment or class is refreshed within 6 hours`() {
        assertTrue(cache.refreshIfDue(backend, "c", t0))
        http.on("GET", "/rest/v1/enrolment", 200, """[{"id":"e2","class_level":"JSS2","session":"2027/2028"}]""")
        assertTrue(cache.refreshIfDue(backend, "c", t0 + hour))
        assertEquals("e2", cache.load()!!.enrolmentId)
        assertEquals(2, topicFetches())
    }

    @Test fun `a new bundle is refreshed within 6 hours`() {
        val v1 = StudyCache(file, { bundle.byteInputStream() }, bundleVersion = 41)
        assertTrue(v1.refreshIfDue(backend, "c", t0))
        assertEquals(41, v1.load()!!.bundleVersion)
        assertFalse(v1.refreshIfDue(backend, "c", t0 + hour))
        // The app was updated: same cache file, a newer bundle.
        bundle = bundle(bundledTopic("JSS1", "MTH", 1, 1, 1, "Rewritten"))
        val v2 = StudyCache(file, { bundle.byteInputStream() }, bundleVersion = 42)
        assertTrue(v2.refreshIfDue(backend, "c", t0 + 2 * hour))
        assertEquals(42, v2.load()!!.bundleVersion)
        assertEquals(2, topicFetches())
        // A cache written before the bundle was recorded counts as another bundle.
        file.text = file.text!!.replace("\"bundle_version\":42,", "")
        assertTrue(v2.refreshIfDue(backend, "c", t0 + 3 * hour))
    }

    @Test fun `a clock set back refreshes`() {
        assertTrue(cache.refreshIfDue(backend, "c", t0))
        assertTrue(cache.refreshIfDue(backend, "c", t0 - hour))
    }

    @Test fun `a cache with no topics is fetched again at most every 15 minutes`() {
        http.on("GET", "/rest/v1/topic?", 200, "[]")
        assertTrue(cache.refreshIfDue(backend, "c", t0))
        assertFalse(cache.refreshIfDue(backend, "c", t0 + 15 * 60_000L - 1))
        assertTrue(cache.refreshIfDue(backend, "c", t0 + 15 * 60_000L))
    }

    @Test fun `local progress merges like the server - minutes added, best kept, first mastery kept`() {
        cache.refresh(backend, "c", t0)
        cache.putProgress("t1", 20, 80, "2027-03-10T12:20:00Z")
        cache.putProgress("t1", 15, 40, null)
        cache.putProgress("t1", 5, 90, "2027-03-11T09:00:00Z")
        val row = cache.load()!!.progress.single()
        assertEquals(40, row.int("minutes"))
        assertEquals(90, row.int("best_score"))
        assertEquals("2027-03-10T12:20:00Z", row.text("mastered_at"))
        val fresh = StudyCache.mergeProgress(null, "t2", 3, 30, null)
        assertEquals(listOf(3, 30), listOf(fresh.int("minutes"), fresh.int("best_score")))
        assertEquals(null, fresh.text("mastered_at"))
    }

    @Test fun `a private file write leaves no temporary file and replaces the text`(@org.junit.jupiter.api.io.TempDir dir: java.io.File) {
        val f = PrivateFile(java.io.File(dir, "study/content.json"))
        f.write("one")
        f.write("two")
        assertEquals("two", f.read())
        assertEquals(listOf("content.json"), java.io.File(dir, "study").list()!!.toList())
    }

    @Test fun `bundled lessons and questions join the server topic by class, code, term, week and ord`() {
        // The class level is matched whatever its case; the server title wins, the bundle's fills a blank one.
        bundle = bundle(bundledTopic("jss1", "MTH", 1, 1, 1), bundledTopic("JSS1", "MTH", 1, 2, 1, "Fractions"),
            bundledTopic("JSS2", "MTH", 1, 1, 1), bundledTopic("JSS1", "ENG", 1, 1, 1))
        http.on("GET", "/rest/v1/topic?", 200, """[{"id":"t1","subject_id":"s1","term":1,"week":1,"ord":1,"title":"Whole numbers"},
            {"id":"t2","subject_id":"s1","term":1,"week":2,"ord":1,"title":""}]""")
        cache.refresh(backend, "c", t0)
        val c = cache.load()!!
        assertEquals(listOf("t1" to "Whole numbers", "t2" to "Fractions"), c.topics.map { it.text("id") to it.text("title") })
        assertEquals(listOf("t1" to "# jss1-MTH-1-1-1", "t2" to "# JSS1-MTH-1-2-1"), c.lessons.map { it.text("topic_id") to it.text("body") })
        assertEquals(listOf("t1-l1", "t2-l1"), c.lessons.map { it.text("id") })
        assertEquals(listOf("jss1-MTH-1-1-1-p01", "jss1-MTH-1-1-1-t01", "jss1-MTH-1-1-1-t02"), c.questions.filter { it.text("topic_id") == "t1" }.map { it.text("id") })
        assertEquals(6, c.questions.size)
        // Every topic row is read, drafts included; lessons and questions never come from the server.
        val paths = http.paths("GET")
        assertTrue(paths.none { it.startsWith("/rest/v1/lesson") || it.startsWith("/rest/v1/question") }, paths.toString())
        assertTrue(paths.filter { it.startsWith("/rest/v1/topic?") }.none { it.contains("status=") }, paths.toString())
        assertTrue(logged.isEmpty(), logged.toString()) // ENG is not one of the child's subjects
    }

    @Test fun `a class level the server stores in another case still finds the bundled topics`() {
        http.on("GET", "/rest/v1/enrolment", 200, """[{"id":"e1","class_level":"jss1","session":"2026/2027"}]""")
        cache.refresh(backend, "c", t0)
        assertEquals(listOf("t1"), cache.load()!!.topics.map { it.text("id") })
        assertEquals(listOf("# JSS1-MTH-1-1-1"), cache.load()!!.lessons.map { it.text("body") })
    }

    @Test fun `of bundled topics with the same key the first is kept`() {
        bundle = bundle(bundledTopic("JSS1", "MTH", 1, 1, 1, "First"), bundledTopic("JSS1", "MTH", 1, 1, 1, "Second").replace("Notes ", "Later "))
        http.on("GET", "/rest/v1/topic?", 200, """[{"id":"t1","subject_id":"s1","term":1,"week":1,"ord":1,"title":""}]""")
        cache.refresh(backend, "c", t0)
        val c = cache.load()!!
        assertEquals(listOf("First"), c.topics.map { it.text("title") })
        assertEquals(listOf("Notes JSS1-MTH-1-1-1"), c.lessons.map { it.text("title") })
        assertEquals(3, c.questions.size)
    }

    @Test fun `a topic line of another class is skipped unparsed, a line in another key order is still read`() {
        val text = bundle("{\"class_level\":\"JSS2\",not json", bundledTopic("JSS1", "MTH", 1, 1, 1),
            """{"subject_code":"ENG","class_level":"jss1","term":1,"week":1,"ord":1,"title":"Other order","lessons":[],"questions":[]}""",
            """{"subject_code":"ENG","class_level":"JSS2","term":1,"week":1,"ord":1,"title":"Other class","lessons":[],"questions":[]}""")
        val topics = StudyBundle.topics(text.byteInputStream(), "Jss1")
        assertEquals(listOf("MTH", "ENG"), topics.map { it.text("subject_code") })
    }

    @Test fun `a server topic without bundled content and a bundled topic without a server row are left out`() {
        bundle = bundle(bundledTopic("JSS1", "MTH", 1, 1, 1), bundledTopic("JSS1", "MTH", 2, 5, 1))
        http.on("GET", "/rest/v1/topic?", 200, """[{"id":"t1","subject_id":"s1","term":1,"week":1,"ord":1,"title":"Whole numbers"},
            {"id":"t3","subject_id":"s1","term":1,"week":1,"ord":2,"title":"Nothing written yet"}]""")
        cache.refresh(backend, "c", t0)
        val c = cache.load()!!
        assertEquals(listOf("t1"), c.topics.map { it.text("id") })
        assertEquals(setOf("t1"), (c.lessons + c.questions).map { it.text("topic_id") }.toSet())
        assertEquals(1, logged.size)
        assertTrue(logged.single().contains("MTH-2-5-1"), logged.single())
    }

    @Test fun `the shipped bundle reads in this format and holds topics of a class`() {
        val path = System.getProperty("novrin.studyBundle") ?: error("novrin.studyBundle not set")
        val jss1 = java.io.File(path).inputStream().use { StudyBundle.topics(it, "jss1") }
        assertTrue(jss1.isNotEmpty())
        assertTrue(jss1.all { it.text("class_level") == "JSS1" })
        assertTrue(jss1.all { t -> t["questions"]!!.let { it as kotlinx.serialization.json.JsonArray }.isNotEmpty() })
    }

    @Test fun `a bundle of another format is refused and keeps the last good cache`() {
        cache.refresh(backend, "c", t0)
        val before = file.text
        bundle = "{\"format\":2,\"topics\":[\n]}\n"
        assertTrue(runCatching { cache.refresh(backend, "c", t0 + hour) }.exceptionOrNull() is IllegalArgumentException)
        assertEquals(before, file.text)
    }
}
