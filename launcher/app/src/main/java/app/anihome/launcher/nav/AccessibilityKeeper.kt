package app.anihome.launcher.nav

import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.provider.Settings

/**
 * Keeps AniHome's accessibility services (gestures and AniHome controls) the way the user set
 * them across app updates.
 *
 * Some Android 10 builds (TCL's among them) drop an app's accessibility services from the
 * enabled list while the app is being updated. The gesture service is killed with the old
 * version before it can bring Android's navigation bar back, so the bar stayed hidden with no
 * gestures either, leaving no way out of an app. AniHome now remembers which services were on
 * and turns them back on after an update, and whenever gestures are off while the bar is still
 * hidden it brings Android's buttons back.
 */
object AccessibilityKeeper {
    val NAVIGATION = ComponentName("app.anihome.launcher", "app.anihome.launcher.nav.NavigationService")
    val CONTROLS = ComponentName("app.anihome.launcher", "app.anihome.launcher.controls.HomeControlsService")
    private const val PREFS = "accessibility_keeper"

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private fun canWrite(context: Context) =
        context.checkSelfPermission(android.Manifest.permission.WRITE_SECURE_SETTINGS) == android.content.pm.PackageManager.PERMISSION_GRANTED

    /** A service connected (on) or was turned off by the user (off). */
    @JvmStatic fun remember(context: Context, service: ComponentName, on: Boolean) {
        prefs(context).edit().putBoolean(service.flattenToString(), on).commit()
    }

    private fun enabled(context: Context): List<ComponentName> =
        Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES).orEmpty()
            .split(':').filter { it.isNotBlank() }.mapNotNull { ComponentName.unflattenFromString(it) }

    /** Turns back on any of AniHome's services that were on but Android dropped. */
    fun restore(context: Context) {
        if (!canWrite(context)) { releaseBar(context); return }
        val current = enabled(context)
        val missing = listOf(NAVIGATION, CONTROLS).filter { prefs(context).getBoolean(it.flattenToString(), false) && it !in current }
        if (missing.isNotEmpty()) runCatching {
            Settings.Secure.putString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
                (current + missing).joinToString(":") { it.flattenToString() })
            Settings.Secure.putInt(context.contentResolver, Settings.Secure.ACCESSIBILITY_ENABLED, 1)
        }
        releaseBar(context)
    }

    /** Android's bar must never stay hidden while AniHome gestures are off. */
    fun releaseBar(context: Context) {
        if (!NavigationService.supported() || !canWrite(context)) return
        val hidden = runCatching { Settings.Global.getInt(context.contentResolver, NavigationService.TCL_NAVIGATION, 0) == 2 }.getOrDefault(false)
        if (hidden && NAVIGATION !in enabled(context)) runCatching { Settings.Global.putInt(context.contentResolver, NavigationService.TCL_NAVIGATION, 0) }
    }

    /** After AniHome is updated: restore at once, and again once Android has settled. */
    class UpdateReceiver : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
            val app = context.applicationContext
            restore(app)
            val pending = goAsync()
            Handler(Looper.getMainLooper()).postDelayed({ runCatching { restore(app) }; pending.finish() }, 4000)
        }
    }
}
