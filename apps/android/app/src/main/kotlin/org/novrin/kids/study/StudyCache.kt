package org.novrin.kids.study

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import org.novrin.kids.sync.Backend
import java.io.File
import java.io.IOException
import java.io.InputStream

/** One text file, behind an interface so tests can keep it in memory. */
interface TextFile {
    fun read(): String?

    /** Replaces the whole file; when this returns the new text is on disk. */
    fun write(text: String)
}

/**
 * [TextFile] in app-private storage. Written to a temporary file of its own (a unique name, so a sync refresh and a
 * study write never share one) and renamed, so a crash never leaves half a file. Throws [IOException] on failure.
 */
class PrivateFile(private val file: File) : TextFile {
    override fun read(): String? = try { if (file.exists()) file.readText() else null } catch (e: IOException) { null }

    override fun write(text: String) {
        val dir = file.absoluteFile.parentFile ?: throw IOException("no directory for ${file.name}")
        dir.mkdirs()
        val tmp = File.createTempFile(file.name, ".tmp", dir)
        try {
            tmp.outputStream().use { out -> out.write(text.toByteArray(Charsets.UTF_8)); out.fd.sync() }
            if (!tmp.renameTo(file)) throw IOException("could not replace ${file.name}")
        } finally {
            if (tmp.exists()) tmp.delete()
        }
    }
}

/**
 * The study content of the enrolled child, cached for Novrin Study (docs/specs/STUDY_APP.md §6): the class, the chosen
 * subjects, the topics of that class with their lessons and questions, and the child's topic progress. Topics, subjects
 * and progress come from the server; lessons and questions come from the bundle in the app ([openBundle], read once
 * per refresh; STUDY_APP.md "Bundled lessons"), joined by [StudyBundle.join].
 *
 * [refresh] runs during sync, off the main thread. The cache is replaced only when every fetch succeeded, so a failure keeps the last good
 * copy. Topic-test answers are in this cache (app-private storage) and in the bundle, an asset inside the APK that
 * anyone holding the APK can read; Novrin Study never receives them.
 */
class StudyCache(
    private val file: TextFile,
    /** Opens `study-lessons.json`; closed by the caller. */
    private val openBundle: () -> InputStream,
    private val log: (String) -> Unit = {},
    /**
     * Identifies the bundle in [openBundle]: the app's versionCode (BuildConfig.VERSION_CODE), since the asset changes
     * only with an app update. A cache built from another bundle is refreshed at once.
     */
    private val bundleVersion: Int = 0,
) {
    /** The cached content, or null before the first successful refresh. */
    fun load(): StudyContent? = file.read()?.let {
        try { StudyContent(Json.parseToJsonElement(it).jsonObject) } catch (e: RuntimeException) { null }
    }

    /**
     * Refreshes when due, at most every [REFRESH_MS], so Wi-Fi's minute-by-minute rules fetch does not fetch every topic
     * row again, and at once when the cache is empty (no topics), belongs to another child, was built from another
     * bundle, or the child's enrolment or class changed (two small requests tell). Any network will do, mobile data
     * included: the lessons ship in the app, so a refresh is a few small JSON requests. Returns whether it refreshed.
     * Throws as [refresh].
     */
    fun refreshIfDue(backend: Backend, childId: String, nowMillis: Long): Boolean {
        val head = head(backend, childId)
        if (!isDue(load(), childId, head.enrolment?.text("id"), head.classLevel, bundleVersion, nowMillis)) return false
        refresh(backend, childId, head, nowMillis)
        return true
    }

    /**
     * Fetches everything for [childId] and replaces the cache. Throws (keeping the old cache) on any failure: an
     * [IOException] only for the network or an HTTP status, a [RuntimeException] for data it cannot use. A child
     * with no active enrolment gets an empty cache, so a removed class is never served from an old one.
     */
    fun refresh(backend: Backend, childId: String, nowMillis: Long = System.currentTimeMillis()) =
        refresh(backend, childId, head(backend, childId), nowMillis)

    /** The child's first name and class, and the active enrolment (null when none). */
    private class Head(val firstName: String, val classLevel: String, val enrolment: JsonObject?)

    private fun head(backend: Backend, childId: String): Head {
        val child = rows(backend.rest("GET", "/rest/v1/child?id=eq.$childId&select=id,name,current_class_level")).firstOrNull()
            ?: throw IllegalStateException("child not readable")
        val enrolment = rows(backend.rest("GET", "/rest/v1/enrolment?child_id=eq.$childId&status=eq.active" +
            "&select=id,class_level,session&order=created_at.desc&limit=1")).firstOrNull()
        val classLevel = enrolment?.text("class_level") ?: child.text("current_class_level") ?: ""
        val firstName = (child.text("name") ?: "").trim().split(Regex("\\s+")).first()
        return Head(firstName, classLevel, enrolment)
    }

    private fun refresh(backend: Backend, childId: String, head: Head, nowMillis: Long) {
        val firstName = head.firstName
        val classLevel = head.classLevel
        val enrolment = head.enrolment
        val meta = Meta(childId, nowMillis, bundleVersion)
        if (enrolment == null) {
            write(meta, firstName, classLevel, null, null, emptyList(), emptyList(), emptyList(), emptyList(), emptyList())
            return
        }
        val enrolmentId = enrolment.text("id") ?: throw IllegalStateException("enrolment without id")
        val chosen = rows(backend.rest("GET", "/rest/v1/child_subject?enrolment_id=eq.$enrolmentId&hidden=eq.false&select=subject_id"))
            .mapNotNull { it.text("subject_id") }.toSet()
        val subjects = rows(backend.rest("GET", "/rest/v1/subject?class_level=eq.$classLevel&select=id,code,name&order=code"))
            .filter { it.text("id") in chosen }
        val term1Start = enrolment.text("session")?.let { session ->
            rows(backend.rest("GET", "/rest/v1/term_calendar?child_id=eq.$childId&session=eq.$session&term=eq.1&select=resumption"))
                .firstOrNull()?.text("resumption")
        }
        val subjectIds = subjects.mapNotNull { it.text("id") }
        // Every topic row, whatever its status: the lessons themselves ship in the app (StudyBundle).
        val serverTopics = chunked(subjectIds) { ids ->
            paged(backend, "/rest/v1/topic?subject_id=in.(${ids.joinToString(",")})" +
                "&select=id,subject_id,term,week,ord,title&order=term,week,ord,id")
        }
        val joined = StudyBundle.join(subjects, serverTopics, openBundle().use { StudyBundle.topics(it, classLevel) })
        if (joined.unmatched.isNotEmpty()) log("bundled topics without a server topic row, left out: ${joined.unmatched.joinToString()}")
        val progress = rows(backend.rest("GET", "/rest/v1/topic_progress?enrolment_id=eq.$enrolmentId" +
            "&select=topic_id,minutes,best_score,mastered_at"))
        write(meta, firstName, classLevel, enrolmentId, term1Start, subjects, joined.topics, joined.lessons, joined.questions, progress)
    }

    /**
     * Merges one topic test's result into the cached progress, for display only (`topics` shows it before the next
     * sync; the server merges its own copy, §6.2): minutes added, the best score kept, the first mastery date kept.
     * Throws [IOException] when the file cannot be written.
     */
    fun putProgress(topicId: String, minutes: Int, score: Int, masteredAt: String?) = synchronized(WRITE_LOCK) {
        val content = load() ?: return@synchronized
        val old = content.progress.firstOrNull { it.text("topic_id") == topicId }
        val row = mergeProgress(old, topicId, minutes, score, masteredAt)
        val progress = content.progress.filter { it.text("topic_id") != topicId } + row
        file.write(JsonObject(content.root + ("progress" to JsonArray(progress))).toString())
    }

    /** Who the cache is for, when it was fetched and from which bundle, for [isDue]. */
    private class Meta(val childId: String, val refreshedAt: Long, val bundleVersion: Int)

    private fun write(
        meta: Meta, firstName: String, classLevel: String, enrolmentId: String?, term1Start: String?, subjects: List<JsonObject>,
        topics: List<JsonObject>, lessons: List<JsonObject>, questions: List<JsonObject>, progress: List<JsonObject>,
    ) {
        val root = buildJsonObject {
            put("child_id", meta.childId)
            put("refreshed_at", meta.refreshedAt)
            put("bundle_version", meta.bundleVersion)
            put("first_name", firstName)
            put("class_level", classLevel)
            put("enrolment_id", enrolmentId)
            put("term1_start", term1Start)
            put("subjects", JsonArray(subjects))
            put("topics", JsonArray(topics))
            put("lessons", JsonArray(lessons))
            put("questions", JsonArray(questions))
            put("progress", JsonArray(progress))
        }
        synchronized(WRITE_LOCK) { file.write(root.toString()) }
    }

    /** PostgREST pages of [PAGE] rows until a short page. */
    private fun paged(backend: Backend, path: String): List<JsonObject> {
        val all = mutableListOf<JsonObject>()
        while (true) {
            val page = rows(backend.rest("GET", "$path&limit=$PAGE&offset=${all.size}"))
            all += page
            if (page.size < PAGE) return all
        }
    }

    /** Runs [fetch] for groups of [ids] small enough for one URL. */
    private fun chunked(ids: List<String>, fetch: (List<String>) -> List<JsonObject>): List<JsonObject> =
        ids.chunked(IDS_PER_REQUEST).flatMap(fetch)

    private fun rows(json: String): List<JsonObject> = Json.parseToJsonElement(json).jsonArray.map { it.jsonObject }

    companion object {
        const val PAGE = 1000
        const val IDS_PER_REQUEST = 50
        /** The longest a cache is kept before a refresh. */
        const val REFRESH_MS = 6 * 60 * 60 * 1000L
        /** How often a cache with no topics (no server topic matches the bundle yet) is fetched again. */
        const val EMPTY_REFRESH_MS = 15 * 60 * 1000L

        /** One lock for every cache write in the process (sync refresh and study service), so neither overwrites the other's. */
        private val WRITE_LOCK = Any()

        /** [old] (may be null) with one result merged in: never a lower best score, never a lost mastery date. */
        fun mergeProgress(old: JsonObject?, topicId: String, minutes: Int, score: Int, masteredAt: String?): JsonObject = buildJsonObject {
            put("topic_id", topicId)
            put("minutes", (old?.int("minutes") ?: 0) + minutes)
            put("best_score", maxOf(old?.int("best_score") ?: score, score))
            put("mastered_at", old?.text("mastered_at") ?: masteredAt)
        }

        /**
         * Whether [old] should be fetched again: missing, for another child, enrolment, class or bundle (none recorded
         * counts as another), older than [REFRESH_MS] ([EMPTY_REFRESH_MS] when it has no topics), or stamped in the
         * future (the clock was set back).
         */
        fun isDue(old: StudyContent?, childId: String, enrolmentId: String?, classLevel: String, bundleVersion: Int, nowMillis: Long): Boolean {
            if (old == null) return true
            if (old.childId != childId || old.enrolmentId != enrolmentId || old.classLevel != classLevel) return true
            if (old.bundleVersion != bundleVersion) return true
            val at = old.refreshedAt ?: return true
            val every = if (old.topics.isEmpty()) EMPTY_REFRESH_MS else REFRESH_MS
            return nowMillis - at >= every || nowMillis < at
        }
    }
}

/** A read-only view of the cache file. Rows are kept as the server sent them. */
class StudyContent(val root: JsonObject) {
    val childId: String? get() = root.text("child_id")
    val refreshedAt: Long? get() = (root["refreshed_at"] as? JsonPrimitive)?.takeIf { !it.isString }?.longOrNull
    /** The versionCode of the app whose bundle built this cache; null in a cache written before it was recorded. */
    val bundleVersion: Int? get() = (root["bundle_version"] as? JsonPrimitive)?.takeIf { !it.isString }?.intOrNull
    val firstName: String get() = root.text("first_name") ?: ""
    val classLevel: String get() = root.text("class_level") ?: ""
    val enrolmentId: String? get() = root.text("enrolment_id")
    val term1Start: String? get() = root.text("term1_start")
    val subjects: List<JsonObject> get() = list("subjects")
    val topics: List<JsonObject> get() = list("topics")
    val lessons: List<JsonObject> get() = list("lessons")
    val questions: List<JsonObject> get() = list("questions")
    val progress: List<JsonObject> get() = list("progress")

    private fun list(key: String): List<JsonObject> = (root[key] as? JsonArray)?.map { it.jsonObject } ?: emptyList()
}

internal fun JsonObject.text(key: String): String? = (get(key) as? JsonPrimitive)?.takeIf { it.isString }?.content

internal fun JsonObject.int(key: String): Int? = (get(key) as? JsonPrimitive)?.intOrNull

internal fun JsonObject.bool(key: String): Boolean? = (get(key) as? JsonPrimitive)?.booleanOrNull

internal fun JsonElement?.strings(): List<String> =
    (this as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content } ?: emptyList()
