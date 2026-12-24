package am.sure.insights.ui

import am.sure.core.api.*
import am.sure.core.domain.*
import am.sure.insights.R
import am.sure.insights.design.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import am.sure.insights.BuildConfig

private val Section.art get() = when (this) {
    Section.Accounts -> R.drawable.icon_bank
    Section.Bills -> R.drawable.icon_card
    Section.Investments -> R.drawable.icon_invest
    Section.Rules -> R.drawable.icon_bolt
    Section.Sync -> R.drawable.icon_sync
    Section.Tags -> R.drawable.icon_bag
    Section.Transfers -> R.drawable.icon_transfer
    Section.Imports -> R.drawable.icon_income
    Section.Exports -> R.drawable.icon_server
    Section.Settings -> R.drawable.icon_gear
}

private val Section.description get() = when (this) {
    Section.Accounts -> "Balances and bank connections"
    Section.Bills -> "What is due and what repeats"
    Section.Investments -> "Holdings, trades and prices"
    Section.Rules -> "What Sure does to new transactions"
    Section.Sync -> "When Sure last fetched fresh data"
    Section.Tags -> "Your own labels for transactions"
    Section.Transfers -> "Money moved between your accounts"
    Section.Imports -> "Bring a file of transactions into Sure"
    Section.Exports -> "A copy of everything you keep in Sure"
    Section.Settings -> "Server, appearance and privacy"
}

@Composable
fun MoreMenu(model: SureModel, section: Section?) {
    Header("More")
    Page {
        MenuGroup(model, section, "Money", Section.Accounts, Section.Bills, Section.Investments, Section.Rules,
            Section.Sync, Section.Tags, Section.Transfers)
        MenuGroup(model, section, "Your data", Section.Imports, Section.Exports)
        MenuGroup(model, section, "App", Section.Settings)
    }
}

@Composable
private fun MenuGroup(model: SureModel, selected: Section?, title: String, vararg entries: Section) {
    Heading(title)
    Group {
        entries.forEachIndexed { index, item ->
            if (index > 0) RuleLine(68)
            MenuRow(if (item == Section.Sync) "Sync status" else item.name, item.description,
                item.art, selected == item && LocalWide.current) { model.select(item) }
        }
    }
}

@Composable
fun SectionScreen(model: SureModel, client: SureClient, section: Section) {
    key(section) {
        when (section) {
            Section.Accounts -> AccountsPage(model, client)
            Section.Bills -> BillsPage(model, client)
            Section.Investments -> InvestmentsPage(model, client)
            Section.Rules -> RulesPage(model, client)
            Section.Sync -> SyncPage(model, client)
            Section.Tags -> TagsPage(model, client)
            Section.Transfers -> TransfersPage(model, client)
            Section.Imports -> ImportsPage(model, client)
            Section.Exports -> ExportsPage(model, client)
            Section.Settings -> Settings(model)
        }
    }
}

@Composable
fun SectionHeader(model: SureModel, title: String, refresh: Boolean = true,
                  actions: @Composable RowScope.() -> Unit = {}) {
    Header(title, if (LocalWide.current) null else model::pop) {
        actions()
        if (refresh) Symbol("Refresh", R.drawable.icon_sync) { model.refresh() }
    }
}

@Composable
private fun Settings(model: SureModel) {
    var confirm by remember { mutableStateOf(false) }
    Column {
        SectionHeader(model, "Settings", refresh = false)
        Page {
            Heading("Sure")
            Group {
                MenuRow("Server", icon = R.drawable.icon_server) { model.push(Screen.Settings(SettingsPage.Server)) }
                RuleLine(68)
                MenuRow("Account", icon = R.drawable.icon_bank) { model.push(Screen.Settings(SettingsPage.Account)) }
            }
            Heading("App")
            Group {
                MenuRow("Appearance", icon = R.drawable.eye) { model.push(Screen.Settings(SettingsPage.Appearance)) }
                RuleLine(68)
                MenuRow("Privacy", icon = R.drawable.icon_device) { model.push(Screen.Settings(SettingsPage.Privacy)) }
                if (BuildConfig.DEBUG) {
                    RuleLine(68)
                    MenuRow("Developer", icon = R.drawable.icon_bug) { model.push(Screen.Settings(SettingsPage.Developer)) }
                }
            }
            if (model.busy) Loading(1)
            model.problem?.let { Notice(it) }
            TextButton({ confirm = true }, enabled = !model.busy, modifier = Modifier.fillMaxWidth()) {
                Text("Log out", color = Ink.negative)
            }
            Caption("Sure ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})", Modifier.align(Alignment.CenterHorizontally))
        }
    }
    if (confirm) Confirm("Log out?", "This removes your connection, downloaded data, local chats and preferences from this device.",
        "Log out", { confirm = false }) { confirm = false; model.logout() }
}

@Composable
fun SettingsDetail(model: SureModel, client: SureClient, page: SettingsPage) {
    Column {
        Header(page.name, model::pop)
        Page {
            when (page) {
                SettingsPage.Server -> {
                    Heading("Connected to Sure")
                    Panel {
                        Fact("Address", client.server.address)
                        Fact("Sign-in method", if (client.usesApiKey) "API key" else "OAuth")
                        if (client.server.isDemo) Caption("This is the public demo. Everyone who uses it can see shared changes.")
                    }
                    if (model.selfHosted) {
                        Caption("To replace the connection or change an API key, sign in again. Your current connection stays in place until verification succeeds.")
                        MainButton("Connect to a server") { model.go(Step.Address) }
                    }
                }
                SettingsPage.Account -> AccountOptions(model, client)
                SettingsPage.Appearance -> {
                    Panel { SwitchLine("Hide amounts", model.privacy, change = model::hideAmounts) }
                    Caption("Obscures amounts on screen. TalkBack can still read them.")
                    IconPicker(model.icons)
                }
                SettingsPage.Privacy -> {
                    Panel {
                        Fact("Usage analytics", "Off")
                        Fact("Crash reports", "Off")
                    }
                    Caption("Sure’s usage analytics and crash reporting are off. Credentials, saved chats and downloads are encrypted on this device.")
                    Caption("Messages sent to Sure are processed by the server you connected to. Choose an on-device chat to keep the conversation here.")
                    Caption("Sending a question to this device starts Google ML Kit. It collects device, app and language information and performance metrics. Your questions and financial context are processed on your device.")
                    Caption("Files you save outside the app remain after you log out.")
                    WatchSettings(model)
                }
                SettingsPage.Developer -> if (BuildConfig.DEBUG) Panel {
                    Fact("Build", "Debug")
                    Fact("Development access", if (model.selfHosted) "Enabled" else "Disabled")
                    Fact("Server contract", "2026.12.8-alpha")
                    ConnectionDetails(model)
                    Caption("This build allows self-hosted connections for testing. No subscription is required or purchased.")
                }
            }
        }
    }
}

@Composable
private fun AccountOptions(model: SureModel, client: SureClient) {
    var askDelete by remember { mutableStateOf(false) }
    var askAi by remember { mutableStateOf(false) }
    var enabled by remember { mutableStateOf(false) }
    val action = rememberAction()
    Heading("Sure assistant")
    Caption("With AI enabled, Sure can use the AI provider configured on your server to process your messages and financial context.")
    action.Feedback()
    if (enabled) Caption("Sure confirmed that AI is enabled.")
    else MainButton("Enable AI on Sure", !action.busy && !model.busy) { askAi = true }
    if (askAi) Sheet("Enable AI on Sure?", { askAi = false }) {
        Text("This changes your account on ${client.server.label}. Use Sure on the web to turn it off again.")
        MainButton("Enable AI") {
            askAi = false
            action.submit({ if (!client.enableAi()) throw Failure(Problem.Unavailable) }) { enabled = true }
        }
    }
    if (!client.server.isDemo) {
        Heading("Delete account")
        Caption("Permanently removes your Sure account and signs you out here.")
        if (model.busy) Loading(1)
        model.problem?.let { Notice(it) }
        MainButton("Delete account", !model.busy && !action.busy, destructive = true) { askDelete = true }
        if (askDelete) Confirm("Delete your Sure account?", "You will lose access to your account on ${client.server.label}. This cannot be undone.",
            "Delete account", { askDelete = false }) { askDelete = false; model.logout(delete = true) }
    }
}
