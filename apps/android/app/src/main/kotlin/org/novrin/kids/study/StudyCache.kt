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
import kotlinx.serialization.json.put
import org.novrin.kids.sync.Backend
import java.io.File
import java.io.IOException

/** One text file, behind an interface so tests can keep it in memory. */
interface TextFile {
    fun read(): String?

    /** Replaces the whole file; when this returns the new text is on disk. */
    fun write(text: String)
}

/** [TextFile] in app-private storage. Written to a temporary file and renamed, so a crash never leaves half a file. */
class PrivateFile(private val file: File) : TextFile {
    override fun read(): String? = try { if (file.exists()) file.readText() else null } catch (e: IOException) { null }

    override fun write(text: String) {
        file.parentFile?.mkdirs()
        val tmp = File(file.path + ".tmp")
        tmp.outputStream().use { out -> out.write(text.toByteArray(Charsets.UTF_8)); out.fd.sync() }
        if (!tmp.renameTo(file)) throw IOException("could not replace ${file.name}")
    }
}

/**
 * The approved study content of the enrolled child, cached for Novrin Study (docs/specs/STUDY_APP.md §6): the class,
 * the chosen subjects, the approved topics, lessons and questions of that class, and the child's topic progress.
 *
 * [refresh] runs during sync. The cache is replaced only when every fetch succeeded, so a failure keeps the last good
 * copy. Topic-test answers live only here, in app-private storage; Novrin Study never receives them.
 */
class StudyCache(private val file: TextFile) {
    /** The cached content, or null before the first successful refresh. */
    fun load(): StudyContent? = file.read()?.let {
        try { StudyContent(Json.parseToJsonElement(it).jsonObject) } catch (e: RuntimeException) { null }
    }

    /**
     * Fetches everything for [childId] and replaces the cache. Throws (keeping the old cache) on any failure: an
     * [IOException] only for the network or an HTTP status, a [RuntimeException] for data it cannot use. A child
     * with no active enrolment gets an empty cache, so a removed class is never served from an old one.
     */
    fun refresh(backend: Backend, childId: String) {
        val child = rows(backend.rest("GET", "/rest/v1/child?id=eq.$childId&select=id,name,current_class_level")).firstOrNull()
            ?: throw IllegalStateException("child not readable")
        val enrolment = rows(backend.rest("GET", "/rest/v1/enrolment?child_id=eq.$childId&status=eq.active" +
            "&select=id,class_level,session&order=created_at.desc&limit=1")).firstOrNull()
        val classLevel = enrolment?.text("class_level") ?: child.text("current_class_level") ?: ""
        val firstName = (child.text("name") ?: "").trim().split(Regex("\\s+")).first()
        if (enrolment == null) {
            write(firstName, classLevel, null, null, emptyList(), emptyList(), emptyList(), emptyList(), emptyList())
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
        val topics = chunked(subjectIds) { ids ->
            paged(backend, "/rest/v1/topic?subject_id=in.(${ids.joinToString(",")})&status=eq.approved" +
                "&select=id,subject_id,term,week,ord,title&order=term,week,ord,id")
        }
        val topicIds = topics.mapNotNull { it.text("id") }
        val lessons = chunked(topicIds) { ids ->
            paged(backend, "/rest/v1/lesson?topic_id=in.(${ids.joinToString(",")})&status=eq.approved" +
                "&select=id,topic_id,ord,title,body&order=topic_id,ord")
        }
        // Practice first, then the test, each in the author's order (ord), id breaking ties so it is stable across syncs.
        val questions = chunked(topicIds) { ids ->
            paged(backend, "/rest/v1/question?topic_id=in.(${ids.joinToString(",")})&status=eq.approved" +
                "&select=id,topic_id,kind,body,options,answer,explanation,is_topic_test,ord&order=is_topic_test,ord,id")
        }
        val progress = rows(backend.rest("GET", "/rest/v1/topic_progress?enrolment_id=eq.$enrolmentId" +
            "&select=topic_id,minutes,best_score,mastered_at"))
        write(firstName, classLevel, enrolmentId, term1Start, subjects, topics, lessons, questions, progress)
    }

    /** Replaces one topic's progress row in the cache (after a topic test), so `topics` shows it before the next sync. */
    fun putProgress(row: JsonObject) {
        val content = load() ?: return
        val topicId = row.text("topic_id")
        val progress = content.progress.filter { it.text("topic_id") != topicId } + row
        file.write(JsonObject(content.root + ("progress" to JsonArray(progress))).toString())
    }

    private fun write(
        firstName: String, classLevel: String, enrolmentId: String?, term1Start: String?, subjects: List<JsonObject>,
        topics: List<JsonObject>, lessons: List<JsonObject>, questions: List<JsonObject>, progress: List<JsonObject>,
    ) {
        val root = buildJsonObject {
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
        file.write(root.toString())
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
    }
}

/** A read-only view of the cache file. Rows are kept as the server sent them. */
class StudyContent(val root: JsonObject) {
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
