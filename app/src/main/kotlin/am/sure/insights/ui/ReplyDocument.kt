package am.sure.insights.ui

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import org.commonmark.ext.gfm.tables.TableBlock
import org.commonmark.ext.gfm.tables.TableCell
import org.commonmark.ext.gfm.tables.TablesExtension
import org.commonmark.node.*
import org.commonmark.parser.Parser

/** The parser only produces local text and spans. There is no HTML renderer, image loader or link handler. */
internal class ReplyDocument(val blocks: List<Part>) {
    sealed interface Part { val spoken: String }
    enum class Kind { Paragraph, Heading, Quote, Code }
    data class Line(val value: AnnotatedString, val kind: Kind, val marker: String? = null) : Part {
        override val spoken = listOfNotNull(marker, value.text).joinToString(" ")
    }
    data class Table(val rows: List<List<AnnotatedString>>, val trailing: Set<Int>) : Part {
        override val spoken = rows.joinToString("\n") { row -> row.joinToString(", ") { it.text } }
    }
    data object Rule : Part { override val spoken = "" }
    val spoken = blocks.joinToString("\n") { it.spoken }

    companion object {
        private val parser = Parser.builder()
            .maxOpenBlockParsers(24)
            .maxInlineNesting(24)
            .extensions(listOf(TablesExtension.builder().maxCells(512).build()))
            .build()

        fun parse(source: String): ReplyDocument {
            fun plain() = ReplyDocument(listOf(Line(AnnotatedString(source), Kind.Paragraph)))
            if (source.length > 32_768) return plain()
            return try {
                val blocks = mutableListOf<Part>()
                parser.parse(source).children().forEach { blocks.addBlock(it) }
                if (blocks.size > 192 || blocks.none { it.spoken.isNotBlank() }) plain() else ReplyDocument(blocks)
            } catch (_: IllegalArgumentException) {
                plain()
            }
        }

        private fun Node.children() = generateSequence(firstChild) { it.next }

        private fun MutableList<Part>.addBlock(node: Node, quote: Boolean = false, marker: String? = null) {
            when (node) {
                is ThematicBreak -> add(Rule)
                is FencedCodeBlock -> add(Line(AnnotatedString(node.literal.trimEnd('\n')), Kind.Code, marker))
                is IndentedCodeBlock -> add(Line(AnnotatedString(node.literal.trimEnd('\n')), Kind.Code, marker))
                is BlockQuote -> node.children().forEach { addBlock(it, true, marker) }
                is ListBlock -> {
                    val start = (node as? OrderedList)?.markerStartNumber ?: 1
                    node.children().forEachIndexed { index, item ->
                        val prefix = if (node is OrderedList) "${start + index}." else "•"
                        item.children().forEachIndexed { line, child -> addBlock(child, quote, prefix.takeIf { line == 0 }) }
                    }
                }
                is TableBlock -> {
                    val trailing = mutableSetOf<Int>()
                    val rows = node.children().flatMap { it.children() }.map { row ->
                        row.children().mapIndexed { index, cell ->
                            if ((cell as? TableCell)?.alignment == TableCell.Alignment.RIGHT) trailing.add(index)
                            cell.inline()
                        }.toList()
                    }.toList()
                    if (rows.isNotEmpty()) add(Table(rows, trailing))
                }
                is LinkReferenceDefinition -> Unit
                else -> {
                    val kind = when {
                        node is Heading -> Kind.Heading
                        quote -> Kind.Quote
                        else -> Kind.Paragraph
                    }
                    add(Line(node.inline(), kind, marker))
                }
            }
        }

        private fun Node.inline() = buildAnnotatedString { inlineNode(this@inline) }

        private fun AnnotatedString.Builder.inlineNode(node: Node) {
            when (node) {
                is Text -> append(node.literal)
                is SoftLineBreak, is HardLineBreak -> append('\n')
                is HtmlInline -> append(node.literal)
                is HtmlBlock -> append(node.literal)
                is Code -> {
                    pushStyle(SpanStyle(fontFamily = FontFamily.Monospace))
                    append(node.literal)
                    pop()
                }
                else -> {
                    val style = when (node) {
                        is Emphasis -> SpanStyle(fontStyle = FontStyle.Italic)
                        is StrongEmphasis -> SpanStyle(fontWeight = FontWeight.Bold)
                        else -> null
                    }
                    if (style != null) pushStyle(style)
                    node.children().forEach { inlineNode(it) }
                    if (style != null) pop()
                }
            }
        }
    }
}

private val words = Regex("""\S+""")

/** Mask a whole numeric word, including an adjacent currency sign, across inline style boundaries. */
internal fun AnnotatedString.hiddenAmounts(): AnnotatedString {
    if (text.none(Char::isDigit)) return this
    val source = this
    return buildAnnotatedString {
        var start = 0
        for (match in words.findAll(source.text)) {
            if (match.value.none(Char::isDigit)) continue
            append(source.subSequence(start, match.range.first))
            append("••••")
            start = match.range.last + 1
        }
        append(source.subSequence(start, source.length))
    }
}

/** Step faster through long replies, finishing the word if it is nearby. Offsets are UTF-16 boundaries. */
internal fun revealSteps(text: String): List<Int> = buildList {
    val characters = java.text.BreakIterator.getCharacterInstance().apply { setText(text) }
    var end = 0
    while (end < text.length) {
        val target = end + maxOf(2, (text.length - end) / 25)
        end = if (target >= text.length) text.length else characters.following(target - 1)
        var extra = 0
        while (end < text.length && !text[end].isWhitespace() && extra++ < 16) {
            end = characters.following(end)
        }
        add(end)
    }
}
