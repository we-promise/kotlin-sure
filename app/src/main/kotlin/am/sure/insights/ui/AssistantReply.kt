package am.sure.insights.ui

import am.sure.core.domain.Message
import am.sure.insights.design.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

@Composable
internal fun AssistantReply(message: Message, chat: ChatState) {
    val parsed by produceState<ReplyDocument?>(null, message.text) {
        value = withContext(Dispatchers.Default) { ReplyDocument.parse(message.text) }
    }
    val document = parsed
    if (document == null) {
        Loading(1)
        return
    }
    val hidden = LocalPrivate.current
    var end by remember(document, hidden) {
        mutableIntStateOf(if (!hidden && chat.newReply == message.id) 0 else Int.MAX_VALUE)
    }
    LaunchedEffect(document, hidden) {
        chat.markVisible(message.id)
        val scale = coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f
        if (end == 0 && scale > 0f && document.spoken.length <= 8_000) {
            val steps = revealSteps(document.spoken)
            for (step in steps) {
                end = step
                delay((33 * scale).toLong().coerceAtLeast(1L))
            }
        }
        end = Int.MAX_VALUE
    }
    val body: @Composable () -> Unit = {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            var offset = 0
            for (block in document.blocks) {
                if (offset >= end) break
                when (block) {
                    is ReplyDocument.Line -> ReplyLine(block, end - offset, hidden)
                    is ReplyDocument.Table -> ReplyTable(block, hidden)
                    ReplyDocument.Rule -> RuleLine(0)
                }
                offset += block.spoken.length + 1
            }
        }
    }
    // A screen reader gets the complete message once, regardless of reveal speed or visual privacy.
    Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp)
        .clearAndSetSemantics { contentDescription = document.spoken }) {
        if (hidden) body() else SelectionContainer { body() }
    }
}

@Composable
private fun ReplyLine(line: ReplyDocument.Line, visible: Int, hidden: Boolean) {
    val quoted = line.kind == ReplyDocument.Kind.Quote
    val code = line.kind == ReplyDocument.Kind.Code
    val marked = line.marker
    val cut = visible - (marked?.let { it.length + 1 } ?: 0)
    val text = when {
        hidden -> line.value.hiddenAmounts()
        cut >= line.value.length -> line.value
        else -> line.value.subSequence(0, cut.coerceAtLeast(0))
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (quoted) Text("▎", color = Ink.muted)
        if (marked != null) Text(marked, color = Ink.muted)
        val modifier = if (code) Modifier.background(Ink.raised, RoundedCornerShape(10.dp))
            .horizontalScroll(rememberScrollState()).padding(10.dp) else Modifier
        Text(text, modifier, color = if (quoted) Ink.muted else Ink.text, style = when {
            code -> MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace)
            line.kind == ReplyDocument.Kind.Heading -> MaterialTheme.typography.titleLarge
            else -> MaterialTheme.typography.bodyLarge
        })
    }
}

@Composable
private fun ReplyTable(table: ReplyDocument.Table, hidden: Boolean) {
    val columns = table.rows.maxOfOrNull { it.size } ?: return
    if (columns == 0) return
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val minimum = 110.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)
        val width = maxOf(minimum, maxWidth / columns)
        Column(Modifier.horizontalScroll(rememberScrollState())) {
            table.rows.forEachIndexed { index, row ->
                Row(Modifier.background(if (index == 0) Ink.card.copy(alpha = .65f) else Ink.reply)) {
                    row.forEachIndexed { col, cell ->
                        Text(if (hidden) cell.hiddenAmounts() else cell,
                            Modifier.width(width).padding(horizontal = 8.dp, vertical = 9.dp),
                            textAlign = if (col in table.trailing) TextAlign.End else TextAlign.Start,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = if (index == 0) FontWeight.Bold else FontWeight.Normal)
                    }
                }
                if (index < table.rows.lastIndex) RuleLine(0)
            }
        }
    }
}
