package am.sure.insights.ui

import am.sure.core.api.SureClient
import am.sure.insights.design.*
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalFocusManager

@Composable
internal fun ColumnScope.ServerSettings(model: SureModel, client: SureClient) {
    val server = client.server
    Heading("Connected to Sure")
    Panel {
        Fact("Address", server.address)
        Fact("Sign-in method", if (client.usesApiKey) "API key" else "OAuth")
        if (server.isDemo) Caption("This is the public demo. Everyone who uses it can see shared changes.")
    }
    if (!model.selfHosted) return
    Caption("Your current connection stays in place until the new sign-in is verified.")
    MainButton("Connect to a server", !model.busy) { model.go(Step.Address) }

    // Never invite a person to send a private key to the shared public demo.
    if (server.isDemo) return
    Heading("API key")
    var open by remember(client) { mutableStateOf(false) }
    Group {
        MenuRow(if (open) "Close API key access" else "API key access",
            if (client.usesApiKey) "A key is saved on this device." else "Sign in to this server with a key.",
            enabled = !model.busy) { open = !open }
    }
    if (open) {
        // Closing the section discards the draft. Existing key material never enters Compose state.
        var draft by remember { mutableStateOf("") }
        val focus = LocalFocusManager.current
        fun submit() {
            if (!model.busy && draft.isNotBlank()) {
                focus.clearFocus(force = true)
                model.replaceWithKey(client, draft)
                draft = ""
            }
        }
        Panel {
            Caption("Create a key under Settings → API Key on ${server.label}. Choose read and write access to make edits.")
            Caption("A verified key replaces the current connection and clears its downloads, local chats and watch sharing.")
            Field("New API key", draft, enabled = !model.busy, secret = true, done = ::submit) { draft = it }
            if (model.busy) Loading(1, "Checking key")
            model.problem?.let {
                Notice(it)
                ConnectionDetails(model)
            }
            MainButton("Verify and connect", draft.isNotBlank() && !model.busy, click = ::submit)
        }
    }
}
