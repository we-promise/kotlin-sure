package am.sure.insights.design

import am.sure.core.api.Problem
import am.sure.core.domain.Money
import android.os.Build
import androidx.annotation.DrawableRes
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.math.BigDecimal
import java.math.MathContext
import java.util.Locale

@Composable fun locale(): Locale = LocalConfiguration.current.locales[0]
@Composable fun Money.show(plus: Boolean = false) = formatted(locale(), plus)

@Composable
fun Modifier.amountPrivacy(private: Boolean = LocalPrivate.current): Modifier {
    if (!private) return this
    if (Build.VERSION.SDK_INT >= 31) return blur(8.dp, BlurredEdgeTreatment.Unbounded)
    val mask = Ink.muted.copy(alpha = .36f)
    return drawWithContent {
        drawRoundRect(mask, Offset(0f, size.height * .23f), Size(size.width, size.height * .54f), CornerRadius(10f))
    }
}

@Composable
fun Figure(money: Money, modifier: Modifier = Modifier, color: Color = Ink.text) {
    Text(money.show(), modifier.amountPrivacy(), color = color,
        style = type(32, FontWeight.SemiBold, -1.0))
}

@Composable
fun Caption(text: String, modifier: Modifier = Modifier, color: Color = Ink.muted) {
    Text(text, modifier, color = color, style = MaterialTheme.typography.bodyMedium)
}

@Composable
fun Heading(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
}

@Composable
fun Panel(
    modifier: Modifier = Modifier, inset: Int = 20, gap: Int = 12,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Ink.card).padding(inset.dp),
        verticalArrangement = Arrangement.spacedBy(gap.dp), content = content)
}

@Composable
fun Group(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Panel(modifier, 0, 0, content)
}

@Composable
fun RuleLine(inset: Int = 16) {
    HorizontalDivider(Modifier.padding(start = inset.dp), color = Ink.line)
}

@Composable
fun Action(name: String, icon: ImageVector, enabled: Boolean = true, click: () -> Unit) {
    IconButton(onClick = click, enabled = enabled) { Icon(icon, name) }
}

@Composable
fun Symbol(name: String, @DrawableRes icon: Int, enabled: Boolean = true, click: () -> Unit) {
    IconButton(onClick = click, enabled = enabled) { Icon(painterResource(icon), name, Modifier.size(23.dp)) }
}

@Composable
fun Header(title: String, back: (() -> Unit)? = null, actions: @Composable RowScope.() -> Unit = {}) {
    Row(Modifier.fillMaxWidth().heightIn(min = 64.dp)
        .padding(start = if (back == null) 16.dp else 2.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically) {
        back?.let { Action("Back", Icons.AutoMirrored.Filled.ArrowBack, click = it) }
        TitledActions(Modifier.weight(1f), title = {
            Text(title, Modifier.semantics { heading() }, maxLines = 2, overflow = TextOverflow.Ellipsis,
                style = if (back == null) MaterialTheme.typography.headlineMedium else MaterialTheme.typography.headlineSmall)
        }, actions = actions)
    }
}

/** Put actions below long titles instead of squeezing names into a column of letters. */
@Composable
fun TitledActions(modifier: Modifier = Modifier, title: @Composable () -> Unit, actions: @Composable RowScope.() -> Unit) {
    Layout(content = { Box { title() }; Row(verticalAlignment = Alignment.CenterVertically, content = actions) },
        modifier = modifier.fillMaxWidth()) { children, constraints ->
        val loose = constraints.copy(minHeight = 0, minWidth = 0)
        val buttons = children[1].measure(loose)
        val width = constraints.maxWidth
        val gap = if (buttons.width > 0) 8.dp.roundToPx() else 0
        val available = (width - buttons.width - gap).coerceAtLeast(0)
        val wrap = buttons.width > 0 && children[0].maxIntrinsicWidth(loose.maxHeight) > available
        val heading = children[0].measure(loose.copy(maxWidth = if (wrap) width else available))
        val height = if (wrap) heading.height + buttons.height else maxOf(heading.height, buttons.height)
        layout(width, height) {
            heading.placeRelative(0, if (wrap) 0 else (height - heading.height) / 2)
            buttons.placeRelative(width - buttons.width, if (wrap) heading.height else (height - buttons.height) / 2)
        }
    }
}

@Composable
fun Page(
    modifier: Modifier = Modifier, scroll: ScrollState = rememberScrollState(),
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(modifier.fillMaxWidth().verticalScroll(scroll).padding(horizontal = 16.dp).padding(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp), content = content)
}

@Composable
fun MainButton(text: String, enabled: Boolean = true, destructive: Boolean = false, click: () -> Unit) {
    Button(onClick = click, modifier = Modifier.fillMaxWidth().heightIn(min = 54.dp), enabled = enabled,
        colors = if (destructive) ButtonDefaults.buttonColors(containerColor = Ink.negative, contentColor = Color.White)
        else ButtonDefaults.buttonColors()) {
        Text(text, textAlign = TextAlign.Center, style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
fun Tile(@DrawableRes icon: Int? = null, name: String? = null, color: Color = Ink.muted, round: Boolean = false) {
    val bg = color.copy(alpha = if (LocalDark.current) .23f else .12f)
    Box(Modifier.size(40.dp).background(bg, if (round) CircleShape else RoundedCornerShape(11.dp)),
        contentAlignment = Alignment.Center) {
        if (icon != null) Icon(painterResource(icon), null, Modifier.size(21.dp), tint = color)
        else Text(name?.take(1)?.uppercase().orEmpty(), color = color, style = MaterialTheme.typography.titleMedium)
    }
}

@Composable
fun MenuRow(
    title: String, detail: String? = null, @DrawableRes icon: Int? = null, selected: Boolean = false,
    enabled: Boolean = true, click: () -> Unit,
) {
    Row(Modifier.fillMaxWidth().then(if (selected) Modifier.background(Ink.track) else Modifier)
        .clickable(enabled, role = Role.Button, onClick = click)
        .heightIn(min = 56.dp).padding(horizontal = 16.dp, vertical = 13.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) Tile(icon, round = true)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = if (enabled) Ink.text else Ink.muted)
            if (!detail.isNullOrEmpty()) Caption(detail)
        }
        if (enabled) Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = Ink.muted)
    }
}

@Composable
fun Fact(name: String, value: String, modifier: Modifier = Modifier, amount: Boolean = false, color: Color = Ink.text) {
    if (androidx.compose.ui.platform.LocalDensity.current.fontScale > 1.5f) {
        Column(modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Caption(name)
            Text(value, if (amount) Modifier.amountPrivacy() else Modifier, color = color, style = MaterialTheme.typography.labelMedium)
        }
        return
    }
    Row(modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(name, Modifier.weight(1f), color = Ink.muted, style = MaterialTheme.typography.bodyMedium)
        Text(value, Modifier.weight(1.35f).then(if (amount) Modifier.amountPrivacy() else Modifier),
            color = color, textAlign = TextAlign.End, style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
fun Pace(value: BigDecimal, limit: BigDecimal) {
    val track = Ink.track
    val negative = Ink.negative
    val over = value > limit
    val largest = maxOf(limit, value, BigDecimal.ZERO)
    fun ratio(amount: BigDecimal) = if (largest.signum() <= 0) 0f else
        amount.divide(largest, MathContext.DECIMAL32).toFloat().coerceIn(0f, 1f)
    Canvas(Modifier.fillMaxWidth().height(8.dp).clip(CircleShape)) {
        drawRect(track)
        val width = size.width * ratio(minOf(limit, value))
        drawRect(Ink.accent, size = Size(width, size.height))
        if (over) drawRect(negative, topLeft = Offset(width, 0f), size = Size(size.width - width, size.height))
    }
}

@Composable
fun Loading(lines: Int = 3, label: String = "Loading") {
    val animation = rememberInfiniteTransition(label)
    val shimmer by animation.animateFloat(.45f, .92f,
        infiniteRepeatable(tween(900), RepeatMode.Reverse), label = label)
    val base = Ink.track
    Panel(Modifier.clearAndSetSemantics { contentDescription = label }, gap = 16) {
        repeat(lines) { i ->
            Spacer(Modifier.fillMaxWidth(if (i % 2 == 0) .65f else .9f).height(15.dp)
                .graphicsLayer { alpha = shimmer }.background(base, CircleShape))
        }
    }
}

@Composable
fun Notice(problem: Problem, retry: (() -> Unit)? = null) {
    Panel {
        Text(problem.wording(), Modifier.semantics { liveRegion = LiveRegionMode.Polite }, color = Ink.muted)
        if (retry != null) TextButton(onClick = retry) { Text("Try again") }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Confirm(title: String, body: String, action: String, cancel: () -> Unit, confirm: () -> Unit) {
    ModalBottomSheet(onDismissRequest = cancel, containerColor = Ink.card) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Heading(title)
            Text(body, color = Ink.muted)
            MainButton(action, destructive = true, click = confirm)
            TextButton(onClick = cancel, modifier = Modifier.fillMaxWidth()) { Text("Cancel") }
        }
    }
}
