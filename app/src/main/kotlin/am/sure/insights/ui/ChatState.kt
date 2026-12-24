package am.sure.insights.ui

import am.sure.core.api.*
import am.sure.core.domain.*
import am.sure.core.session.LocalChats
import androidx.compose.runtime.*
import kotlinx.coroutines.*
import java.time.Clock
import java.time.Duration
import java.time.Instant

/** Session-bound. A server thread never becomes a local thread or vice versa. */
class ChatState(
    private val api: Chats,
    private val local: LocalChats,
    private val clock: Clock,
    parent: CoroutineScope,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {
    private val scope = CoroutineScope(parent.coroutineContext + SupervisorJob(parent.coroutineContext[Job]))
    private val main = parent.coroutineContext.minusKey(Job)
    var detail by mutableStateOf<ThreadDetail?>(null)
        private set
    var draft by mutableStateOf("")
    var newReply: String? = null
        private set

    fun markVisible(id: String) {
        if (newReply == id) newReply = null
    }
    var destination by mutableStateOf(Destination.Server)
        private set
    var showingList by mutableStateOf(false)
    var sending by mutableStateOf(false)
        private set
    var opening by mutableStateOf(false)
        private set
    var problem by mutableStateOf<Problem?>(null)
        private set
    var revision by mutableIntStateOf(0)
        private set
    var lastActivity: Instant? = null
        private set

    var modelStatus by mutableStateOf<ModelAvailability?>(null)
        private set
    var preparing by mutableStateOf(false)
        private set
    var downloadProgress by mutableStateOf<Float?>(null)
        private set
    var downloadFailed by mutableStateOf(false)
        private set
    private var downloadJob: Job? = null
    val busy get() = sending || opening || preparing
    fun close() = scope.cancel()
    suspend fun localHistory() = local.list()

    fun choose(value: Destination) {
        if (busy || detail != null) return
        destination = value
        resetDownload()
        problem = null
    }

    fun start() {
        if (busy) return
        destination = Destination.Server
        resetDownload()
        detail = null
        newReply = null
        draft = ""
        problem = null
        showingList = false
        lastActivity = null
    }

    fun resume() {
        if (busy || detail == null) return
        if (lastActivity?.let { Duration.between(it, clock.instant()) < Duration.ofMinutes(10) } != true) start()
    }

    private fun accept(thread: ThreadDetail) {
        detail = thread
        resetDownload()
        destination = thread.chat.destination
        lastActivity = clock.instant()
    }

    fun open(item: Conversation) {
        if (busy) return
        opening = true
        problem = null
        scope.launch {
            try {
                val data = withContext(io) {
                    when (item.destination) {
                        Destination.Server -> api.open(item.id).let { it.value to it.fallback }
                        Destination.Device -> local.open(item.id) to null
                    }
                }
                if (detail?.chat?.matches(item) != true) draft = ""
                newReply = null
                accept(data.first)
                problem = data.second
                showingList = false
            } catch (failure: Failure) {
                problem = failure.problem
            } finally {
                opening = false
            }
        }
    }

    private fun resetDownload() {
        modelStatus = null
        downloadProgress = null
        downloadFailed = false
    }

    fun stopWaiting() { downloadJob?.cancel() }

    fun download() {
        if (busy || destination != Destination.Device ||
            modelStatus !in listOf(ModelAvailability.Downloadable, ModelAvailability.Downloading)) return
        preparing = true
        downloadFailed = false
        downloadProgress = null
        downloadJob = scope.launch {
            try {
                modelStatus = withContext(io) {
                    local.download { done, total ->
                        withContext(main) {
                            downloadProgress = total?.takeIf { it > 0 }?.let {
                                (done.toFloat() / it).coerceIn(0f, 1f)
                            }
                        }
                    }
                }
            } catch (_: Failure) {
                downloadFailed = true
            } finally {
                preparing = false
            }
        }
    }

    fun send(localContext: () -> String) {
        val text = draft.trim()
        if (text.isEmpty() || busy) return
        val chat = detail
        val target = chat?.chat?.destination ?: destination
        resetDownload()
        sending = true
        problem = null
        scope.launch {
            try {
                if (target == Destination.Device) {
                    val status = withContext(io) { local.availability() }
                    if (status != ModelAvailability.Available) {
                        modelStatus = status
                        return@launch
                    }
                }
                val facts = if (target == Destination.Device) localContext() else ""
                val result = withContext(io) {
                    when (target) {
                        Destination.Device -> local.send(chat?.chat?.id, text, facts)
                        Destination.Server -> {
                            val thread = chat ?: ThreadDetail(api.create(text.conversationTitle()), emptyList()).also {
                                withContext(main) { accept(it); revision++ }
                            }
                            api.send(thread.chat.id, text) { submitted ->
                                withContext(main) {
                                    val messages = thread.messages + submitted
                                    draft = ""
                                    accept(ThreadDetail(thread.chat.copy(count = messages.size,
                                        updated = submitted.sent), messages))
                                }
                            }
                        }
                    }
                }
                draft = ""
                newReply = result.messages.lastOrNull()?.takeUnless { it.fromUser }?.id
                accept(result)
                revision++
            } catch (failure: Failure) {
                problem = failure.problem
                revision++
            } finally {
                sending = false
            }
        }
    }

    private fun Conversation.matches(other: Conversation) = id == other.id && destination == other.destination

    suspend fun save(item: Conversation, title: String?) {
        when (item.destination) {
            Destination.Server -> if (title == null) api.delete(item.id) else api.rename(item.id, title)
            Destination.Device -> if (title == null) local.delete(item.id) else local.rename(item.id, title)
        }
    }

    fun saved(item: Conversation, title: String?) {
        val current = detail
        if (current != null && current.chat.matches(item)) {
            if (title == null) {
                start()
                showingList = true
            } else detail = current.copy(chat = current.chat.copy(title = title))
        }
        revision++
    }
}

/** The device prompt is created only on explicit local send. No cloud API consumes it. */
internal fun SureModel.localContext() = buildString {
    appendLine("Today: $today. These are downloaded snapshots, not live financial advice.")
    fun amount(value: Money) = value.amount.toPlainString() + " " + value.currency
    balances.data?.let {
        appendLine("Net worth at ${it.fetchedAt}: ${amount(it.value.netWorth)}.")
    }
    accounts.data?.let {
        appendLine("Accounts as of ${it.fetchedAt}:")
        it.value.take(16).forEach { row -> appendLine("${row.name.take(50)} ${amount(row.shownBalance)}") }
    }
    budget.value?.let { appendLine("Budget ${it.from} to ${it.to}.") }
    budgetOverview?.takeIf { it.budgetId == budget.value?.id }?.let { item ->
        item.limit?.let { appendLine("Limit ${amount(it)}") }
        item.spent?.let { appendLine("Spent ${amount(it)}") }
        item.available?.let { appendLine("Available ${amount(it)}") }
    }
    recent.data?.let {
        appendLine("Up to 12 transactions covering ${it.coverage?.start} to ${it.coverage?.end}, downloaded at ${it.fetchedAt}.")
        it.value.take(12).forEach { row ->
            appendLine("${row.date} ${row.nature} ${row.name.take(50)} ${amount(row.money)}")
        }
    }
}
