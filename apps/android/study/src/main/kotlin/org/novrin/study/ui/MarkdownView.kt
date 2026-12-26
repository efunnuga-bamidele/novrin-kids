package org.novrin.study.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import org.novrin.study.domain.Markdown

/** A lesson page or question body in markdown (domain/Markdown.kt). */
@Composable
fun MarkdownText(source: String, modifier: Modifier = Modifier) {
    val blocks = remember(source) { Markdown.parse(source) }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        for (block in blocks) MarkdownBlock(block)
    }
}

@Composable
private fun MarkdownBlock(block: Markdown.Block) {
    val typo = MaterialTheme.typography
    val codeBg = MaterialTheme.colorScheme.surfaceVariant
    when (block) {
        is Markdown.Heading -> Text(
            styled(block.text, codeBg),
            style = when (block.level) {
                1 -> typo.headlineSmall
                2 -> typo.titleLarge
                else -> typo.titleMedium
            },
            fontWeight = FontWeight.Bold,
        )
        is Markdown.Paragraph -> Text(styled(block.text, codeBg), style = typo.bodyLarge)
        is Markdown.BulletList -> Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            for (item in block.items) ListItemRow("•", item, codeBg)
        }
        is Markdown.NumberedList -> Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            block.items.forEachIndexed { i, item -> ListItemRow("${block.start + i}.", item, codeBg) }
        }
        is Markdown.Table -> MarkdownTable(block, codeBg)
        is Markdown.Code -> Text(
            block.text,
            style = typo.bodyMedium,
            fontFamily = FontFamily.Monospace,
            softWrap = false,
            modifier = Modifier
                .fillMaxWidth()
                .background(codeBg, RoundedCornerShape(8.dp))
                .horizontalScroll(rememberScrollState())
                .padding(12.dp),
        )
    }
}

@Composable
private fun ListItemRow(marker: String, item: List<Markdown.Span>, codeBg: Color) {
    Row {
        Text(marker, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(end = 10.dp))
        Text(styled(item, codeBg), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun MarkdownTable(table: Markdown.Table, codeBg: Color) {
    val line = MaterialTheme.colorScheme.outline
    val columns = maxOf(table.header.size, table.rows.maxOfOrNull { it.size } ?: 0)
    Column(Modifier.fillMaxWidth().border(1.dp, line)) {
        TableRow(table.header, columns, header = true, background = codeBg, line = line, codeBg = codeBg)
        for (row in table.rows) TableRow(row, columns, header = false, background = Color.Transparent, line = line, codeBg = codeBg)
    }
}

@Composable
private fun TableRow(cells: List<List<Markdown.Span>>, columns: Int, header: Boolean, background: Color, line: Color, codeBg: Color) {
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).background(background)) {
        for (i in 0 until columns) {
            Text(
                styled(cells.getOrElse(i) { emptyList() }, codeBg),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (header) FontWeight.Bold else null,
                modifier = Modifier.weight(1f).fillMaxHeight().border(1.dp, line).padding(8.dp),
            )
        }
    }
}

private fun styled(spans: List<Markdown.Span>, codeBg: Color): AnnotatedString = buildAnnotatedString {
    for (span in spans) {
        withStyle(
            SpanStyle(
                fontWeight = if (span.bold) FontWeight.Bold else null,
                fontStyle = if (span.italic) FontStyle.Italic else null,
                fontFamily = if (span.code) FontFamily.Monospace else null,
                background = if (span.code) codeBg else Color.Unspecified,
            ),
        ) { append(span.text) }
    }
}
