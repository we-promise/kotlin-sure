package am.sure.insights.ui

import am.sure.core.api.*
import am.sure.core.domain.*
import am.sure.insights.R
import am.sure.insights.design.*
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

@Composable
fun Chat(model: SureModel, client: SureClient) {
    val state = model.chat ?: return
    val wide = LocalWide.current
    val focus = androidx.compose.ui.platform.LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    // A fast Send can clear focus before the IME finishes opening. Dismiss that
    // late arrival as well, but leave a newly focused draft alone.
    val density = LocalDensity.current
    val ime = WindowInsets.ime
    var inputFocused by remember { mutableStateOf(false) }
    var dismissPending by remember { mutableStateOf(false) }
    LaunchedEffect(dismissPending) {
        if (dismissPending) {
            withTimeoutOrNull(1_000) {
                snapshotFlow { ime.getBottom(density) > 0 }.first { it }
                if (!inputFocused) keyboard?.hide()
            }
            dismissPending = false
        }
    }
    fun send() {
        if (state.draft.isBlank() || state.busy) return
        dismissPending = inputFocused
        focus.clearFocus(force = true)
        keyboard?.hide()
        state.send(model::localContext)
    }
    LaunchedEffect(state) { state.resume() }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { state.resume() }
    BackHandler(!wide && state.showingList) { state.showingList = false }
    Row(Modifier.fillMaxSize()) {
        if (wide || state.showingList) Column(Modifier.weight(if (wide) .83f else 1f)) {
            HistoryPane(model, client, state)
        }
        if (wide || !state.showingList) Column(Modifier.weight(1.3f)) {
            Header("Chat") {
                if (!wide) TextButton({ state.showingList = true }, enabled = !state.busy) { Text("Chats") }
                if (state.detail != null) Symbol("Refresh conversation", R.drawable.icon_sync, !state.busy) {
                    state.detail?.chat?.let(state::open)
                }
                Action("New chat", Icons.Default.Add, !state.busy, state::start)
            }
            val device = state.destination == Destination.Device
            val thread = state.detail
            Column(Modifier.weight(1f).padding(horizontal = 16.dp)) {
                if (thread == null) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(!device, { state.choose(Destination.Server) }, { Text("Sure") }, enabled = !state.busy)
                    FilterChip(device, { state.choose(Destination.Device) }, { Text("This device") }, enabled = !state.busy)
                } else {
                    Caption(if (device) "This device" else "Sure · ${client.server.label}")
                }
                val scroll = rememberLazyListState()
                val messages = thread?.messages.orEmpty()
                LaunchedEffect(thread?.chat?.id, messages.size, state.sending, state.problem, state.modelStatus) {
                    if (messages.isNotEmpty() || state.modelStatus != null || state.problem != null)
                        scroll.scrollToItem(messages.size + 1)
                }
                LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = scroll,
                    contentPadding = PaddingValues(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    item {
                        if (messages.isEmpty() && !state.opening) {
                            Panel {
                                Tile(if (device) R.drawable.icon_device else R.drawable.icon_server, color = Ink.chat)
                                Heading(if (device) "Ask on this device" else "Ask Sure")
                                Caption(if (device) "A supported local model uses your question and a snapshot of downloaded data on this device. Google ML Kit collects usage and diagnostic metrics."
                                    else "Your messages go to ${client.server.label} and its configured AI provider.")
                                if (client.server.isDemo && !device) Caption("This is a public demo. Keep personal details out of the chat.")
                            }
                        } else if (state.opening) Loading(2)
                    }
                    if (messages.isEmpty() && !state.opening && state.modelStatus == null && state.draft.isBlank()) {
                        item {
                            Heading("Ask about your money")
                            Spacer(Modifier.height(4.dp))
                            Caption(if (device) "Tap a question to ask this device." else "Tap a question to send it to Sure.")
                            Spacer(Modifier.height(10.dp))
                            Group {
                                starters.forEachIndexed { index, question ->
                                    if (index > 0) RuleLine(16)
                                    MenuRow(question, enabled = !state.busy) {
                                        state.draft = question
                                        send()
                                    }
                                }
                            }
                        }
                    }
                    items(messages, key = { it.id }) { message -> Bubble(message, state) }
                    item {
                        if (state.sending) ReplyPending()
                        if (device && state.modelStatus != null) ModelSetup(state)
                        val issue = state.problem
                        if (issue == Problem.Unavailable && device) {
                            Caption("The on-device model isn’t available. Your message stayed on this device.")
                        } else if (issue != null) Notice(issue)
                    }
                }
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(state.draft, { state.draft = it },
                    Modifier.weight(1f).onFocusChanged {
                        inputFocused = it.isFocused
                        if (it.isFocused) dismissPending = false
                    },
                    enabled = !state.busy,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(onSend = { send() }),
                    shape = RoundedCornerShape(24.dp), maxLines = 5, placeholder = {
                        Text(if (device) "Ask this device" else "Message Sure")
                    })
                FilledIconButton(::send, Modifier.size(48.dp),
                    enabled = !state.busy && state.draft.isNotBlank(),
                    colors = IconButtonDefaults.filledIconButtonColors(containerColor = Ink.chat, contentColor = Ink.onChat)) {
                    Icon(painterResource(R.drawable.icon_send), "Send")
                }
            }
        }
    }
}

@Composable
private fun ModelSetup(state: ChatState) {
    Panel {
        when {
            state.preparing -> {
                Caption("Preparing the on-device model")
                val progress = state.downloadProgress
                if (progress != null) LinearProgressIndicator({ progress }, Modifier.fillMaxWidth()) else Loading(1)
                Caption("Android may continue downloading after you leave.")
                TextButton(state::stopWaiting) { Text("Stop waiting") }
            }
            state.modelStatus == ModelAvailability.Unsupported ->
                Caption("The on-device model isn’t available. Your message stayed on this device.")
            state.modelStatus == ModelAvailability.Available ->
                Caption("The model is ready. Tap Send to ask your question.")
            else -> {
                if (state.downloadFailed) Caption("The model wasn’t ready. Check your connection and device storage.")
                val underway = state.modelStatus == ModelAvailability.Downloading
                Caption(if (underway) "Android is downloading the model. Your question has not been sent."
                    else "This device needs a model from Google. The download may use mobile data. Your draft stays here.")
                MainButton(if (underway) "Check download" else "Download on-device model", click = state::download)
            }
        }
    }
}

private val starters = listOf(
    "How much did I spend on food last month?",
    "What changed most in my spending this month?",
    "Which subscriptions am I paying for?",
)

@Composable
private fun Bubble(message: Message, chat: ChatState) {
    val mine = message.fromUser
    Row(Modifier.fillMaxWidth(), horizontalArrangement = if (mine) Arrangement.End else Arrangement.Start) {
        Surface(if (mine) Modifier.widthIn(max = 500.dp).padding(start = 24.dp) else Modifier.fillMaxWidth(),
            color = if (mine) Ink.chat else Ink.reply, contentColor = if (mine) Ink.onChat else Ink.text,
            shape = RoundedCornerShape(19.dp, 19.dp, if (mine) 4.dp else 19.dp, if (mine) 19.dp else 4.dp)) {
            if (mine) PrivateText(message.text, Modifier.padding(horizontal = 16.dp, vertical = 12.dp))
            else AssistantReply(message, chat)
        }
    }
}

@Composable
private fun ReplyPending() {
    val transition = rememberInfiniteTransition(label = "Reply")
    Row(Modifier.background(Ink.reply, CircleShape).padding(horizontal = 16.dp, vertical = 14.dp)
        .semantics { contentDescription = "Waiting for a reply" }, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        repeat(3) { i ->
            val opacity by transition.animateFloat(.25f, 1f,
                infiniteRepeatable(tween(540, delayMillis = i * 100), RepeatMode.Reverse), label = "Reply dot")
            Spacer(Modifier.size(7.dp).alpha(opacity).background(Ink.chat, CircleShape))
        }
    }
}

private data class ConversationList(val entries: List<Conversation>, val failure: Problem?)

@Composable
private fun HistoryPane(model: SureModel, client: SureClient, state: ChatState) {
    val wide = LocalWide.current
    var menu by remember { mutableStateOf<Conversation?>(null) }
    var rename by remember { mutableStateOf(false) }
    var delete by remember { mutableStateOf(false) }
    var refresh by remember { mutableIntStateOf(0) }
    val action = rememberAction()
    Header("Chats", if (wide) null else ({ state.showingList = false })) {
        Symbol("Refresh chats", R.drawable.icon_sync) { refresh++ }
        if (!wide) Action("New chat", Icons.Default.Add, !state.busy, state::start)
    }
    Page {
        action.Feedback()
        if (!wide) state.problem?.let { Notice(it) }
        Remote(client, state.revision, refresh, model.refreshId, fetch = {
            val local = state.localHistory()
            try {
                val remote = client.chats.list()
                ConversationList((local + remote.value).sortedByDescending { it.updated }, remote.fallback)
            } catch (failure: Failure) {
                ConversationList(local, failure.problem)
            }
        }) { index ->
            index.failure?.let { Notice(it) { refresh++ } }
            if (index.entries.isEmpty() && index.failure == null) Caption("No chats yet.")
            val dates = index.entries.groupBy { it.updated.atZone(model.clock.zone).toLocalDate() }
            for ((date, entries) in dates) {
                Heading(when (date) {
                    model.today -> "Today"
                    model.today.minusDays(1) -> "Yesterday"
                    else -> date.shortDate()
                })
                entries.forEach { item ->
                    val selected = state.detail?.chat?.let { it.id == item.id && it.destination == item.destination } == true
                    val enabled = !action.busy && !state.busy
                    Surface(modifier = Modifier.fillMaxWidth(), color = if (wide && selected) Ink.raised else Ink.card,
                        shape = RoundedCornerShape(20.dp)) {
                        Row(Modifier.combinedClickable(enabled = enabled, onClick = { state.open(item) },
                            onLongClickLabel = "Chat options", onLongClick = { menu = item })
                            .padding(start = 16.dp, end = 4.dp, top = 14.dp, bottom = 14.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                PrivateText(item.title)
                                Caption(if (item.destination == Destination.Device) "This device" else "Sure")
                            }
                            Action("Chat options", Icons.Default.MoreVert, enabled) { menu = item }
                        }
                    }
                }
            }
        }
    }
    menu?.let { item ->
        when {
            rename -> NameSheet("Rename chat", item.title, { rename = false; menu = null },
                { title -> state.save(item, title); title }) { title ->
                rename = false
                menu = null
                state.saved(item, title)
            }
            delete -> Confirm("Delete this chat?", "This conversation will be removed from ${if (item.destination == Destination.Device) "this device" else "Sure"}.",
                "Delete chat", { delete = false; menu = null }) {
                delete = false
                menu = null
                action.submit({ state.save(item, null) }) { state.saved(item, null) }
            }
            else -> Sheet("Chat options", { menu = null }) {
                PrivateText(item.title)
                MainButton("Rename chat") { rename = true }
                TextButton({ delete = true }) { Text("Delete chat", color = Ink.negative) }
            }
        }
    }
}
