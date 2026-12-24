package am.sure.insights.ui

import am.sure.insights.R
import am.sure.insights.platform.MerchantImages
import am.sure.insights.design.*
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat

@Composable
fun SureApp(model: SureModel) {
    ReportScreen(model)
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
                val exploring = model.stack.lastOrNull() is Screen.Flow
                val rail = !exploring && (maxWidth >= 840.dp || maxWidth >= 640.dp && maxHeight < 500.dp)
                val compactRail = size > 1.5f || maxHeight < 375.dp || typing
                val images = remember(session) { MerchantImages(session::isCurrent, session.transactions::logo) }
                DisposableEffect(images) { onDispose { images.close() } }
                CompositionLocalProvider(LocalPrivate provides model.privacy, LocalWide provides split,
                    LocalImages provides images) {
                    Row(Modifier.fillMaxSize().imePadding()) {
                        if (rail) SideNavigation(model, compactRail)
                        Column(Modifier.weight(1f).fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally) {
                            Box(Modifier.widthIn(max = if (split) 1200.dp else 700.dp).fillMaxWidth().weight(1f)) {
                                val current = model.stack.lastOrNull()
                                BackHandler(current != null || model.tab != Tab.Home) {
                                    if (current != null && !(split && current is Screen.More)) model.pop() else model.changeTab(Tab.Home)
                                }
                                ActiveScreen(model, session, current)
                            }
                            if (!exploring) SyncAccessory(model)
                            if (!exploring && !rail && !typing) BottomNavigation(model)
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
private fun SideNavigation(model: SureModel, compact: Boolean) {
    NavigationRail(containerColor = Ink.card, windowInsets = WindowInsets(0)) {
        // Keep all five targets reachable in split screen and when the keyboard
        // leaves less room than their minimum touch heights.
        Column(Modifier.fillMaxHeight().verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally) {
            Tab.entries.forEach { section ->
                NavigationRailItem(selected = model.tab == section, onClick = { model.changeTab(section) },
                    icon = { Icon(painterResource(section.art), if (compact) section.name else null) },
                    label = if (compact) null else ({ Text(section.name, maxLines = 1) }))
            }
        }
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
fun <T> Resource<T>.Show(retry: () -> Unit, content: @Composable (T) -> Unit) {
    val read = data
    val issue = failure
    when {
        read != null -> content(read.value)
        issue != null -> Notice(issue, retry)
        else -> Loading()
    }
}
