package am.sure.insights.ui

import am.sure.core.api.Problem
import am.sure.insights.R
import am.sure.insights.design.*
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp

@Composable
fun Setup(model: SureModel) {
    val step = model.step
    BackHandler(step != Step.Welcome && step != Step.Launch, model::backSetup)
    if (step == Step.Welcome) {
        Welcome { model.go(Step.Choice) }
        return
    }
    val dark = LocalDark.current
    val ground = if (dark) Color(0xff191d18) else Color(0xfff6faf3)
    val glow = if (dark) Color(0xff31532c) else Color(0xffd6f3cc)
    val sky = step in listOf(Step.Import, Step.Ready, Step.Choice)
    val gradient = if (sky) Brush.verticalGradient(listOf(glow, ground, ground))
        else Brush.verticalGradient(listOf(ground, ground))
    Box(Modifier.fillMaxSize().background(gradient).safeDrawingPadding().imePadding(), contentAlignment = Alignment.Center) {
        BoxWithConstraints(Modifier.widthIn(max = 560.dp).fillMaxSize()) {
            key(step) {
                Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).heightIn(min = maxHeight)
                    .padding(horizontal = 24.dp, vertical = 22.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    if (step !in listOf(Step.Launch, Step.Import, Step.Ready)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            IconButton(onClick = model::backSetup, modifier = Modifier.background(Ink.card, CircleShape)) {
                                Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back))
                            }
                            SetupPrivacy(model.reporting)
                        }
                    } else Spacer(Modifier.height(36.dp))
                    when (step) {
                        Step.Launch -> if (model.problem != null) {
                            Notice(model.problem!!, model::restore)
                            var clearing by remember { mutableStateOf(false) }
                            MainButton(stringResource(R.string.clear_signin), destructive = true) { clearing = true }
                            if (clearing) Confirm(stringResource(R.string.clear_saved_title),
                                stringResource(R.string.clear_saved_note), stringResource(R.string.clear_signin),
                                { clearing = false }) { clearing = false; model.logout() }
                        } else Loading()
                        Step.Choice -> {
                            Spacer(Modifier.weight(1f))
                            Title(stringResource(R.string.get_started))
                            Group { MenuRow(stringResource(R.string.device), stringResource(R.string.wallet_unavailable),
                                R.drawable.icon_wallet, enabled = false) {} }
                            Group {
                                MenuRow(stringResource(R.string.own_server),
                                    stringResource(if (model.selfHosted) R.string.own_detail else R.string.own_unavailable),
                                    R.drawable.icon_server, enabled = !model.busy && model.selfHosted) { model.go(Step.Address) }
                            }
                            Group {
                                MenuRow(stringResource(R.string.try_demo), stringResource(R.string.demo_detail),
                                    R.drawable.icon_bars, enabled = !model.busy, click = model::demo)
                            }
                            Feedback(model)
                        }
                        Step.Address -> {
                            val raw = model.addressText
                            Title(stringResource(R.string.server_prompt))
                            Caption(stringResource(R.string.server_help))
                            Field(stringResource(R.string.server_address), raw, keyboard = KeyboardType.Uri, done = {
                                if (raw.isNotBlank() && !model.busy) model.probe(raw)
                            }, update = model::editAddress)
                            Feedback(model)
                            Spacer(Modifier.weight(1f))
                            MainButton(stringResource(R.string.connect), !model.busy && raw.isNotBlank()) { model.probe(raw) }
                        }
                        Step.Login, Step.Signup, Step.Link -> Credentials(model)
                        Step.Code -> {
                            var code by remember { mutableStateOf("") }
                            Title(stringResource(R.string.verification_title))
                            Caption(stringResource(R.string.verification_help))
                            fun submit() {
                                if (code.isNotBlank()) {
                                    model.login(code.trim())
                                    code = ""
                                }
                            }
                            Field(stringResource(R.string.verification_code), code, !model.busy, KeyboardType.NumberPassword, done = ::submit) { code = it }
                            Feedback(model)
                            Spacer(Modifier.weight(1f))
                            MainButton(stringResource(R.string.verify), !model.busy && code.isNotBlank(), click = ::submit)
                        }
                        Step.Import, Step.Ready -> ImportProgress(model)
                        else -> Unit
                    }
                }
            }
        }
    }
}

@Composable private fun Title(value: String) {
    Text(value, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineLarge)
}

@Composable private fun Feedback(model: SureModel) {
    if (model.busy) Loading(1, stringResource(R.string.connecting))
    model.problem?.takeUnless { it == Problem.CodeRequired }?.let {
        val message = model.validation.takeIf { lines -> lines.isNotEmpty() }?.joinToString("\n") ?: it.wording()
        Text(message, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, color = Ink.negative)
        ConnectionDetails(model)
    }
}

@Composable
private fun ColumnScope.Credentials(model: SureModel) {
    val joining = model.step == Step.Signup
    val linking = model.step == Step.Link
    var options by remember { mutableStateOf(false) }
    var keyInput by remember { mutableStateOf(false) }
    var first by remember { mutableStateOf(model.link?.first.orEmpty()) }
    var last by remember { mutableStateOf(model.link?.last.orEmpty()) }
    var invite by remember { mutableStateOf("") }
    Title(when {
        joining -> stringResource(R.string.new_account)
        linking -> stringResource(R.string.link_existing)
        else -> stringResource(R.string.sign_in)
    })
    Text(model.server?.label.orEmpty(), color = Ink.muted)
    if (linking) Caption(stringResource(R.string.link_description))
    Field(stringResource(R.string.email), model.email, !model.busy, KeyboardType.Email) { model.email = it }
    fun submit() {
        if (model.busy || model.email.isBlank() || model.password.isEmpty()) return
        when {
            joining -> model.signUp(first.ifBlank { null }, last.ifBlank { null }, invite.ifBlank { null })
            linking -> model.linkAccount()
            else -> model.login()
        }
    }
    key(options, keyInput) {
        Field(stringResource(R.string.password), model.password, !model.busy, secret = true, done = if (joining) null else ::submit) {
            model.password = it
        }
    }
    if (joining) Caption(stringResource(R.string.password_help))
    if (joining || model.link?.allowCreation == true) {
        Field(stringResource(R.string.first_name), first, !model.busy) { first = it }
        Field(stringResource(R.string.last_name), last, !model.busy) { last = it }
        if (joining) Field(stringResource(R.string.invite_code), invite, !model.busy) { invite = it }
    }
    Feedback(model)
    Spacer(Modifier.weight(1f))
    MainButton(if (joining) stringResource(R.string.create_account) else if (linking) stringResource(R.string.link_account) else stringResource(R.string.sign_in),
        !model.busy && model.email.isNotBlank() && model.password.isNotEmpty(), click = ::submit)
    if (!joining && !linking) {
        TextButton(onClick = { options = true }, modifier = Modifier.fillMaxWidth(), enabled = !model.busy) {
            Text(stringResource(R.string.more_options))
        }
    }
    if (model.link?.allowCreation == true) {
        TextButton(onClick = { model.createLinked(first.ifBlank { null }, last.ifBlank { null }) },
            modifier = Modifier.fillMaxWidth(), enabled = !model.busy) { Text(stringResource(R.string.create_instead)) }
    }
    if (options) Sheet(stringResource(R.string.login_options), { options = false }) {
        model.providers.forEach { provider ->
            MenuRow(provider.label) { options = false; model.provider(provider) }
        }
        MenuRow(stringResource(R.string.passkey), stringResource(R.string.continue_browser)) { options = false; model.passkey() }
        MenuRow(stringResource(R.string.api_key_option)) { options = false; keyInput = true }
        MenuRow(stringResource(R.string.new_account)) { options = false; model.go(Step.Signup) }
    }
    if (keyInput) {
        var apiKey by remember { mutableStateOf("") }
        Sheet(stringResource(R.string.api_key), { keyInput = false }) {
            Caption(stringResource(R.string.api_key_help, model.server?.label.orEmpty()))
            Field(stringResource(R.string.api_key), apiKey, secret = true) { apiKey = it }
            MainButton(stringResource(R.string.connect), apiKey.isNotBlank()) { keyInput = false; model.key(apiKey) }
        }
    }
}

@Composable
private fun ColumnScope.ImportProgress(model: SureModel) {
    val ready = model.step == Step.Ready
    val failed = model.importFailed
    Spacer(Modifier.weight(1f))
    if (ready && !failed) {
        Icon(Icons.Default.Check, null, Modifier.size(54.dp).background(Ink.accent, CircleShape).padding(10.dp),
            tint = Color.White)
    }
    Title(if (!ready) stringResource(R.string.bringing_together) else if (failed) stringResource(R.string.data_needs_retry) else stringResource(R.string.ready))
    Panel {
        val unavailable = stringResource(R.string.unavailable)
        val loading = stringResource(R.string.loading)
        fun count(size: Int?, error: Problem?) = size?.toString() ?: if (error != null) unavailable else loading
        Fact(stringResource(R.string.accounts), count(model.accounts.value?.size, model.accounts.failure))
        Fact(stringResource(R.string.transactions), model.importTotal?.toString() ?: when {
            model.activity.failure != null -> stringResource(R.string.unavailable)
            ready -> stringResource(R.string.connected)
            else -> stringResource(R.string.loading)
        })
        Fact(stringResource(R.string.budget_categories), count(if (model.budget.data == null) null else model.budget.value?.categories?.size ?: 0,
            model.budget.failure))
    }
    if (!ready) Loading(1)
    Spacer(Modifier.weight(1f))
    if (ready) {
        MainButton(stringResource(R.string.open_sure)) { model.go(Step.Connected) }
        if (failed) TextButton(onClick = model::refresh, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.try_again)) }
    }
}
