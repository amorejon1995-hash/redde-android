package com.onyx.app.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Divider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp

/**
 * Render de Markdown de la 1.0: párrafos, encabezados, listas (con viñetas, numeradas
 * y de tareas), citas, tablas, reglas, bloques de código con idioma y botón Copiar, y
 * énfasis/código/enlaces/tachado en línea. Sin WebView: las tarjetas HTML y los bloques
 * web quedan fuera (ver PROYECTO.md, divergencia JCEF).
 *
 * El parser es una función pura ([parseMarkdown]) para poder probarlo sin UI.
 */
@Composable
fun MarkdownText(text: String, modifier: Modifier = Modifier) {
    val blocks = remember(text) { parseMarkdown(text) }
    val clipboard = LocalClipboardManager.current
    Column(modifier = modifier) {
        for (block in blocks) {
            when (block) {
                is MdBlock.Code -> Column(
                    modifier = Modifier.fillMaxWidth()
                        .background(Color(0x22000000))
                        .padding(8.dp),
                ) {
                    Row(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = block.language.ifBlank { "code" },
                            style = MaterialTheme.typography.labelSmall,
                            color = Color(0xFF888888),
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = { clipboard.setText(AnnotatedString(block.text)) }) {
                            Text("Copiar", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                    Text(
                        text = block.text,
                        fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                is MdBlock.Heading -> Text(
                    text = inline(block.text),
                    style = if (block.level <= 1) MaterialTheme.typography.titleMedium
                    else MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(top = 6.dp, bottom = 2.dp),
                )
                is MdBlock.Bullet -> Text(
                    text = inline(block.marker + block.text),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(start = 8.dp, top = 1.dp, bottom = 1.dp),
                )
                is MdBlock.Quote -> Text(
                    text = inline("┃  " + block.text),
                    style = MaterialTheme.typography.bodyMedium,
                    fontStyle = FontStyle.Italic,
                    color = Color(0xFF666666),
                    modifier = Modifier.padding(start = 4.dp, top = 2.dp, bottom = 2.dp),
                )
                is MdBlock.Table -> Column(
                    modifier = Modifier.fillMaxWidth()
                        .background(Color(0x11000000))
                        .padding(6.dp),
                ) {
                    for ((index, row) in block.rows.withIndex()) {
                        Text(
                            text = row.joinToString("  │  "),
                            fontFamily = FontFamily.Monospace,
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = if (index == 0) FontWeight.Bold else FontWeight.Normal,
                        )
                        if (index == 0) Divider(modifier = Modifier.padding(vertical = 2.dp))
                    }
                }
                MdBlock.Rule -> Divider(modifier = Modifier.padding(vertical = 6.dp))
                is MdBlock.Paragraph -> Text(
                    text = inline(block.text),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(top = 2.dp, bottom = 2.dp),
                )
            }
        }
    }
}

sealed interface MdBlock {
    data class Paragraph(val text: String) : MdBlock
    data class Heading(val level: Int, val text: String) : MdBlock
    data class Bullet(val marker: String, val text: String) : MdBlock
    data class Quote(val text: String) : MdBlock
    data class Code(val language: String, val text: String) : MdBlock
    data class Table(val rows: List<List<String>>) : MdBlock
    data object Rule : MdBlock
}

private val orderedItem = Regex("""^(\d+)[.)]\s+(.*)$""")

/** Parser puro de bloques: testeable sin Compose (ver MarkdownParseTest). */
fun parseMarkdown(text: String): List<MdBlock> {
    val blocks = mutableListOf<MdBlock>()
    val paragraph = StringBuilder()
    var inCode = false
    var codeLanguage = ""
    val code = StringBuilder()
    val table = mutableListOf<List<String>>()
    fun flushParagraph() {
        if (paragraph.isNotBlank()) blocks += MdBlock.Paragraph(paragraph.toString().trim())
        paragraph.clear()
    }
    fun flushTable() {
        if (table.isNotEmpty()) {
            blocks += MdBlock.Table(table.toList())
            table.clear()
        }
    }
    fun flushAll() {
        flushParagraph()
        flushTable()
    }
    for (rawLine in text.lines()) {
        val line = rawLine
        val trimmed = line.trimStart()
        when {
            trimmed.startsWith("```") -> {
                if (inCode) {
                    blocks += MdBlock.Code(codeLanguage, code.toString().trimEnd())
                    code.clear()
                    codeLanguage = ""
                    inCode = false
                } else {
                    flushAll()
                    codeLanguage = trimmed.drop(3).trim()
                    inCode = true
                }
            }
            inCode -> code.appendLine(line)
            trimmed.startsWith("|") && trimmed.count { it == '|' } >= 2 -> {
                flushParagraph()
                val cells = trimmed.trim().trim('|').split('|').map { it.trim() }
                // La fila separadora |---|---| no se pinta.
                if (!cells.all { it.matches(Regex("""^:?-{2,}:?$""")) }) table += cells
            }
            line.isBlank() -> flushAll()
            trimmed == "---" || trimmed == "***" || trimmed == "___" -> {
                flushAll()
                blocks += MdBlock.Rule
            }
            trimmed.startsWith("#") -> {
                flushAll()
                val level = trimmed.takeWhile { it == '#' }.length
                if (level in 1..6 && trimmed.getOrNull(level) == ' ') {
                    blocks += MdBlock.Heading(level, trimmed.drop(level).trim())
                } else {
                    paragraph.appendLine(line)
                }
            }
            trimmed.startsWith("> ") || trimmed == ">" -> {
                flushAll()
                blocks += MdBlock.Quote(trimmed.drop(1).trim())
            }
            trimmed.startsWith("- [ ] ") -> {
                flushAll()
                blocks += MdBlock.Bullet("☐  ", trimmed.drop(6))
            }
            trimmed.startsWith("- [x] ") || trimmed.startsWith("- [X] ") -> {
                flushAll()
                blocks += MdBlock.Bullet("☑  ", trimmed.drop(6))
            }
            trimmed.startsWith("- ") || trimmed.startsWith("* ") -> {
                flushAll()
                blocks += MdBlock.Bullet("•  ", trimmed.drop(2))
            }
            orderedItem.matches(trimmed) -> {
                flushAll()
                val match = orderedItem.matchEntire(trimmed)!!
                blocks += MdBlock.Bullet(match.groupValues[1] + ".  ", match.groupValues[2])
            }
            else -> {
                flushTable()
                paragraph.appendLine(line)
            }
        }
    }
    if (inCode && code.isNotBlank()) blocks += MdBlock.Code(codeLanguage, code.toString().trimEnd())
    flushAll()
    return blocks
}

/** Énfasis en línea: **negrita**, *cursiva*, `código`, ~~tachado~~ y [enlace](url). */
private fun inline(text: String): AnnotatedString = buildAnnotatedString {
    var i = 0
    while (i < text.length) {
        when {
            text.startsWith("**", i) -> {
                val end = text.indexOf("**", i + 2)
                if (end > i) {
                    withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(text.substring(i + 2, end)) }
                    i = end + 2
                } else {
                    append(text[i]); i++
                }
            }
            text.startsWith("~~", i) -> {
                val end = text.indexOf("~~", i + 2)
                if (end > i) {
                    withStyle(SpanStyle(textDecoration = TextDecoration.LineThrough)) {
                        append(text.substring(i + 2, end))
                    }
                    i = end + 2
                } else {
                    append(text[i]); i++
                }
            }
            text[i] == '`' -> {
                val end = text.indexOf('`', i + 1)
                if (end > i) {
                    withStyle(SpanStyle(fontFamily = FontFamily.Monospace)) { append(text.substring(i + 1, end)) }
                    i = end + 1
                } else {
                    append(text[i]); i++
                }
            }
            text[i] == '[' -> {
                val close = text.indexOf(']', i + 1)
                val open = if (close > i) text.indexOf('(', close) else -1
                val end = if (open > close) text.indexOf(')', open) else -1
                if (end > open) {
                    val label = text.substring(i + 1, close)
                    val url = text.substring(open + 1, end)
                    pushStringAnnotation("url", url)
                    withStyle(
                        SpanStyle(
                            color = Color(0xFF5B5BD6),
                            textDecoration = TextDecoration.Underline,
                        ),
                    ) { append(label) }
                    pop()
                    i = end + 1
                } else {
                    append(text[i]); i++
                }
            }
            text[i] == '*' -> {
                val end = text.indexOf('*', i + 1)
                if (end > i) {
                    withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { append(text.substring(i + 1, end)) }
                    i = end + 1
                } else {
                    append(text[i]); i++
                }
            }
            else -> {
                append(text[i]); i++
            }
        }
    }
}
