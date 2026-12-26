package org.novrin.kids.study

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import java.io.InputStream

/**
 * The lessons that ship inside the app (`apps/study-bundle/study-lessons.json`, docs/specs/STUDY_APP.md "Bundled
 * lessons"), joined to the server's topic rows, which stay the source of topic ids.
 */
object StudyBundle {
    /** The first line of a format-1 bundle; each later line holds one topic (then `,`), the last closes the array. */
    private const val HEADER = "{\"format\":1,"

    /** How scripts/build-study-bundle.mjs starts every topic line: `class_level` is its first key. */
    private const val CLASS_PREFIX = "{\"class_level\":\""

    /**
     * The bundled topics of [classLevel] (compared ignoring case), read one line at a time so only one topic of other
     * classes is ever in memory. A line that starts with another class is skipped unparsed, which halves the work on a
     * low-end phone; a line in any other key order is parsed and checked. Throws [IllegalArgumentException] for a
     * bundle of another format.
     */
    fun topics(input: InputStream, classLevel: String): List<JsonObject> = input.bufferedReader(Charsets.UTF_8).useLines { lines ->
        val it = lines.iterator()
        require(it.hasNext() && it.next().startsWith(HEADER)) { "unknown lesson bundle format" }
        it.asSequence()
            .map { line -> line.trim().removeSuffix(",") }
            .filter { line -> line.startsWith("{") && !ofOtherClass(line, classLevel) }
            .map { line -> Json.parseToJsonElement(line).jsonObject }
            .filter { t -> t.text("class_level").equals(classLevel, ignoreCase = true) }
            .toList()
    }

    /** Whether [line] starts with a `class_level` other than [classLevel] (ignoring case). False when it starts otherwise. */
    private fun ofOtherClass(line: String, classLevel: String): Boolean {
        if (!line.startsWith(CLASS_PREFIX)) return false
        val end = line.indexOf('"', CLASS_PREFIX.length)
        if (end < 0) return false
        val value = line.substring(CLASS_PREFIX.length, end)
        if ('\\' in value) return false // an escape: let the parser decide
        return !value.equals(classLevel, ignoreCase = true)
    }

    /** The cached topics, lessons and questions, and the bundled topics left out for want of a server row. */
    class Joined(val topics: List<JsonObject>, val lessons: List<JsonObject>, val questions: List<JsonObject>, val unmatched: List<String>)

    /**
     * Joins [serverTopics] (rows of [subjects], all of the child's class) to [bundled] (already of that class) by subject
     * code, term, week and ord. A server topic keeps its id and title (the bundle's when blank) and gets the bundled
     * lessons and questions, which carry its id as `topic_id`. A server topic with no bundled content is left out
     * (nothing to study); so is a bundled topic of a listed subject with no server row (no id to record progress
     * against), which is named in [Joined.unmatched]. Of bundled topics with the same key, the first is kept.
     */
    fun join(subjects: List<JsonObject>, serverTopics: List<JsonObject>, bundled: List<JsonObject>): Joined {
        val codeOf = subjects.associate { it.text("id") to it.text("code")?.uppercase() }
        val byKey = LinkedHashMap<String, JsonObject>()
        bundled.forEach { byKey.putIfAbsent(key(it.text("subject_code")?.uppercase(), it), it) }
        val topics = mutableListOf<JsonObject>()
        val lessons = mutableListOf<JsonObject>()
        val questions = mutableListOf<JsonObject>()
        val used = HashSet<String>()
        for (row in serverTopics) {
            val id = row.text("id") ?: continue
            val k = key(codeOf[row.text("subject_id")], row)
            val b = byKey[k] ?: continue
            if (!used.add(k)) continue
            val title = row.text("title")?.takeIf { it.isNotBlank() } ?: b.text("title") ?: ""
            topics += JsonObject(row + ("title" to JsonPrimitive(title)))
            b.list("lessons").forEach { l ->
                val ord = l.int("ord") ?: 0
                lessons += buildJsonObject {
                    put("id", "$id-l$ord"); put("topic_id", id); put("ord", ord)
                    put("title", l.text("title")); put("body", l.text("body"))
                }
            }
            b.list("questions").forEach { q -> questions += JsonObject(q + ("topic_id" to JsonPrimitive(id))) }
        }
        val codes = codeOf.values.toSet()
        val unmatched = byKey.filter { (k, b) -> k !in used && b.text("subject_code")?.uppercase() in codes }.keys.toList()
        return Joined(topics, lessons, questions, unmatched)
    }

    private fun key(code: String?, t: JsonObject) = "$code-${t.int("term")}-${t.int("week")}-${t.int("ord")}"

    private fun JsonObject.list(key: String): List<JsonObject> =
        (get(key) as? JsonArray)?.map { it.jsonObject } ?: emptyList()
}
