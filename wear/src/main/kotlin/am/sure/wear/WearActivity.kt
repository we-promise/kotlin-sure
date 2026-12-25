package am.sure.wear

import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle

class WearActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // A sideload can bypass the manifest's watch requirement.
        if (!packageManager.hasSystemFeature(PackageManager.FEATURE_WATCH)) {
            setContent { PhoneRecovery() }
            return
        }
        val source = WatchDataLayer(applicationContext)
        setContent { WatchApp(source) }
    }
}

@Composable
fun WatchApp(source: WatchSource) {
    var revision by remember { mutableIntStateOf(0) }
    val updates = remember(revision, source) { source.states() }
    val state by updates.collectAsStateWithLifecycle(WatchState.Opening)
    WatchScreen(state) { revision++ }
}
