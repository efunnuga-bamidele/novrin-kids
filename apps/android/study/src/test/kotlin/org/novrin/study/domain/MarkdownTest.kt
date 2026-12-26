package org.novrin.study.domain

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.novrin.study.domain.Markdown.Span

class MarkdownTest {
    @Test fun `blocks the lessons use`() {
        val blocks = Markdown.parse(
            """
            # Title
            First line
            second line.

            - one
            - **two**

            3. three
            4. four

            | A | B |
            |---|:-:|
            | 1 | *2* |

            ```
            x = 1 * 2
            ```
            """.trimIndent(),
        )
        assertEquals(
            listOf(
                Markdown.Heading(1, listOf(Span("Title"))),
                Markdown.Paragraph(listOf(Span("First line second line."))),
                Markdown.BulletList(listOf(listOf(Span("one")), listOf(Span("two", bold = true)))),
                Markdown.NumberedList(3, listOf(listOf(Span("three")), listOf(Span("four")))),
                Markdown.Table(listOf(listOf(Span("A")), listOf(Span("B"))), listOf(listOf(listOf(Span("1")), listOf(Span("2", italic = true))))),
                Markdown.Code("x = 1 * 2"),
            ),
            blocks,
        )
    }

    @Test fun `inline styles`() {
        assertEquals(
            listOf(Span("a "), Span("bold", bold = true), Span(" and "), Span("it", italic = true), Span(" "), Span("x+1", code = true)),
            Markdown.inline("a **bold** and _it_ `x+1`"),
        )
    }

    @Test fun `stray markers stay as written`() {
        assertEquals(listOf(Span("2 * 3 * 4 = 24")), Markdown.inline("2 * 3 * 4 = 24"))
        assertEquals(listOf(Span("snake_case_name")), Markdown.inline("snake_case_name"))
        assertEquals(listOf(Span("a *literal* star")), Markdown.inline("""a \*literal\* star"""))
        assertEquals(listOf(Span("unclosed **bold")), Markdown.inline("unclosed **bold"))
    }
}
