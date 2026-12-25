package am.sure.insights

import am.sure.insights.design.SureTheme
import am.sure.insights.ui.LocalShareReport
import am.sure.insights.ui.SureApp
import androidx.compose.runtime.CompositionLocalProvider
import am.sure.insights.ui.SureModel
import android.content.BroadcastReceiver
import android.content.Context
import android.content.IntentFilter
import android.content.Intent
import androidx.core.content.ContextCompat
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory

class MainActivity : ComponentActivity() {
    private val services get() = application as SureApplication
    private val model by viewModels<SureModel> {
        viewModelFactory {
            initializer {
                SureModel(
                    services.connection, services.localChats, services.browser, services.vault,
                    services.clock, services.documents, services.icons, services.watch, services.reporting,
                )
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        services.browser.attach(activityResultRegistry)
        setContent {
            CompositionLocalProvider(LocalShareReport provides ::shareReport) {
                SureTheme { SureApp(model) }
            }
        }
    }

    private val dateChanged = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = model.onForeground()
    }

    override fun onStart() {
        super.onStart()
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_DATE_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
            addAction(Intent.ACTION_TIME_CHANGED)
        }
        ContextCompat.registerReceiver(this, dateChanged, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        model.onForeground()
    }

    override fun onStop() {
        unregisterReceiver(dateChanged)
        super.onStop()
    }

    private fun shareReport(details: String): Boolean = try {
        val intent = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, details)
        startActivity(Intent.createChooser(intent, null))
        true
    } catch (_: android.content.ActivityNotFoundException) {
        false
    }

    override fun onDestroy() {
        services.browser.detach(activityResultRegistry)
        super.onDestroy()
    }
}
