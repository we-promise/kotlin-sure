package am.sure.wear

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle

class WearActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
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
