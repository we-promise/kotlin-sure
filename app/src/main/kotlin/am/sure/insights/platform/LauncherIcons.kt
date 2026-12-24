package am.sure.insights.platform

import am.sure.core.api.Failure
import am.sure.core.api.Problem
import am.sure.insights.R
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.annotation.DrawableRes

enum class LauncherIcon(@param:DrawableRes val image: Int) {
    Sure(R.drawable.sure_icon),
    Night(R.drawable.sure_icon_night),
    Paper(R.drawable.sure_icon_paper),
    Forest(R.drawable.sure_icon_forest),
    Mono(R.drawable.sure_icon_mono),
    Ocean(R.drawable.sure_icon_ocean),
    Sunset(R.drawable.sure_icon_sunset),
    Lilac(R.drawable.sure_icon_lilac),
}

interface LauncherIcons {
    fun current(): LauncherIcon
    fun select(icon: LauncherIcon)
}

class AndroidLauncherIcons(private val context: Context) : LauncherIcons {
    private val manager get() = context.packageManager
    private fun component(icon: LauncherIcon) =
        ComponentName(context, "am.sure.insights.launcher.${icon.name}")

    private fun enabled(icon: LauncherIcon): Boolean =
        when (manager.getComponentEnabledSetting(component(icon))) {
            PackageManager.COMPONENT_ENABLED_STATE_DEFAULT -> icon == LauncherIcon.Sure
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED -> true
            else -> false
        }

    private inline fun <T> safely(block: () -> T) = try {
        block()
    } catch (_: RuntimeException) {
        throw Failure(Problem.Unavailable)
    }

    override fun current() = safely {
        LauncherIcon.entries.firstOrNull(::enabled) ?: LauncherIcon.Sure
    }

    override fun select(icon: LauncherIcon) = safely {
        val changed = LauncherIcon.entries.filter { enabled(it) != (it == icon) }
        val flags = PackageManager.DONT_KILL_APP
        fun state(item: LauncherIcon) = if (item == icon) PackageManager.COMPONENT_ENABLED_STATE_ENABLED
            else PackageManager.COMPONENT_ENABLED_STATE_DISABLED
        if (Build.VERSION.SDK_INT >= 33) {
            if (changed.isNotEmpty()) manager.setComponentEnabledSettings(changed.map {
                PackageManager.ComponentEnabledSetting(component(it), state(it), flags)
            })
        } else {
            // Keep a launchable activity even if the process dies halfway through the change.
            changed.sortedByDescending { it == icon }.forEach {
                manager.setComponentEnabledSetting(component(it), state(it), flags)
            }
        }
        Unit
    }
}
