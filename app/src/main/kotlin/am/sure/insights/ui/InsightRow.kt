package am.sure.insights.ui

import am.sure.core.api.Problem
import am.sure.core.domain.Insight
import am.sure.insights.design.*
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

@Composable
fun InsightRow(insight: Insight, failure: Problem?, dismiss: () -> Unit) {
    val state = rememberSwipeToDismissBoxState(positionalThreshold = { width -> width / 3f })
    SwipeToDismissBox(state, enableDismissFromStartToEnd = false,
        modifier = Modifier.semantics { customActions = listOf(CustomAccessibilityAction("Dismiss insight") { dismiss(); true }) },
        backgroundContent = {
            Box(Modifier.fillMaxSize().padding(end = 12.dp), contentAlignment = Alignment.CenterEnd) {
                Caption("Dismiss")
            }
        },
        onDismiss = { if (it == SwipeToDismissBoxValue.EndToStart) dismiss() }) {
        Column(Modifier.fillMaxWidth().background(Ink.card), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            ProvideTextStyle(MaterialTheme.typography.titleMedium) { PrivateText(insight.title) }
            CompositionLocalProvider(LocalContentColor provides Ink.muted) { PrivateText(insight.body) }
            if (failure == null) TextButton(onClick = dismiss) { Text("Dismiss") }
            else Notice(failure, dismiss)
        }
    }
}
