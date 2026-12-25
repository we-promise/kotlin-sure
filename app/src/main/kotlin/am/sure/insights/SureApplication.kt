package am.sure.insights

import am.sure.core.api.BackendAccess
import am.sure.core.session.Connection
import am.sure.core.session.LocalChats
import am.sure.insights.platform.AndroidBrowser
import am.sure.insights.platform.AndroidVault
import am.sure.insights.platform.OnDeviceAssistant
import android.app.Application
import android.os.Build
import java.time.Clock
import java.time.ZoneId

class SureApplication : Application() {
    // Read the current zone on use. The process can outlive a change to the device's zone.
    val clock: Clock = object : Clock() {
        override fun getZone(): ZoneId = ZoneId.systemDefault()
        override fun withZone(zone: ZoneId): Clock = system(zone)
        override fun instant() = systemUTC().instant()
    }
    val vault by lazy { AndroidVault(this) }
    val reporting by lazy { am.sure.insights.platform.deviceReporting(vault) }
    val icons by lazy { am.sure.insights.platform.AndroidLauncherIcons(this) }
    val documents by lazy { am.sure.insights.platform.AndroidDocuments(contentResolver) }
    val browser by lazy { AndroidBrowser(this) }
    private val access = AndroidBackendAccess()
    val connection by lazy { Connection(vault, access, Build.VERSION.RELEASE, BuildConfig.VERSION_NAME, clock) }
    val watch by lazy {
        am.sure.core.session.WatchSharing(vault, am.sure.insights.platform.WearDataLayer(this), clock, { connection.currentId })
    }
    val localChats by lazy { LocalChats(vault, OnDeviceAssistant(this), clock) }
}

// Both builds allow private instances until Android adopts Swift's subscription policy.
internal class AndroidBackendAccess : BackendAccess {
    override fun allowsSelfHosted() = true
}
