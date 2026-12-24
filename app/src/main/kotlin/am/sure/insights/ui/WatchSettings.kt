package am.sure.insights.ui

import am.sure.insights.design.*
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*

@Composable
internal fun WatchSettings(model: SureModel) {
    var ask by remember { mutableStateOf(false) }
    val state = model.watchStatus
    Heading("Wear OS")
    Panel {
        SwitchLine("Share insights with watches", state.enabled, enabled = !model.watchBusy &&
            (state.enabled || model.insights.data != null)) { checked ->
            if (checked) ask = true else model.disableWatchSharing()
        }
        Caption("Show your latest Sure insights on paired Wear OS watches with the Sure app. Turning this off or logging out sends a clear when the devices can sync.")
        if (model.watchBusy) Loading(1, "Updating watch sharing")
        if (state.failed) {
            Caption(if (state.clearing) "Sharing stopped. The previous copy still needs to be cleared."
                else "Couldn’t update watches. Check Google Play services on this phone.")
            TextButton(onClick = model::retryWatchSharing, enabled = !model.watchBusy) { Text("Try again") }
        } else if (model.insights.data == null && !state.enabled) {
            Caption("Refresh Home to load insights before sharing.")
        }
    }
    if (ask) Sheet("Share your insights?", { ask = false }) {
        Text("Insight titles and text can contain personal financial details. Google Play services keeps the latest copy for paired watches and may route it through Google’s cloud.")
        Text("Anyone with access to a paired watch may see these insights. This setting applies only to the current Sure connection.")
        MainButton("Start sharing", enabled = !model.watchBusy && model.insights.data != null) {
            ask = false
            model.confirmWatchSharing()
        }
        TextButton({ ask = false }) { Text("Cancel") }
    }
}
