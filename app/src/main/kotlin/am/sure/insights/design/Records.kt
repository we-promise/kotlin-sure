package am.sure.insights.design

import am.sure.core.api.Failure
import am.sure.core.api.Problem
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

@Composable fun LocalDate.shortDate(): String = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)
    .withLocale(locale()).format(this)

@Composable fun Instant.shortTime(): String = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.SHORT)
    .withZone(ZoneId.systemDefault()).withLocale(locale()).format(this)

fun String.prose(): String = replace('_', ' ').replaceFirstChar { it.titlecase() }

fun enteredDecimal(text: String, signed: Boolean = false): BigDecimal {
    val input = text.trim().replace(',', '.').replace('−', '-')
    if (input.length !in 1..32 || !Regex("""-?[0-9]+([.][0-9]+)?""").matches(input)) throw Failure(Problem.InvalidInput)
    return input.toBigDecimal().also {
        if (!signed && it.signum() <= 0 || it.scale() > 24) throw Failure(Problem.InvalidInput)
    }
}

@Composable
fun PriceRow(title: String, detail: String?, price: String, icon: Int? = null, tint: Color = Ink.text,
             click: (() -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().then(if (click == null) Modifier else Modifier.clickable(role = Role.Button, onClick = click))
        .heightIn(min = 56.dp).padding(horizontal = 16.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        if (icon != null) Tile(icon, round = true)
        val stacked = androidx.compose.ui.platform.LocalDensity.current.fontScale > 1.45f
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            if (!detail.isNullOrBlank()) Caption(detail)
            if (stacked) Text(price, Modifier.amountPrivacy(), style = MaterialTheme.typography.labelLarge, color = tint)
        }
        if (!stacked) Text(price, Modifier.weight(.85f).amountPrivacy(), style = MaterialTheme.typography.labelLarge,
            color = tint, textAlign = TextAlign.End)
    }
}

@Composable
fun <T> Records(rows: List<T>, empty: String, inset: Int = 16, row: @Composable (T) -> Unit) {
    if (rows.isEmpty()) {
        Caption(empty)
        return
    }
    var visible by remember { mutableIntStateOf(50) }
    Group {
        rows.take(visible).forEachIndexed { index, item ->
            if (index > 0) RuleLine(inset)
            row(item)
        }
        if (visible < rows.size) TextButton({ visible += 50 }, modifier = Modifier.fillMaxWidth()) {
            Text("Show more (${rows.size - visible})")
        }
    }
}
