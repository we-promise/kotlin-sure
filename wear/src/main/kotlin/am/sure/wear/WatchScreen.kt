package am.sure.wear

import am.sure.wearlink.WatchInsight
import android.text.format.DateUtils
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.material3.*
import java.util.Locale

@OptIn(ExperimentalTextApi::class)
private val font = FontFamily(
    *listOf(FontWeight.Normal, FontWeight.SemiBold, FontWeight.Bold).map { weight ->
        Font(R.font.manrope, weight = weight, variationSettings = FontVariation.Settings(FontVariation.weight(weight.weight)))
    }.toTypedArray()
)
private val mint = Color(0xffa2ed8e)
private val muted = Color(0xffc0c8c1)
private val panel = Color(0xff1b211d)
private val header = TextStyle(fontFamily = font, fontSize = 17.sp, lineHeight = 20.sp, fontWeight = FontWeight.Bold)
private val title = TextStyle(fontFamily = font, fontSize = 15.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold)
private val body = TextStyle(fontFamily = font, fontSize = 13.sp, lineHeight = 16.sp)

@Composable
fun WatchScreen(state: WatchState, retry: () -> Unit) {
    MaterialTheme {
        AppScaffold {
            key((state as? WatchState.Active)?.feed?.stream) {
                val scroll = rememberTransformingLazyColumnState()
                ScreenScaffold(scrollState = scroll) { padding ->
                    TransformingLazyColumn(
                        modifier = Modifier.fillMaxSize().padding(horizontal = 10.dp),
                        state = scroll,
                        horizontalAlignment = Alignment.CenterHorizontally,
                        contentPadding = padding,
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        item {
                            Text(stringResource(R.string.insights), style = header, color = mint,
                                modifier = Modifier.padding(top = 16.dp).semantics { heading() })
                        }
                        when (state) {
                            WatchState.Opening -> item { Centered(stringResource(R.string.waiting)) }
                            WatchState.Disabled -> {
                                item { Centered(stringResource(R.string.none), true) }
                                item { Centered(stringResource(R.string.enable)) }
                            }
                            WatchState.Unavailable -> {
                                item { Centered(stringResource(R.string.unavailable)) }
                                item { Button(onClick = retry) { Text(stringResource(R.string.retry)) } }
                            }
                            is WatchState.Active -> {
                                val feed = state.feed
                                if (feed.records.isEmpty() && !feed.moreOnPhone)
                                    item { Centered(stringResource(R.string.none), true) }
                                feed.records.forEach { record -> item { InsightCard(record) } }
                                if (feed.moreOnPhone) item { Centered(stringResource(R.string.rest_on_phone)) }
                                item {
                                    val age = DateUtils.getRelativeTimeSpanString(feed.updatedAt)
                                    Centered(stringResource(R.string.last_update, age))
                                }
                            }
                        }
                        item { Spacer(Modifier.height(24.dp)) }
                    }
                }
            }
        }
    }
}

@Composable
private fun Centered(text: String, strong: Boolean = false) {
    Text(text, Modifier.fillMaxWidth().padding(horizontal = 12.dp), textAlign = TextAlign.Center,
        style = if (strong) title else body, color = if (strong) Color.White else muted)
}

@Composable
private fun InsightCard(item: WatchInsight) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(panel)
        .padding(horizontal = 14.dp, vertical = 12.dp).semantics(mergeDescendants = true) {},
        verticalArrangement = Arrangement.spacedBy(5.dp)) {
        val label = item.type.replace('_', ' ').replaceFirstChar { it.titlecase(Locale.getDefault()) }
        Text(label, style = body, color = if (item.priority in setOf("urgent", "high")) Color(0xffffbf76) else mint)
        Text(item.title, style = title, color = Color.White)
        Text(item.body, style = body, color = muted)
    }
}
