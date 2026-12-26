package org.novrin.study.domain

/**
 * The small part of markdown the lessons use (docs/specs/STUDY_APP.md §3): headings, paragraphs, **bold**, *italic*,
 * `code`, bullet and numbered lists, simple pipe tables and fenced code blocks. Anything else is shown as text.
 */
object Markdown {
    /** A run of text with one style. */
    data class Span(val text: String, val bold: Boolean = false, val italic: Boolean = false, val code: Boolean = false)

    sealed interface Block
    data class Heading(val level: Int, val text: List<Span>) : Block
    data class Paragraph(val text: List<Span>) : Block
    data class BulletList(val items: List<List<Span>>) : Block
    data class NumberedList(val start: Int, val items: List<List<Span>>) : Block
    data class Table(val header: List<List<Span>>, val rows: List<List<List<Span>>>) : Block
    data class Code(val text: String) : Block

    private val heading = Regex("""^(#{1,6})\s+(.*?)\s*#*\s*$""")
    private val bullet = Regex("""^\s*[-*+]\s+(.*)$""")
    private val numbered = Regex("""^\s*(\d+)[.)]\s+(.*)$""")
    private val tableSeparator = Regex("""^\s*\|?\s*:?-{3,}:?\s*(\|\s*:?-{3,}:?\s*)*\|?\s*$""")

    fun parse(source: String): List<Block> {
        val lines = source.replace("\r\n", "\n").split('\n')
        val blocks = mutableListOf<Block>()
        val paragraph = mutableListOf<String>()
        fun flush() {
            if (paragraph.isNotEmpty()) blocks += Paragraph(inline(paragraph.joinToString(" ") { it.trim() }))
            paragraph.clear()
        }
        var i = 0
        while (i < lines.size) {
            val line = lines[i]
            when {
                line.trimStart().startsWith("```") -> {
                    flush()
                    val code = mutableListOf<String>()
                    i++
                    while (i < lines.size && !lines[i].trimStart().startsWith("```")) code += lines[i++]
                    blocks += Code(code.joinToString("\n"))
                }
                line.isBlank() -> flush()
                heading.matches(line) -> {
                    flush()
                    val m = heading.find(line)!!
                    blocks += Heading(m.groupValues[1].length, inline(m.groupValues[2]))
                }
                line.trimStart().startsWith("|") && i + 1 < lines.size && tableSeparator.matches(lines[i + 1]) -> {
                    flush()
                    val header = cells(line)
                    i += 2
                    val rows = mutableListOf<List<List<Span>>>()
                    while (i < lines.size && lines[i].trimStart().startsWith("|")) rows += cells(lines[i++])
                    blocks += Table(header, rows)
                    continue
                }
                bullet.matches(line) -> {
                    flush()
                    val items = mutableListOf<List<Span>>()
                    while (i < lines.size && bullet.matches(lines[i])) items += inline(bullet.find(lines[i++])!!.groupValues[1])
                    blocks += BulletList(items)
                    continue
                }
                numbered.matches(line) -> {
                    flush()
                    val start = numbered.find(line)!!.groupValues[1].toInt()
                    val items = mutableListOf<List<Span>>()
                    while (i < lines.size && numbered.matches(lines[i])) items += inline(numbered.find(lines[i++])!!.groupValues[2])
                    blocks += NumberedList(start, items)
                    continue
                }
                else -> paragraph += line
            }
            i++
        }
        flush()
        return blocks
    }

    private fun cells(line: String): List<List<Span>> {
        var row = line.trim()
        if (row.startsWith("|")) row = row.substring(1)
        if (row.endsWith("|") && !row.endsWith("\\|")) row = row.dropLast(1)
        val out = mutableListOf<String>()
        val cell = StringBuilder()
        var j = 0
        while (j < row.length) {
            val c = row[j]
            if (c == '\\' && j + 1 < row.length && row[j + 1] == '|') {
                cell.append("\\|")
                j += 2
                continue
            }
            if (c == '|') {
                out += cell.toString()
                cell.clear()
            } else {
                cell.append(c)
            }
            j++
        }
        out += cell.toString()
        return out.map { inline(it.trim()) }
    }

    /** Inline styles of one line. An opening `*` or `_` must be followed by a non-space, so "2 * 3" stays as written. */
    fun inline(text: String): List<Span> = merge(inline(text, bold = false, italic = false))

    private fun inline(s: String, bold: Boolean, italic: Boolean): List<Span> {
        val out = mutableListOf<Span>()
        val buf = StringBuilder()
        fun flush() {
            if (buf.isNotEmpty()) out += Span(buf.toString(), bold, italic)
            buf.clear()
        }
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '\\' && i + 1 < s.length && s[i + 1] in ESCAPABLE) {
                buf.append(s[i + 1])
                i += 2
                continue
            }
            if (c == '`') {
                val end = s.indexOf('`', i + 1)
                if (end > i) {
                    flush()
                    out += Span(s.substring(i + 1, end), bold, italic, code = true)
                    i = end + 1
                    continue
                }
            }
            if ((c == '*' || c == '_') && i + 1 < s.length && s[i + 1] == c) {
                val end = closing(s, "$c$c", i + 2)
                if (end > i + 2 && opens(s, i, 2)) {
                    flush()
                    out += inline(s.substring(i + 2, end), bold = true, italic = italic)
                    i = end + 2
                    continue
                }
                buf.append(c).append(c)
                i += 2
                continue
            }
            if (c == '*' || c == '_') {
                val end = closing(s, c.toString(), i + 1)
                if (end > i + 1 && opens(s, i, 1)) {
                    flush()
                    out += inline(s.substring(i + 1, end), bold = bold, italic = true)
                    i = end + 1
                    continue
                }
            }
            buf.append(c)
            i++
        }
        flush()
        return out
    }

    /** A delimiter of [width] at [at] opens: a non-space follows, and `_` is not inside a word (snake_case). */
    private fun opens(s: String, at: Int, width: Int): Boolean {
        val next = s.getOrNull(at + width) ?: return false
        if (next.isWhitespace()) return false
        return !(s[at] == '_' && at > 0 && s[at - 1].isLetterOrDigit())
    }

    /** The next [delim] from [from] that has a non-space before it and is not part of a longer run, or -1. */
    private fun closing(s: String, delim: String, from: Int): Int {
        var j = s.indexOf(delim, from)
        while (j >= 0) {
            val before = s.getOrNull(j - 1)
            val after = s.getOrNull(j + delim.length)
            val longer = delim.length == 1 && (after == delim[0] || before == delim[0])
            val inWord = delim[0] == '_' && after != null && after.isLetterOrDigit()
            if (before != null && !before.isWhitespace() && !longer && !inWord) return j
            j = s.indexOf(delim, j + delim.length)
        }
        return -1
    }

    private fun merge(spans: List<Span>): List<Span> {
        val out = mutableListOf<Span>()
        for (span in spans) {
            val last = out.lastOrNull()
            if (last != null && last.bold == span.bold && last.italic == span.italic && last.code == span.code) {
                out[out.lastIndex] = last.copy(text = last.text + span.text)
            } else {
                out += span
            }
        }
        return out
    }

    private const val ESCAPABLE = "\\*_`|#"
}
