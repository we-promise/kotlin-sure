package am.sure.wear

import android.content.ActivityNotFoundException
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.net.toUri
import androidx.wear.compose.material3.Button
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.Text

private const val PHONE_APK =
    "https://github.com/we-promise/kotlin-sure/releases/download/v${BuildConfig.VERSION_NAME}/sure-android.apk"

@Composable
internal fun PhoneRecovery() {
    val context = LocalContext.current
    var showPath by remember { mutableStateOf(false) }
    MaterialTheme {
        Column(
            Modifier.fillMaxSize().background(Color.Black).safeDrawingPadding()
                .verticalScroll(rememberScrollState()).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(stringResource(R.string.watch_build), modifier = Modifier.semantics { heading() },
                fontSize = 24.sp, lineHeight = 30.sp, textAlign = TextAlign.Center)
            Text(stringResource(R.string.phone_recovery), modifier = Modifier.widthIn(max = 420.dp),
                fontSize = 17.sp, lineHeight = 24.sp, textAlign = TextAlign.Center)
            if (BuildConfig.DEBUG) {
                Text("./gradlew :app:installDebug")
            } else if (showPath) {
                Text(stringResource(R.string.manual_download, BuildConfig.VERSION_NAME), textAlign = TextAlign.Center)
            } else {
                Button(onClick = {
                    try {
                        context.startActivity(Intent(Intent.ACTION_VIEW, PHONE_APK.toUri()))
                    } catch (_: ActivityNotFoundException) {
                        showPath = true
                    }
                }) { Text(stringResource(R.string.get_phone_app)) }
            }
        }
    }
}
