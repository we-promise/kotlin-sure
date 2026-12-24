package am.sure.insights.ui

import am.sure.core.api.*
import am.sure.core.domain.*
import am.sure.core.session.*
import am.sure.core.reporting.*
import am.sure.insights.design.ActionState
import androidx.compose.runtime.*
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.*
import java.time.Clock
import java.time.LocalDate
import java.time.YearMonth

enum class Step { Launch, Welcome, Choice, Address, Login, Code, Signup, Link, Import, Ready, Connected }
enum class Tab { Home, Activity, Plan, Chat, More }
enum class Section { Accounts, Bills, Investments, Rules, Sync, Tags, Transfers, Imports, Exports, Settings }
sealed interface Screen {
    data class More(val section: Section) : Screen
    data class HistoryList(val account: Account?) : Screen
    data class Detail(val transaction: Transaction) : Screen
    class Editor(val draft: TransactionDraft) : Screen
    data class AccountValues(val account: Account) : Screen
    data class Settings(val page: SettingsPage) : Screen
    data class InvestmentAccount(val account: Account) : Screen
    data class HoldingInfo(val holding: Holding) : Screen
    data class Flow(val month: YearMonth) : Screen
    data class ImportInfo(val job: ImportJob) : Screen
    data class RuleInfo(val rule: Rule) : Screen
    data object RunHistory : Screen
}
enum class SettingsPage { Server, Account, Appearance, Privacy, Developer }

class SureModel(
    private val connection: Connection,
    private val localChats: LocalChats,
    private val browser: BrowserAuth,
    private val storage: PrivateStorage,
    val clock: Clock,
    val documents: am.sure.insights.platform.DocumentAccess,
    val icons: am.sure.insights.platform.LauncherIcons,
    private val watch: WatchSharing,
    val reporting: Reporting = Reporting(storage),
) : ViewModel() {
    var step by mutableStateOf(Step.Launch)
        private set
    var client by mutableStateOf<SureClient?>(null)
        private set
    var busy by mutableStateOf(false)
        private set
    var validation by mutableStateOf<List<String>>(emptyList())
        private set
    var problem by mutableStateOf<Problem?>(null)
        private set
    var server by mutableStateOf<Server?>(null)
        private set
    var providers by mutableStateOf(emptyList<Provider>())
        private set
    var link by mutableStateOf<AccountLink?>(null)
        private set
    var addressText by mutableStateOf("")
        private set
    var lastCheck by mutableStateOf<ConnectionReport?>(null)
        private set
    var lastSignIn by mutableStateOf<ConnectionReport?>(null)
        private set
    var email by mutableStateOf("")
    var password by mutableStateOf("")
    var tab by mutableStateOf(Tab.Home)
        private set
    private val stacks = mutableStateMapOf<Tab, List<Screen>>()
    private var connectionScope: CoroutineScope? = null
    val stack: List<Screen> get() = stacks[tab].orEmpty()
    var lastTransactionAccount by mutableStateOf<String?>(null)
        private set
    var aiAction by mutableStateOf<ActionState?>(null)
        private set
    var aiEnabled by mutableStateOf<Boolean?>(null)
        private set
    var deletionProblem by mutableStateOf<Problem?>(null)
        private set
    var watchStatus by mutableStateOf(WatchStatus())
        private set
    var watchBusy by mutableStateOf(false)
        private set
    var privacy by mutableStateOf(false)
        private set
    var refreshId by mutableIntStateOf(0)
        private set
    var transfers by mutableStateOf<FileTransfers?>(null)
        private set
    var chat by mutableStateOf<ChatState?>(null)
        private set
    val selfHosted get() = connection.selfHostedAvailable
    private var periods by mutableStateOf(HomePeriods(LocalDate.now(clock)))
    val today: LocalDate get() = periods.day
    val month get() = periods.summary
    val comparisonMonth get() = periods.spending

    var importTotal by mutableStateOf<Int?>(null)
        private set
    val acknowledging = mutableStateMapOf<String, Boolean>()
    val acknowledgmentErrors = mutableStateMapOf<String, Problem>()
    val accounts = Resource<List<Account>>()
    val balances = Resource<BalanceSheet>()
    val recent = Resource<List<Transaction>>()
    val activity = Resource<List<Transaction>>()
    val budget = Resource<Budget?>()
    var budgetOverview by mutableStateOf<BudgetOverview?>(null)
        private set
    val insights = Resource<List<Insight>>()
    val summary = Resource<CashFlow>()
    val comparison = Resource<CashFlow>()
    val accountHistories get() = histories.values.toList()
    // Only visible live detail reads participate in the shared freshness indicator.
    internal val visibleDetails = mutableStateListOf<Resource<*>>()
    val resources get() = listOf(accounts, balances, recent, activity, budget, insights, summary, comparison)
    private val histories = mutableStateMapOf<String, Resource<List<Transaction>>>()
    private val filters = mutableMapOf<String, ActivityFilter>()
    fun filters(scope: Screen.HistoryList?) = filters.getOrPut(
        if (scope == null) "all" else scope.account?.id ?: "recent"
    ) { ActivityFilter() }
    private var setupJob: Job? = null
    private var financeJob: Job? = null
    private var preferenceJob: Job? = null
    private var watchJob: Job? = null
    private var watchGeneration = 0L
    private var monthJob: Job? = null
    private var comparisonJob: Job? = null
    private val insightJobs = mutableMapOf<String, Job>()

    init {
        reporting.start()
        restore()
    }

    fun restore() = attempt {
        val current = io { connection.restore() }
        privacy = io { storage.read("hideAmounts")?.firstOrNull() == 1.toByte() }
        if (current != null) {
            val saved = io { current.preferences.current() }
            val preview = if (saved.opened) try {
                io { current.downloadedBalance() }
            } catch (_: Failure) { null } else null
            install(current, saved, preview)
        } else {
            watchUpdate { watch.reconcile() }
            val path = io { storage.read("setupPath")?.firstOrNull()?.toInt() }
            step = when (path) {
                2 -> if (selfHosted) Step.Address else Step.Choice
                1 -> Step.Choice
                else -> Step.Welcome
            }
        }
    }

    private suspend fun <T> io(action: suspend () -> T) = withContext(Dispatchers.IO) { action() }

    private fun attempt(action: suspend () -> Unit) {
        if (busy) return
        problem = null
        validation = emptyList()
        busy = true
        setupJob = viewModelScope.launch {
            try {
                action()
            } catch (error: Failure) {
                if (error is AccountValidation && (step == Step.Signup || step == Step.Link)) validation = error.sentences
                if (error.problem == Problem.CodeRequired) step = Step.Code
                problem = error.problem
            } finally {
                if (isActive) busy = false
            }
        }
    }

    fun editAddress(raw: String) {
        if (step != Step.Address || raw == addressText) return
        setupJob?.cancel()
        busy = false
        problem = null
        validation = emptyList()
        lastCheck = null
        lastSignIn = null
        addressText = raw
    }

    private fun recorded(report: ConnectionReport) {
        reporting.connection(report)
        if (report.action == ConnectionAction.Check) lastCheck = report else lastSignIn = report
    }

    fun go(target: Step) {
        val leaving = setupJob?.takeIf { it.isActive }
        leaving?.cancel()
        busy = false
        problem = null
        validation = emptyList()
        if (target !in listOf(Step.Login, Step.Code)) {
            email = ""
            password = ""
        }
        if (target != Step.Link) link = null
        if (target == Step.Address && step != Step.Login)
            addressText = client?.server?.takeUnless { it.isDemo }?.label.orEmpty()
        if (target in listOf(Step.Welcome, Step.Choice, Step.Connected)) addressText = ""
        if (target in listOf(Step.Welcome, Step.Choice, Step.Address, Step.Connected)) {
            providers = emptyList()
            server = null
        }
        step = target
        when {
            target == Step.Connected -> { finishedSetup(); onForeground() }
            client == null && target in listOf(Step.Welcome, Step.Choice, Step.Address) -> {
                // Never persist unfinished sign-in fields, MFA codes, or a provider link.
                val path = when (target) {
                    Step.Choice -> byteArrayOf(1)
                    Step.Address -> byteArrayOf(2)
                    else -> null
                }
                savePreference { storage.replace("setupPath", path) }
            }
        }
        if (leaving != null) viewModelScope.launch {
            leaving.join()
            // A verified connection can finish committing just as Back is tapped.
            if (!busy && step == target && connection.currentId != client?.connectionId) restore()
        }
    }

    fun backSetup() = go(when (step) {
        Step.Choice -> Step.Welcome
        Step.Address -> if (client == null) Step.Choice else Step.Connected
        Step.Code, Step.Signup, Step.Link -> Step.Login
        Step.Login -> Step.Address
        Step.Ready, Step.Import -> Step.Connected
        else -> Step.Welcome
    })

    fun probe(raw: String) = attempt {
        val (address, options) = reportConnection(clock, ConnectionAction.Check, false, false, ::recorded) {
            val address = Server.parse(raw)
            address to io { connection.probe(address) }
        }
        addressText = address.label
        server = address
        providers = options
        email = ""
        password = ""
        step = Step.Login
    }

    fun demo() = attempt {
        lastCheck = null
        install(reportConnection(clock, ConnectionAction.Password, true, false, ::recorded) { io { connection.demo() } })
    }

    fun login(code: String? = null) = authenticate(ConnectionAction.Password, secondFactor = code != null) {
        connection.password(it, email, password, code)
    }
    fun key(key: String) = authenticate(ConnectionAction.ApiKey) { connection.apiKey(it, key) }
    fun replaceWithKey(current: SureClient, value: String) = attempt {
        if (step != Step.Connected || client !== current || current.server.isDemo || !selfHosted) return@attempt
        lastCheck = null
        val candidate = reportConnection(clock, ConnectionAction.ApiKey, false, false, ::recorded) {
            io { connection.apiKey(current.server, value) }
        }
        install(candidate)
    }

    fun signUp(first: String?, last: String?, invite: String?) =
        authenticate(ConnectionAction.Signup) { connection.signUp(it, email, password, first, last, invite) }

    fun passkey() = authenticate(ConnectionAction.Passkey) { connection.passkey(it, browser) }
    fun provider(provider: Provider) = attempt {
        val address = server ?: return@attempt
        val result = reportConnection(clock, ConnectionAction.Provider, address.isDemo, false, ::recorded) {
            io { connection.provider(address, provider, browser) }
        }
        when (result) {
            is ProviderResult.Connected -> install(result.client)
            is ProviderResult.Link -> {
                step = Step.Link
                password = ""
                link = result.account
                email = result.account.email.orEmpty()
            }
        }
    }

    fun linkAccount() = authenticate(ConnectionAction.Link) { connection.link(requireNotNull(link), email, password) }
    fun createLinked(first: String?, last: String?) =
        authenticate(ConnectionAction.Create) { connection.create(requireNotNull(link), first, last) }

    private fun authenticate(
        method: ConnectionAction, secondFactor: Boolean = false, action: suspend (Server) -> SureClient,
    ) = attempt {
        val selected = server ?: return@attempt
        install(reportConnection(clock, method, selected.isDemo, secondFactor, ::recorded) { io { action(selected) } })
    }

    private fun resetFinancialState() {
        financeJob?.cancel()
        monthJob?.cancel()
        comparisonJob?.cancel()
        histories.values.forEach { it.clear() }
        histories.clear()
        insightJobs.values.toList().forEach { it.cancel() }
        insightJobs.clear()
        acknowledging.clear()
        acknowledgmentErrors.clear()
        importTotal = null
        budgetOverview = null
        lastTransactionAccount = null
        filters.clear()
        resources.forEach { it.clear() }
        periods = HomePeriods(LocalDate.now(clock))
        connectionScope?.cancel()
        connectionScope = null
        aiAction = null
        aiEnabled = null
        deletionProblem = null
        stacks.clear()
        tab = Tab.Home
        chat?.close()
        chat = null
        transfers?.close()
        transfers = null
    }

    private fun install(
        value: SureClient, saved: SessionPreferences.Values? = null, preview: Read<BalanceSheet>? = null,
    ) {
        resetFinancialState()
        client = value
        val scope = CoroutineScope(viewModelScope.coroutineContext + SupervisorJob(viewModelScope.coroutineContext[Job]))
        connectionScope = scope
        aiAction = ActionState(scope)
        chat = ChatState(value.chats, localChats.forSession(value), clock, viewModelScope)
        transfers = FileTransfers(value, documents, viewModelScope) { job ->
            if (client === value) {
                refresh()
                if (job != null && stack.lastOrNull() == Screen.More(Section.Imports)) push(Screen.ImportInfo(job))
            }
        }
        lastTransactionAccount = saved?.transactionAccount
        if (preview != null) balances.seed(preview)
        watchStatus = WatchStatus()
        watchUpdate { watch.reconcile() }
        addressText = ""
        step = if (saved?.opened == true) Step.Connected else Step.Import
        email = ""
        password = ""
        server = null
        link = null
        providers = emptyList()
        refresh()
    }

    fun onForeground() {
        if (step == Step.Connected && LocalDate.now(clock) != today) refresh()
    }

    fun refresh() = refreshFinance(reloadLists = true)

    private fun refreshFinance(reloadLists: Boolean) {
        val api = client ?: return
        financeJob?.cancel()
        monthJob?.cancel()
        comparisonJob?.cancel()
        refreshId++
        val day = LocalDate.now(clock)
        val reloadHistory = reloadLists || day != today
        val before = periods
        periods = before.onDate(day)
        if (before.summary != month) summary.clear()
        if (before.spending != comparisonMonth) comparison.clear()
        val importing = step == Step.Import || step == Step.Ready
        if (importing) step = Step.Import
        financeJob = viewModelScope.launch {
            supervisorScope {
                if (reloadLists) launch { api.transactions.forgetCategories() }
                if (importing) launch {
                    importTotal = try { io { api.transactions.count() } } catch (_: Failure) { null }
                }
                launch { accounts.fetch { api.accounts() } }
                launch { balances.fetch { api.balanceSheet() } }
                if (reloadHistory || recent.data == null) launch {
                    recent.fetch { api.transactions.window(History(day.minusDays(6), day)) }
                }
                if (reloadHistory || activity.data == null) launch {
                    activity.fetch { api.transactions.window(History(day.minusDays(30), day)) }
                }
                launch { refreshBudget(api) }
                launch {
                    insights.fetch { api.insights() }
                    if (client === api && insights.failure == null) publishInsights()
                }
                launch {
                    val target = month
                    summary.fetch { api.cashFlow(target) }
                    if (comparisonMonth == target && month == target) comparison.copyFrom(summary)
                }
                if (comparisonMonth != month) launch { comparison.fetch { api.cashFlow(comparisonMonth) } }
                histories.toMap().forEach { (id, resource) ->
                    if (reloadHistory || resource.data == null) launch {
                        resource.fetch { api.transactions.window(History(day.minusDays(30), day, setOf(id))) }
                    }
                }
            }
            if (step == Step.Import && client === api) {
                step = if (api.server.isDemo && !importFailed) Step.Connected else Step.Ready
                if (step == Step.Connected) finishedSetup()
            }
        }
    }

    private suspend fun refreshBudget(api: SureClient) {
        budget.fetch { api.budget() }
        if (client !== api) return
        val current = budget.value
        if (current?.id != budgetOverview?.budgetId) budgetOverview = null
        val problem = budget.failure ?: budget.data?.fallback
        if (problem != null) {
            reporting.record(DiagnosticRecord.budget(problem, budget.data != null))
            if (!problem.permitsOfflineRead) budgetOverview = null
            return
        }
        if (current == null) return
        try {
            val result = io { api.budgetOverview(current) }
            if (client === api && budget.value?.id == result.budgetId) budgetOverview = result
        } catch (error: Failure) {
            if (client === api && !error.problem.permitsOfflineRead) budgetOverview = null
        }
    }

    val importFailed get() = listOf(accounts, activity, budget).any { it.failure != null }

    fun acknowledge(insight: Insight) {
        val api = client ?: return
        val id = insight.id
        if (acknowledging[id] == true) return
        acknowledgmentErrors.remove(id)
        acknowledging[id] = true
        insightJobs[id] = viewModelScope.launch {
            try {
                io { api.acknowledge(id) }
                if (client === api) {
                    insights.modify { rows -> rows.filterNot { it.id == id } }
                    publishInsights()
                }
            } catch (failure: Failure) {
                if (client === api) acknowledgmentErrors[id] = failure.problem
            } finally {
                if (client === api) {
                    acknowledging.remove(id)
                    insightJobs.remove(id)
                }
            }
        }
    }

    fun chooseMonth(target: YearMonth, forComparison: Boolean) {
        val api = client ?: return
        val selected = periods.select(target, forComparison)
        if (selected === periods) return
        periods = selected
        if (forComparison) {
            comparisonJob?.cancel()
            comparison.clear()
            if (target == month && summary.value != null) comparison.copyFrom(summary)
            else comparisonJob = viewModelScope.launch { comparison.fetch { api.cashFlow(target) } }
        } else {
            monthJob?.cancel()
            summary.clear()
            if (target == comparisonMonth && comparison.value != null) summary.copyFrom(comparison)
            else monthJob = viewModelScope.launch { summary.fetch { api.cashFlow(target) } }
        }
    }

    fun history(account: Account?): Resource<List<Transaction>> {
        if (account == null) return recent
        return histories.getOrPut(account.id) { Resource() }
    }

    fun showHistory(account: Account?) {
        val api = client ?: return
        push(Screen.HistoryList(account))
        if (account != null) {
            val resource = history(account)
            viewModelScope.launch { resource.fetch { api.transactions.window(History.account(account.id, clock)) } }
        }
    }

    fun openEditor(entry: Transaction? = null, accountId: String? = null) {
        val api = client ?: return
        val scope = connectionScope ?: return
        val account = accountId ?: lastTransactionAccount ?: accounts.value?.singleOrNull()?.id
        val draft = TransactionDraft(entry, account, today, api.transactions, scope) { source, id, result ->
            if (client === api && api.isCurrent()) {
                // The person may have changed tabs or left the editor while the server was answering.
                stacks.toMap().forEach { (owner, pages) ->
                    stacks[owner] = pages.filterNot { it is Screen.Editor && it.draft === source }
                }
                if (entry == null && result != null) rememberAccount(result.account.id)
                changed(id, result)
            }
        }
        push(Screen.Editor(draft))
    }

    fun changed(id: String, record: Transaction?) {
        applyChange(if (record == null) TransactionChange.Deleted(id) else TransactionChange.Saved(record))
        // Totals belong to Sure. Do not replace open lists or navigate away while refreshing them.
        refreshFinance(reloadLists = false)
    }

    fun tagChanged(id: String, replacement: Label?) = applyChange(TransactionChange.Tag(id, replacement))

    private fun applyChange(change: TransactionChange) {
        (listOf(recent, activity) + accountHistories).forEach { list ->
            list.data?.coverage?.let { range -> list.modify { change.apply(it, range) } }
        }
        stacks.toMap().forEach { (tab, pages) ->
            stacks[tab] = pages.mapNotNull { page ->
                when (page) {
                    is Screen.Detail -> change.detail(page.transaction)?.let(Screen::Detail)
                    is Screen.Editor -> page.takeIf { it.draft.applyChange(change) }
                    else -> page
                }
            }
        }
    }

    fun changeTab(next: Tab) {
        if (tab == next) stacks[tab] = emptyList()
        tab = next
    }

    fun push(screen: Screen) { stacks[tab] = stack + screen }
    fun pop() { stacks[tab] = stack.dropLast(1) }
    fun select(section: Section) { stacks[Tab.More] = listOf(Screen.More(section)) }

    private fun finishedSetup() {
        val current = client ?: return
        savePreference {
            current.preferences.finishSetup()
            storage.replace("setupPath", null)
        }
    }

    fun rememberAccount(account: String) {
        val current = client ?: return
        lastTransactionAccount = account
        savePreference { current.preferences.rememberTransactionAccount(account) }
    }

    fun hideAmounts(enabled: Boolean) {
        privacy = enabled
        publishInsights()
        savePreference { storage.replace("hideAmounts", byteArrayOf(if (enabled) 1 else 0)) }
    }

    /** Only the confirmation sheet may start a new grant. All other sends check the existing owner. */
    fun confirmWatchSharing() = publishInsights(confirmed = true)

    private fun publishInsights(confirmed: Boolean = false) {
        val owner = client?.connectionId ?: return
        val read = insights.data ?: return
        val hide = privacy
        watchUpdate { watch.send(owner, read, hide, confirmed) }
    }

    fun disableWatchSharing() {
        val owner = client?.connectionId ?: return
        watchUpdate { watch.disable(owner) }
    }

    fun retryWatchSharing() {
        if (watchStatus.clearing) watchUpdate { watch.reconcile() } else publishInsights()
    }

    private fun watchUpdate(work: suspend () -> WatchStatus) {
        val generation = ++watchGeneration
        val previous = watchJob
        val owner = client
        watchBusy = true
        watchJob = viewModelScope.launch {
            previous?.join()
            try {
                val result = io(work)
                if (client === owner) watchStatus = result
            } catch (error: Failure) {
                if (client === owner && error.problem != Problem.StaleSession)
                    watchStatus = watchStatus.copy(failed = true)
            } finally {
                if (generation == watchGeneration) watchBusy = false
            }
        }
    }

    private fun savePreference(write: suspend () -> Unit) {
        val previous = preferenceJob
        preferenceJob = viewModelScope.launch {
            previous?.join()
            try {
                io(write)
            } catch (error: Failure) {
                if (error.problem != Problem.StaleSession) problem = error.problem
            }
        }
    }

    fun enableAi() {
        val api = client ?: return
        val action = aiAction ?: return
        if (action.busy || busy || aiEnabled == true) return
        aiEnabled = null
        action.submit({ api.enableAi() }) { result ->
            if (client === api && api.isCurrent()) aiEnabled = result
        }
    }

    fun logout(delete: Boolean = false) = attempt {
        if (delete) {
            val api = client ?: return@attempt
            deletionProblem = null
            try {
                io { api.deleteAccount() }
            } catch (error: Failure) {
                if (client === api) deletionProblem = error.problem
                return@attempt
            }
        }
        preferenceJob?.join()
        watchJob?.join()
        resetFinancialState()
        client = null
        addressText = ""
        lastCheck = null
        lastSignIn = null
        watchStatus = WatchStatus()
        privacy = false
        email = ""
        password = ""
        link = null
        providers = emptyList()
        server = null
        step = Step.Launch
        withContext(NonCancellable + Dispatchers.IO) {
            try { connection.logout() } catch (error: Failure) {
                reporting.record(DiagnosticRecord.cleanupFailed)
                throw error
            } finally {
                reporting.loggedOut()
                try {
                    try { storage.replace("setupPath", null) } finally { storage.replace("hideAmounts", null) }
                } finally {
                    try { watch.reconcile() } catch (_: Failure) { /* Retry the clear on the next launch. */ }
                }
            }
        }
        step = Step.Welcome
    }
}
