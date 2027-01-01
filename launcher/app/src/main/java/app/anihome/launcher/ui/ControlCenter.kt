package app.anihome.launcher.ui

import android.app.NotificationManager
import android.bluetooth.BluetoothManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.database.ContentObserver
import android.graphics.drawable.GradientDrawable
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.location.LocationManager
import android.content.pm.PackageManager
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.net.wifi.WifiManager
import android.os.BatteryManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.text.TextUtils
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.CheckBox
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextClock
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import app.anihome.launcher.R
import app.anihome.launcher.controls.HomeControlsService
import app.anihome.launcher.notifications.HomeNotifications
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Control Center of the notification panel. One grid holds every control (radios, rotation,
 * flashlight, Do not disturb, shell toggles, screenshot, lock, Home settings) and the brightness
 * and volume sliders, in one tile style. Folded (side panel) it shows the first row with the
 * sliders as bars; unfolded it fills the panel's height, never scrolls, and puts extra controls on
 * further pages, turned by a vertical swipe. The side panel and the full-screen panel each keep
 * their own arrangement. Only the controls chosen, their order and sizes are stored.
 */
internal class ControlCenter(
    private val activity: AppCompatActivity,
    private val quick: QuickSettings,
    private val closePanel: () -> Unit,
    private val openHomeSettings: () -> Unit,
) {
    private val handler = Handler(Looper.getMainLooper())
    private val prefs = activity.getSharedPreferences("anihome", Context.MODE_PRIVATE)
    private val camera = activity.getSystemService(CameraManager::class.java)
    private val audio = activity.getSystemService(AudioManager::class.java)
    private val power = activity.getSystemService(PowerManager::class.java)
    private val location = activity.getSystemService(LocationManager::class.java)
    private val notifications = activity.getSystemService(NotificationManager::class.java)
    private val wifi = activity.applicationContext.getSystemService(WifiManager::class.java)
    private val bluetooth = activity.getSystemService(BluetoothManager::class.java)?.adapter
    private val torchId: String? = runCatching {
        camera?.cameraIdList?.firstOrNull { camera.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true }
    }.getOrNull()
    private var torchOn = false
    private var attached = false
    private var media: MediaController? = null
    private var sessions: MediaSessionManager? = null

    private fun dp(value: Int) = ArtworkUi.dp(activity, value)

    private class Tile(val id: String, val label: String, val icon: () -> Int, val state: () -> Boolean,
                       val tap: () -> Unit, val settings: Intent?, val momentary: Boolean = false,
                       /** App actions carry the app's own artwork instead of a tinted glyph. */
                       val artwork: (() -> android.graphics.drawable.Drawable?)? = null,
                       /** Second line on a wide tile (the connected network, "Locked"…); default On/Off. */
                       val detail: (() -> String?)? = null,
                       /** Long press; defaults to opening [settings]. */
                       val longPress: (() -> Unit)? = null)
    /** A drawn tile: its round button, and on wide tiles the whole pill and its second line. */
    private class TileView(val tile: Tile, val button: ImageButton, val pill: View?, val name: TextView?, val detail: TextView?)

    private val allTiles: List<Tile> by lazy { buildTiles() }
    private val tileViews = mutableListOf<TileView>()

    /** The whole Control Center; the grid gets whatever height the other parts leave. */
    val view: FitColumn = FitColumn(activity).apply { setPadding(0, 0, 0, dp(4)) }

    /**
     * Vertical swipes on the controls: on a grid with several pages they turn the page; past the
     * first or last page (or with one page) a swipe down unfolds the controls and a swipe up folds
     * them, then [onSwipeUpPastEnd] (the panel closes). Fed by the controls themselves
     * ([fromControls]) and by the notification list (which only folds and unfolds).
     * Returns true once the gesture is ours, so nothing else acts on it.
     */
    private val slop = android.view.ViewConfiguration.get(activity).scaledTouchSlop * 2
    private var swipeX = 0f; private var swipeY = 0f; private var swipeTracking = false; private var swipeOnGrid = false; private var swipeFromControls = false
    var onSwipeUpPastEnd: (() -> Unit)? = null
    fun interceptSwipe(e: MotionEvent, overControls: Boolean, fromControls: Boolean = false): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                swipeX = e.x; swipeY = e.y; swipeTracking = overControls; swipeFromControls = fromControls
                swipeOnGrid = fromControls && ccGrid.isShown && android.graphics.Rect().also { ccGrid.getHitRect(it); (ccGrid.parent as View).let { p -> it.offset(p.left, p.top) } }.contains(e.x.toInt(), e.y.toInt())
            }
            MotionEvent.ACTION_MOVE -> if (swipeTracking) {
                val dy = e.y - swipeY; val dx = e.x - swipeX
                // Sideways on the grid turns its pages (swipe left for the next, right for the previous).
                if (swipeOnGrid && expanded && ccGrid.pageCount > 1 && kotlin.math.abs(dx) > slop && kotlin.math.abs(dx) > kotlin.math.abs(dy) * 1.5f) {
                    swipeTracking = false
                    if (ccGrid.showPage(ccGrid.page + if (dx < 0) 1 else -1)) ccGrid.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK)
                    return true
                }
                if (kotlin.math.abs(dy) > slop && kotlin.math.abs(dy) > kotlin.math.abs(dx) * 1.5f) {
                    swipeTracking = false
                    val up = dy < 0
                    if (editing) return false
                    if (!up && !expanded) { applyExpanded(true); return true }
                    if (up && expanded && !alwaysExpanded) { applyExpanded(false); return true }
                    if (up && swipeFromControls) { onSwipeUpPastEnd?.invoke(); return true }
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> swipeTracking = false
        }
        return false
    }
    private val battery = TextView(activity).apply { textSize = 12f; setTextColor(MUTED) }
    private val expandButton = ImageButton(activity)
    private val mediaArt = ImageView(activity)
    private val mediaTitle = TextView(activity)
    private val mediaArtist = TextView(activity)
    private val mediaButtons = mutableListOf<View>()
    private var playButton: ImageButton? = null
    /** The player: a list card in the side panel, a resizable control in the full-screen grid. */
    private val mediaCard = MediaBody()
    /**
     * Full-screen panel: the controls fill their own column beside the notifications, always
     * unfolded, with their own arrangement (separate from the side panel's).
     */
    var wideLayout = false
        set(value) { field = value; syncHeader(); styleMedia(); layoutGrid() }
    private val alwaysExpanded get() = wideLayout
    /** Folded panel: brightness and volume as bars under the first rows of controls. */
    private val sliders = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
    private val topRow = android.widget.FrameLayout(activity)
    /** Brightness and volume: bars when wide, upright pills when tall; the same look everywhere. */
    private val brightnessPill = VerticalSlider(activity, ContextCompat.getDrawable(activity, R.drawable.ic_cc_brightness)?.mutate(), "Brightness").apply {
        max = 100
        onStart = { if (!Settings.System.canWrite(activity)) {
            Toast.makeText(activity, "Allow AniHome to modify system settings to change brightness", Toast.LENGTH_LONG).show()
            launch(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, android.net.Uri.parse("package:${activity.packageName}")))
        } }
        onChange = { setBrightness(it) }
    }
    private val volumePill = VerticalSlider(activity, ContextCompat.getDrawable(activity, R.drawable.ic_cc_volume)?.mutate(), "Media volume").apply {
        max = audio?.getStreamMaxVolume(AudioManager.STREAM_MUSIC) ?: 15
        onChange = { volumeTo(it) }
    }
    /** Like Android's shade: every time the panel opens it starts collapsed. */
    private var expandedNow = false
    private var expanded: Boolean
        get() = alwaysExpanded || expandedNow
        set(value) { expandedNow = value }
    val isExpanded get() = expanded
    fun expandControls() { if (!expanded) applyExpanded(true) }
    /** Told when the controls fold or unfold (the side panel hides notifications under them). */
    var onExpandedChanged: ((Boolean) -> Unit)? = null
    /** Told when edit mode starts or ends (the full-screen panel shows its divider). */
    var onEditingChanged: ((Boolean) -> Unit)? = null

    private val ccGrid = CcGrid(activity)
    /** Long-press options (flashlight signals and so on) open here, inside the panel. */
    private val sheet = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL; visibility = View.GONE }
    private var sheetFor: String? = null
    /** Edit mode (pencil): tap a tile to select it, drag its corner handle to resize, × to remove, hold to move. */
    private var editing = false
    private lateinit var editButton: ImageButton
    private lateinit var addButton: ImageButton
    private lateinit var doneButton: ImageButton
    private var selectedId: String? = null
    private val editBar = LinearLayout(activity).apply { gravity = Gravity.CENTER_VERTICAL; visibility = View.GONE }
    /** Folding animates the controls into place for a moment. */
    private var folding = false
    // Declared above so they exist when build() runs from init.
    init { build() }

    // --- tiles ---------------------------------------------------------------------------
    private fun buildTiles(): List<Tile> = listOfNotNull(
        Tile("wifi", "Wi-Fi", { R.drawable.ic_wifi }, { runCatching { wifi?.isWifiEnabled == true }.getOrDefault(false) },
            { quick.openSection("Wi-Fi"); refresh() }, Intent(Settings.ACTION_WIFI_SETTINGS), detail = ::wifiDetail),
        Tile("bluetooth", "Bluetooth", { R.drawable.ic_bluetooth }, { runCatching { bluetooth?.isEnabled == true }.getOrDefault(false) },
            { quick.openSection("Bluetooth"); refresh() }, Intent(Settings.ACTION_BLUETOOTH_SETTINGS), detail = ::bluetoothDetail),
        Tile("rotation", "Auto-rotate", { if (quick.rotationAutomatic) R.drawable.ic_rotation else R.drawable.ic_rotation_locked },
            { quick.rotationAutomatic }, { quick.toggleRotation(); handler.postDelayed(::refresh, 250) }, Intent(Settings.ACTION_DISPLAY_SETTINGS),
            detail = { if (quick.rotationAutomatic) "Auto" else "Locked" }),
        torchId?.let { Tile("flashlight", "Flashlight", { R.drawable.ic_cc_flashlight }, { torchOn || TorchTools.sosRunning },
            { if (TorchTools.sosRunning) TorchTools.stopSos(camera, torchId) else setTorch(!torchOn) }, null,
            detail = { when { TorchTools.sosRunning -> "Signalling · tap to stop"; torchOn -> "On · hold for more"; else -> "Off · hold for more" } },
            longPress = null) },
        Tile("screen_record", "Screen record", { R.drawable.ic_cc_record }, { ScreenRecorder.recording },
            { if (ScreenRecorder.recording) ScreenRecorder.stop(activity) else { closePanel(); ScreenRecorder.start(activity) } }, null,
            detail = { if (ScreenRecorder.recording) "Recording · tap to stop" else "Off" }),
        Tile("dnd", "Do not disturb", { R.drawable.ic_cc_dnd },
            { notifications?.currentInterruptionFilter.let { it != null && it != NotificationManager.INTERRUPTION_FILTER_ALL && it != NotificationManager.INTERRUPTION_FILTER_UNKNOWN } },
            { setDoNotDisturb(!isDnd()) }, Intent(Settings.ACTION_ZEN_MODE_PRIORITY_SETTINGS)),
        Tile("dark", "Dark theme", { R.drawable.ic_cc_dark }, ::isDark,
            { privileged("dark", !isDark(), Intent(Settings.ACTION_DISPLAY_SETTINGS), ::isDark) }, Intent(Settings.ACTION_DISPLAY_SETTINGS)),
        Tile("battery_saver", "Battery saver", { R.drawable.ic_cc_battery_saver }, { power?.isPowerSaveMode == true },
            { privileged("battery_saver", power?.isPowerSaveMode != true, Intent(Settings.ACTION_BATTERY_SAVER_SETTINGS)) { power?.isPowerSaveMode == true } },
            Intent(Settings.ACTION_BATTERY_SAVER_SETTINGS)),
        Tile("location", "Location", { R.drawable.ic_cc_location }, ::isLocation,
            { privileged("location", !isLocation(), Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS), ::isLocation) }, Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)),
        Tile("airplane", "Airplane", { R.drawable.ic_cc_airplane }, ::isAirplane, { toggleAirplane() }, Intent(Settings.ACTION_AIRPLANE_MODE_SETTINGS)),
        Tile("night_light", "Night light", { R.drawable.ic_cc_night_light },
            { Settings.Secure.getInt(activity.contentResolver, "night_display_activated", 0) == 1 },
            { val on = Settings.Secure.getInt(activity.contentResolver, "night_display_activated", 0) != 1
              privileged("night_light", on, Intent(Settings.ACTION_DISPLAY_SETTINGS)) { Settings.Secure.getInt(activity.contentResolver, "night_display_activated", 0) == 1 } },
            Intent(Settings.ACTION_DISPLAY_SETTINGS)),
        Tile("auto_brightness", "Auto brightness", { R.drawable.ic_cc_auto_brightness }, ::isAutoBrightness, {
            if (Settings.System.canWrite(activity)) runCatching {
                Settings.System.putInt(activity.contentResolver, Settings.System.SCREEN_BRIGHTNESS_MODE,
                    if (isAutoBrightness()) Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL else Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC)
            } else launch(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, android.net.Uri.parse("package:${activity.packageName}")))
        }, Intent(Settings.ACTION_DISPLAY_SETTINGS)),
        Tile("sound_mode", "Sound", { when (audio?.ringerMode) { AudioManager.RINGER_MODE_VIBRATE -> R.drawable.ic_cc_vibrate; AudioManager.RINGER_MODE_SILENT -> R.drawable.ic_cc_silent; else -> R.drawable.ic_cc_ring } },
            { audio?.ringerMode != AudioManager.RINGER_MODE_NORMAL }, ::cycleRinger, Intent(Settings.ACTION_SOUND_SETTINGS)),
        Tile("caffeine", "Stay awake", { R.drawable.ic_cc_coffee }, { HomeControlsService.awake }, {
            // Tap uses the last chosen time; hold to choose 5 min to "until turned off".
            if (HomeControlsService.awake) HomeControlsService.setKeepAwake(false) else keepAwake(prefs.getInt(AWAKE_MINUTES, 0))
        }, null, detail = ::awakeDetail),
        Tile("hotspot", "Hotspot", { R.drawable.ic_cc_hotspot }, ::isHotspot,
            { launch(Intent().setClassName("com.android.settings", "com.android.settings.TetherSettings").takeIf { it.resolveActivity(activity.packageManager) != null } ?: Intent(Settings.ACTION_WIRELESS_SETTINGS)) },
            Intent(Settings.ACTION_WIRELESS_SETTINGS),
            // Android only lets apps open the hotspot screen, so the tile says so instead of posing as a switch.
            detail = { (if (isHotspot()) "On" else "Off") + " · opens settings" }),
        Tile("mobile_data", "Mobile data", { R.drawable.ic_cc_mobile_data }, { Settings.Global.getInt(activity.contentResolver, "mobile_data", 0) == 1 },
            { val on = Settings.Global.getInt(activity.contentResolver, "mobile_data", 0) != 1
              privileged("mobile_data", on, Intent(Settings.ACTION_DATA_ROAMING_SETTINGS)) { Settings.Global.getInt(activity.contentResolver, "mobile_data", 0) == 1 } },
            Intent(Settings.ACTION_DATA_ROAMING_SETTINGS)).takeIf { activity.packageManager.hasSystemFeature(PackageManager.FEATURE_TELEPHONY) },
        Tile("invert", "Invert colours", { R.drawable.ic_cc_invert },
            { Settings.Secure.getInt(activity.contentResolver, "accessibility_display_inversion_enabled", 0) == 1 },
            { val on = Settings.Secure.getInt(activity.contentResolver, "accessibility_display_inversion_enabled", 0) != 1
              privileged("invert", on, Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) { Settings.Secure.getInt(activity.contentResolver, "accessibility_display_inversion_enabled", 0) == 1 } },
            Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)),
        Tile("cast", "Cast", { R.drawable.ic_cc_cast }, { false }, { launch(Intent(Settings.ACTION_CAST_SETTINGS)) }, null, momentary = true),
        Tile("screenshot", "Screenshot", { R.drawable.ic_cc_screenshot }, { false },
            { globalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_TAKE_SCREENSHOT, 450) }, null, momentary = true),
        Tile("lock", "Lock", { R.drawable.ic_cc_lock }, { false },
            { globalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN, 250) }, null, momentary = true),
        // AniHome's own settings, with AniHome's settings mark, so it isn't mistaken for Android's Settings.
        Tile("settings", "AniHome settings", { R.drawable.ic_anihome_settings }, { false }, openHomeSettings, Intent(Settings.ACTION_SETTINGS), momentary = true,
            detail = { "Hold for Android settings" }),
    )
    /** Quick actions apps publish (the long-press shortcuts), pinned as Control Center tiles. */
    private fun actionTile(id: String): Tile? {
        val (pkg, shortcutId) = id.removePrefix("action:").split('|', limit = 2).takeIf { it.size == 2 } ?: return null
        val apps = activity.getSystemService(android.content.pm.LauncherApps::class.java) ?: return null
        val info = runCatching {
            apps.getShortcuts(android.content.pm.LauncherApps.ShortcutQuery().setPackage(pkg).setShortcutIds(listOf(shortcutId))
                .setQueryFlags(android.content.pm.LauncherApps.ShortcutQuery.FLAG_MATCH_DYNAMIC or android.content.pm.LauncherApps.ShortcutQuery.FLAG_MATCH_MANIFEST or android.content.pm.LauncherApps.ShortcutQuery.FLAG_MATCH_PINNED),
                android.os.Process.myUserHandle())?.firstOrNull()
        }.getOrNull() ?: return null
        val label = (info.shortLabel ?: info.longLabel ?: "Action").toString()
        return Tile(id, label, { R.drawable.ic_apps }, { false }, {
            closePanel(); AppShortcuts.start(activity, info, null)
        }, null, momentary = true, artwork = { runCatching { apps.getShortcutIconDrawable(info, activity.resources.displayMetrics.densityDpi) }.getOrNull() })
    }
    private fun chosen(): List<Tile> {
        var saved = (prefs.getString(tilesKey, null) ?: prefs.getString("cc_tiles", null))?.split(',')?.filter { it.isNotBlank() } ?: defaultOrder
        // Rev 16: the redesigned panel starts from the standard order (keeping which controls are chosen).
        if (!prefs.getBoolean("cc_fresh_16", false)) {
            val rank = { id: String -> defaultOrder.indexOf(id).let { if (it < 0) defaultOrder.size else it } }
            val edit = prefs.edit().putBoolean("cc_fresh_16", true)
            listOf("cc_tiles", "cc_tiles_wide").forEach { key ->
                prefs.getString(key, null)?.split(',')?.filter { it.isNotBlank() }?.sortedBy(rank)?.let { edit.putString(key, it.joinToString(",")) }
            }
            edit.apply(); saved = saved.sortedBy(rank)
        }
        // Layouts saved before 1.1.0 get the new controls once, ahead of Screenshot; later edits are respected.
        if (prefs.contains("cc_tiles") && !prefs.getBoolean("cc_new_controls_1_1", false)) {
            val added = listOf("night_light", "sound_mode", "mobile_data", "hotspot", "caffeine").filter { it !in saved }
            val at = saved.indexOf("screenshot").takeIf { it >= 0 } ?: saved.size
            saved = saved.take(at) + added + saved.drop(at)
            prefs.edit().putString("cc_tiles", saved.joinToString(",")).putBoolean("cc_new_controls_1_1", true).apply()
        }
        // Screen record arrives once for saved layouts, right after Screenshot.
        if (prefs.contains("cc_tiles") && !prefs.getBoolean("cc_new_controls_1_1_r10", false)) {
            if ("screen_record" !in saved) { val at = saved.indexOf("screenshot").takeIf { it >= 0 }?.plus(1) ?: saved.size; saved = saved.take(at) + "screen_record" + saved.drop(at) }
            prefs.edit().putString("cc_tiles", saved.joinToString(",")).putBoolean("cc_new_controls_1_1_r10", true).apply()
        }
        val byId = allTiles.associateBy { it.id } + saved.filter { it.startsWith("action:") }.mapNotNull { id -> actionTile(id)?.let { id to it } }
        // Some manufacturers lock dark theme to their own Settings; hide the control there.
        val darkLocked = prefs.getBoolean("dark_locked", false)
        return saved.mapNotNull { byId[it] }.filter { !(it.id == "dark" && darkLocked) }
    }
    /** Keep the screen on for [minutes] (0 = until turned off), remembering the choice for taps. */
    fun keepAwake(minutes: Int) {
        if (!app.anihome.launcher.controls.ControlsAccess.ensure(activity, "Stay awake", quick::grantSecureSettings)) return
        prefs.edit().putInt(AWAKE_MINUTES, minutes).apply()
        HomeControlsService.setKeepAwake(true, minutes)
    }
    private fun awakeDetail(): String = when {
        !HomeControlsService.awake -> "Off · hold for timer"
        HomeControlsService.awakeMinutesLeft() != null -> "On · ${awakeLabel(HomeControlsService.awakeMinutesLeft()!!)} left"
        else -> "On until turned off"
    }
    private fun isAutoBrightness() = runCatching { Settings.System.getInt(activity.contentResolver, Settings.System.SCREEN_BRIGHTNESS_MODE) == Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC }.getOrDefault(false)
    @Suppress("DiscouragedPrivateApi") private fun isHotspot() = runCatching { wifi!!.javaClass.getMethod("isWifiApEnabled").invoke(wifi) as Boolean }.getOrDefault(false)
    /** Ring → vibrate → silent (silent needs Do-not-disturb access on newer Android). */
    private var volumeWarned = false
    /** Media volume; Android can refuse it (Do not disturb, fixed-volume devices). Explain once. */
    private fun volumeTo(level: Int) {
        runCatching { audio?.setStreamVolume(AudioManager.STREAM_MUSIC, level, 0) }.onFailure {
            if (!volumeWarned) { volumeWarned = true; Toast.makeText(activity, "Android didn't allow changing the volume right now", Toast.LENGTH_SHORT).show() }
        }
    }
    private fun cycleRinger() {
        val audio = audio ?: return
        val next = when (audio.ringerMode) { AudioManager.RINGER_MODE_NORMAL -> AudioManager.RINGER_MODE_VIBRATE; AudioManager.RINGER_MODE_VIBRATE -> AudioManager.RINGER_MODE_SILENT; else -> AudioManager.RINGER_MODE_NORMAL }
        runCatching { audio.ringerMode = next }.onFailure {
            if (next == AudioManager.RINGER_MODE_SILENT) {
                // Silent needs Do not disturb access on this Android version; say so instead of quietly going back to ring.
                runCatching { audio.ringerMode = AudioManager.RINGER_MODE_NORMAL }
                Toast.makeText(activity, "Silent mode needs Do not disturb access. Allow AniHome, then try again.", Toast.LENGTH_LONG).show()
                launch(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
            }
        }
    }
    private fun isDark() = activity.applicationContext.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
    private fun isLocation() = runCatching { if (Build.VERSION.SDK_INT >= 28) location?.isLocationEnabled == true else true }.getOrDefault(false)
    private fun isAirplane() = Settings.Global.getInt(activity.contentResolver, Settings.Global.AIRPLANE_MODE_ON, 0) == 1
    private fun isDnd() = allTiles.first { it.id == "dnd" }.state()

    // --- layout ----------------------------------------------------------------------------
    private fun build() {
        // Header: time + date on one baseline, battery, then Edit and expand on the right.
        val header = LinearLayout(activity).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(dp(6), dp(4), 0, dp(10)) }
        header.addView(TextClock(activity).apply {
            format12Hour = "h:mm"; format24Hour = "HH:mm"; textSize = 26f; setTextColor(-1); includeFontPadding = false
            typeface = android.graphics.Typeface.create("sans-serif-light", android.graphics.Typeface.NORMAL)
        })
        val sub = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(10), 0, 0, 0) }
        sub.addView(TextClock(activity).apply { format12Hour = "EEE, d MMM"; format24Hour = "EEE, d MMM"; textSize = 12f; setTextColor(-1) })
        sub.addView(battery)
        header.addView(sub, LinearLayout.LayoutParams(0, -2, 1f))
        // Edit mode swaps the pencil for + (add controls) and ✓ (done), like Android's editor.
        editButton = headerButton(R.drawable.ic_edit, "Choose controls") { edit() }
        addButton = headerButton(R.drawable.ic_add, "Add controls") { edit() }.apply { visibility = View.GONE }
        doneButton = headerButton(R.drawable.ic_check, "Done") { toggleEditing() }.apply {
            visibility = View.GONE; imageTintList = ColorStateList.valueOf(ON_ACCENT)
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(ACCENT) }
            setPadding(dp(8), dp(8), dp(8), dp(8))
            layoutParams = LinearLayout.LayoutParams(dp(36), dp(36)).apply { marginStart = dp(4); marginEnd = dp(2) }
        }
        header.addView(editButton); header.addView(addButton); header.addView(doneButton)
        expandButton.apply {
            setImageResource(R.drawable.ic_expand_more); imageTintList = ColorStateList.valueOf(-1)
            background = null; scaleType = ImageView.ScaleType.CENTER
            setOnClickListener { applyExpanded(!expanded) }
        }
        header.addView(expandButton, LinearLayout.LayoutParams(dp(40), dp(40)))
        view.addView(header)

        view.addView(sheet, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })
        view.addView(editBar, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })
        // The controls, then brightness and volume side by side in one slim row beneath them
        // (closest to the notifications and easiest to reach).
        sliders.orientation = LinearLayout.HORIZONTAL
        topRow.addView(ccGrid, android.widget.FrameLayout.LayoutParams(-1, -2))
        view.addView(topRow, LinearLayout.LayoutParams(-1, -2))
        view.addView(sliders, LinearLayout.LayoutParams(-1, dp(44)).apply { topMargin = dp(12) })
        view.flex = topRow
        view.gestures = { e -> interceptSwipe(e, overControls = true, fromControls = true) }
        ccGrid.onPagesChanged = { syncPageLabel() }
        buildMedia()
        migrateLayouts()
        layoutGrid()
    }

    private fun headerButton(icon: Int, label: String, action: () -> Unit) = ImageButton(activity).apply {
        setImageResource(icon); imageTintList = ColorStateList.valueOf(-1); background = null
        scaleType = ImageView.ScaleType.CENTER; contentDescription = label; tooltipText = label
        setPadding(dp(10), dp(10), dp(10), dp(10))
        setOnClickListener { action() }
        layoutParams = LinearLayout.LayoutParams(dp(40), dp(40))
    }

    /** Animates the panel's parts (not the grid's controls, which glide on their own). */
    private fun transition() {
        if (!android.animation.ValueAnimator.areAnimatorsEnabled() || !view.isLaidOut) return
        android.transition.TransitionManager.beginDelayedTransition(view, android.transition.AutoTransition().apply {
            duration = 180; ordering = android.transition.TransitionSet.ORDERING_TOGETHER; excludeChildren(ccGrid, true)
        })
    }

    /**
     * The panel's one fixed layout. Every control is the same round button with its name under it
     * (folded: a single row of smaller buttons without names). Brightness and volume sit side by
     * side above them, and the player shows below while something plays. Unfolded, the buttons are
     * sized so every control fits the room on one page (bigger when there are few, without names
     * when space is tight), and only page sideways when they can't. The side panel keeps the
     * notifications at least 40% of its height.
     */
    private fun layoutGrid() {
        tileViews.clear()
        val tiles = chosen()
        val open = expanded
        ccGrid.removeAllViews()
        (mediaCard.parent as? android.view.ViewGroup)?.let { if (it !== view) it.removeView(mediaCard) }
        if (mediaCard.parent == null) view.addView(mediaCard, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })
        mediaCard.foreground = null
        val portrait = activity.resources.configuration.orientation != Configuration.ORIENTATION_LANDSCAPE
        ccGrid.fixedColumns = 0
        // Fallback when even small buttons can't all fit: compact cells, paged sideways.
        ccGrid.cellDp = if (open) 64f else 58f
        ccGrid.maxCellDp = if (open) 68f else 56f
        ccGrid.animateChanges = folding
        // Unfolded: every control fits the room on one page (paging only if it truly can't);
        // phones in portrait keep four columns. Folded: one row.
        ccGrid.fitAll = open
        ccGrid.fitColumns = if (PanelStyle.phone(activity) && portrait) 4..4 else 3..10
        ccGrid.rowLimit = if (open) 0 else COLLAPSED_ROWS
        ccGrid.pagingEnabled = open
        if (!open) ccGrid.showPage(0, animate = false)
        ccGrid.pageOf.clear()
        val byId = tiles.associateBy { it.id }
        ccGrid.order = gridOrder(tiles).filter { it in byId }
        ccGrid.order.forEach { key -> byId[key]?.let { addGridTile(it, labelled = open) } }
        // Sliders: one slim row, the two side by side.
        listOf(brightnessPill, volumePill).forEach { (it.parent as? android.view.ViewGroup)?.removeView(it); it.foreground = null }
        sliders.removeAllViews()
        sliderKeys.forEachIndexed { i, key ->
            sliders.addView(if (key == BRIGHTNESS_KEY) brightnessPill else volumePill,
                LinearLayout.LayoutParams(0, -1, 1f).apply { if (i > 0) marginStart = dp(10) })
        }
        sliders.visibility = if (sliders.childCount == 0) View.GONE else View.VISIBLE
        // Full screen: the controls fill the column's top; the player and sliders sit at its bottom.
        view.fillFlex = wideLayout
        expandButton.rotation = if (open) 180f else 0f
        expandButton.contentDescription = if (open) "Show fewer controls" else "Show all controls"
        if (attached) refresh()
    }

    /**
     * A round button with the control's name beneath. The button grows with its cell (up to 64 dp,
     * so a few controls fill the space without looking oversized); in a tight cell the name is
     * left out before anything is squeezed.
     */
    private inner class RoundTile(val circle: ImageButton, val name: TextView, private val labelled: Boolean) : android.view.ViewGroup(activity) {
        private var showName = labelled
        init { addView(circle); addView(name) }
        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val w = MeasureSpec.getSize(widthMeasureSpec); val h = MeasureSpec.getSize(heightMeasureSpec)
            name.measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
            val labelSpace = name.measuredHeight + dp(5)
            showName = labelled && h - labelSpace >= dp(42)
            val room = minOf(w - dp(4), h - (if (showName) labelSpace else 0) - dp(2))
            val d = room.coerceIn(dp(36), dp(if (labelled) 54 else 46)).coerceAtMost(minOf(w, h))
            // The icon fills about half the circle, so it never looks lost in it.
            val inset = (d * .25f).toInt()
            circle.setPadding(inset, inset, inset, inset)
            circle.measure(MeasureSpec.makeMeasureSpec(d, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(d, MeasureSpec.EXACTLY))
            setMeasuredDimension(w, h)
        }
        override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
            val w = r - l; val h = b - t; val d = circle.measuredWidth
            val block = d + if (showName) dp(5) + name.measuredHeight else 0
            val top = ((h - block) / 2).coerceAtLeast(0)
            circle.layout((w - d) / 2, top, (w + d) / 2, top + d)
            if (showName) name.layout(0, top + d + dp(5), w, top + d + dp(5) + name.measuredHeight) else name.layout(0, 0, 0, 0)
        }
    }

    /** Page dots are drawn by the grid; this keeps the spoken page position current. */
    private fun syncPageLabel() {
        ccGrid.contentDescription = if (ccGrid.pageCount > 1) "Controls, page ${ccGrid.page + 1} of ${ccGrid.pageCount}. Swipe sideways for more." else null
    }

    private fun longPress(tile: Tile): Boolean { showSheet(tile); return true }

    // --- grid tiles: free sizes, moving, resizing --------------------------------------------
    private val sliderKeys get() = listOfNotNull(BRIGHTNESS_KEY.takeIf { PanelStyle.brightness(activity) }, VOLUME_KEY.takeIf { PanelStyle.volume(activity) })
    /** Everything in the grid that isn't a control: the sliders, and full screen's media player. */
    private val extraKeys get() = sliderKeys + listOfNotNull(MEDIA_KEY.takeIf { wideLayout && PanelStyle.media(activity) })

    /**
     * The side panel and the full-screen panel each keep their own arrangement (order, sizes and
     * which controls), since a narrow column and a wide one never suit the same layout.
     */
    private val mode get() = if (wideLayout) "_wide" else ""
    private val tilesKey get() = "cc_tiles$mode"
    /** Order of the controls (rev 16 starts fresh: old free arrangements had sizes and pinned pages). */
    private val layoutKey get() = "cc_order$mode"
    private fun spanKey(id: String) = "cc_span$mode:$id"

    /** Before 1.1.0 rev 15 one arrangement served both panels; it stays with the panel in use. */
    private fun migrateLayouts() {
        // Rev 15: controls are round single buttons by default; earlier sizes start over once.
        if (!prefs.getBoolean("cc_round_controls", false)) {
            val edit = prefs.edit().putBoolean("cc_round_controls", true)
            prefs.all.keys.filter { (it.startsWith("cc_span") && !it.substringAfter(':').startsWith("@")) || it.startsWith("cc_size:") }.forEach { edit.remove(it) }
            edit.apply()
        }
        if (prefs.getBoolean("cc_split_layouts", false)) return
        val edit = prefs.edit().putBoolean("cc_split_layouts", true)
        if (PanelStyle.wide(activity)) {
            prefs.getString("cc_layout", null)?.let { edit.putString("cc_layout_wide", it).remove("cc_layout") }
            prefs.getString("cc_tiles", null)?.let { edit.putString("cc_tiles_wide", it) }
            prefs.all.keys.filter { it.startsWith("cc_span:") }.forEach { key ->
                edit.putString("cc_span_wide:" + key.removePrefix("cc_span:"), prefs.getString(key, null)).remove(key)
            }
        }
        edit.apply()
    }

    /**
     * Order of everything in the grid: controls and the two sliders. Controls keep the order
     * chosen in Add controls; where the sliders sit (and any moves) is remembered on top of that.
     * A fresh arrangement starts with the sliders, as Android and iOS do.
     */
    private fun gridOrder(tiles: List<Tile>): List<String> {
        val ids = tiles.map { it.id }; val sliders = extraKeys
        val saved = prefs.getString(layoutKey, null)?.split(',')
        val result = (saved ?: sliders).filter { it in ids || it in sliders }.distinct().toMutableList()
        ids.forEachIndexed { i, id ->
            if (id in result) return@forEachIndexed
            val before = ids.take(i).lastOrNull { it in result }
            result.add(if (before == null) result.count { it.startsWith("@") && saved == null } else result.indexOf(before) + 1, id)
        }
        // The player arrives right after the sliders (or first), never on a far page.
        if (MEDIA_KEY in sliders && MEDIA_KEY !in result) result.add(result.indexOfLast { it == BRIGHTNESS_KEY || it == VOLUME_KEY } + 1, MEDIA_KEY)
        sliders.filter { it !in result }.forEach { result += it }
        return result
    }
    private val pagesKey get() = "cc_pages$mode"
    private fun loadPages(): Map<String, Int> = prefs.getString(pagesKey, null).orEmpty().split(',')
        .mapNotNull { it.split(':').takeIf { p -> p.size == 2 }?.let { p -> p[1].toIntOrNull()?.let { n -> p[0] to n } } }.toMap()
    /** Pins every control to the page it is on now, so later moves never reshuffle the rest. */
    private fun freezePages() {
        // After the grid has laid out the change (a frame or so).
        ccGrid.postDelayed({
            val actual = ccGrid.actualPages(); if (actual.isEmpty()) return@postDelayed
            ccGrid.pageOf.clear(); ccGrid.pageOf.putAll(actual)
            prefs.edit().putString(pagesKey, actual.entries.joinToString(",") { "${it.key}:${it.value}" }).apply()
        }, 120)
    }
    private fun saveOrder(order: List<String>) {
        val ids = allTiles.map { it.id }.toSet() + chosen().map { it.id }
        prefs.edit().putString(layoutKey, order.joinToString(","))
            .putString(tilesKey, order.filter { it in ids && !it.startsWith("@") }.joinToString(",")).apply()
    }

    /**
     * Columns × rows for a control. Defaults keep one rhythm, as in iOS: Wi-Fi and Bluetooth two
     * cells wide (with their network or device), every other control a single round button;
     * sliders a full-width bar in the side panel and a slim upright pill full screen.
     */
    private fun spanOf(id: String): Pair<Int, Int> {
        prefs.getString(spanKey(id), null)?.split(',')?.mapNotNull { it.toIntOrNull() }?.takeIf { it.size == 2 }
            ?.let { return sliderSafe(id, it[0].coerceAtLeast(1), it[1].coerceIn(1, CcGrid.MAX_ROWS)) }
        if (id == MEDIA_KEY) return 4 to 2
        if (id.startsWith("@")) return if (wideLayout) 1 to 3 else CcGrid.FULL_WIDTH to 1
        // Wi-Fi and Bluetooth show their network or device, so they start two cells wide.
        if (id == "wifi" || id == "bluetooth") return 2 to 1
        return 1 to 1
    }
    /** A slider needs room for its track: never a single square cell. */
    private fun sliderSafe(id: String, cols: Int, rows: Int) = when {
        id == MEDIA_KEY -> cols.coerceAtLeast(2) to rows
        id.startsWith("@") && cols == 1 && rows == 1 -> 1 to 2
        else -> cols to rows
    }
    private fun saveSpan(id: String, cols: Int, rows: Int) =
        prefs.edit().putString(spanKey(id), "$cols,$rows").remove("cc_size:$id").apply()

    /**
     * A control's shape, as in iOS's Control Center: a single cell is a circle (centred, as wide
     * as the cell is tall); anything bigger (1×2, 2×2, 4×4…) is a rounded rectangle with the one
     * shared corner.
     */
    private class TileShape(private val fill: Int, private val stroke: Int, private val corner: Float, private val strokeWidth: Float,
                            /** True while the control is one cell; only then is it a circle. */
                            private val single: () -> Boolean) : android.graphics.drawable.Drawable() {
        private val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        private val rect = android.graphics.RectF()
        private val round get() = single()
        private fun shape(): android.graphics.RectF {
            val b = bounds
            if (round) { val d = minOf(b.width(), b.height()).toFloat(); rect.set(b.exactCenterX() - d / 2, b.exactCenterY() - d / 2, b.exactCenterX() + d / 2, b.exactCenterY() + d / 2) }
            else rect.set(b)
            return rect
        }
        private val radius get() = if (round) minOf(bounds.width(), bounds.height()) / 2f else corner
        override fun draw(canvas: android.graphics.Canvas) {
            val r = shape(); val radius = radius
            paint.style = android.graphics.Paint.Style.FILL; paint.color = fill; canvas.drawRoundRect(r, radius, radius, paint)
            if (stroke != 0) { paint.style = android.graphics.Paint.Style.STROKE; paint.strokeWidth = strokeWidth; paint.color = stroke
                r.inset(strokeWidth / 2, strokeWidth / 2); canvas.drawRoundRect(r, radius, radius, paint) }
        }
        override fun getOutline(outline: android.graphics.Outline) {
            val r = shape(); outline.setRoundRect(r.left.toInt(), r.top.toInt(), r.right.toInt(), r.bottom.toInt(), radius)
        }
        override fun setAlpha(alpha: Int) { paint.alpha = alpha }
        override fun setColorFilter(filter: android.graphics.ColorFilter?) { paint.colorFilter = filter }
        @Deprecated("Deprecated in Android") override fun getOpacity() = android.graphics.PixelFormat.TRANSLUCENT
    }

    /**
     * A control's icon, name and second line, arranged for its size as in iOS's Control Center:
     * icon only in a single cell (name beneath when tall), icon then text when wide, and icon at
     * the top with the text at the bottom when large. The icon sits straight on the tile.
     */
    private inner class TileBody(val icon: ImageButton, val name: TextView, val detail: TextView) : android.view.ViewGroup(activity) {
        private var narrow = false
        private var tall = false
        private var showDetail = false
        init { addView(icon); addView(name); addView(detail) }
        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val w = MeasureSpec.getSize(widthMeasureSpec); val h = MeasureSpec.getSize(heightMeasureSpec)
            narrow = w < dp(100); tall = h >= dp(100)
            val iconSize = dp(if (tall && !narrow) 28 else 24)
            icon.measure(MeasureSpec.makeMeasureSpec(iconSize, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(iconSize, MeasureSpec.EXACTLY))
            val textW = when { narrow -> w - dp(8); tall -> w - dp(28); else -> w - dp(PAD + 24 + 10 + 10) }.coerceAtLeast(0)
            val spec = MeasureSpec.makeMeasureSpec(textW, MeasureSpec.AT_MOST); val free = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
            // A long name may take two lines (never breaking inside a word); the detail then gives way.
            val longestWord = name.text.split(' ').maxOfOrNull { name.paint.measureText(it) } ?: 0f
            name.maxLines = if (narrow || longestWord > textW) 1 else 2
            name.measure(spec, free)
            showDetail = !narrow && detail.visibility == View.VISIBLE && detail.text.isNotEmpty() && name.lineCount <= 1
            detail.measure(spec, free)
            setMeasuredDimension(w, h)
        }
        override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
            val w = r - l; val h = b - t
            val ih = icon.measuredHeight; val nh = name.measuredHeight
            val dh = if (showDetail) detail.measuredHeight else 0
            fun place(v: View, x: Int, y: Int) = v.layout(x, y, x + v.measuredWidth, y + v.measuredHeight)
            if (!showDetail) detail.layout(0, 0, 0, 0)
            when {
                narrow && !tall -> { place(icon, (w - ih) / 2, (h - ih) / 2); name.layout(0, 0, 0, 0) }
                narrow -> {
                    val top = (h - ih - dp(6) - nh) / 2
                    place(icon, (w - ih) / 2, top); place(name, (w - name.measuredWidth) / 2, top + ih + dp(6))
                }
                tall -> {
                    place(icon, dp(14), dp(14))
                    val bottom = h - dp(12)
                    if (showDetail) place(detail, dp(14), bottom - dh)
                    place(name, dp(14), bottom - dh - nh)
                }
                else -> {
                    place(icon, dp(PAD), (h - ih) / 2)
                    val top = (h - nh - dh) / 2; val x = dp(PAD + 24 + 10)
                    place(name, x, top); if (showDetail) place(detail, x, top + nh)
                }
            }
        }
    }

    /** The resize handle: a curved stroke hugging the tile's bottom-right corner, as on iOS. */
    /**
     * The resize handle's mark. On a rounded rectangle it hugs the bottom-right corner; on a round
     * (single-cell) control it follows the circle's own edge, so it always sits on the shape.
     */
    private class CornerArc(private val radius: Float, private val inset: Float, width: Float,
                            /** The control this handle belongs to (the cell), to find its circle. */
                            private val cell: View, private val single: () -> Boolean) : android.graphics.drawable.Drawable() {
        private val line = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            style = android.graphics.Paint.Style.STROKE; strokeWidth = width; strokeCap = android.graphics.Paint.Cap.ROUND; color = -1
        }
        private val shade = android.graphics.Paint(line).apply { strokeWidth = width + width; color = 0x40000000 }
        override fun draw(canvas: android.graphics.Canvas) {
            val b = bounds
            if (single() && cell.width > 0) {
                // The handle sits in the cell's corner; find the circle's centre in handle coordinates.
                val cx = b.right - cell.width / 2f; val cy = b.bottom - cell.height / 2f
                val r = minOf(cell.width, cell.height) / 2f - inset
                val oval = android.graphics.RectF(cx - r, cy - r, cx + r, cy + r)
                canvas.drawArc(oval, 12f, 66f, false, shade); canvas.drawArc(oval, 12f, 66f, false, line)
                return
            }
            val oval = android.graphics.RectF(b.right - inset - 2 * radius, b.bottom - inset - 2 * radius, b.right - inset, b.bottom - inset)
            canvas.drawArc(oval, 0f, 90f, false, shade); canvas.drawArc(oval, 0f, 90f, false, line)
        }
        override fun setAlpha(alpha: Int) { line.alpha = alpha }
        override fun setColorFilter(filter: android.graphics.ColorFilter?) { line.colorFilter = filter }
        @Deprecated("Deprecated in Android") override fun getOpacity() = android.graphics.PixelFormat.TRANSLUCENT
    }

    /** One control: a round button, accent when on; tap to toggle, hold for options or settings. */
    private fun addGridTile(tile: Tile, labelled: Boolean) {
        val button = ImageButton(activity).apply {
            scaleType = ImageView.ScaleType.CENTER; contentDescription = tile.label; tooltipText = tile.label
            setOnClickListener { if (sheetFor == tile.id) closeSheet(); tile.tap(); handler.postDelayed(::refresh, 350) }
            setOnLongClickListener { longPress(tile) }
            @Suppress("ClickableViewAccessibility")
            setOnTouchListener { v, e ->
                if (e.actionMasked == MotionEvent.ACTION_DOWN) MotionUi.press(v, true)
                else if (e.actionMasked == MotionEvent.ACTION_UP || e.actionMasked == MotionEvent.ACTION_CANCEL) MotionUi.press(v, false)
                false
            }
        }
        val name = TextView(activity).apply {
            text = tile.label; textSize = 11.5f; setTextColor(0xFFDADCE2.toInt()); gravity = Gravity.CENTER
            maxLines = 1; ellipsize = TextUtils.TruncateAt.END; includeFontPadding = false; setPadding(dp(2), 0, dp(2), 0)
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        ccGrid.addView(RoundTile(button, name, labelled), CcGrid.Params(tile.id, 1, 1))
        tileViews += TileView(tile, button, null, name, null)
    }

    /** Brightness or volume as a grid control: a bar when wide, an upright pill when tall. */
    private fun addSliderCell(key: String) {
        if (key == MEDIA_KEY) { addMediaCell(); return }
        val slider = if (key == BRIGHTNESS_KEY) brightnessPill else volumePill
        (slider.parent as? android.view.ViewGroup)?.removeView(slider)
        val (cols, rows) = spanOf(key)
        val cell = android.widget.FrameLayout(activity).apply { clipChildren = false; clipToPadding = false }
        cell.addView(slider, android.widget.FrameLayout.LayoutParams(-1, -1))
        if (editing) {
            // While editing, a cover takes the touches so the slider itself doesn't change.
            val cover = View(activity).apply { isClickable = true; isFocusable = true }
            cell.addView(cover, android.widget.FrameLayout.LayoutParams(-1, -1))
            addEditControls(cell, cover, key, slider.contentDescription.toString(), removable = false)
            if (selectedId == key) slider.foreground = GradientDrawable().apply { setColor(0); cornerRadius = dp(CORNER).toFloat(); setStroke(dp(2), -1) }
            else slider.foreground = null
        } else slider.foreground = null
        ccGrid.addView(cell, CcGrid.Params(key, cols, rows))
    }

    /** Full screen: the player as a grid control, resizable and movable like the rest. */
    private fun addMediaCell() {
        (mediaCard.parent as? android.view.ViewGroup)?.removeView(mediaCard)
        val (cols, rows) = spanOf(MEDIA_KEY)
        val cell = android.widget.FrameLayout(activity).apply { clipChildren = false; clipToPadding = false }
        cell.addView(mediaCard, android.widget.FrameLayout.LayoutParams(-1, -1))
        mediaCard.visibility = View.VISIBLE
        if (editing) {
            val cover = View(activity).apply { isClickable = true; isFocusable = true }
            cell.addView(cover, android.widget.FrameLayout.LayoutParams(-1, -1))
            addEditControls(cell, cover, MEDIA_KEY, "Now playing", removable = false)
            mediaCard.foreground = if (selectedId == MEDIA_KEY) GradientDrawable().apply { setColor(0); cornerRadius = dp(CORNER).toFloat(); setStroke(dp(2), -1) } else null
        } else mediaCard.foreground = null
        ccGrid.addView(cell, CcGrid.Params(MEDIA_KEY, cols, rows))
    }

    @android.annotation.SuppressLint("ClickableViewAccessibility")
    private fun addEditControls(cell: android.widget.FrameLayout, pill: View, id: String, label: String, removable: Boolean) {
        val selected = selectedId == id
        pill.setOnClickListener { selectedId = if (selected) null else id; layoutGrid() }
        pill.contentDescription = "$label. Tap to select, then drag the corner handle to resize. Hold to move."
        // Hold and drag to move; a quick drag still scrolls the panel.
        moveOnHold(cell, pill, id)
        listOf("Make wider" to (1 to 0), "Make narrower" to (-1 to 0), "Make taller" to (0 to 1), "Make shorter" to (0 to -1)).forEach { (name, step) ->
            androidx.core.view.ViewCompat.addAccessibilityAction(pill, name) { _, _ ->
                val p = cell.layoutParams as CcGrid.Params
                p.cols = (p.cols + step.first).coerceIn(1, ccGrid.columnCount); p.rows = (p.rows + step.second).coerceIn(1, CcGrid.MAX_ROWS)
                saveSpan(id, p.cols, p.rows); ccGrid.requestLayout(); true
            }
        }
        if (!selected) return
        fun pop(v: View) { v.scaleX = 0f; v.scaleY = 0f; v.animate().scaleX(1f).scaleY(1f).setDuration(MotionUi.duration(v, 180)).setInterpolator(MotionUi.STANDARD).start() }
        // × removes the control (it stays available under +).
        if (removable) cell.addView(ImageButton(activity).apply {
            setImageResource(R.drawable.ic_close); imageTintList = ColorStateList.valueOf(0xFF1D2027.toInt()); scaleType = ImageView.ScaleType.FIT_CENTER
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0xFFE3E2E9.toInt()) }; setPadding(dp(4), dp(4), dp(4), dp(4))
            contentDescription = "Remove $label"; elevation = dp(2).toFloat()
            setOnClickListener {
                saveOrder(ccGrid.order.filter { it != id })
                selectedId = null; layoutGrid()
            }
            pop(this)
        }, android.widget.FrameLayout.LayoutParams(dp(20), dp(20), Gravity.TOP or Gravity.END).apply { setMargins(0, dp(6), dp(6), 0) })
        // The resize handle in the bottom-right corner: drag it any way to set the size in cells.
        val handle = View(activity).apply {
            background = CornerArc(dp(16).toFloat(), dp(6).toFloat(), dp(3).toFloat(), cell) { isSingleCell(cell) }
            contentDescription = "Resize $label"
        }
        var sx = 0f; var sy = 0f; var sw = 0; var sh = 0
        handle.setOnTouchListener { v, e ->
            val p = cell.layoutParams as CcGrid.Params
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    v.parent?.requestDisallowInterceptTouchEvent(true)
                    sx = e.rawX; sy = e.rawY; sw = cell.width; sh = cell.height
                    ccGrid.stretchW = sw; ccGrid.stretchH = sh; ccGrid.stretching = cell
                    cell.translationZ = dp(6).toFloat()
                    v.animate().scaleX(1.2f).scaleY(1.2f).setDuration(120).start()
                }
                MotionEvent.ACTION_MOVE -> {
                    val gap = ccGrid.colPitch - ccGrid.cellWidth
                    val w = (sw + e.rawX - sx).toInt().coerceIn(ccGrid.cellWidth, ccGrid.spanWidth(ccGrid.columnCount))
                    val tallest = minOf(CcGrid.MAX_ROWS, ccGrid.pageRows)
                    val h = (sh + e.rawY - sy).toInt().coerceIn(ccGrid.spanHeight(1), ccGrid.spanHeight(tallest))
                    ccGrid.stretchW = w; ccGrid.stretchH = h
                    var c = ((w + gap).toFloat() / ccGrid.colPitch).roundToInt().coerceIn(1, ccGrid.columnCount)
                    var r = ((h + gap).toFloat() / ccGrid.rowPitch).roundToInt().coerceIn(1, tallest)
                    if (id == MEDIA_KEY && c < 2) c = 2
                    if (id.startsWith("@") && c == 1 && r == 1) { if ((w > h || tallest < 2) && ccGrid.columnCount > 1) c = 2 else r = 2 }
                    if (c != p.cols || r != p.rows) { p.cols = c; p.rows = r; cell.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK) }
                    ccGrid.requestLayout()
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    ccGrid.stretching = null; cell.translationZ = 0f
                    v.animate().scaleX(1f).scaleY(1f).setDuration(150).start()
                    saveSpan(id, p.cols, p.rows); ccGrid.requestLayout(); freezePages()
                }
            }
            true
        }
        cell.addView(handle, android.widget.FrameLayout.LayoutParams(dp(44), dp(44), Gravity.BOTTOM or Gravity.END))
        // Redraw the mark (circle or corner) as the control changes size.
        cell.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> handle.background?.invalidateSelf(); cell.findViewWithTag<View>(PILL_TAG)?.invalidateOutline() }
        pop(handle)
    }

    /**
     * Drag a control (edit mode) to a new place: hold it, it lifts and follows the finger, and the
     * others slide aside as it passes over them. Until the hold completes the touch belongs to the
     * scrolling panel.
     */
    @android.annotation.SuppressLint("ClickableViewAccessibility")
    private fun moveOnHold(cell: View, pill: View, id: String) {
        val slop = android.view.ViewConfiguration.get(activity).scaledTouchSlop
        var downX = 0f; var downY = 0f; var lastX = 0f; var lastY = 0f; var moving = false; var hovered: String? = null
        /** A control on another page that this one is over: they swap when you let go. */
        var swapWith: String? = null
        // Held at the left or right edge, the grid turns the page so a control can go to another page.
        var flipTo = 0
        val flip = object : Runnable {
            override fun run() {
                if (!moving || flipTo == 0) return
                val before = ccGrid.scrollX
                if (ccGrid.showPage(ccGrid.page + flipTo, animate = false)) {
                    ccGrid.floatX += ccGrid.scrollX - before; hovered = null
                    cell.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK); ccGrid.requestLayout()
                    handler.postDelayed(this, 900)
                }
            }
        }
        val lift = Runnable {
            moving = true; hovered = null
            pill.parent?.requestDisallowInterceptTouchEvent(true)
            // Drop the press highlight the tile picked up when the finger went down.
            val now = android.os.SystemClock.uptimeMillis()
            MotionEvent.obtain(now, now, MotionEvent.ACTION_CANCEL, 0f, 0f, 0).also { pill.onTouchEvent(it); it.recycle() }
            pill.isPressed = false
            cell.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
            ccGrid.floatX = cell.left.toFloat(); ccGrid.floatY = cell.top.toFloat(); ccGrid.floating = cell
            cell.translationZ = dp(8).toFloat()
            cell.animate().scaleX(1.05f).scaleY(1.05f).setDuration(MotionUi.duration(cell, 140)).start()
        }
        pill.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    moving = false; downX = e.rawX; downY = e.rawY; lastX = e.rawX; lastY = e.rawY
                    handler.postDelayed(lift, android.view.ViewConfiguration.getLongPressTimeout().toLong())
                }
                MotionEvent.ACTION_MOVE -> if (moving) {
                    ccGrid.floatX += e.rawX - lastX; ccGrid.floatY += e.rawY - lastY
                    lastX = e.rawX; lastY = e.rawY
                    val cx = (ccGrid.floatX + cell.width / 2f).toInt(); val cy = (ccGrid.floatY + cell.height / 2f).toInt()
                    // The control's edges count, not just the finger: whichever slot it covers most
                    // (at least a third of the smaller of the two) makes room for it.
                    val dragged = android.graphics.Rect(ccGrid.floatX.toInt(), ccGrid.floatY.toInt(), ccGrid.floatX.toInt() + cell.width, ccGrid.floatY.toInt() + cell.height)
                    val over = (0 until ccGrid.childCount).map(ccGrid::getChildAt).filter { it !== cell }.mapNotNull { other ->
                        val slot = ccGrid.slotOf(other) ?: return@mapNotNull null
                        val overlap = android.graphics.Rect()
                        if (!overlap.setIntersect(dragged, slot)) return@mapNotNull null
                        val share = overlap.width().toFloat() * overlap.height() / minOf(dragged.width() * dragged.height(), slot.width() * slot.height()).coerceAtLeast(1)
                        (other to share).takeIf { share >= .33f }
                    }.maxByOrNull { it.second }?.first
                    val overKey = (over?.layoutParams as? CcGrid.Params)?.key
                    val edge = dp(28); val onScreen = cx - ccGrid.scrollX
                    val wanted = when { onScreen > ccGrid.width - edge && ccGrid.page < ccGrid.pageCount - 1 -> 1; onScreen < edge && ccGrid.page > 0 -> -1; else -> 0 }
                    if (wanted != flipTo) { flipTo = wanted; handler.removeCallbacks(flip); if (wanted != 0) handler.postDelayed(flip, 650) }
                    // Past the last control: it goes to the end.
                    val here = ccGrid.pageAt(cx)
                    val mine = ccGrid.pageOf[id] ?: 0
                    swapWith = overKey?.takeIf { (ccGrid.pageOf[it] ?: 0) != mine }
                    if (overKey == null && ccGrid.isAfterEnd(cx, cy, cell) && (mine != here || ccGrid.order.lastOrNull() != id)) {
                        // Empty space after the last control of this page: it goes there.
                        ccGrid.order = ccGrid.order.filter { it != id } + id; ccGrid.pageOf[id] = here; hovered = null
                        cell.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK)
                    } else if (overKey == null) hovered = null
                    else if (overKey != hovered) {
                        hovered = overKey
                        val theirs = ccGrid.pageOf[overKey] ?: 0
                        val order = ccGrid.order.toMutableList(); val from = order.indexOf(id); val to = order.indexOf(overKey)
                        // On another page the two swap when you let go (passing over a control does nothing).
                        if (from >= 0 && to >= 0 && theirs == mine) {
                            order.removeAt(from); order.add(to, id)
                            ccGrid.order = order; cell.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK)
                        }
                    }
                    ccGrid.requestLayout()
                } else if (kotlin.math.hypot(e.rawX - downX, e.rawY - downY) > slop) handler.removeCallbacks(lift)
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    handler.removeCallbacks(lift); handler.removeCallbacks(flip); flipTo = 0
                    if (moving) {
                        moving = false
                        swapWith?.let { other ->
                            // Dropped on a control from another page: they trade places, nothing else moves.
                            val order = ccGrid.order.toMutableList(); val from = order.indexOf(id); val to = order.indexOf(other)
                            if (from >= 0 && to >= 0) {
                                order[from] = other; order[to] = id
                                val mine = ccGrid.pageOf[id] ?: 0
                                ccGrid.pageOf[id] = ccGrid.pageOf[other] ?: 0; ccGrid.pageOf[other] = mine
                                ccGrid.order = order; cell.performHapticFeedback(android.view.HapticFeedbackConstants.CONFIRM)
                            }
                        }
                        swapWith = null
                        ccGrid.floating = null; cell.translationZ = 0f
                        cell.animate().scaleX(1f).scaleY(1f).setDuration(MotionUi.duration(cell, 160)).start()
                        saveOrder(ccGrid.order); ccGrid.requestLayout(); freezePages()
                        return@setOnTouchListener true
                    }
                }
            }
            moving
        }
    }

    /** One column by one row: drawn as a circle. */
    private fun isSingleCell(cell: View?) = (cell?.layoutParams as? CcGrid.Params)?.let { it.cols == 1 && it.rows == 1 } == true

    private fun syncHeader() {
        if (!::editButton.isInitialized) return
        editButton.visibility = if (editing) View.GONE else View.VISIBLE
        addButton.visibility = if (editing) View.VISIBLE else View.GONE
        doneButton.visibility = if (editing) View.VISIBLE else View.GONE
        expandButton.visibility = if (editing || wideLayout) View.GONE else View.VISIBLE
        addButton.visibility = View.GONE; doneButton.visibility = View.GONE
    }

    private fun toggleEditing() {
        if (!expanded) applyExpanded(true)
        editing = !editing; selectedId = null; closeSheet()
        editBar.removeAllViews()
        if (editing) editBar.addView(TextView(activity).apply {
            text = "Tap a control to resize or remove it. Hold it to move; hold it at the left or right edge to change page." +
                if (wideLayout) " Drag the bar between the controls and notifications to share the screen." else ""
            textSize = 12.5f; setTextColor(MUTED_TEXT)
        }, LinearLayout.LayoutParams(-1, -2).apply { marginStart = dp(6) })
        transition()
        editBar.visibility = if (editing) View.VISIBLE else View.GONE
        syncHeader()
        layoutGrid()
        if (editing) freezePages()
        onEditingChanged?.invoke(editing)
    }

    // --- long-press options, inside the panel ---------------------------------------------
    private fun closeSheet() {
        if (sheet.visibility != View.VISIBLE) return
        transition(); sheet.visibility = View.GONE; sheet.removeAllViews(); sheetFor = null
    }
    private fun showSheet(tile: Tile) {
        if (tile.id != "flashlight" && tile.id != "wifi" && tile.id != "bluetooth" && tile.id != "settings" && tile.id != "caffeine") {
            tile.longPress?.let { it(); return }
            tile.settings?.let(::launch); return
        }
        transition()
        sheet.removeAllViews(); sheetFor = tile.id
        val card = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(8), dp(8), dp(14))
            background = GradientDrawable().apply { setColor(SURFACE_HIGH); cornerRadius = dp(CORNER).toFloat() }
        }
        val head = LinearLayout(activity).apply { gravity = Gravity.CENTER_VERTICAL }
        head.addView(ImageView(activity).apply { setImageResource(tile.icon()); imageTintList = ColorStateList.valueOf(-1) }, LinearLayout.LayoutParams(dp(22), dp(22)))
        head.addView(TextView(activity).apply { text = tile.label; textSize = 16f; setTextColor(-1); setPadding(dp(10), 0, 0, 0)
            typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL) }, LinearLayout.LayoutParams(0, -2, 1f))
        head.addView(headerButton(R.drawable.ic_close, "Close options") { closeSheet() })
        card.addView(head)
        fun section(text: String) = card.addView(TextView(activity).apply { this.text = text; textSize = 12f; setTextColor(0xffc4c6d0.toInt()); setPadding(dp(2), dp(10), 0, dp(6)) })
        fun action(label: String, run: () -> Unit) = card.addView(MaterialUi.tonal(activity, label) { run() }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
        when (tile.id) {
            "flashlight" -> torchOptions(card, ::section)
            "wifi" -> { action("Networks") { closeSheet(); quick.openSection("Wi-Fi"); refresh() }
                if (activity.checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED)
                    action("Show the network's name") { androidx.core.app.ActivityCompat.requestPermissions(activity, arrayOf(android.Manifest.permission.ACCESS_FINE_LOCATION), 77) }
                action("Wi-Fi settings") { launch(Intent(Settings.ACTION_WIFI_SETTINGS)) } }
            "bluetooth" -> { action("Devices") { closeSheet(); quick.openSection("Bluetooth"); refresh() }
                if (Build.VERSION.SDK_INT >= 31 && activity.checkSelfPermission(android.Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED)
                    action("Show connected devices") { androidx.core.app.ActivityCompat.requestPermissions(activity, arrayOf(android.Manifest.permission.BLUETOOTH_CONNECT), 78) }
                action("Bluetooth settings") { launch(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)) } }
            "settings" -> action("Android settings") { launch(Intent(Settings.ACTION_SETTINGS)) }
            "caffeine" -> {
                section(if (HomeControlsService.awake) awakeDetail() else "Keep the screen on for")
                // Equal choices in rows of three, like the rest of the panel.
                AWAKE_CHOICES.chunked(3).forEach { row ->
                    val line = LinearLayout(activity)
                    row.forEachIndexed { i, minutes ->
                        line.addView(MaterialUi.tonal(activity, if (minutes == 0) "Until off" else awakeLabel(minutes)) { keepAwake(minutes); closeSheet(); refresh() },
                            LinearLayout.LayoutParams(0, -2, 1f).apply { if (i > 0) marginStart = dp(8) })
                    }
                    repeat(3 - row.size) { line.addView(View(activity), LinearLayout.LayoutParams(0, 0, 1f).apply { marginStart = dp(8) }) }
                    card.addView(line, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
                }
                if (HomeControlsService.awake) action("Turn off") { HomeControlsService.setKeepAwake(false); closeSheet(); refresh() }
            }
        }
        sheet.addView(card, LinearLayout.LayoutParams(-1, -2))
        sheet.visibility = View.VISIBLE
    }

    /** Flashlight extras: brightness (where the phone allows), SOS, a message in Morse code, the screen light. */
    private fun torchOptions(card: LinearLayout, section: (String) -> Unit) {
        val id = torchId ?: return
        val again = { showSheet(allTiles.first { it.id == "flashlight" }) }
        val max = TorchTools.maxLevel(camera, id)
        if (max > 1 && Build.VERSION.SDK_INT >= 33) {
            section("Brightness")
            card.addView(com.google.android.material.slider.Slider(MaterialUi.themed(activity)).apply {
                valueFrom = 1f; valueTo = max.toFloat(); stepSize = 1f
                value = prefs.getInt("torch_level", max).coerceIn(1, max).toFloat()
                addOnChangeListener { _, v, fromUser ->
                    if (!fromUser) return@addOnChangeListener
                    TorchTools.stopSos()
                    runCatching { camera?.turnOnTorchWithStrengthLevel(id, v.toInt()) }
                    prefs.edit().putInt("torch_level", v.toInt()).apply(); refresh()
                }
            })
        }
        section("Signal")
        val row = LinearLayout(activity)
        row.addView(MaterialUi.tonal(activity, if (TorchTools.sosRunning) "Stop" else "SOS") {
            if (TorchTools.sosRunning) TorchTools.stopSos(camera, id) else TorchTools.startSos(camera, id); refresh(); again()
        }, LinearLayout.LayoutParams(0, -2, 1f))
        row.addView(MaterialUi.tonal(activity, "Screen light") {
            closePanel(); activity.startActivity(Intent(activity, ScreenLightActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(8) })
        card.addView(row)
        section("Message in Morse code")
        val input = android.widget.EditText(activity).apply {
            hint = "Type a message"; setText(prefs.getString("morse_text", "")); isSingleLine = true; textSize = 15f
            setTextColor(-1); setHintTextColor(0x99FFFFFF.toInt()); filters = arrayOf(android.text.InputFilter.LengthFilter(80))
        }
        card.addView(input, LinearLayout.LayoutParams(-1, -2))
        fun send(onScreen: Boolean) {
            val text = input.text.toString().trim()
            if (TorchTools.morse(text).isEmpty()) { input.error = "Use letters, numbers or . , ? ! / @"; return }
            prefs.edit().putString("morse_text", text).apply()
            if (onScreen) { closePanel(); activity.startActivity(Intent(activity, ScreenLightActivity::class.java).putExtra(ScreenLightActivity.EXTRA_MORSE, text).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            else { TorchTools.startMorse(camera, id, text); refresh(); again() }
        }
        val flash = LinearLayout(activity)
        flash.addView(MaterialUi.tonal(activity, "Flash with torch") { send(false) }, LinearLayout.LayoutParams(0, -2, 1f))
        flash.addView(MaterialUi.tonal(activity, "Flash on screen") { send(true) }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(8) })
        card.addView(flash, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })
    }

    /** The connected network's name (Android hides it without location access), or the radio's state. */
    @Suppress("DEPRECATION")
    private fun wifiDetail(): String {
        val w = wifi ?: return "Off"
        if (!w.isWifiEnabled) return "Off"
        val connectivity = activity.getSystemService(android.net.ConnectivityManager::class.java)
        val connected = runCatching { connectivity?.allNetworks?.any { connectivity.getNetworkCapabilities(it)?.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI) == true } == true }.getOrDefault(false)
        if (!connected) return "Not connected"
        val ssid = runCatching { w.connectionInfo?.ssid }.getOrNull()?.trim('"')
        return ssid?.takeIf { it.isNotBlank() && it != "<unknown ssid>" } ?: "Connected"
    }
    /** Connected device names (needs the nearby devices permission on Android 12+), or On/Off. */
    @android.annotation.SuppressLint("MissingPermission")
    private fun bluetoothDetail(): String {
        val adapter = bluetooth ?: return "Off"
        if (!runCatching { adapter.isEnabled }.getOrDefault(false)) return "Off"
        if (Build.VERSION.SDK_INT >= 31 && activity.checkSelfPermission(android.Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) return "On"
        val names = runCatching {
            adapter.bondedDevices.filter { d -> runCatching { d.javaClass.getMethod("isConnected").invoke(d) as Boolean }.getOrDefault(false) }.map { it.name ?: it.address }
        }.getOrDefault(emptyList())
        return when (names.size) { 0 -> "Not connected"; 1 -> names[0]; else -> "${names[0]} +${names.size - 1}" }
    }

    private fun applyExpanded(open: Boolean) {
        val wasEditing = editing
        if (!open) { sheet.visibility = View.GONE; sheet.removeAllViews(); sheetFor = null; editing = false; selectedId = null; editBar.visibility = View.GONE; syncHeader() }
        expanded = open
        expandButton.animate().rotation(if (open) 180f else 0f).setDuration(MotionUi.duration(expandButton, 200)).setInterpolator(MotionUi.STANDARD).start()
        // The controls glide between the folded rows and the full grid.
        folding = true; layoutGrid(); handler.postDelayed({ folding = false; ccGrid.animateChanges = editing }, 400)
        if (wasEditing && !editing) onEditingChanged?.invoke(false)
        onExpandedChanged?.invoke(open)
    }

    /** Now playing: artwork, title, artist and app, with previous, play/pause and next. */
    private fun buildMedia() {
        mediaCard.apply {
            visibility = View.GONE
            background = GradientDrawable().apply { setColor(SURFACE_HIGH); cornerRadius = dp(CORNER).toFloat() }
            isClickable = true
            setOnClickListener { media?.sessionActivity?.let { runCatching { it.send(); closePanel() } } }
        }
        mediaArt.apply { scaleType = ImageView.ScaleType.CENTER_CROP; clipToOutline = true; outlineProvider = RoundOutline(dp(12).toFloat()) }
        mediaTitle.apply { textSize = 14f; setTextColor(-1); maxLines = 2; ellipsize = TextUtils.TruncateAt.END; includeFontPadding = false
            typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL) }
        mediaArtist.apply { textSize = 12f; setTextColor(MUTED_TEXT); maxLines = 1; ellipsize = TextUtils.TruncateAt.END; includeFontPadding = false }
        fun control(icon: Int, label: String, action: () -> Unit) = ArtworkUi.plainIcon(activity, icon, label) { action() }.also {
            it.setPadding(dp(10), dp(10), dp(10), dp(10)); mediaButtons += it
        }
        val previous = control(R.drawable.ic_cc_previous, "Previous") { media?.transportControls?.skipToPrevious() }
        playButton = control(R.drawable.ic_cc_play, "Play or pause") {
            val controller = media
            when {
                controller == null || !mediaActive() -> playAnything()
                controller.playbackState?.state == PlaybackState.STATE_PLAYING -> controller.transportControls.pause()
                else -> controller.transportControls.play()
            }
        }.apply {
            // Play/pause is the main action: a filled circle, as in Android's media player.
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(ACCENT) }
            imageTintList = ColorStateList.valueOf(ON_ACCENT)
        }
        val next = control(R.drawable.ic_cc_next, "Next") { media?.transportControls?.skipToNext() }
        mediaCard.setParts(previous, playButton!!, next)
    }
    private fun mediaActive(): Boolean {
        val state = media?.playbackState?.state
        return media?.metadata != null && state != null && state != PlaybackState.STATE_NONE && state != PlaybackState.STATE_STOPPED
    }
    /**
     * Nothing playing: ask Android to resume the last player (the media Play key), and if no
     * player answers, open the default music app.
     */
    private fun playAnything() {
        val audio = audio ?: return
        val now = android.os.SystemClock.uptimeMillis()
        listOf(android.view.KeyEvent.ACTION_DOWN, android.view.KeyEvent.ACTION_UP).forEach { action ->
            runCatching { audio.dispatchMediaKeyEvent(android.view.KeyEvent(now, now, action, android.view.KeyEvent.KEYCODE_MEDIA_PLAY, 0)) }
        }
        handler.postDelayed({
            if (!attached || media?.playbackState?.state == PlaybackState.STATE_PLAYING) return@postDelayed
            val music = Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_MUSIC)
            if (music.resolveActivity(activity.packageManager) != null) launch(music)
            else Toast.makeText(activity, "No music app found", Toast.LENGTH_SHORT).show()
        }, 1200)
    }
    private fun styleMedia() = renderMedia()

    /**
     * The player, laid out for whatever room it has: one row (artwork, title, controls) when
     * short, and artwork and title over a row of controls when tall. Narrow players drop the
     * previous and next buttons, then the text, before anything gets squeezed.
     */
    private inner class MediaBody : android.view.ViewGroup(activity) {
        private var prev: View? = null; private var play: View? = null; private var next: View? = null
        private var large = false; private var showSkip = true; private var showText = true
        private var art = 0
        init { addView(mediaArt); addView(mediaTitle); addView(mediaArtist) }
        fun setParts(previous: View, playPause: View, nextButton: View) {
            prev = previous; play = playPause; next = nextButton
            addView(previous); addView(playPause); addView(nextButton)
        }
        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val w = MeasureSpec.getSize(widthMeasureSpec)
            val h = if (MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.EXACTLY) MeasureSpec.getSize(heightMeasureSpec) else dp(72)
            val pad = dp(12); val btn = dp(40)
            large = h >= dp(130) && w >= dp(180)
            art = if (large) minOf(h - pad * 2 - btn - dp(12), (w * .42f).toInt(), dp(132)) else minOf(h - pad * 2, dp(56))
            art = art.coerceAtLeast(dp(32))
            val buttons = { skip: Boolean -> if (skip) btn * 3 + dp(4) else btn }
            showSkip = if (large) w >= btn * 3 + pad * 2 else w - pad * 2 - art - dp(10) - buttons(true) >= dp(72)
            val textW = if (large) w - pad * 3 - art else w - pad * 2 - art - dp(10) - buttons(showSkip) - dp(6)
            showText = textW >= dp(56)
            mediaTitle.maxLines = if (large) 3 else 1
            val exact = { size: Int -> MeasureSpec.makeMeasureSpec(size, MeasureSpec.EXACTLY) }
            mediaArt.measure(exact(art), exact(art))
            val tw = MeasureSpec.makeMeasureSpec(textW.coerceAtLeast(0), MeasureSpec.AT_MOST); val free = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
            mediaTitle.measure(tw, free); mediaArtist.measure(tw, free)
            listOfNotNull(prev, play, next).forEach { it.measure(exact(btn), exact(btn)) }
            setMeasuredDimension(w, h)
        }
        override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
            val w = r - l; val h = b - t; val pad = dp(12); val btn = dp(40)
            fun place(v: View?, x: Int, y: Int) { v?.layout(x, y, x + v.measuredWidth, y + v.measuredHeight) }
            fun hide(v: View?) { v?.layout(0, 0, 0, 0) }
            if (!showSkip) { hide(prev); hide(next) }
            if (!showText) { hide(mediaTitle); hide(mediaArtist) }
            if (large) {
                place(mediaArt, pad, pad)
                val tx = pad * 2 + art
                if (showText) { place(mediaTitle, tx, pad + dp(2)); place(mediaArtist, tx, pad + dp(6) + mediaTitle.measuredHeight) }
                // Controls along the bottom, centred.
                val row = if (showSkip) btn * 3 + dp(8) else btn
                var x = (w - row) / 2; val y = h - pad - btn
                if (showSkip) { place(prev, x, y); x += btn + dp(4) }
                place(play, x, y); x += btn + dp(4)
                if (showSkip) place(next, x, y)
            } else {
                place(mediaArt, pad, (h - art) / 2)
                var x = w - pad
                if (showSkip) { x -= btn; place(next, x, (h - btn) / 2); x -= dp(2) }
                x -= btn; place(play, x, (h - btn) / 2)
                if (showSkip) { x -= btn + dp(2); place(prev, x, (h - btn) / 2) }
                if (showText) {
                    val tx = pad + art + dp(10); val th = mediaTitle.measuredHeight + mediaArtist.measuredHeight + dp(2)
                    place(mediaTitle, tx, (h - th) / 2); place(mediaArtist, tx, (h - th) / 2 + mediaTitle.measuredHeight + dp(2))
                }
            }
        }
    }

    private class RoundOutline(val radius: Float) : android.view.ViewOutlineProvider() {
        override fun getOutline(view: View, outline: android.graphics.Outline) = outline.setRoundRect(0, 0, view.width, view.height, radius)
    }

    // --- edit ------------------------------------------------------------------------------
    /** Choose which controls appear and their order; the first five fill the collapsed row. */
    private fun edit() {
        val order = (chosen().map { it.id } + allTiles.map { it.id }).distinct().toMutableList()
        val known = (allTiles + chosen()).associateBy { it.id }.toMutableMap()
        val enabled = chosen().map { it.id }.toMutableSet()
        val list = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(4), dp(8), dp(4)) }
        fun render() {
            list.removeAllViews()
            order.forEachIndexed { index, id ->
                val tile = known[id] ?: return@forEachIndexed
                val row = LinearLayout(activity).apply { gravity = Gravity.CENTER_VERTICAL; minimumHeight = dp(48) }
                row.addView(ImageView(activity).apply {
                    val art = tile.artwork?.invoke()
                    if (art != null) setImageDrawable(art) else { setImageResource(tile.icon()); imageTintList = ColorStateList.valueOf(-1) }
                }, LinearLayout.LayoutParams(dp(24), dp(24)))
                row.addView(CheckBox(activity).apply {
                    text = tile.label; isChecked = id in enabled; setTextColor(-1); textSize = 15f
                    buttonTintList = ColorStateList.valueOf(ACCENT)
                    setOnCheckedChangeListener { _, on -> if (on) enabled += id else enabled -= id }
                }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(12) })
                fun move(delta: Int, icon: Float, label: String) = ImageButton(activity).apply {
                    setImageResource(R.drawable.ic_expand_more); rotation = icon; background = null
                    imageTintList = ColorStateList.valueOf(-1); contentDescription = "$label ${tile.label}"
                    val target = index + delta
                    isEnabled = target in order.indices; alpha = if (isEnabled) 1f else .3f
                    setOnClickListener { order.removeAt(index); order.add(target, id); MotionUi.expand(list); render() }
                }
                row.addView(move(-1, 180f, "Move up"), LinearLayout.LayoutParams(dp(40), dp(40)))
                row.addView(move(1, 0f, "Move down"), LinearLayout.LayoutParams(dp(40), dp(40)))
                list.addView(row)
            }
        }
        render()
        val container = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        container.addView(TextView(activity).apply {
            text = "+  Add an app action"; textSize = 15f; setTextColor(ACCENT); setPadding(dp(20), dp(12), dp(16), dp(12))
            isClickable = true; isFocusable = true
            setOnClickListener {
                pickAction { tile -> known[tile.id] = tile; order.add(0, tile.id); enabled += tile.id; MotionUi.expand(list); render() }
            }
        })
        container.addView(list)
        MaterialAlertDialogBuilder(activity)
            .setTitle("Edit controls")
            .setMessage(if (wideLayout) "Controls for the full-screen panel, in order." else "Controls for the side panel, in order. The first ones show when it is folded.")
            .setView(object : ScrollView(activity) {
                // Keep the dialog's buttons on screen in landscape: the list scrolls instead.
                override fun onMeasure(widthSpec: Int, heightSpec: Int) {
                    val cap = (activity.resources.displayMetrics.heightPixels * .45f).toInt()
                    super.onMeasure(widthSpec, View.MeasureSpec.makeMeasureSpec(cap, View.MeasureSpec.AT_MOST))
                }
            }.apply { addView(container) })
            .setNegativeButton("Cancel", null)
            .setNeutralButton("Reset") { _, _ ->
                // Back to the default controls, order and sizes for this panel.
                val edit = prefs.edit().remove(tilesKey).remove(layoutKey).remove(pagesKey)
                if (wideLayout) edit.putString(tilesKey, defaultOrder.joinToString(","))
                prefs.all.keys.filter { it.startsWith("cc_span$mode:") || (!wideLayout && it.startsWith("cc_size:")) }.forEach { edit.remove(it) }
                edit.apply(); layoutGrid()
            }
            .setPositiveButton("Done") { _, _ ->
                // The chosen order wins; the sliders keep their places among the controls.
                val chosenIds = order.filter { it in enabled }
                val previous = gridOrder(chosen())
                val arranged = chosenIds.toMutableList()
                previous.withIndex().filter { it.value.startsWith("@") }.forEach { (i, key) -> arranged.add(i.coerceAtMost(arranged.size), key) }
                prefs.edit().putString(tilesKey, chosenIds.joinToString(",")).putString(layoutKey, arranged.joinToString(",")).apply()
                transition(); layoutGrid()
            }.show()
    }

    /** Every quick action offered by installed apps (AniHome must be the default launcher). */
    private fun pickAction(done: (Tile) -> Unit) {
        val apps = activity.getSystemService(android.content.pm.LauncherApps::class.java)
        if (apps == null || !runCatching { apps.hasShortcutHostPermission() }.getOrDefault(false)) {
            Toast.makeText(activity, "Set AniHome as your Home app to use app actions", Toast.LENGTH_LONG).show(); return
        }
        val pm = activity.packageManager
        val actions = runCatching {
            apps.getShortcuts(android.content.pm.LauncherApps.ShortcutQuery().setQueryFlags(
                android.content.pm.LauncherApps.ShortcutQuery.FLAG_MATCH_DYNAMIC or android.content.pm.LauncherApps.ShortcutQuery.FLAG_MATCH_MANIFEST),
                android.os.Process.myUserHandle()).orEmpty()
        }.getOrDefault(emptyList()).filter { it.isEnabled && it.`package` != activity.packageName }
            .sortedWith(compareBy({ runCatching { pm.getApplicationLabel(pm.getApplicationInfo(it.`package`, 0)).toString() }.getOrDefault(it.`package`) }, { it.rank }))
        if (actions.isEmpty()) { Toast.makeText(activity, "No app actions available", Toast.LENGTH_SHORT).show(); return }
        val names = actions.map { info ->
            val app = runCatching { pm.getApplicationLabel(pm.getApplicationInfo(info.`package`, 0)).toString() }.getOrDefault(info.`package`)
            "$app — ${info.shortLabel ?: info.longLabel}"
        }
        MaterialAlertDialogBuilder(activity).setTitle("Add an app action")
            .setItems(names.toTypedArray()) { _, which -> actionTile("action:${actions[which].`package`}|${actions[which].id}")?.let(done) }
            .setNegativeButton("Cancel", null).show()
    }

    /** Full screen: the player goes in the controls column, between the controls and the sliders. */
    fun placePlayer(player: View) {
        (player.parent as? android.view.ViewGroup)?.removeView(player)
        view.addView(player, view.indexOfChild(sliders), LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })
    }

    // --- dock shortcuts ------------------------------------------------------------------
    /** Called after every state refresh (the dock redraws its shortcuts). */
    var onRefresh: (() -> Unit)? = null
    /** A control as the dock shows it. */
    class Shortcut(val id: String, val label: String, val icon: Int, val artwork: android.graphics.drawable.Drawable?, val on: Boolean, val detail: String?)
    /** Every control that can go in the dock, in the panel's order. */
    fun shortcutChoices(): List<Pair<String, String>> = allTiles.map { it.id to it.label }
    fun shortcut(id: String): Shortcut? {
        val tile = allTiles.firstOrNull { it.id == id } ?: return null
        val on = !tile.momentary && runCatching { tile.state() }.getOrDefault(false)
        return Shortcut(id, tile.label, tile.icon(), tile.artwork?.invoke(), on, runCatching { tile.detail?.invoke() }.getOrNull())
    }
    /**
     * A dock shortcut was tapped. Wi-Fi and Bluetooth switch their radio straight away (the panel
     * opens their lists instead); everything else does what its control does in the panel.
     */
    fun tapShortcut(id: String) {
        val tile = allTiles.firstOrNull { it.id == id } ?: return
        when (id) {
            "wifi" -> radio("wifi_power", runCatching { wifi?.isWifiEnabled == true }.getOrDefault(false), Intent(Settings.ACTION_WIFI_SETTINGS))
            "bluetooth" -> radio("bt_power", runCatching { bluetooth?.isEnabled == true }.getOrDefault(false), Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
            else -> tile.tap()
        }
        handler.postDelayed(::refresh, 350)
    }
    private fun radio(id: String, on: Boolean, fallback: Intent) {
        if (!quick.privilegedReady) { launch(fallback); return }
        quick.systemToggle(id, !on) { result -> if (result.isNotEmpty()) launch(fallback); handler.postDelayed(::refresh, 500) }
    }
    /** Opens a control's own Android settings (dock long-press). */
    fun openShortcutSettings(id: String) { allTiles.firstOrNull { it.id == id }?.settings?.let(::launch) }

    // --- actions -------------------------------------------------------------------------
    private fun launch(intent: Intent) {
        runCatching { activity.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); closePanel() }
            .onFailure { Toast.makeText(activity, "That setting is not available on this device", Toast.LENGTH_SHORT).show() }
    }
    private fun setTorch(on: Boolean) {
        val id = torchId ?: return
        runCatching { camera?.setTorchMode(id, on) }.onFailure { Toast.makeText(activity, "The flashlight is in use by another app", Toast.LENGTH_SHORT).show() }
    }
    private fun setDoNotDisturb(on: Boolean) {
        if (HomeNotifications.requestDoNotDisturb(on)) return
        if (notifications?.isNotificationPolicyAccessGranted == true) {
            notifications.setInterruptionFilter(if (on) NotificationManager.INTERRUPTION_FILTER_PRIORITY else NotificationManager.INTERRUPTION_FILTER_ALL)
        } else launch(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
    }
    /**
     * Shell toggles can be accepted yet ignored (dark theme on Android 10, battery saver while
     * charging). Verify the outcome and hand over to Android's own setting instead of failing silently.
     */
    private fun privileged(id: String, on: Boolean, fallback: Intent, state: () -> Boolean) {
        if (!quick.privilegedReady) {
            val gate = app.anihome.launcher.controls.ShizukuGate
            if (gate.ready(activity)) {
                // Shizuku is fine, the helper just isn't bound yet: connect and retry once.
                quick.connectPrivileged()
                handler.postDelayed({ if (attached) { if (quick.privilegedReady) privileged(id, on, fallback, state) else launch(fallback) } }, 900)
                return
            }
            // No Shizuku: open Android's own setting, with at most a small daily hint.
            gate.hint(activity, "This control")
            launch(fallback); return
        }
        quick.systemToggle(id, on) { result ->
            if (!attached) return@systemToggle
            if (result.isNotEmpty()) { Toast.makeText(activity, result, Toast.LENGTH_SHORT).show(); launch(fallback); return@systemToggle }
            handler.postDelayed({
                if (!attached) return@postDelayed
                if (runCatching(state).getOrDefault(on) != on) {
                    if (id == "dark") {
                        prefs.edit().putBoolean("dark_locked", true).apply()
                        Toast.makeText(activity, "This device only lets its own Settings change dark theme, so the control is hidden.", Toast.LENGTH_LONG).show()
                        layoutGrid(); return@postDelayed
                    }
                    val charging = isCharging()
                    Toast.makeText(activity, if (id == "battery_saver" && charging) "Battery saver can't turn on while charging"
                        else "Android didn't apply this here; opening the setting", Toast.LENGTH_SHORT).show()
                    if (id != "battery_saver" || !charging) launch(fallback)
                }
                refresh()
            }, 700)
        }
    }
    /** Airplane on remembers Wi-Fi/Bluetooth; airplane off puts each back the way it was. */
    private fun toggleAirplane() {
        val turningOn = !isAirplane()
        if (turningOn) prefs.edit()
            .putBoolean("airplane_wifi", runCatching { wifi?.isWifiEnabled == true }.getOrDefault(false))
            .putBoolean("airplane_bt", runCatching { bluetooth?.isEnabled == true }.getOrDefault(false)).apply()
        privileged("airplane", turningOn, Intent(Settings.ACTION_AIRPLANE_MODE_SETTINGS), ::isAirplane)
        if (!turningOn && prefs.contains("airplane_wifi")) handler.postDelayed({
            val wantWifi = prefs.getBoolean("airplane_wifi", false); val wantBt = prefs.getBoolean("airplane_bt", false)
            if (runCatching { wifi?.isWifiEnabled }.getOrNull() != wantWifi) quick.systemToggle("wifi_power", wantWifi) { refresh() }
            if (runCatching { bluetooth?.isEnabled }.getOrNull() != wantBt) quick.systemToggle("bt_power", wantBt) { refresh() }
            prefs.edit().remove("airplane_wifi").remove("airplane_bt").apply()
        }, 1500)
    }
    private fun isCharging(): Boolean = activity.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        ?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0)?.let { it != 0 } == true
    private fun globalAction(action: Int, delay: Long) {
        if (!app.anihome.launcher.controls.ControlsAccess.ensure(activity, "This control", quick::grantSecureSettings)) return
        closePanel()
        // Let the sheet leave the screen first so it is not part of the screenshot.
        handler.postDelayed({ HomeControlsService.perform(action) }, delay)
    }
    private fun setBrightness(progress: Int) {
        if (!Settings.System.canWrite(activity)) return
        val resolver = activity.contentResolver
        runCatching {
            Settings.System.putInt(resolver, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
            // Perceptual curve: equal slider steps feel like equal brightness steps.
            val value = ((progress / 100f) * (progress / 100f) * 254f).roundToInt() + 1
            Settings.System.putInt(resolver, Settings.System.SCREEN_BRIGHTNESS, value.coerceIn(1, 255))
        }
    }

    // --- live state ------------------------------------------------------------------------
    fun refresh() {
        if (!attached) return
        val section = quick.section
        tileViews.forEach { tv ->
            val tile = tv.tile; val button = tv.button
            val on = !tile.momentary && runCatching { tile.state() }.getOrDefault(false)
            val open = (tile.id == "wifi" && section == "Wi-Fi") || (tile.id == "bluetooth" && section == "Bluetooth")
            val art = tile.artwork?.invoke()
            if (art != null) button.setImageDrawable(art) else button.setImageResource(tile.icon())
            // A round button: accent when on, glass when off; outlined while its list is open below.
            button.background = android.graphics.drawable.RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), GradientDrawable().apply {
                shape = GradientDrawable.OVAL; setColor(if (on) ACCENT else SURFACE_HIGH); if (open) setStroke(dp(2), -1)
            }, null)
            button.scaleType = ImageView.ScaleType.FIT_CENTER
            button.imageTintList = if (tile.artwork != null) null else ColorStateList.valueOf(if (on) ON_ACCENT else -1)
            val second = runCatching { tile.detail?.invoke() }.getOrNull() ?: if (tile.momentary) null else if (on) "On" else "Off"
            tv.detail?.text = second.orEmpty(); tv.detail?.visibility = if (second.isNullOrEmpty()) View.GONE else View.VISIBLE
            tv.detail?.setTextColor(if (on) (ON_ACCENT and 0x00FFFFFF) or 0xCC000000.toInt() else MUTED_TEXT)
            button.contentDescription = listOfNotNull(tile.label, if (tile.momentary) null else if (on) "on" else "off", second?.takeIf { it != "On" && it != "Off" }).joinToString(", ")
        }
        val level = runCatching { Settings.System.getInt(activity.contentResolver, Settings.System.SCREEN_BRIGHTNESS) }.getOrDefault(128)
        if (!brightnessPill.isPressed) brightnessPill.value = (sqrt(((level - 1).coerceAtLeast(0)) / 254f) * 100).roundToInt()
        if (!volumePill.isPressed) volumePill.value = audio?.getStreamVolume(AudioManager.STREAM_MUSIC) ?: 0
        val batteryState = activity.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val percent = batteryState?.let { (it.getIntExtra(BatteryManager.EXTRA_LEVEL, 0) * 100) / it.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1) }
        battery.text = if (percent == null) "" else "$percent%" + if (isCharging()) " · Charging" else ""
        renderMedia()
        onRefresh?.invoke()
    }

    private fun renderMedia() {
        val controller = media
        val metadata = controller?.metadata
        val state = controller?.playbackState?.state
        val active = controller != null && metadata != null && state != null && state != PlaybackState.STATE_NONE && state != PlaybackState.STATE_STOPPED
        // Full screen keeps the player in place (it has the room); the side panel shows it only while something plays.
        val idle = false
        // The player now lives with the notifications (a compact media card); this one stays hidden.
        if (mediaCard.parent === view) { mediaCard.visibility = View.GONE; return }
        if (mediaCard.parent !== view) {
            // A grid control: always there in full screen.
        } else if (!PanelStyle.media(activity) || (!active && !idle)) { if (mediaCard.visibility != View.GONE) { transition(); mediaCard.visibility = View.GONE }; return }
        if (mediaCard.visibility != View.VISIBLE) { transition(); mediaCard.visibility = View.VISIBLE }
        // With nothing playing, Play still works (it resumes your music or opens your music app).
        mediaButtons.forEach { it.isEnabled = active || it === playButton; it.alpha = if (active || it === playButton) 1f else .4f }
        mediaCard.isClickable = active
        if (!active) {
            mediaTitle.text = "Not playing"; mediaArtist.text = if (HomeNotifications.enabled(activity)) "Tap play for your music" else "Allow notification access to control media"
            mediaArt.setImageResource(R.drawable.ic_cc_music); mediaArt.scaleType = ImageView.ScaleType.CENTER
            mediaArt.background = GradientDrawable().apply { setColor(0x1AFFFFFF); cornerRadius = dp(12).toFloat() }
            playButton?.setImageResource(R.drawable.ic_cc_play); return
        }
        mediaArt.scaleType = ImageView.ScaleType.CENTER_CROP; mediaArt.background = null
        mediaTitle.text = metadata!!.getString(MediaMetadata.METADATA_KEY_TITLE) ?: metadata.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE) ?: "Now playing"
        val artist = metadata.getString(MediaMetadata.METADATA_KEY_ARTIST) ?: metadata.getString(MediaMetadata.METADATA_KEY_ALBUM)
        val appLabel = runCatching { activity.packageManager.getApplicationLabel(activity.packageManager.getApplicationInfo(controller!!.packageName, 0)).toString() }.getOrNull()
        mediaArtist.text = listOfNotNull(artist, appLabel).distinct().joinToString(" · ")
        val art = metadata.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART) ?: metadata.getBitmap(MediaMetadata.METADATA_KEY_ART)
        if (art != null) mediaArt.setImageBitmap(art) else {
            val icon = app.anihome.launcher.data.IconCache.cachedAppIcon(controller!!.packageName, null)
            if (icon != null) mediaArt.setImageBitmap(icon) else mediaArt.setImageResource(R.drawable.ic_cc_music)
        }
        playButton?.setImageResource(if (state == PlaybackState.STATE_PLAYING) R.drawable.ic_cc_pause else R.drawable.ic_cc_play)
    }

    private val mediaCallback = object : MediaController.Callback() {
        override fun onPlaybackStateChanged(state: PlaybackState?) = renderMedia()
        override fun onMetadataChanged(metadata: MediaMetadata?) = renderMedia()
        override fun onSessionDestroyed() { selectSession(emptyList()) }
    }
    private val sessionsChanged = MediaSessionManager.OnActiveSessionsChangedListener { controllers -> selectSession(controllers.orEmpty()) }
    private fun selectSession(controllers: List<MediaController>) {
        val next = controllers.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING } ?: controllers.firstOrNull()
        if (next?.sessionToken != media?.sessionToken) {
            media?.unregisterCallback(mediaCallback)
            media = next
            next?.registerCallback(mediaCallback, handler)
        }
        renderMedia()
    }

    private val torchCallback = object : CameraManager.TorchCallback() {
        override fun onTorchModeChanged(cameraId: String, enabled: Boolean) { if (cameraId == torchId) { torchOn = enabled; refresh() } }
    }
    private val awakeChanged: () -> Unit = { handler.post(::refresh) }
    private val observer = object : ContentObserver(handler) { override fun onChange(selfChange: Boolean) = refresh() }
    private val receiver = object : BroadcastReceiver() { override fun onReceive(context: Context, intent: Intent) = refresh() }

    fun attach() {
        if (attached) return
        attached = true
        runCatching { camera?.registerTorchCallback(torchCallback, handler) }
        listOf(Settings.System.CONTENT_URI, Settings.Global.getUriFor(Settings.Global.AIRPLANE_MODE_ON))
            .forEach { runCatching { activity.contentResolver.registerContentObserver(it, true, observer) } }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_AIRPLANE_MODE_CHANGED); addAction(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED)
            addAction(LocationManager.MODE_CHANGED_ACTION); addAction(NotificationManager.ACTION_INTERRUPTION_FILTER_CHANGED)
            addAction(Intent.ACTION_BATTERY_CHANGED); addAction("android.media.VOLUME_CHANGED_ACTION")
            addAction(WifiManager.WIFI_STATE_CHANGED_ACTION); addAction(android.bluetooth.BluetoothAdapter.ACTION_STATE_CHANGED)
        }
        ContextCompat.registerReceiver(activity, receiver, filter, ContextCompat.RECEIVER_EXPORTED)
        HomeControlsService.awakeListeners += awakeChanged
        runCatching {
            val manager = activity.getSystemService(MediaSessionManager::class.java)
            val listener = ComponentName(activity, HomeNotifications::class.java)
            manager.addOnActiveSessionsChangedListener(sessionsChanged, listener, handler)
            sessions = manager
            selectSession(manager.getActiveSessions(listener))
        } // Without notification access there is no media card; everything else still works.
        refresh()
    }

    fun detach() {
        if (!attached) return
        attached = false
        sheet.visibility = View.GONE; sheet.removeAllViews(); sheetFor = null
        if (editing) { editing = false; selectedId = null; editBar.visibility = View.GONE; syncHeader(); layoutGrid() }
        handler.removeCallbacksAndMessages(null)
        runCatching { camera?.unregisterTorchCallback(torchCallback) }
        runCatching { activity.contentResolver.unregisterContentObserver(observer) }
        runCatching { activity.unregisterReceiver(receiver) }
        HomeControlsService.awakeListeners -= awakeChanged
        runCatching { sessions?.removeOnActiveSessionsChangedListener(sessionsChanged) }
        media?.unregisterCallback(mediaCallback); media = null; sessions = null
    }

    companion object {
        /** Grid keys for the sliders (control ids never start with @). */
        const val BRIGHTNESS_KEY = "@brightness"
        const val VOLUME_KEY = "@volume"
        const val MEDIA_KEY = "@media"
        // The one accent of AniHome's design language (Material 3 dark primary).
        const val ACCENT = MaterialUi.PRIMARY
        const val ON_ACCENT = MaterialUi.ON_PRIMARY
        // Frosted: translucent white over the panel's tinted, blurred background.
        const val SURFACE = 0x1FFFFFFF
        const val SURFACE_HIGH = 0x2BFFFFFF
        const val STROKE = 0x14FFFFFF
        const val MUTED = 0xffb3b3b3.toInt()
        const val MUTED_TEXT = 0xffc4c6d0.toInt()
        /** One corner radius for every control, whatever its size (as in iOS's Control Center). */
        const val CORNER = 20
        private const val PILL_TAG = "cc_pill"
        const val AWAKE_MINUTES = "awake_minutes"
        /** Keep-awake times offered on long press, in minutes (0 = until turned off). */
        val AWAKE_CHOICES = listOf(5, 10, 30, 60, 0)
        fun awakeLabel(minutes: Int) = when { minutes == 0 -> "Until turned off"; minutes >= 60 && minutes % 60 == 0 -> "${minutes / 60} hour" + if (minutes > 60) "s" else ""; else -> "$minutes min" }
        /** Inset of a wide control's icon from its leading edge. */
        private const val PAD = 16
        /** Rows of controls shown while the side panel is folded. */
        const val COLLAPSED_ROWS = 1
        /** Rows per page of unfolded controls in the side panel. */
        const val SIDE_ROWS = 3
        // Must be static: build() runs from init, before later instance properties exist.
        private val defaultOrder = listOf("wifi", "bluetooth", "rotation", "flashlight", "dnd", "location", "dark", "night_light", "sound_mode", "battery_saver", "airplane", "mobile_data", "hotspot", "caffeine", "screenshot", "screen_record", "lock", "settings")
    }
}
