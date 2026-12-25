package am.sure.insights

import am.sure.core.api.*
import am.sure.core.domain.*
import am.sure.core.session.*
import am.sure.core.reporting.*
import am.sure.insights.design.SureTheme
import am.sure.insights.platform.*
import am.sure.insights.ui.*
import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.*
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import java.io.File
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class SureUiTest {
    @get:org.junit.Rule val ui = createAndroidComposeRule<ComponentActivity>()
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val storage = TestStorage()
    private val testDocuments = TestDocuments()
    private val contentGeneration = androidx.compose.runtime.mutableIntStateOf(0)
    private val server = TestServer(instrumentation.context.assets)
    @Volatile private var now = Instant.parse("2024-02-15T15:00:00Z")
    private val clock = object : Clock() {
        override fun instant() = now
        override fun getZone() = ZoneOffset.UTC
        override fun withZone(zone: java.time.ZoneId): Clock = fixed(now, zone)
    }
    private lateinit var model: SureModel
    private val icons = object : LauncherIcons {
        var value = LauncherIcon.Sure
        override fun current() = value
        override fun select(icon: LauncherIcon) { value = icon }
    }
    private val watchPackets = java.util.concurrent.ConcurrentLinkedQueue<ByteArray>()
    @Volatile private var providerReply: String? = null
    @Volatile private var readiness = ModelAvailability.Available
    @Volatile private var downloadAttempts = 0
    @Volatile private var waitForModel = false
    @Volatile private var failDownload = false
    @Volatile private var localQuestions = 0
    @Volatile private var localReply = "A reply on this device"

    private fun launch(
        expected: String = "Get started", reporting: Reporting = Reporting(storage), spanish: Boolean = false,
        access: BackendAccess = AndroidBackendAccess(),
    ) {
        val connection = Connection(storage, access, "test", "test", clock, { UUID.randomUUID().toString() }, server)
        val assistant = object : DeviceAssistant {
            override suspend fun availability() = readiness
            override suspend fun download(progress: suspend (Long, Long?) -> Unit): ModelAvailability {
                downloadAttempts++
                progress(10L, 100L)
                if (waitForModel) kotlinx.coroutines.awaitCancellation()
                if (failDownload) throw Failure(Problem.Unavailable)
                readiness = ModelAvailability.Available
                return readiness
            }
            override suspend fun respond(question: String, previous: List<Message>, context: String): String {
                if ("Net worth" !in context) throw Failure(Problem.Unavailable)
                localQuestions++
                return localReply
            }
        }
        val local = LocalChats(storage, assistant, clock)
        val watch = WatchSharing(storage, WatchTransport { watchPackets.add(it) }, clock, { connection.currentId })
        val browser = BrowserAuth { url, loopback ->
            if (loopback || !url.startsWith("https://sure.example/auth/mobile/oidc?")) throw Failure(Problem.Browser)
            providerReply ?: throw Failure(Problem.Browser)
        }
        ui.runOnUiThread {
            val host = ui.activity
            host.enableEdgeToEdge()
            model = ViewModelProvider(host, viewModelFactory {
                initializer { SureModel(connection, local, browser, storage, clock, testDocuments, icons, watch, reporting) }
            })[SureModel::class.java]
        }
        val base = ui.activity
        val context = if (spanish) base.createConfigurationContext(
            android.content.res.Configuration(base.resources.configuration).apply {
                setLocale(java.util.Locale.forLanguageTag("es-ES"))
            }
        ) else base
        ui.setContent {
            CompositionLocalProvider(androidx.activity.compose.LocalActivityResultRegistryOwner provides testDocuments,
                LocalContext provides context, LocalResources provides context.resources,
                LocalConfiguration provides context.resources.configuration) {
                androidx.compose.runtime.key(contentGeneration.intValue) { SureTheme { SureApp(model) } }
            }
        }
        await(expected)
    }

    private fun await(label: String): SemanticsNodeInteraction {
        val match = hasText(label)
        ui.waitUntil(8_000) { ui.onAllNodes(match).fetchSemanticsNodes().isNotEmpty() }
        return ui.onAllNodes(match).onFirst()
    }

    private fun awaitProse(label: String) {
        ui.waitUntil(8_000) { ui.onAllNodesWithContentDescription(label).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun enabledAction(label: String): SemanticsNodeInteraction {
        val target = (hasText(label) or hasContentDescription(label)) and hasClickAction() and isEnabled()
        ui.waitUntil(8_000) { ui.onAllNodes(target).fetchSemanticsNodes().isNotEmpty() }
        return ui.onAllNodes(target).onFirst()
    }

    private fun tap(label: String) {
        val node = enabledAction(label)
        if (!node.isDisplayed()) node.performScrollTo()
        node.performClick()
    }

    // Scrollable forms move when the platform keyboard opens. Activate the
    // visible button via its accessibility action instead of tapping stale coordinates.
    private fun submitForm(label: String) {
        enabledAction(label).performScrollTo().assertIsDisplayed().performSemanticsAction(SemanticsActions.OnClick)
    }
    private fun icon(name: String) { ui.onNodeWithContentDescription(name).performClick() }
    private fun field(name: String, value: String) {
        await(name)
        ui.onNode(hasText(name) and hasSetTextAction()).performTextReplacement(value)
    }

    private fun capture(name: String) {
        if (InstrumentationRegistry.getArguments().getString("screens") != "true") return
        ui.waitForIdle()
        instrumentation.waitForIdleSync()
        val screenshot = instrumentation.uiAutomation.takeScreenshot()
        File(instrumentation.targetContext.cacheDir, "screen-$name.png").outputStream().use {
            screenshot.compress(Bitmap.CompressFormat.PNG, 100, it)
        }
        screenshot.recycle()
    }

    private fun demo() {
        launch()
        tap("Get started")
        tap("Try the demo")
        ui.waitUntil(10_000) { model.step == Step.Connected }
        ui.runOnIdle {
            assertEquals("All initial resources must load", emptyList<Problem>(), model.resources.mapNotNull { it.failure })
        }
        await("Net worth")
    }

    @After fun noUnexpectedRoutes() { assertTrue(server.unmapped.toString(), server.unmapped.isEmpty()) }

    @Test fun planSurvivesAnUnavailableSupplementalMonthAndRecoversOnRefresh() {
        server.overviewFailed = true
        demo()
        tap("Plan")
        await("By category")
        await("Groceries")
        ui.onNodeWithText("Actual income").assertDoesNotExist()
        assertNull(model.budgetOverview)
        server.overviewFailed = false
        server.toAllocate = -10000
        icon("Refresh")
        await("Actual income")
        await("Allocated over budget")
        ui.onNode(hasText("Allocated over budget") and hasText("$100.00")).assertExists()
        assertTrue(model.budgetOverview!!.available!!.amount.signum() < 0)
        ui.runOnIdle { assertEquals(model.budget.value!!.id, model.budgetOverview!!.budgetId) }
    }

    @Test fun navigation() {
        demo()
        capture("home")
        icon("Hide amounts")
        ui.runOnIdle { assertTrue(model.privacy) }
        capture("hidden")
        icon("Show amounts")
        tap("Activity")
        await("Monthly Pay")
        capture("activity")
        icon("Search transactions")
        field("Search by name, merchant or category", "groc")
        ui.onNodeWithText("Monthly Pay").assertDoesNotExist()
        icon("Search transactions")
        tap("Neighborhood Market")
        ui.onNodeWithContentDescription("Weekly groceries").assertExists()
        capture("detail")
        tap("Plan")
        await("By category")
        capture("plan")
        tap("Chat")
        await("Ask Sure")
        capture("chat")
        tap("More")
        await("Accounts")
        capture("more")
        tap("Accounts")
        tap("Everyday Checking")
        await("Balance history")
        ui.waitUntil(5_000) { model.history(model.accounts.value!!.first()).value != null }
        ui.runOnIdle { assertEquals(2, model.history(model.accounts.value!!.first()).value!!.size) }
        tap("Balance history")
        await("No recorded values yet.")
        capture("balances")
    }

    @Test fun inlineMerchantTagsAndCalendar() {
        demo()
        tap("Activity")
        tap("Neighborhood Market")
        tap("Merchant")
        tap("Corner Market")
        ui.waitUntil(5_000) { model.activity.value?.first()?.merchant?.name == "Corner Market" }
        tap("Tags")
        await("Save tags")
        ui.onNode(hasText("Essential") and isToggleable()).assertIsOn().performClick().assertIsOff()
        tap("Save tags")
        ui.waitUntil(5_000) { model.activity.value?.first()?.tags?.isEmpty() == true }
        ui.runOnIdle {
            assertEquals("Corner Market", model.recent.value!!.first().merchant?.name)
            assertTrue(model.recent.value!!.first().tags.isEmpty())
        }
        icon("Edit transaction")
        tap("Date")
        tap("Done")
        await("Feb 15, 2024")
        assertEquals(2, server.requests.count { it.startsWith("PATCH transactions/") })
    }

    @Test fun renamingAndDeletingTagsRevisesOpenDetailsWithoutFetchingListsAgain() {
        server.tagName = "Essential"
        demo()
        tap("Activity")
        tap("Neighborhood Market")
        await("Essential")
        val reads = server.requests.count { it == "GET transactions" }
        tap("More")
        tap("Tags")
        tap("Essential")
        tap("Rename")
        field("Name", "Household")
        tap("Save")
        await("Household")
        tap("Activity")
        await("Household")
        ui.runOnIdle {
            assertEquals("Household", model.recent.value!!.first().tags.single().name)
            assertEquals("Household", (model.stack.last() as Screen.Detail).transaction.tags.single().name)
        }
        tap("More")
        tap("Household")
        tap("Delete tag")
        await("Delete Household?")
        tap("Delete tag")
        await("No tags yet.")
        tap("Activity")
        await("Tags")
        ui.runOnIdle {
            assertTrue((model.stack.last() as Screen.Detail).transaction.tags.isEmpty())
            assertTrue(model.activity.value!!.first().tags.isEmpty())
        }
        assertEquals(reads, server.requests.count { it == "GET transactions" })
    }

    private fun startPendingEdit() {
        demo()
        tap("Activity")
        tap("Neighborhood Market")
        icon("Edit transaction")
        field("Name", "Fictional bookstore")
        field("Notes", "Keep this draft private")
        ui.runOnIdle { contentGeneration.intValue++ }
        await("Fictional bookstore")
        await("Keep this draft private")
        assertTrue(storage.map.values.none { "Keep this draft private" in it.decodeToString() })
        submitForm("Save")
        ui.waitUntil(5_000) { server.requests.any { it.startsWith("PATCH transactions/") } }
        ui.runOnIdle { contentGeneration.intValue++ }
        await("Save").assertIsNotEnabled()
        ui.runOnIdle { assertEquals("Neighborhood Market", model.activity.value!!.first().name) }
        tap("More")
        tap("Settings")
        await("Appearance")
    }

    @Test fun recreatingAnEditorDoesNotDuplicateASaveOrPopAnUnrelatedPage() {
        val response = kotlinx.coroutines.CompletableDeferred<Unit>()
        server.transactionReply = response
        try {
            startPendingEdit()
            tap("Appearance")
            await("App icon")
            response.complete(Unit)
            ui.waitUntil(5_000) { model.recent.value!!.first().name == "Fictional bookstore" }
            await("App icon")
            tap("Activity")
            await("Fictional bookstore")
            ui.runOnIdle { assertTrue(model.stack.lastOrNull() is Screen.Detail) }
            assertEquals(1, server.requests.count { it.startsWith("PATCH transactions/") })
        } finally { response.complete(Unit) }
    }

    @Test fun loggingOutDuringASaveClearsTheDraftAndCancelsItsResponse() {
        val response = kotlinx.coroutines.CompletableDeferred<Unit>()
        server.transactionReply = response
        try {
            startPendingEdit()
            tap("Log out")
            await("Log out?")
            ui.onAllNodesWithText("Log out").onLast().performClick()
            await("Get started")
            response.complete(Unit)
            ui.runOnIdle {
                assertNull(model.client)
                assertNull(model.activity.value)
                assertTrue(model.stack.isEmpty())
                assertNull(server.savedName)
            }
            assertTrue(storage.map.keys.all { it == "installation" })
            assertEquals(1, server.requests.count { it.startsWith("PATCH transactions/") })
        } finally { response.complete(Unit) }
    }

    @Test fun editsOnlyAfterConfirmation() {
        demo()
        tap("Activity")
        tap("Neighborhood Market")
        icon("Edit transaction")
        val balances = server.requests.count { it == "GET balance_sheet" }
        val history = server.requests.count { it == "GET transactions" }
        field("Name", "Local market")
        server.rejected = true
        submitForm("Save")
        await("Check the details and try again.")
        ui.runOnIdle { assertEquals("Neighborhood Market", model.recent.value!!.first().name) }
        assertEquals(1, server.requests.count { it.startsWith("PATCH") })
        server.rejected = false
        submitForm("Save")
        ui.waitUntil(5_000) { model.stack.lastOrNull() is Screen.Detail || server.requests.count { it.startsWith("PATCH") } == 2 }
        ui.waitUntil(5_000) { model.stack.lastOrNull() is Screen.Detail }
        await("Local market")
        ui.waitUntil(5_000) { server.requests.count { it == "GET balance_sheet" } > balances }
        assertEquals(history, server.requests.count { it == "GET transactions" })
        ui.runOnIdle {
            assertEquals("Local market", model.recent.value!!.first().name)
            assertEquals("Local market", model.activity.value!!.first().name)
        }
    }

    @Test fun downloadingTheDeviceModelDoesNotSendTheDraft() {
        readiness = ModelAvailability.Downloadable
        demo()
        tap("Chat")
        tap("This device")
        ui.onNode(hasSetTextAction()).performTextInput("Private local question")
        icon("Send")
        await("Download on-device model")
        assertEquals(0, downloadAttempts)
        assertEquals(0, localQuestions)
        tap("Download on-device model")
        await("The model is ready. Tap Send to ask your question.")
        assertEquals(1, downloadAttempts)
        assertEquals(0, localQuestions)
        ui.onNode(hasSetTextAction()).assertTextContains("Private local question")
        assertNull(model.chat?.detail)
        icon("Send")
        ui.waitUntil(5_000) { model.chat?.detail?.messages?.size == 2 }
        assertEquals(1, localQuestions)
        assertFalse(server.sent)
        assertFalse(server.requests.contains("POST chats"))
    }

    @Test fun interruptedOrUnavailableModelKeepsTheQuestionLocal() {
        readiness = ModelAvailability.Downloading
        waitForModel = true
        demo()
        tap("Chat")
        tap("This device")
        ui.onNode(hasSetTextAction()).performTextInput("Unsent")
        icon("Send")
        tap("Check download")
        await("Stop waiting")
        ui.waitUntil(5_000) { model.chat?.downloadProgress == 0.1f }
        tap("Stop waiting")
        await("Check download")
        assertFalse(model.chat!!.downloadFailed)
        waitForModel = false
        failDownload = true
        tap("Check download")
        await("The model wasn’t ready. Check your connection and device storage.")
        readiness = ModelAvailability.Unsupported
        icon("Send")
        await("The on-device model isn’t available. Your message stayed on this device.")
        ui.onNode(hasSetTextAction()).assertTextContains("Unsent")
        assertEquals(2, downloadAttempts)
        assertEquals(0, localQuestions)
        assertNull(model.chat?.detail)
        assertFalse(server.requests.contains("POST chats"))
        assertFalse(server.sent)
    }

    @Test fun starterSendsToChosenDeviceAndKeepsTheFullTableAccessibleInPrivacyMode() {
        localReply = """
            ## Food spending

            **Groceries** were lower this month.

            | Category | Amount |
            | --- | ---: |
            | Groceries | $52.40 |
            | Dining | $18.00 |

            - Includes posted transactions
            - Excludes transfers
        """.trimIndent()
        demo()
        tap("Chat")
        tap("This device")
        tap("How much did I spend on food last month?")
        val spoken = "Food spending\nGroceries were lower this month.\nCategory, Amount\nGroceries, $52.40\nDining, $18.00" +
            "\n• Includes posted transactions\n• Excludes transfers"
        awaitProse(spoken)
        assertEquals(Destination.Device, model.chat?.destination)
        assertEquals(1, localQuestions)
        assertFalse(server.sent)
        assertFalse(server.requests.contains("POST chats"))
        ui.mainClock.advanceTimeBy(3_000)
        capture("chat-table")
        tap("Home")
        icon("Hide amounts")
        tap("Chat")
        awaitProse(spoken)
        capture("chat-private")
    }

    @Test fun chatResumesOnlyUntilTheTenMinuteBoundary() {
        demo()
        tap("Chat")
        tap("This device")
        ui.onNode(hasSetTextAction()).performTextInput("One private question")
        icon("Send")
        awaitProse("A reply on this device")
        tap("Home")
        now = now.plusSeconds(599)
        tap("Chat")
        awaitProse("A reply on this device")
        tap("Home")
        now = now.plusSeconds(1)
        tap("Chat")
        await("Ask Sure")
        assertNull(model.chat?.detail)
        assertEquals(1, localQuestions)
        assertFalse(server.requests.contains("POST chats"))
    }

    @Test fun destinationStaysWithChat() {
        demo()
        tap("Chat")
        tap("This device")
        ui.onNode(hasSetTextAction()).performTextInput("Question for this device")
        ui.onNode(hasSetTextAction()).performImeAction()
        ui.waitUntil(5_000) { model.chat?.detail?.messages?.size == 2 }
        awaitProse("A reply on this device")
        assertFalse(server.sent)
        icon("New chat")
        ui.onNode(hasSetTextAction()).performTextInput("How am I doing?")
        icon("Send")
        ui.waitUntil(5_000) { server.sent && model.chat?.sending == false }
        awaitProse("Your typed Sure response.")
        capture("conversation")
        if (ui.onAllNodes(hasText("Chats") and hasClickAction()).fetchSemanticsNodes().isNotEmpty()) tap("Chats")
        ui.waitUntil(5_000) { ui.onAllNodesWithContentDescription("Question for this device").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithContentDescription("Question for this device").performClick()
        ui.waitUntil(5_000) { model.chat?.destination == Destination.Device }
        awaitProse("A reply on this device")
    }

    @Test fun verifyAndReplaceAnApiKeyOnlyOnItsConnectedServer() {
        launch()
        tap("Get started")
        tap("My Sure server")
        field("Server address", "https://sure.example:8443/our%20home")
        submitForm("Connect")
        field("Email", "sample@example.invalid")
        field("Password", "sample")
        submitForm("Sign in")
        tap("Open Sure")
        await("Net worth")
        val owner = model.client!!
        val oldDownloads = storage.map.keys.filter { it.startsWith("cache/${owner.connectionId}/") }
        assertTrue(oldDownloads.isNotEmpty())
        tap("More")
        tap("Settings")
        tap("Server")
        ui.onNodeWithText("New API key").assertDoesNotExist()
        tap("API key access")
        field("New API key", "discard-this-draft")
        tap("Close API key access")
        tap("API key access")
        await("Verify and connect").assertIsNotEnabled()
        server.rejectKey = true
        field("New API key", "sample-invalid")
        ui.onNode(hasText("New API key") and hasSetTextAction()).performImeAction()
        await("Sure didn’t accept these credentials. Sign in again.")
        assertSame(owner, model.client)
        assertTrue(storage.map.keys.containsAll(oldDownloads))
        assertTrue(storage.map.values.none { "sample-invalid" in it.decodeToString() })
        await("Verify and connect").assertIsNotEnabled()
        server.rejectKey = false
        field("New API key", "sample-new")
        submitForm("Verify and connect")
        tap("Open Sure")
        await("Net worth")
        val replacement = model.client!!
        assertTrue(replacement.usesApiKey)
        assertEquals(owner.server.address, replacement.server.address)
        assertNotEquals(owner.connectionId, replacement.connectionId)
        assertFalse(storage.map.keys.any { it in oldDownloads })
        assertEquals(1, server.requests.count { it == "POST auth/login" })
    }

    @Test fun settingsAndLogout() {
        demo()
        tap("More")
        await("Settings").performScrollTo().performClick()
        await("Appearance").performScrollTo().performClick()
        tap("Hide amounts")
        ui.runOnIdle { assertTrue(model.privacy) }
        tap("Forest")
        ui.waitUntil(5_000) { icons.value == LauncherIcon.Forest }
        ui.onNodeWithText("Forest").assertIsSelected()
        icon("Back")
        await("Log out").performScrollTo().performClick()
        await("Log out?")
        ui.onAllNodesWithText("Log out").onLast().performClick()
        await("Get started")
        ui.waitUntil(5_000) { !model.busy }
        assertTrue(storage.map.keys.all { it == "installation" })
        assertNull(model.client)
    }

    @Test fun setupResumesWithoutStoringTypedCredentials() {
        storage.replace("setupPath", byteArrayOf(2))
        launch("Server address")
        field("Server address", "sure.example:8443/family")
        submitForm("Connect")
        field("Email", "household@example.invalid")
        field("Password", "unsubmitted")
        ui.runOnIdle { assertEquals(setOf("setupPath"), storage.map.keys) }
        icon("Back")
        await("Server address")
        ui.runOnIdle { assertTrue(model.password.isEmpty() && model.email.isEmpty()) }
        icon("Back")
        tap("My Sure server")
        ui.waitUntil(3_000) { storage.map["setupPath"]?.firstOrNull() == 2.toByte() }
    }

    @Test fun committedSignInResumesImportUntilOpened() {
        val connection = Connection(storage, BackendAccess { true }, "test", "test", clock,
            { UUID.randomUUID().toString() }, server)
        kotlinx.coroutines.runBlocking { connection.apiKey(Server.parse("sure.example"), "test-session") }
        launch("Open Sure")
        assertEquals(3, model.importTotal)
        tap("Open Sure")
        ui.waitUntil(5_000) { storage.map.containsKey("sessionPreferences") }
        await("Net worth")
        val restored = kotlinx.coroutines.runBlocking { connection.restore()!!.preferences.current() }
        assertTrue(restored.opened)
        assertFalse(server.requests.any { it.contains("auth/login") })
        tap("Activity")
        await("Neighborhood Market").assertIsDisplayed()
        ui.waitUntil(5_000) { server.requests.any { it.endsWith("/logo") } }
    }

    @Test fun encryptedDownloadCleanupProtectsOnlyTheListedWindows() {
        val base = instrumentation.targetContext
        val directory = File(base.cacheDir, "isolated-${UUID.randomUUID()}").apply { mkdirs() }
        val isolated = object : android.content.ContextWrapper(base) {
            override fun getNoBackupFilesDir() = directory
        }
        val old = "cache/fixture/transactions/old"
        val latest = "cache/fixture/transactions/latest"
        val marker = "cache/fixture/transactions/marker"
        val balance = "cache/fixture/balance_sheet"
        val session = "session"
        val keys = listOf(old, latest, marker, balance, session)
        try {
            val vault = AndroidVault(isolated)
            keys.forEach { key -> vault.replace(key, key.encodeToByteArray()) }
            vault.replace(latest, "revised".encodeToByteArray())
            val encrypted = directory.walkTopDown().filter { it.isFile }.toList()
            assertEquals(keys.size, encrypted.size)
            assertTrue(encrypted.none { "fixture" in it.name || "revised" in it.readBytes().decodeToString() })
            vault.clearDownloads(setOf("transactions"), keeping = setOf(latest, marker))
            val reopened = AndroidVault(isolated)
            assertNull(reopened.read(old))
            assertEquals("revised", reopened.read(latest)?.decodeToString())
            assertEquals(marker, reopened.read(marker)?.decodeToString())
            assertEquals(balance, reopened.read(balance)?.decodeToString())
            reopened.clearDownloads()
            keys.dropLast(1).forEach { assertNull(reopened.read(it)) }
            assertEquals(session, reopened.read(session)?.decodeToString())
        } finally { directory.deleteRecursively() }
    }

    @Test fun keystoreReopensPrivateValuesAndCanEraseThem() {
        val context = instrumentation.targetContext
        val vault = AndroidVault(context)
        val key = "instrumentation-${UUID.randomUUID()}"
        try {
            assertNull(vault.read(key))
            val bytes = ByteArray(4096) { (it % 127).toByte() }
            vault.replace(key, bytes)
            assertArrayEquals(bytes, AndroidVault(context).read(key))
            vault.replace(key, byteArrayOf(1, 3, 5))
            assertArrayEquals(byteArrayOf(1, 3, 5), vault.read(key))
        } finally {
            vault.replace(key, null)
        }
        assertNull(vault.read(key))
    }

    @Test fun spanishSetupIncludesValidationAndSignInOptions() {
        launch(expected = "Empezar", spanish = true)
        tap("Empezar")
        tap("Mi servidor de Sure")
        field("Dirección del servidor", "http://example.invalid")
        ui.waitUntil(5_000) { model.addressText == "http://example.invalid" }
        submitForm("Conectar")
        await("Introduce una dirección HTTPS sin credenciales, parámetros de consulta ni fragmentos.")
        assertTrue(server.requests.isEmpty())
        field("Dirección del servidor", "private.example")
        ui.waitUntil(5_000) { model.addressText == "private.example" && model.problem == null }
        submitForm("Conectar")
        await("Correo electrónico")
        await("Contraseña")
        tap("Más opciones")
        await("Usar una clave de API")
        await("Usar una llave de acceso")
    }

    @Test fun failureDetailsArePreviewedAndEditingDismissesThem() {
        launch()
        tap("Get started")
        tap("My Sure server")
        server.offline = true
        field("Server address", "private.example:9443/household")
        submitForm("Connect")
        tap("Share details")
        await("Connection details")
        val text = model.lastCheck!!.description()
        assertTrue("Offline" in text)
        assertTrue(listOf("9443", "private", "household").none { it in text })
        tap("Close")
        field("Server address", "different.example:8443/home")
        ui.onNodeWithText("Share details").assertDoesNotExist()
        server.offline = false
        submitForm("Connect")
        await("different.example:8443/home")
        icon("Back")
        ui.onNode(hasText("Server address") and hasSetTextAction()).assertTextContains("different.example:8443/home")
    }

    @Test fun privacyCanBeChangedBeforeCredentialsWithConfiguredTestServices() {
        val reporting = Reporting(storage,
            startUsage = { object : UsageSink {
                override fun send(event: UsageEvent, anonymousId: UUID) = Unit
                override fun close() = Unit
            } },
            startDiagnostics = { object : DiagnosticSink {
                override fun send(record: DiagnosticRecord) = Unit
                override fun close() = Unit
            } })
        launch(reporting = reporting)
        tap("Get started")
        tap("Privacy")
        await("Usage analytics").assertIsOn().performClick()
        await("Crash reports").assertIsOn().performClick()
        await("Usage analytics").assertIsOff()
        await("Crash reports").assertIsOff()
        tap("Done")
        await("Try the demo")
        assertTrue(server.requests.isEmpty())
        assertEquals(ReportingState(), reporting.state.value)
    }

    @Test fun firstRunOffersPrivateServerAndDemoWithoutContactingEither() {
        launch()
        capture("welcome")
        tap("Get started")
        capture("choice")
        await("My Sure server").assertIsEnabled()
        await("On this device").assertIsNotEnabled()
        await("Try the demo").assertIsEnabled()
        tap("My Sure server")
        await("Server address")
        ui.onNodeWithText("Password").assertDoesNotExist()
        assertTrue(server.requests.isEmpty())
    }

    @Test fun restrictedPolicyStopsBeforeCredentials() {
        launch(access = BackendAccess { false })
        tap("Get started")
        await("My Sure server").assertIsNotEnabled()
        await("Try the demo").assertIsEnabled()
        assertTrue(server.requests.isEmpty())
    }

    @Test fun switchingFromDemoToPrivateServerWaitsForVerifiedSignIn() {
        demo()
        val original = model.client!!
        tap("More")
        tap("Settings")
        tap("Server")
        ui.onNodeWithText("API key access").assertDoesNotExist()
        tap("Connect to a server")
        field("Server address", "finance.example:9443/family")
        submitForm("Connect")
        await("finance.example:9443/family")
        tap("More options")
        tap("Use an API key")
        server.rejectKey = true
        field("API key", "declined")
        submitForm("Connect")
        ui.waitUntil(8_000) { model.problem == Problem.SignIn && !model.busy }
        assertSame(original, model.client)
        server.rejectKey = false
        tap("More options")
        tap("Use an API key")
        field("API key", "verified")
        submitForm("Connect")
        tap("Open Sure")
        await("Net worth")
        val connected = model.client!!
        assertTrue(connected.usesApiKey)
        assertEquals("https://finance.example:9443/family", connected.server.address)
        assertNotEquals(original.connectionId, connected.connectionId)
    }

    private fun privateServerLogin() {
        launch()
        tap("Get started")
        tap("My Sure server")
        field("Server address", "sure.example")
        submitForm("Connect")
        await("Email")
    }

    @Test fun accountCreationShowsOnlyFilteredValidationAndClearsItOnRetry() {
        server.requireName = true
        privateServerLogin()
        tap("More options")
        tap("Create an account")
        field("Email", "sample@example.invalid")
        field("Password", "Example9!")
        field("Invitation code (optional)", "Invite-123")
        submitForm("Create account")
        await("Enter your first name.\nChoose your surname.")
        assertEquals(listOf("Enter your first name.", "Choose your surname."), model.validation)
        assertNull(model.client)
        assertFalse("surname" in model.lastSignIn!!.description())
        assertTrue(storage.map.values.none { "surname" in it.decodeToString() })
        server.requireName = false
        field("First name", "Taylor")
        field("Last name", "River")
        submitForm("Create account")
        tap("Open Sure")
        await("Net worth")
        assertTrue(model.validation.isEmpty())
    }

    @Test fun signUpValidatesLocallyAndDeletionWaitsForServerConfirmation() {
        privateServerLogin()
        tap("More options")
        tap("Create an account")
        field("Email", "sample@example.invalid")
        field("Password", "short")
        submitForm("Create account")
        await("Use at least eight characters in your password.")
        assertFalse(server.requests.contains("POST auth/signup"))
        field("Password", "Example9!")
        submitForm("Create account")
        tap("Open Sure")
        assertEquals(1, server.requests.count { it == "POST auth/signup" })
        tap("More")
        tap("Settings")
        tap("Account")
        tap("Delete account")
        await("Delete your Sure account?")
        assertFalse(server.requests.contains("DELETE users/me"))
        ui.onAllNodesWithText("Delete account").onLast().performClick()
        await("Check the details and try again.")
        assertNotNull(model.client)
        server.allowDeletion = true
        tap("Delete account")
        await("Delete your Sure account?")
        ui.onAllNodesWithText("Delete account").onLast().performClick()
        await("Get started")
        assertNull(model.client)
        assertEquals(2, server.requests.count { it == "DELETE users/me" })
        assertTrue(storage.map.keys.all { it == "installation" })
    }

    @Test fun providerWithoutCreationPermissionOffersOnlyLinking() {
        server.offerSso = true
        providerReply = "sureapp://oauth/callback?status=account_not_linked&linking_code=sample&email=a%40example.invalid"
        privateServerLogin()
        tap("More options")
        tap("Sample provider")
        await("Link your account")
        await("a@example.invalid")
        ui.onNodeWithText("Create a new account instead").assertDoesNotExist()
        field("Password", "sample")
        submitForm("Link account")
        tap("Open Sure")
        await("Net worth")
        assertEquals(1, server.requests.count { it == "POST auth/sso_link" })
        assertFalse(server.requests.contains("POST auth/sso_create_account"))
    }

    @Test fun providerCreationRequiresServerPermissionAndExplicitSelection() {
        server.offerSso = true
        providerReply = "sureapp://oauth/callback?status=account_not_linked&linking_code=sample&allow_account_creation=true"
        privateServerLogin()
        tap("More options")
        tap("Sample provider")
        await("Link your account")
        assertFalse(server.requests.contains("POST auth/sso_create_account"))
        field("First name", "Taylor")
        tap("Create a new account instead")
        tap("Open Sure")
        await("Net worth")
        assertEquals(1, server.requests.count { it == "POST auth/sso_create_account" })
        assertFalse(server.requests.contains("POST auth/sso_link"))
    }

    @Test fun aiUsesTheConfirmedValueAndDoesNotOfferAccountDeletionOnDemo() {
        demo()
        tap("More")
        tap("Settings")
        tap("Account")
        ui.onNodeWithText("Delete account").assertDoesNotExist()
        tap("Enable AI on Sure")
        assertFalse(server.requests.contains("PATCH auth/enable_ai"))
        tap("Enable AI")
        await("Sure says AI is still off for your account.")
        server.allowAi = true
        tap("Enable AI on Sure")
        tap("Enable AI")
        await("Sure confirmed that AI is enabled.")
        icon("Back")
        tap("Account")
        await("Sure confirmed that AI is enabled.")
        ui.onNodeWithText("Enable AI on Sure").assertDoesNotExist()
        assertEquals(2, server.requests.count { it == "PATCH auth/enable_ai" })
    }

    @Test fun signInWithCode() {
        server.mfa = true
        launch()
        tap("Get started")
        tap("My Sure server")
        field("Server address", "https://sure.example:8443/our%20home")
        submitForm("Connect")
        field("Email", "sample@example.invalid")
        field("Password", "sample")
        submitForm("Sign in")
        field("Code", "123456")
        submitForm("Verify")
        tap("Open Sure")
        await("Net worth")
        assertEquals("https://sure.example:8443/our%20home", model.client!!.server.address)
    }

    @Test fun insightsReturnOnFailureAndChartZoomResets() {
        demo()
        val first = model.insights.value!!.first()
        val size = model.insights.value!!.size
        server.rejectAcknowledgment = true
        tap("Dismiss")
        await("Check the details and try again.")
        ui.runOnIdle { assertEquals(size, model.insights.value!!.size) }
        ui.onNodeWithContentDescription(first.title).assertExists()
        server.rejectAcknowledgment = false
        tap("Try again")
        ui.waitUntil(5_000) { model.insights.value!!.size == size - 1 }
        ui.onNodeWithContentDescription(first.title).assertDoesNotExist()
        tap("Explore")
        await("Fit to screen").assertIsNotEnabled()
        capture("flow")
        val shopping = hasContentDescription("Shopping, Expense,", substring = true) and hasClickAction()
        ui.onNode(shopping).performClick()
        await("All of the month")
        await("$1,240.50 · 100%")
        ui.onNode(hasContentDescription("Books, Expense,", substring = true) and hasClickAction()).performClick()
        await("$192.25 · 15.5%")
        capture("breakdown")
        tap("All of the month")
        ui.onNodeWithText("All of the month").assertDoesNotExist()
        tap("Zoom in")
        await("150%")
        tap("Fit to screen")
        await("100%")
        server.offline = true
        icon("Back")
        icon("Refresh")
        await("Offline")
        ui.waitUntil(5_000) { model.resources.none { it.loading } }
        ui.runOnIdle { assertEquals(size - 1, model.insights.value!!.size) }
    }

    @Test fun watchSharingIsExplicitAndClearsOnLogout() {
        demo()
        tap("More")
        tap("Settings")
        tap("Privacy")
        ui.waitUntil(5_000) { !model.watchBusy }
        await("Share insights with watches").performScrollTo().assertIsEnabled().performClick()
        await("Share your insights?")
        assertTrue(watchPackets.isEmpty())
        tap("Start sharing")
        ui.waitUntil(5_000) { model.watchStatus.enabled && !model.watchBusy }
        assertEquals(2, am.sure.wearlink.FeedCodec.decode(watchPackets.last())!!.records.size)
        icon("Back")
        tap("Log out")
        await("Log out?")
        ui.onAllNodesWithText("Log out").onLast().performClick()
        await("Get started")
        val last = am.sure.wearlink.FeedCodec.decode(watchPackets.last())!!
        assertFalse(last.sharing)
        assertTrue(last.records.isEmpty())
        assertEquals(2, watchPackets.size)
    }

    private fun checkCsv(rejected: Boolean) {
        server.files = FileFixture().also { it.refuseImport = rejected }
        demo()
        tap("More")
        tap("Imports")
        await("No imports yet.")
        testDocuments.cancel = true
        tap("Choose a file")
        ui.runOnIdle { assertNull(model.transfers?.draft) }
        testDocuments.cancel = false
        tap("Choose a file")
        await("Import transactions")
        assertFalse(server.requests.any { it.startsWith("POST imports") })
        tap("Check file with Sure")
        await("Ready to import · 1 row")
        assertEquals(2, server.requests.count { it == "POST imports/preflight" })
        tap("Review import")
        await("Confirm import")
        assertFalse(server.requests.contains("POST imports"))
        tap("Import into Sure")
    }

    @Test fun cancellingReviewPreservesColumnChoicesButAnyEditInvalidatesPreflight() {
        server.files = FileFixture()
        demo()
        tap("More")
        tap("Imports")
        tap("Choose a file")
        tap("Check file with Sure")
        await("Ready to import · 1 row")
        tap("Review import")
        await("Confirm import")
        tap("Cancel")
        await("Ready to import · 1 row")
        tap("Account")
        tap("Everyday Checking")
        await("Check file with Sure")
        tap("Account")
        tap("From file")
        await("Check file with Sure")
        ui.onNodeWithText("Review import").assertDoesNotExist()
        await("Columns")
        tap("Check file with Sure")
        await("Ready to import · 1 row")
        assertEquals(3, server.requests.count { it == "POST imports/preflight" })
        assertFalse(server.requests.contains("POST imports"))
    }

    @Test fun importSendsOnlyAfterReviewAndDisplaysTheServerRows() {
        checkCsv(false)
        await("Valid rows")
        await("Book")
        await("-2.00 USD")
        assertEquals(1, server.requests.count { it == "POST imports" })
        assertNull(model.transfers?.draft)
    }

    @Test fun recreatingContentDuringAnUploadKeepsOneSubmissionAndItsReply() {
        val response = kotlinx.coroutines.CompletableDeferred<Unit>()
        server.importReply = response
        try {
            checkCsv(false)
            ui.waitUntil(5_000) { server.requests.contains("POST imports") }
            ui.runOnIdle {
                contentGeneration.intValue++
                assertTrue(model.transfers?.draft?.action?.busy == true)
            }
            await("Import transactions")
            await("Import into Sure").assertIsNotEnabled()
            response.complete(Unit)
            await("Valid rows")
            await("Book")
            assertEquals(1, server.requests.count { it == "POST imports" })
            assertTrue(storage.map.values.none { "2024-02-10,Book,-2.00" in it.decodeToString() })
        } finally { response.complete(Unit) }
    }

    @Test fun refusedCsvShowsTheRetainedUploadWithoutRetryingTheWrite() {
        checkCsv(true)
        tap("Return to Imports")
        await("Transactions")
        ui.waitUntil(5_000) { server.requests.count { it == "GET imports" } >= 2 }
        assertEquals(1, server.requests.count { it == "POST imports" })
        assertNull(model.transfers?.draft)
    }

    @Test fun exportStatusChecksStopWhenLeavingAndResumeWithoutRequestingAnotherCopy() {
        val files = FileFixture().also { it.preparing = true }
        server.files = files
        demo()
        tap("More")
        tap("Exports")
        tap("Request export")
        tap("Prepare export")
        ui.waitUntil(8_000) { files.checkingExport.isCompleted }
        await("Request export").assertIsNotEnabled()
        tap("Home")
        ui.waitUntil(5_000) { files.stoppedChecking.isCompleted }
        files.preparing = false
        tap("More")
        await("Your export is ready.")
        await("Save file · 2 bytes")
        assertEquals(1, server.requests.count { it == "POST family_exports" })
        assertFalse(server.requests.any { it.endsWith("/download") })
    }

    @Test fun exportedRecordsAreWrittenOnlyAfterSelectingADestination() {
        server.files = FileFixture()
        demo()
        tap("More")
        tap("Exports")
        tap("Request export")
        assertFalse(server.requests.contains("POST family_exports"))
        tap("Prepare export")
        await("Your export is ready.")
        testDocuments.cancel = true
        tap("Save file · 2 bytes")
        ui.runOnIdle {
            assertEquals("Sure-2024-02-15.ndjson", testDocuments.name)
            assertNull(testDocuments.received)
            assertFalse(server.requests.any { it.endsWith("/download") })
        }
        testDocuments.cancel = false
        tap("Save file · 2 bytes")
        await("Export saved.")
        assertEquals("{}", testDocuments.received?.decodeToString())
        assertTrue(testDocuments.temporary!!.all { it == 0.toByte() })
        assertEquals(1, server.requests.count { it.endsWith("/download") })
    }

    @Test fun accountHistoryChecksWindowsAndRecordsOverdraftsWithoutParsingServerText() {
        val history = AccountHistoryFixture().also { server.accountHistory = it }
        demo()
        tap("More")
        tap("Accounts")
        tap("Everyday Checking")
        tap("Balance history")
        await("High")
        await("USD 1,205.10")
        await("On Feb 15, 2024")
        assertTrue(ui.onAllNodesWithText("$1,325.00").fetchSemanticsNodes().size >= 2)
        tap("30 days")
        ui.waitUntil(5_000) { history.starts.size == 2 }
        await("Change")
        assertEquals(listOf("2023-11-18", "2024-01-17"), history.starts.toList())
        capture("account-history")
        tap("Opening record")
        await("Edit recorded value")
        await("Save").assertIsNotEnabled()
        field("Value (USD)", "31.45")
        tap("Negative value")
        field("Notes", "Confirmed overdraft")
        history.failRead = true
        tap("Save")
        await("Confirmed overdraft")
        ui.waitUntil(5_000) { server.requests.count { it == "GET valuations" } >= 2 }
        assertEquals("-31.45".toBigDecimal(), history.lastAmount!!.toBigDecimal())
        history.failRead = false
        icon("Record a value")
        field("Value (USD)", "0")
        field("Notes", "Cleared amount")
        tap("Save")
        await("Cleared amount")
        await("Confirmed overdraft")
        assertEquals("0", history.lastAmount)
        assertEquals(1, server.requests.count { it.startsWith("PATCH valuations/") })
        assertEquals(1, server.requests.count { it == "POST valuations" })
    }

    @Test fun investmentAccountHasScopedHoldingsAndTheSecurityPriceHistory() {
        val portfolio = PortfolioFixture().also { server.portfolio = it }
        demo()
        tap("More")
        tap("Investments")
        await("Fund sale")
        await("JPY 270,000")
        ui.onNodeWithText("JPY 234,000").assertDoesNotExist()
        tap("Open")
        ui.waitUntil(5_000) { portfolio.accountFilters.size == 2 }
        assertEquals(listOf("00000000-0000-4000-8000-000000000103"), portfolio.accountFilters.distinct())
        tap("EXM")
        await("Price · 90 days")
        await("The latest price is provisional.")
        await("JPY 110,500")
        await("Example exchange")
        capture("holding")
    }

    @Test fun tradesOnlyChangeOnSuccessAndTheConfirmedEditSurvivesAReadFailure() {
        val portfolio = PortfolioFixture().also { server.portfolio = it }
        demo()
        tap("More")
        tap("Investments")
        tap("Fund sale")
        await("JPY 120,000")
        tap("Edit trade")
        field("Notes", "Review complete")
        portfolio.rejectChange = true
        tap("Save trade")
        await("Check the details and try again.")
        assertEquals(1, server.requests.count { it == "GET trades" })
        portfolio.rejectChange = false
        portfolio.rejectRead = true
        tap("Save trade")
        awaitProse("Review complete")
        await("Confirmed sale")
        ui.waitUntil(5_000) { server.requests.count { it == "GET trades" } == 2 }
        portfolio.rejectRead = false
        tap("Delete trade")
        await("Delete this trade?")
        tap("Delete trade")
        await("No trades in the last year.")
        icon("New trade")
        field("Ticker", "EXM")
        tap("Sell")
        field("Shares", "1.25")
        field("Price per share", "120000")
        tap("Save trade")
        await("New fund sale")
        assertEquals("EXM", portfolio.addedTicker)
    }

    @Test fun billsUseActualPaymentsHandleIncomeSeparatelyAndOpenThePayment() {
        server.monthlyBills = true
        demo()
        tap("More")
        tap("Bills")
        await("Money coming in")
        await("Still to pay in February")
        await("$28.00")
        val paid = hasText("Paid so far") and hasText("$52.40")
        ui.onNode(paid).assertExists()
        ui.onNode(hasText("Salary") and hasText("+$2,500.00")).assertExists()
        ui.onNode(hasText("Market box") and hasText("$52.40")).assertExists()
        capture("bills")
        tap("Market box")
        await("This month’s payment")
        tap("Neighborhood Market")
        ui.waitUntil(5_000) { model.stack.lastOrNull() is Screen.Detail }
        awaitProse("Weekly groceries")
    }

    @Test fun billChecksRecoverAndConfirmedChangesReuseTheCompletedPaymentWindow() {
        server.monthlyBills = true
        demo()
        server.paymentsUnavailable = true
        tap("More")
        tap("Bills")
        await("Payment status unavailable")
        await("Gym")
        ui.onNodeWithText("Still to pay in February").assertDoesNotExist()
        server.paymentsUnavailable = false
        tap("Try again")
        await("Paid so far")
        val downloads = server.requests.count { it == "GET transactions" }
        tap("Gym")
        tap("Edit")
        field("Day of month", "29")
        field("Notes", "New membership")
        tap("Save bill")
        awaitProse("New membership")
        await("Every month on day 29")
        tap("Stop tracking")
        await("Stop tracking this bill?")
        tap("Stop tracking")
        await("Every bill is paid")
        tap("Suggested")
        tap("Streaming")
        tap("Track payment")
        ui.waitUntil(5_000) { ui.onAllNodes(hasText("$9.95")).fetchSemanticsNodes().size >= 2 }
        assertEquals(downloads, server.requests.count { it == "GET transactions" })
        assertEquals(3, server.requests.count { it.startsWith("PATCH recurring_transactions/") })
    }

    @Test fun ruleRunsShowTheEffectAndResolveMerchantNamesFromTheirOwnServer() {
        server.readOnly = ReadOnlyFixture()
        demo()
        tap("More")
        tap("Rules")
        awaitProse("If the name contains “Market”, set the merchant to Corner Market.")
        assertFalse(server.requests.contains("GET rule_runs"))
        capture("rules")
        tap("Run history")
        awaitProse("Changed 2 of 10 transactions")
        await("Market rule")
        icon("Back")
        tap("If the name contains “Market”, set the merchant to Corner Market.")
        await("Runs")
        capture("rule-detail")
        await("Effective")
        awaitProse("Changed 2 of 10 transactions")
        tap("Changed 2 of 10 transactions")
        await("Run on schedule")
        await("Modified")
        assertTrue(server.requests.filter { "rule" in it }.all { it.startsWith("GET ") })
    }

    @Test fun transferGroupsKeepSignedSidesAndShowTheOutgoingMagnitudeForRejectedPairs() {
        server.readOnly = ReadOnlyFixture()
        demo()
        tap("More")
        tap("Transfers")
        await("Waiting for review")
        await("Marked as not a transfer")
        await("Checking to Travel card")
        await("Checking to Store card")
        await("$21.00")
        capture("transfers")
        tap("Checking to Other checking")
        await("Not a transfer")
        await("-$21.00")
        await("€19.00")
        assertTrue(server.requests.filter { "transfers" in it }.all { it.startsWith("GET ") })
    }

    @Test fun syncHistoryGroupsJobsAndDistinguishesTotalCountFromPageSize() {
        server.readOnly = ReadOnlyFixture()
        demo()
        tap("More")
        tap("Sync status")
        await("Sure has kept 5 syncs. Only the latest page is shown.")
        await("Older account update")
        ui.onNodeWithText("Nested job").assertDoesNotExist()
        tap("Family update")
        await("Child syncs")
        await("Finished")
        assertTrue(server.requests.filter { "syncs" in it }.all { it.startsWith("GET ") })
    }

    @Test fun moreSectionsDistinguishEmptyReadsFromErrors() {
        demo()
        val pages = listOf(
            "Bills" to "No monthly bills tracked yet.",
            "Investments" to "No trades in the last year.",
            "Rules" to "No rules set up on Sure.",
            "Sync status" to "No syncs yet.",
            "Tags" to "No tags yet.",
            "Transfers" to "No transfers here.",
            "Imports" to "No imports yet.",
            "Exports" to "No exports yet.",
            "Settings" to "Appearance",
        )
        pages.forEach { (section, expected) ->
            tap("More")
            tap(section)
            await(expected)
            ui.onNodeWithText("Sure sent an unexpected response. Check the server version.").assertDoesNotExist()
        }
        tap("Appearance")
        await("App icon")
        capture("appearance")
        icon("Back")
        tap("Privacy")
        await("Usage analytics")
    }

    @Test fun launcherAlwaysHasExactlyOneActiveIcon() {
        val context = instrumentation.targetContext
        val launcher = AndroidLauncherIcons(context)
        val original = launcher.current()
        val query = android.content.Intent(android.content.Intent.ACTION_MAIN)
            .addCategory(android.content.Intent.CATEGORY_LAUNCHER).setPackage(context.packageName)
        try {
            for (icon in listOf(LauncherIcon.Ocean, LauncherIcon.Paper, LauncherIcon.Sure)) {
                launcher.select(icon)
                assertEquals(icon, launcher.current())
                val activities = context.packageManager.queryIntentActivities(query, 0)
                assertEquals(1, activities.size)
                assertTrue(activities.single().activityInfo.name.endsWith(".${icon.name}"))
            }
        } finally {
            launcher.select(original)
        }
    }

    @Test fun returningOnANewDayUpdatesAllRollingWindowsButKeepsTheirRealOfflineCoverage() {
        demo()
        val account = model.accounts.value!!.first()
        ui.runOnIdle { model.showHistory(account) }
        ui.waitUntil(5_000) { model.history(account).data != null }
        val lists = listOf(model.recent, model.activity, model.history(account))
        val original = model.today
        val originalVersion = model.refreshId
        ui.runOnIdle {
            model.onForeground()
            assertEquals(originalVersion, model.refreshId)
            server.offline = true
            now = now.plusSeconds(86400)
            model.onForeground()
        }
        ui.waitUntil(5_000) { lists.all { it.data?.fallback == Problem.Offline } }
        ui.runOnIdle {
            assertEquals(original.plusDays(1), model.today)
            assertTrue(lists.all { it.data?.coverage?.end == original })
            assertTrue(model.stack.last() is Screen.HistoryList)
            server.offline = false
            model.refresh()
        }
        ui.waitUntil(5_000) { lists.all { it.data?.coverage?.end == original.plusDays(1) } }
        assertEquals(original.minusDays(5), model.recent.data!!.coverage!!.start)
        assertEquals(original.minusDays(29), model.activity.data!!.coverage!!.start)
        assertEquals(setOf(account.id), model.history(account).data!!.coverage!!.accounts)
    }

    @Test fun offlineDoesNotClearIdentity() {
        demo()
        server.offline = true
        icon("Refresh")
        await("Offline")
        ui.waitUntil(5_000) { model.resources.none { it.loading } }
        ui.runOnIdle {
            assertNotNull(model.client)
            assertTrue(model.resources.all { it.data?.fallback == Problem.Offline })
        }
        await("Net worth").assertIsDisplayed()
    }
}
