package am.sure.wear

import am.sure.wearlink.FeedCodec
import am.sure.wearlink.WatchInsight
import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class WatchUiTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()

    @Test fun phoneRecoveryExplainsTheInPlaceUpdate() {
        ui.setContent { PhoneRecovery() }
        ui.onNodeWithText("This is the watch app").assertIsDisplayed()
        ui.onNodeWithText("sure-android.apk", substring = true).assertExists()
        ui.onNodeWithText("Try again").assertDoesNotExist()
    }

    @Test fun seesInsightsAndThenLogoutClearsTheScreen() {
        val record = WatchInsight("budget", "Food spending", "Groceries are under budget this month.", "medium")
        val snapshot = FeedCodec.decode(FeedCodec.encode("test", 1, 1_700_000_000_000, listOf(record)))!!
        val events = MutableStateFlow<WatchState>(WatchState.Disabled)
        ui.setContent { WatchApp(WatchSource { events }) }
        ui.onNodeWithText("No insights yet").assertIsDisplayed()
        events.value = WatchState.Active(snapshot)
        ui.waitUntil(5_000) { ui.onAllNodesWithText("Food spending").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithText("Food spending").assertIsDisplayed()
        ui.onNodeWithText("Budget").assertExists()
        capture()
        events.value = WatchState.Disabled
        ui.waitUntil(5_000) { ui.onAllNodesWithText("Food spending").fetchSemanticsNodes().isEmpty() }
        ui.onNodeWithText("No insights yet").assertIsDisplayed()
    }

    @Test fun anUnavailableReceiverCanBeRetried() {
        var available = false
        val source = WatchSource {
            val state = if (available) WatchState.Disabled else WatchState.Unavailable
            available = true
            flowOf(state)
        }
        ui.setContent { WatchApp(source) }
        ui.onNodeWithText("Try again").performClick()
        ui.waitUntil(5_000) { ui.onAllNodesWithText("No insights yet").fetchSemanticsNodes().isNotEmpty() }
    }

    private fun capture() {
        if (InstrumentationRegistry.getArguments().getString("screens") != "true") return
        val instrument = InstrumentationRegistry.getInstrumentation()
        ui.waitForIdle()
        instrument.waitForIdleSync()
        val image = instrument.uiAutomation.takeScreenshot()
        File(instrument.targetContext.cacheDir, "screen-watch.png").outputStream().use {
            image.compress(Bitmap.CompressFormat.PNG, 100, it)
        }
        image.recycle()
    }
}
