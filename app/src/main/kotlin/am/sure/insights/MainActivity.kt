package am.sure.insights

import am.sure.insights.design.SureTheme
import am.sure.insights.ui.SureApp
import am.sure.insights.ui.SureModel
import android.content.Intent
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
                    services.clock, services.documents, services.icons, services.watch,
                )
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        services.browser.handle(intent)
        setContent { SureTheme { SureApp(model) } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        services.browser.handle(intent)
    }
}
