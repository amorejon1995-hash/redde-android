package com.onyx.app.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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

/**
 * Render de Markdown BÁSICO de R0 (viabilidad §E.5): párrafos, encabezados, listas,
 * bloques de código y énfasis/código en línea. Sin WebView ni tarjetas ricas (eso es R1+).
 */
@Composable
fun MarkdownText(text: String, modifier: Modifier = Modifier) {
    val blocks = rememberBlocks(text)
    Column(modifier = modifier) {
        for (block in blocks) {
            when (block) {
                is MdBlock.Code -> Text(
                    text = block.text,
                    fontFamily = FontFamily.Monospace,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.fillMaxWidth()
                        .background(Color(0x22000000))
                        .padding(8.dp),
                )
                is MdBlock.Heading -> Text(
                    text = inline(block.text),
                    style = if (block.level <= 1) MaterialTheme.typography.titleMedium
                    else MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(top = 6.dp, bottom = 2.dp),
                )
                is MdBlock.Bullet -> Text(
                    text = inline("•  " + block.text),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(start = 8.dp, top = 1.dp, bottom = 1.dp),
                )
                is MdBlock.Paragraph -> Text(
                    text = inline(block.text),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(top = 2.dp, bottom = 2.dp),
                )
            }
        }
    }
}

private sealed interface MdBlock {
    data class Paragraph(val text: String) : MdBlock
    data class Heading(val level: Int, val text: String) : MdBlock
    data class Bullet(val text: String) : MdBlock
    data class Code(val text: String) : MdBlock
}

private fun rememberBlocks(text: String): List<MdBlock> {
    val blocks = mutableListOf<MdBlock>()
    val paragraph = StringBuilder()
    var inCode = false
    val code = StringBuilder()
    fun flushParagraph() {
        if (paragraph.isNotBlank()) blocks += MdBlock.Paragraph(paragraph.toString().trim())
        paragraph.clear()
    }
    for (line in text.lines()) {
        when {
            line.trimStart().startsWith("```") -> {
                if (inCode) {
                    blocks += MdBlock.Code(code.toString().trimEnd())
                    code.clear()
                    inCode = false
                } else {
                    flushParagraph()
                    inCode = true
                }
            }
            inCode -> code.appendLine(line)
            line.isBlank() -> flushParagraph()
            line.trimStart().startsWith("#") -> {
                flushParagraph()
                val trimmed = line.trimStart()
                val level = trimmed.takeWhile { it == '#' }.length
                if (level in 1..6 && trimmed.getOrNull(level) == ' ') {
                    blocks += MdBlock.Heading(level, trimmed.drop(level).trim())
                } else {
                    paragraph.appendLine(line)
                }
            }
            line.trimStart().startsWith("- ") || line.trimStart().startsWith("* ") -> {
                flushParagraph()
                blocks += MdBlock.Bullet(line.trimStart().drop(2))
            }
            else -> paragraph.appendLine(line)
        }
    }
    if (inCode && code.isNotBlank()) blocks += MdBlock.Code(code.toString().trimEnd())
    flushParagraph()
    return blocks
}

/** Énfasis en línea: **negrita**, *cursiva* y `código`. Todo lo demás, texto plano. */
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
            text[i] == '`' -> {
                val end = text.indexOf('`', i + 1)
                if (end > i) {
                    withStyle(SpanStyle(fontFamily = FontFamily.Monospace)) { append(text.substring(i + 1, end)) }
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
