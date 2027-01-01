package com.wearbuddy.nxym.presentation

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.Text

/** 解析后的块级 Markdown 节点，便于测试与手表端轻量渲染。 */
internal sealed interface MarkdownBlock {
    data class Heading(val level: Int, val text: String) : MarkdownBlock
    data class Paragraph(val text: String) : MarkdownBlock
    data class CodeBlock(val language: String, val code: String) : MarkdownBlock
    data class Quote(val text: String) : MarkdownBlock
    data class ListItems(val items: List<ListItem>) : MarkdownBlock
    data class Table(val headers: List<String>, val rows: List<List<String>>) : MarkdownBlock
    data object Divider : MarkdownBlock

    data class ListItem(val indent: Int, val bullet: String, val text: String, val checked: Boolean? = null)
}

private val HEADING_REGEX = Regex("""^(#{1,6})\s+(.+?)\s*#*\s*$""")
private val HR_REGEX = Regex("""^\s*(?:-\s*-\s*-[- ]*|\*\s*\*\s*\*[* ]*|_\s*_\s*_[_ ]*)\s*$""")
private val UL_REGEX = Regex("""^(\s*)[-*+]\s+(?:\[([ xX])]\s+)?(.*)$""")
private val OL_REGEX = Regex("""^(\s*)(\d+)[.)]\s+(.*)$""")
private val TABLE_SEP_REGEX = Regex("""^\s*\|?(?:\s*:?-{3,}:?\s*\|)+\s*:?-{3,}:?\s*\|?\s*$""")

/** 将原始 Markdown 文本拆分为结构化块节点，兼容流式未闭合代码块。 */
internal fun parseMarkdownBlocks(raw: String): List<MarkdownBlock> {
    if (raw.isEmpty()) return emptyList()
    val lines = raw.replace("\r\n", "\n").split('\n')
    val blocks = mutableListOf<MarkdownBlock>()
    var i = 0

    while (i < lines.size) {
        val line = lines[i]
        val trimmed = line.trim()

        if (trimmed.isEmpty()) {
            i++
            continue
        }

        // 围栏代码块 ``` 或 ~~~
        if (trimmed.startsWith("```") || trimmed.startsWith("~~~")) {
            val fence = trimmed.take(3)
            val lang = trimmed.removePrefix(fence).trim().substringBefore(' ')
            val codeLines = mutableListOf<String>()
            i++
            while (i < lines.size && !lines[i].trim().startsWith(fence)) {
                codeLines += lines[i]
                i++
            }
            if (i < lines.size) i++ // 跳过闭合围栏
            blocks += MarkdownBlock.CodeBlock(lang, codeLines.joinToString("\n"))
            continue
        }

        // 分割线
        if (HR_REGEX.matches(line)) {
            blocks += MarkdownBlock.Divider
            i++
            continue
        }

        // 标题
        HEADING_REGEX.matchEntire(trimmed)?.let { match ->
            blocks += MarkdownBlock.Heading(match.groupValues[1].length, match.groupValues[2])
            i++
            continue
        }

        // 表格
        if (trimmed.contains('|') && i + 1 < lines.size && TABLE_SEP_REGEX.matches(lines[i + 1])) {
            val headers = splitTableCells(line)
            i += 2
            val rows = mutableListOf<List<String>>()
            while (i < lines.size && lines[i].trim().contains('|') && lines[i].trim().isNotEmpty()) {
                rows += splitTableCells(lines[i])
                i++
            }
            if (headers.isNotEmpty()) {
                blocks += MarkdownBlock.Table(headers, rows)
                continue
            }
        }

        // 引用块
        if (trimmed.startsWith(">")) {
            val quoteLines = mutableListOf<String>()
            while (i < lines.size && lines[i].trim().startsWith(">")) {
                quoteLines += lines[i].trim().removePrefix(">").removePrefix(" ")
                i++
            }
            blocks += MarkdownBlock.Quote(quoteLines.joinToString("\n"))
            continue
        }

        // 列表（无序 / 任务 / 有序）
        val firstListItem = parseListItem(line)
        if (firstListItem != null) {
            val items = mutableListOf(firstListItem)
            i++
            while (i < lines.size) {
                val next = parseListItem(lines[i]) ?: break
                items += next
                i++
            }
            blocks += MarkdownBlock.ListItems(items)
            continue
        }

        // 普通段落：合并连续普通行
        val paragraphLines = mutableListOf(line)
        i++
        while (i < lines.size) {
            val peek = lines[i]
            val peekTrimmed = peek.trim()
            if (
                peekTrimmed.isEmpty() ||
                peekTrimmed.startsWith("```") ||
                peekTrimmed.startsWith("~~~") ||
                peekTrimmed.startsWith(">") ||
                HR_REGEX.matches(peek) ||
                HEADING_REGEX.matches(peekTrimmed) ||
                parseListItem(peek) != null ||
                (peekTrimmed.contains('|') && i + 1 < lines.size && TABLE_SEP_REGEX.matches(lines[i + 1]))
            ) {
                break
            }
            paragraphLines += peek
            i++
        }
        blocks += MarkdownBlock.Paragraph(paragraphLines.joinToString("\n"))
    }

    return blocks
}

private fun parseListItem(line: String): MarkdownBlock.ListItem? {
    UL_REGEX.matchEntire(line)?.let { m ->
        val indent = m.groupValues[1].length / 2
        val checkChar = m.groupValues[2]
        val checked = when (checkChar) {
            "x", "X" -> true
            " " -> false
            else -> null
        }
        val bullet = when (checked) {
            true -> "☑"
            false -> "☐"
            null -> "•"
        }
        return MarkdownBlock.ListItem(indent, bullet, m.groupValues[3], checked)
    }
    OL_REGEX.matchEntire(line)?.let { m ->
        val indent = m.groupValues[1].length / 2
        return MarkdownBlock.ListItem(indent, "${m.groupValues[2]}.", m.groupValues[3])
    }
    return null
}

private fun splitTableCells(line: String): List<String> =
    line.trim().removePrefix("|").removeSuffix("|").split('|').map { it.trim() }

/**
 * 解析行内 Markdown（行内代码、链接、粗斜体、粗体、斜体、删除线、转义字符）。
 */
internal fun parseInlineMarkdown(
    text: String,
    primaryColor: Color,
    codeBackground: Color,
    mutedColor: Color,
    boldColor: Color
): AnnotatedString = buildAnnotatedString {
    var i = 0
    val n = text.length

    while (i < n) {
        val c = text[i]

        // 转义字符
        if (c == '\\' && i + 1 < n && text[i + 1] in "\\`*_{}[]()#+-.!~|") {
            append(text[i + 1])
            i += 2
            continue
        }

        // 行内代码 `code`
        if (c == '`') {
            val end = text.indexOf('`', i + 1)
            if (end > i + 1) {
                pushStyle(
                    SpanStyle(
                        fontFamily = FontFamily.Monospace,
                        background = codeBackground,
                        color = primaryColor,
                        fontSize = 11.5.sp
                    )
                )
                append(" ")
                append(text.substring(i + 1, end))
                append(" ")
                pop()
                i = end + 1
                continue
            }
        }

        // 链接 [label](url)
        if (c == '[') {
            val closeBracket = text.indexOf(']', i + 1)
            if (closeBracket > i && closeBracket + 1 < n && text[closeBracket + 1] == '(') {
                val closeParen = text.indexOf(')', closeBracket + 2)
                if (closeParen > closeBracket + 1) {
                    val label = text.substring(i + 1, closeBracket)
                    pushStyle(
                        SpanStyle(
                            color = primaryColor,
                            textDecoration = TextDecoration.Underline,
                            fontWeight = FontWeight.Medium
                        )
                    )
                    append(label.ifEmpty { text.substring(closeBracket + 2, closeParen) })
                    pop()
                    i = closeParen + 1
                    continue
                }
            }
        }

        // 粗斜体 ***text***
        if (text.startsWith("***", i)) {
            val end = text.indexOf("***", i + 3)
            if (end > i + 3) {
                pushStyle(SpanStyle(fontWeight = FontWeight.Bold, fontStyle = FontStyle.Italic, color = boldColor))
                append(parseInlineMarkdown(text.substring(i + 3, end), primaryColor, codeBackground, mutedColor, boldColor))
                pop()
                i = end + 3
                continue
            }
        }

        // 粗体 **text** 或 __text__
        if (text.startsWith("**", i) || text.startsWith("__", i)) {
            val delim = text.substring(i, i + 2)
            val end = text.indexOf(delim, i + 2)
            if (end > i + 2) {
                pushStyle(SpanStyle(fontWeight = FontWeight.Bold, color = boldColor))
                append(parseInlineMarkdown(text.substring(i + 2, end), primaryColor, codeBackground, mutedColor, boldColor))
                pop()
                i = end + 2
                continue
            }
        }

        // 删除线 ~~text~~
        if (text.startsWith("~~", i)) {
            val end = text.indexOf("~~", i + 2)
            if (end > i + 2) {
                pushStyle(SpanStyle(textDecoration = TextDecoration.LineThrough, color = mutedColor))
                append(parseInlineMarkdown(text.substring(i + 2, end), primaryColor, codeBackground, mutedColor, boldColor))
                pop()
                i = end + 2
                continue
            }
        }

        // 斜体 *text*
        if (c == '*' && i + 1 < n && !text[i + 1].isWhitespace()) {
            val end = text.indexOf('*', i + 1)
            if (end > i + 1 && !text[end - 1].isWhitespace()) {
                pushStyle(SpanStyle(fontStyle = FontStyle.Italic))
                append(parseInlineMarkdown(text.substring(i + 1, end), primaryColor, codeBackground, mutedColor, boldColor))
                pop()
                i = end + 1
                continue
            }
        }

        append(c)
        i++
    }
}

/**
 * 面向 Wear OS 圆屏优化的富格式 Markdown 文本组件。
 */
@Composable
fun MarkdownText(
    markdown: String,
    modifier: Modifier = Modifier,
    style: TextStyle = MaterialTheme.typography.bodySmall,
    color: Color = MaterialTheme.colorScheme.onSurface
) {
    val primary = MaterialTheme.colorScheme.primary
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val codeBg = MaterialTheme.colorScheme.surfaceContainerLow
    val boldColor = Color.White

    val blocks = remember(markdown) { parseMarkdownBlocks(markdown) }

    if (blocks.size == 1 && blocks[0] is MarkdownBlock.Paragraph) {
        val rawParagraph = (blocks[0] as MarkdownBlock.Paragraph).text
        val styled = remember(rawParagraph, primary, codeBg, muted) {
            parseInlineMarkdown(rawParagraph, primary, codeBg, muted, boldColor)
        }
        Text(text = styled, style = style, color = color, modifier = modifier)
        return
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        blocks.forEach { block ->
            when (block) {
                is MarkdownBlock.Heading -> {
                    val headingStyle = when (block.level) {
                        1 -> style.copy(fontSize = 15.sp, lineHeight = 19.sp, fontWeight = FontWeight.Bold)
                        2 -> style.copy(fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.Bold)
                        else -> style.copy(fontSize = 13.sp, lineHeight = 17.sp, fontWeight = FontWeight.SemiBold)
                    }
                    val headingColor = if (block.level <= 2) Color.White else primary
                    val styled = remember(block.text, primary, codeBg, muted) {
                        parseInlineMarkdown(block.text, primary, codeBg, muted, boldColor)
                    }
                    Text(text = styled, style = headingStyle, color = headingColor)
                }

                is MarkdownBlock.Paragraph -> {
                    val styled = remember(block.text, primary, codeBg, muted) {
                        parseInlineMarkdown(block.text, primary, codeBg, muted, boldColor)
                    }
                    Text(text = styled, style = style, color = color)
                }

                is MarkdownBlock.CodeBlock -> {
                    MarkdownCodeCard(language = block.language, code = block.code)
                }

                is MarkdownBlock.Quote -> {
                    val styled = remember(block.text, primary, codeBg, muted) {
                        parseInlineMarkdown(block.text, primary, codeBg, muted, boldColor)
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(IntrinsicSize.Min)
                    ) {
                        Box(
                            Modifier
                                .width(2.5.dp)
                                .fillMaxHeight()
                                .clip(RoundedCornerShape(2.dp))
                                .background(primary.copy(alpha = 0.75f))
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = styled,
                            style = style,
                            color = muted,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                is MarkdownBlock.ListItems -> {
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        block.items.forEach { item ->
                            val styled = remember(item.text, primary, codeBg, muted) {
                                parseInlineMarkdown(item.text, primary, codeBg, muted, boldColor)
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = (item.indent.coerceAtMost(3) * 8).dp),
                                verticalAlignment = Alignment.Top
                            ) {
                                Text(
                                    text = item.bullet,
                                    style = style,
                                    color = primary,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Spacer(Modifier.width(5.dp))
                                Text(
                                    text = styled,
                                    style = style,
                                    color = if (item.checked == true) muted else color,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }

                is MarkdownBlock.Table -> {
                    MarkdownTableCard(block.headers, block.rows, style)
                }

                MarkdownBlock.Divider -> {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .padding(vertical = 2.dp)
                            .height(1.dp)
                            .background(MaterialTheme.colorScheme.outlineVariant)
                    )
                }
            }
        }
    }
}

@Composable
private fun MarkdownCodeCard(language: String, code: String) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .padding(horizontal = 10.dp, vertical = 8.dp)
    ) {
        if (language.isNotBlank()) {
            Text(
                text = language,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
                fontFamily = FontFamily.Monospace,
                fontSize = 10.sp
            )
            Spacer(Modifier.height(4.dp))
        }
        Box(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
            Text(
                text = code.trimEnd(),
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp,
                lineHeight = 15.sp,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

@Composable
private fun MarkdownTableCard(
    headers: List<String>,
    rows: List<List<String>>,
    style: TextStyle
) {
    val primary = MaterialTheme.colorScheme.primary
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val codeBg = MaterialTheme.colorScheme.surfaceContainerLow
    val colCount = maxOf(headers.size, rows.maxOfOrNull { it.size } ?: 0)
    if (colCount == 0) return

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            for (col in 0 until colCount) {
                val cell = headers.getOrElse(col) { "" }
                Text(
                    text = parseInlineMarkdown(cell, primary, codeBg, muted, Color.White),
                    style = style.copy(fontWeight = FontWeight.Bold, fontSize = 11.sp),
                    color = primary,
                    modifier = Modifier.width(76.dp)
                )
            }
        }
        Box(
            Modifier
                .width((colCount * 86).dp)
                .height(1.dp)
                .background(MaterialTheme.colorScheme.outlineVariant)
        )
        rows.forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                for (col in 0 until colCount) {
                    val cell = row.getOrElse(col) { "" }
                    Text(
                        text = parseInlineMarkdown(cell, primary, codeBg, muted, Color.White),
                        style = style.copy(fontSize = 11.sp),
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.width(76.dp)
                    )
                }
            }
        }
    }
}
