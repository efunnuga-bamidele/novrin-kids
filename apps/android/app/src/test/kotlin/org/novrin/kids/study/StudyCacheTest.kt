package org.novrin.kids.study

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.novrin.kids.store.Settings
import org.novrin.kids.sync.Backend
import org.novrin.kids.testing.FakeHttp
import org.novrin.kids.testing.MemoryStore

/** The study cache downloads lessons at most every 6 hours, at once when empty or the class changed, never on mobile data. */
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
        on("GET", "/rest/v1/lesson", 200, """[{"id":"l1","topic_id":"t1","ord":1,"title":"Notes","body":"# Hi"}]""")
        on("GET", "/rest/v1/question", 200, "[]")
        on("GET", "/rest/v1/topic_progress", 200, "[]")
    }
    private val backend = Backend(FakeHttp.BASE, "pk", http, { t0 }, settings)
    private val file = MemoryFile()
    private val cache = StudyCache(file)

    private fun lessonFetches() = http.paths("GET").count { it.startsWith("/rest/v1/lesson") }

    @Test fun `an empty cache is refreshed at once`() {
        assertTrue(cache.refreshIfDue(backend, "c", unmetered = true, nowMillis = t0))
        assertEquals(1, lessonFetches())
        assertEquals(listOf("t1"), cache.load()!!.topics.map { it.text("id") })
        assertEquals(t0, cache.load()!!.refreshedAt)
    }

    @Test fun `not refreshed twice within 6 hours, then refreshed`() {
        assertTrue(cache.refreshIfDue(backend, "c", true, t0))
        assertFalse(cache.refreshIfDue(backend, "c", true, t0 + 6 * hour - 1))
        assertEquals(1, lessonFetches())
        assertTrue(cache.refreshIfDue(backend, "c", true, t0 + 6 * hour))
        assertEquals(2, lessonFetches())
    }

    @Test fun `a changed enrolment or class is refreshed within 6 hours`() {
        assertTrue(cache.refreshIfDue(backend, "c", true, t0))
        http.on("GET", "/rest/v1/enrolment", 200, """[{"id":"e2","class_level":"JSS2","session":"2027/2028"}]""")
        assertTrue(cache.refreshIfDue(backend, "c", true, t0 + hour))
        assertEquals("e2", cache.load()!!.enrolmentId)
        assertEquals(2, lessonFetches())
    }

    @Test fun `nothing is fetched on a metered network, even with an empty cache`() {
        assertFalse(cache.refreshIfDue(backend, "c", unmetered = false, nowMillis = t0))
        assertTrue(http.requests.isEmpty())
        assertEquals(null, file.text)
    }

    @Test fun `a clock set back refreshes`() {
        assertTrue(cache.refreshIfDue(backend, "c", true, t0))
        assertTrue(cache.refreshIfDue(backend, "c", true, t0 - hour))
    }

    @Test fun `a cache with no topics is fetched again at most every 15 minutes`() {
        http.on("GET", "/rest/v1/topic?", 200, "[]")
        assertTrue(cache.refreshIfDue(backend, "c", true, t0))
        assertFalse(cache.refreshIfDue(backend, "c", true, t0 + 15 * 60_000L - 1))
        assertTrue(cache.refreshIfDue(backend, "c", true, t0 + 15 * 60_000L))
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
}
