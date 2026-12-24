package am.sure.insights.ui

import am.sure.core.api.Problem
import am.sure.insights.R
import am.sure.insights.design.*
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

@Composable
fun SureApp(model: SureModel) {
    val window = LocalActivity.current?.window
    val view = LocalView.current
    val light = !LocalDark.current && model.step != Step.Welcome
    SideEffect {
        window?.let {
            val bars = WindowCompat.getInsetsController(it, view)
            bars.isAppearanceLightStatusBars = light
            bars.isAppearanceLightNavigationBars = light
        }
    }
    Surface(Modifier.fillMaxSize(), color = Ink.ground) {
        val session = model.client
        if (model.step != Step.Connected || session == null) Setup(model)
        else key(session.connectionId) {
            BoxWithConstraints(Modifier.fillMaxSize().systemBarsPadding().displayCutoutPadding()) {
                val typing = WindowInsets.ime.getBottom(LocalDensity.current) > 0
                val size = LocalDensity.current.fontScale
                val split = maxWidth >= (if (size > 1.18f) 760.dp else 600.dp) && maxHeight >= 430.dp && size < 1.65f
                val rail = maxWidth >= 840.dp || maxWidth >= 640.dp && maxHeight < 500.dp
                CompositionLocalProvider(LocalPrivate provides model.privacy, LocalWide provides split,
                    LocalImages provides remember(session) { am.sure.insights.platform.MerchantImages(session.transactions) }) {
                    Row(Modifier.fillMaxSize().imePadding()) {
                        if (rail) SideNavigation(model)
                        Column(Modifier.weight(1f).fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally) {
                            Box(Modifier.widthIn(max = if (split) 1200.dp else 700.dp).fillMaxWidth().weight(1f)) {
                                val current = model.stack.lastOrNull()
                                BackHandler(current != null || model.tab != Tab.Home) {
                                    if (current != null && !(split && current is Screen.More)) model.pop() else model.changeTab(Tab.Home)
                                }
                                ActiveScreen(model, session, current)
                            }
                            SyncAccessory(model)
                            if (!rail && !typing) BottomNavigation(model)
                        }
                    }
                }
            }
        }
    }
}

private val Tab.art get() = when (this) {
    Tab.Home -> R.drawable.tab_home
    Tab.Activity -> R.drawable.tab_activity
    Tab.Plan -> R.drawable.tab_plan
    Tab.Chat -> R.drawable.tab_chat
    Tab.More -> R.drawable.tab_more
}

@Composable
private fun SideNavigation(model: SureModel) {
    NavigationRail(containerColor = Ink.card) {
        Spacer(Modifier.weight(1f))
        Tab.entries.forEach { section ->
            NavigationRailItem(selected = model.tab == section, onClick = { model.changeTab(section) },
                icon = { Icon(painterResource(section.art), null) }, label = { Text(section.name) })
        }
        Spacer(Modifier.weight(1f))
    }
}

@Composable
private fun BottomNavigation(model: SureModel) {
    val compact = LocalDensity.current.fontScale > 1.5f
    NavigationBar(containerColor = Ink.card, tonalElevation = 0.dp, windowInsets = WindowInsets(0)) {
        Tab.entries.forEach { section ->
            NavigationBarItem(selected = model.tab == section, onClick = { model.changeTab(section) },
                icon = { Icon(painterResource(section.art), if (compact) section.name else null) },
                label = if (compact) null else ({ Text(section.name, maxLines = 1) }),
                colors = NavigationBarItemDefaults.colors(indicatorColor = Ink.raised,
                    selectedIconColor = Ink.text, selectedTextColor = Ink.text, unselectedIconColor = Ink.muted,
                    unselectedTextColor = Ink.muted))
        }
    }
}

@Composable
private fun SyncAccessory(model: SureModel) {
    val states = model.resources
    val reasons = states.mapNotNull { it.failure ?: it.data?.fallback }
        .filterNot { it == Problem.Preview || it == Problem.Unavailable }
    val reason = when {
        Problem.SignIn in reasons -> Problem.SignIn
        Problem.Paused in reasons -> Problem.Paused
        else -> reasons.firstOrNull()
    } ?: return
    var open by remember { mutableStateOf(false) }
    val label = when {
        reason == Problem.SignIn -> "Sign in again"
        reason == Problem.Paused -> "Sync paused"
        reason.permitsOfflineRead -> "Offline"
        else -> "Some data couldn’t refresh"
    }
    Surface(onClick = { open = true }, shape = CircleShape, color = Ink.raised, modifier = Modifier.padding(6.dp)) {
        Text(label, Modifier.padding(horizontal = 16.dp, vertical = 9.dp), style = MaterialTheme.typography.labelMedium)
    }
    if (open) Sheet("Sync status", { open = false }) {
        Text(reason.wording())
        val time = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.SHORT).withLocale(locale()).withZone(ZoneId.systemDefault())
        val sections = listOf("Accounts", "Net worth", "Recent activity", "Activity", "Budget", "Insights", "Month", "Spending")
        states.forEachIndexed { index, resource ->
            val read = resource.data
            if (read?.fallback != null) Fact(sections[index], time.format(read.fetchedAt))
        }
        if (reason == Problem.SignIn && model.selfHosted) {
            MainButton("Sign in") { open = false; model.go(Step.Address) }
        } else MainButton("Try again") { open = false; model.refresh() }
    }
}

@Composable
fun <T> Resource<T>.Show(retry: () -> Unit, content: @Composable (T) -> Unit) {
    val read = data
    val issue = failure
    when {
        read != null -> content(read.value)
        issue != null -> Notice(issue, retry)
        else -> Loading()
    }
}
