package app.anihome.launcher.ui

import android.app.Notification
import android.content.Intent
import android.provider.Settings
import android.service.notification.StatusBarNotification
import android.text.format.DateFormat
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDialog
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import app.anihome.launcher.R
import app.anihome.launcher.notifications.HomeNotifications
import app.anihome.launcher.notifications.NotificationPolicy
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.combine
import java.util.Date

/** Compact left sheet, opposite the Home rail. No notification content survives dismissal. */
internal class NotificationPanel(private val activity: AppCompatActivity, settingsContent: (LinearLayout) -> Unit) {
    private val quickSettings = QuickSettings(activity, settingsContent)
    private var dialog: AppCompatDialog? = null
    private var collector: Job? = null
    private var controlCenter: ControlCenter? = null
    /** Sheet hugs the right edge (when opened by a right-edge swipe over another app). */
    var rightSide = false
    /** Called once the sheet has fully closed; the over-app host finishes its activity. */
    var onDismissed: (() -> Unit)? = null
    val privilegedReady: Boolean get() = quickSettings.privilegedReady
    fun systemToggle(id: String, enabled: Boolean, done: (String) -> Unit) = quickSettings.systemToggle(id, enabled, done)
    fun connectPrivileged() = quickSettings.connectPrivileged()
    fun grantSecureSettings(done: () -> Unit) = quickSettings.grantSecureSettings(done)
    /** Connects to Shizuku if needed (retrying briefly), then runs a fixed shell-level toggle. */
    fun privilegedToggle(id: String, enabled: Boolean, done: (String) -> Unit, tries: Int = 6) {
        if (!privilegedReady && tries > 0) {
            connectPrivileged()
            android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ privilegedToggle(id, enabled, done, tries - 1) }, 600)
            return
        }
        systemToggle(id, enabled, done)
    }
    private val expandedKeys = mutableSetOf<String>()
    val isShowing: Boolean get() = dialog?.isShowing == true
    fun dismiss() { dialog?.dismiss() }
    /** Closes at once, without the slide-out (the host is going away). */
    fun dismissNow() { instantDismiss = true; runCatching { dialog?.dismiss() }; instantDismiss = false }
    fun resume() { if (quickSettings.consumeReturn()) show(restoreSection = true) }
    fun onConfigurationChanged() {
        // Turning a phone (portrait ↔ landscape) switches between the stacked and the split layout.
        screenBlur?.remove() // Taken for the other orientation.
        if (isShowing && PanelStyle.wide(activity) != builtWide) { rebuild(); return }
        dialog?.window?.let { quickSettings.resize(SidePanelLayout.apply(activity, it, rightSide, PanelStyle.wide(activity)).height) }
    }
    /** Whether the open panel was built split (full screen, or a phone on its side). */
    private var builtWide = false
    private fun dp(n: Int) = ArtworkUi.dp(activity, n)
    fun setAutomaticRotation(automatic: Boolean) = quickSettings.setAutomaticRotation(automatic)
    /** The panel's controls without the panel, for the dock's shortcuts. */
    fun dockControls(): ControlCenter = ControlCenter(activity, quickSettings, {}, { showSettings() })
    /** Settings now live in the AniHome Settings app. */
    fun showSettings() { dismiss(); activity.startActivity(Intent(activity, HomeSettingsActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    fun show(direction: String = "RIGHT", restoreSection: Boolean = false) {
        if (dialog?.isShowing == true) return
        // Rebuilding in place keeps the picture already taken: a new one would show the old panel.
        val newBlur = screenBlur == null && ScreenBlur.wanted(activity)
        if (newBlur) screenBlur = ScreenBlur(activity)
        if (!restoreSection) quickSettings.showNotifications()
        var bottomInset = dp(8)
        // Notifications scroll all the way to the bottom edge; pages and full screen keep a margin there.
        lateinit var placeBottom: () -> Unit
        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL; setPadding(dp(14), dp(10), dp(14), dp(10))
        }
        androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val safe = insets.getInsets(androidx.core.view.WindowInsetsCompat.Type.navigationBars() or androidx.core.view.WindowInsetsCompat.Type.displayCutout())
            val navigation = androidx.core.view.ViewCompat.getRootWindowInsets(activity.window.decorView)?.getInsetsIgnoringVisibility(androidx.core.view.WindowInsetsCompat.Type.navigationBars())?.bottom ?: 0
            // Keep the status bar's height clear at the top even while it is hidden: the top edge
            // belongs to the pull-down gesture, so no button should sit under it.
            val statusBar = androidx.core.view.ViewCompat.getRootWindowInsets(activity.window.decorView)?.getInsetsIgnoringVisibility(androidx.core.view.WindowInsetsCompat.Type.statusBars())?.top ?: 0
            // A phone on its side puts Android's buttons at the left or right edge: keep clear of them too.
            val nav = androidx.core.view.ViewCompat.getRootWindowInsets(activity.window.decorView)?.getInsetsIgnoringVisibility(androidx.core.view.WindowInsetsCompat.Type.navigationBars())
            view.setPadding(dp(12) + maxOf(safe.left, nav?.left ?: 0), dp(8) + maxOf(safe.top, statusBar), dp(12) + maxOf(safe.right, nav?.right ?: 0), view.paddingBottom)
            bottomInset = dp(8) + maxOf(safe.bottom, navigation); placeBottom()
            insets
        }
        // Settings mode keeps a plain title; notifications mode shows the Control Center instead.
        // Page header for Wi-Fi, Bluetooth and Home settings: back arrow + title.
        val heading = LinearLayout(activity).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(0, 0, 0, dp(8)) }
        val back = ArtworkUi.plainIcon(activity, R.drawable.ic_back, "Back to notifications") { closeSection() }
        compactIcon(back, 44)
        heading.addView(back)
        val headingTitle = ArtworkUi.title(activity, "Home settings").apply { textSize = 18f; setPadding(dp(4), 0, 0, 0) }
        heading.addView(headingTitle, LinearLayout.LayoutParams(0, dp(44), 1f))
        heading.visibility = View.GONE
        root.addView(heading)
        val center = ControlCenter(activity, quickSettings, ::dismiss) {
            dismiss()
            activity.startActivity(Intent(activity, HomeSettingsActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
        controlCenter = center
        // The Control Center grid replaces the old footer row; radio lists open under the grid.
        quickSettings.showControlRow = false
        quickSettings.radioParent = null
        val sectionRow = LinearLayout(activity).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(dp(6), dp(2), 0, dp(2)) }
        val sectionTitle = TextView(activity).apply { text = "Notifications"; textSize = 13f; setTextColor(0xffbdbdbd.toInt()); setTypeface(null, android.graphics.Typeface.BOLD) }
        sectionRow.addView(sectionTitle, LinearLayout.LayoutParams(0, -2, 1f))
        // Notification history, when it is on: everything that arrived, even after dismissal.
        if (app.anihome.launcher.notifications.NotificationHistory.enabled(activity)) {
            val history = ArtworkUi.plainIcon(activity, R.drawable.ic_settings_history, "Notification history") {
                dismiss(); activity.startActivity(NotificationHistoryActivity.intent(activity).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            compactIcon(history, 40); sectionRow.addView(history)
        }
        val clear = ArtworkUi.plainIcon(activity, R.drawable.ic_clear_all, "Clear all notifications") { }
        compactIcon(clear, 40)
        sectionRow.addView(clear)
        val state = TextView(activity).apply { textSize = 13f; setTextColor(0xffbdbdbd.toInt()); setPadding(dp(6), dp(20), dp(6), dp(12)) }
        val access = ArtworkUi.chip(activity, "Notification access", R.drawable.ic_notifications) {
            dismiss()
            runCatching { activity.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
                .onFailure { Toast.makeText(activity, "Notification settings unavailable", Toast.LENGTH_LONG).show() }
        }
        val empty = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            addView(state); addView(access, LinearLayout.LayoutParams(-1, dp(48)))
        }
        // Full screen: controls in their own column beside the notifications. Side panel: controls
        // pinned at the top (they never scroll) with the notifications scrolling beneath.
        val portrait = activity.resources.configuration.screenHeightDp > activity.resources.configuration.screenWidthDp
        builtWide = PanelStyle.wide(activity)
        // Full screen splits only in landscape: controls in a column (about 40%), notifications
        // beside them. In portrait it is laid out like the side panel: controls above, notifications below.
        val wide = builtWide && !portrait
        center.wideLayout = wide
        val headerContent = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            addView(sectionRow, LinearLayout.LayoutParams(-1, -2))
            addView(empty, LinearLayout.LayoutParams(-1, -2))
        }
        val emptyScroll = empty
        val adapter = Cards()
        lateinit var list: RecyclerView
        clear.setOnClickListener {
            expandedKeys.clear()
            val clearable = adapter.items.filter { it.isClearable }.map { it.key }.toSet()
            if (clearable.isEmpty()) { HomeNotifications.quiet(adapter.items.map { it.key }.toSet()); return@setOnClickListener }
            // The list animates the removal itself. Animating the cards separately here (view.animate)
            // fought RecyclerView's own item animator on the same views, left a removed card
            // half-attached, and crashed AniHome on the next layout.
            clear.isEnabled = false
            // The ones Android won't dismiss stay, quietly at the bottom and without a badge.
            HomeNotifications.quiet(adapter.items.filter { !it.isClearable }.map { it.key }.toSet())
            adapter.remove(adapter.items.map { it.key }.toSet())
            HomeNotifications.clearAll { success ->
                clear.isEnabled = true
                if (!success && isShowing) Toast.makeText(activity, "Some notifications could not be dismissed", Toast.LENGTH_SHORT).show()
            }
        }
        // Full screen with a wide notification column: cards in two columns.
        val twoColumns = wide && activity.resources.configuration.screenWidthDp * .6f >= 720
        list = RecyclerView(activity).apply { layoutManager = if (twoColumns) androidx.recyclerview.widget.GridLayoutManager(activity, 2).apply {
            // Even rows: cards sit side by side at equal height; the header spans both columns.
            spanSizeLookup = object : androidx.recyclerview.widget.GridLayoutManager.SpanSizeLookup() { override fun getSpanSize(position: Int) = if (position == 0) 2 else 1 }
        } else LinearLayoutManager(activity); this.adapter = androidx.recyclerview.widget.ConcatAdapter(Header(headerContent), adapter); itemAnimator = androidx.recyclerview.widget.DefaultItemAnimator().apply {
            // Removed cards have already slid away; the rest glide up into place.
            addDuration = 180; removeDuration = 160; moveDuration = 240; changeDuration = 0; supportsChangeAnimations = false
        } }
        placeBottom = {
            val toEdge = !wide && quickSettings.section == null
            root.setPadding(root.paddingLeft, root.paddingTop, root.paddingRight, if (toEdge) 0 else bottomInset)
            list.clipToPadding = false; list.setPadding(0, 0, 0, if (toEdge) bottomInset else 0)
        }
        placeBottom()
        // Pulled down from the top (and always on phones, where it fills the screen): swiping up
        // closes it once the list is at its end, like Android's shade. Mid-list it still scrolls.
        val swipeUpCloses = direction == "DOWN" || SidePanelLayout.phone(activity)
        list.addOnItemTouchListener(object : RecyclerView.SimpleOnItemTouchListener() {
            private var startX = 0f; private var startY = 0f; private var closing = false; private var atTop = true
            override fun onInterceptTouchEvent(rv: RecyclerView, e: MotionEvent): Boolean {
                // While the list is at its top a swipe down unfolds the controls and a swipe up folds
                // them; a further swipe up (controls folded, list at its end) closes.
                if (e.actionMasked == MotionEvent.ACTION_DOWN) atTop = !rv.canScrollVertically(-1)
                if (!wide && center.interceptSwipe(e, atTop)) { closing = false; return true }
                when (e.actionMasked) {
                    MotionEvent.ACTION_DOWN -> { startX = e.x; startY = e.y; closing = swipeUpCloses && !rv.canScrollVertically(1) && (wide || !center.isExpanded) }
                    MotionEvent.ACTION_MOVE -> if (closing) {
                        val dy = e.y - startY; val dx = e.x - startX
                        if (dy > dp(8) || kotlin.math.abs(dx) > kotlin.math.abs(dy) * 1.2f && kotlin.math.abs(dx) > dp(16)) closing = false
                        else if (-dy > dp(56)) { closing = false; dismiss(); return true }
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> closing = false
                }
                return false
            }
        })
        ItemTouchHelper(object : ItemTouchHelper.SimpleCallback(0, ItemTouchHelper.LEFT or ItemTouchHelper.RIGHT) {
            override fun onMove(view: RecyclerView, from: RecyclerView.ViewHolder, to: RecyclerView.ViewHolder) = false
            private fun clearable(holder: RecyclerView.ViewHolder) = adapter.items.getOrNull(holder.bindingAdapterPosition)?.isClearable == true
            override fun getSwipeDirs(view: RecyclerView, holder: RecyclerView.ViewHolder): Int =
                if (holder !is Card) 0 else super.getSwipeDirs(view, holder)
            // Ongoing notifications can be nudged but spring back: Android keeps them until their app removes them.
            override fun getSwipeThreshold(holder: RecyclerView.ViewHolder) = .4f
            override fun getSwipeEscapeVelocity(defaultValue: Float) = defaultValue * 1.5f
            override fun getSwipeVelocityThreshold(defaultValue: Float) = defaultValue * 3f
            override fun onChildDraw(c: android.graphics.Canvas, recycler: RecyclerView, holder: RecyclerView.ViewHolder, dX: Float, dY: Float, state: Int, active: Boolean) {
                val resisted = dX
                holder.itemView.alpha = 1f - (kotlin.math.abs(resisted) / holder.itemView.width.coerceAtLeast(1)).coerceIn(0f, .7f)
                super.onChildDraw(c, recycler, holder, resisted, dY, state, active)
            }
            override fun clearView(recycler: RecyclerView, holder: RecyclerView.ViewHolder) {
                // A notification Android keeps springs back and goes quiet instead of vanishing.
                if (!clearable(holder) && kotlin.math.abs(holder.itemView.translationX) > holder.itemView.width * .15f)
                    (holder as? Card)?.key?.let { HomeNotifications.quiet(setOf(it)) }
                super.clearView(recycler, holder); holder.itemView.alpha = 1f
            }
            override fun onSwiped(holder: RecyclerView.ViewHolder, direction: Int) {
                (holder as? Card)?.key?.let { dismissNotification(it, adapter) }
            }
        }).attachToRecyclerView(list)
        // The player: above the notifications in the side panel, under the controls in full screen.
        val media = MediaStrip(activity) { dismiss() }
        val notifications = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            if (!wide) addView(media, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(2) })
            addView(list, LinearLayout.LayoutParams(-1, 0, 1f))
        }
        // Full screen: the player sits under the controls instead.
        if (wide) center.placePlayer(media)
        val body: ViewGroup = if (wide) SplitRow(activity, .4f, .4f).apply {
            setPanes(center.view, notifications)
        } else LinearLayout(activity).apply {
            // Unfolded controls take at most about 60% of the side panel; notifications keep the rest.
            center.view.maxShare = .6f
            orientation = LinearLayout.VERTICAL
            addView(center.view, LinearLayout.LayoutParams(-1, -2))
            addView(notifications, LinearLayout.LayoutParams(-1, 0, 1f))
        }
        // Swiping up past the last page of controls (or on folded ones) puts the panel away.
        center.onSwipeUpPastEnd = { if (swipeUpCloses || wide) dismiss() }
        val settings = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL; setPadding(0, dp(4), 0, 0) }
        root.addView(body, LinearLayout.LayoutParams(-1, 0, 1f))
        root.addView(settings)
        quickSettings.onSectionChanged = { section ->
            val page = section != null
            // QuickSettings animates the page itself; a second, nested transition here left the
            // new page's rows stuck invisible until something forced a redraw.
            headingTitle.text = if (section == "Settings") "Home settings" else section.orEmpty()
            heading.visibility = if (page) View.VISIBLE else View.GONE
            body.visibility = if (page) View.GONE else View.VISIBLE
            placeBottom()
            if (page) center.detach() else { center.attach(); center.refresh() }
            settings.layoutParams = LinearLayout.LayoutParams(-1, if (page) 0 else -2, if (page) 1f else 0f)
            // Full screen: keep pages at a readable width, centred.
            // Full screen on narrower (phone-like) widths: keep the card list at a readable width.
            if (wide && activity.resources.configuration.screenWidthDp < 840) settings.post { val side = ((settings.width - dp(760)) / 2).coerceAtLeast(0); settings.setPadding(side, dp(4), side, 0) }
        }
        val sheetHeight = SidePanelLayout.bounds(activity).height
        quickSettings.attach(settings, sheetHeight)
        root.addOnLayoutChangeListener { _, _, top, _, bottom, _, oldTop, _, oldBottom ->
            if (bottom - top != oldBottom - oldTop) quickSettings.resize(bottom - top)
        }
        val sheet = object : AppCompatDialog(activity, R.style.Theme_AniHome_Sidebar) {
            private var leaving = false
            // Slide back toward the edge instead of vanishing; Back, outside taps and actions all share it.
            override fun dismiss() {
                if (leaving || !isShowing || instantDismiss || !canAnimate()) { close(); return }
                leaving = true; screenBlur?.fade()
                MotionUi.exit(root, direction) { close() }
            }
            /** The host activity can be torn down while the exit animation runs (an app opened, Android
             * reclaimed it). Its window is then already gone: Android still runs our dismiss cleanup,
             * but removing the window throws, which used to crash AniHome. */
            private fun canAnimate() = window?.decorView?.isAttachedToWindow == true &&
                !activity.isFinishing && !activity.isDestroyed
            private fun close() { runCatching { super.dismiss() } }
            override fun onWindowFocusChanged(hasFocus: Boolean) {
                super.onWindowFocusChanged(hasFocus)
                if (hasFocus) window?.let(HomeFullscreen::apply)
            }
            // Back closes an open page first, then the panel.
            @Deprecated("Dialog back handling") override fun onBackPressed() {
                if (quickSettings.section != null) closeSection() else super.onBackPressed()
            }
        }.apply { setContentView(root) }
        dialog = sheet
        sheet.setCancelable(true)
        sheet.setCanceledOnTouchOutside(true)
        sheet.setOnDismissListener { if (afterDismiss == null) { screenBlur?.remove(); screenBlur = null }; styleCleanup?.invoke(); styleCleanup = null; app.anihome.launcher.controls.SystemBar.onTopPull = null; app.anihome.launcher.controls.SystemBar.suppress("panel", false); onDismissed?.invoke(); center.detach(); controlCenter = null; quickSettings.radioParent = null; quickSettings.onSectionChanged = null; quickSettings.detach(); collector?.cancel(); collector = null; adapter.items = emptyList(); expandedKeys.clear(); dialog = null
            afterDismiss?.let { next -> afterDismiss = null; activity.window.decorView.post(next) } }
        sheet.window?.let { SidePanelLayout.apply(activity, it, rightSide, wide); it.setWindowAnimations(0) }
        if (newBlur) screenBlur?.show()
        sheet.show()
        sheet.window?.let { SidePanelLayout.apply(activity, it, rightSide, wide); it.setWindowAnimations(0) }
        PanelBackdrop.apply(activity, sheet.window, root, rightSide)
        // Live preview of panel customisations made from inside the panel.
        val styleListener: (String) -> Unit = { key ->
            when (key) {
                "panel_opacity", "panel_blur" -> { if (!PanelStyle.blur(activity)) screenBlur?.remove(); PanelBackdrop.apply(activity, sheet.window, root, rightSide) }
                "panel_layout" -> root.post { screenBlur?.remove(); rebuild() }
                else -> center.refresh()
            }
        }
        PanelStyle.listeners += styleListener
        styleCleanup = { PanelStyle.listeners -= styleListener }
        app.anihome.launcher.controls.SystemBar.onTopPull = { activity.runOnUiThread { controlCenter?.expandControls() } }
        app.anihome.launcher.controls.SystemBar.suppress("panel", true)
        MotionUi.enter(root, direction)
        if (heading.visibility != View.VISIBLE) center.attach()
        androidx.core.view.ViewCompat.requestApplyInsets(root)
        if (HomeNotifications.enabled(activity) && !HomeNotifications.isConnected()) runCatching { HomeNotifications.reconnect(activity) }
        collector = activity.lifecycleScope.launch {
            combine(HomeNotifications.notifications, HomeNotifications.connection) { items, connected -> items to connected }.collect { (notifications, connected) ->
                val visible = NotificationPolicy.visible(notifications.map {
                    HomeNotifications.entry(it)
                })
                expandedKeys.retainAll(visible)
                // Media players show in the player strip, not as cards.
                MediaStrip.forgetGone(notifications)
                media.show(notifications.filter { MediaStrip.isMedia(it) && !MediaStrip.isClosed(it) }.maxByOrNull { it.postTime })
                // Ones the user swiped away but Android keeps stay hidden (they were "dismissed").
                adapter.submit(notifications.filter { it.key in visible && !MediaStrip.isMedia(it) && !HomeNotifications.isQuiet(it.key) })
                val enabled = HomeNotifications.enabled(activity)
                state.text = when {
                    !enabled -> "Allow notification access to see alerts here. Everything stays on this device."
                    !connected -> "Connecting to notifications…"
                    adapter.items.isEmpty() -> "All caught up"
                    else -> ""
                }
                emptyScroll.visibility = if (state.text.isEmpty() && enabled) View.GONE else View.VISIBLE
                state.visibility = if (state.text.isEmpty()) View.GONE else View.VISIBLE
                val unseen = adapter.items.count { !HomeNotifications.isQuiet(it.key) } // quieted ones aren't counted
                sectionTitle.text = if (unseen == 0) "Notifications" else "Notifications · $unseen"
                access.visibility = if (enabled) View.GONE else View.VISIBLE
                clear.isEnabled = enabled && adapter.items.isNotEmpty()
                clear.alpha = if (clear.isEnabled) 1f else 0.4f
            }
        }
    }
    private fun closeSection() { quickSettings.showNotifications() }
    /** The blurred screen beside the open side panel. */
    private var screenBlur: ScreenBlur? = null
    private var styleCleanup: (() -> Unit)? = null
    private var instantDismiss = false
    private var afterDismiss: (() -> Unit)? = null
    /** Switching side panel / full screen rebuilds in place, staying on the settings page. */
    private fun rebuild() {
        val wasSettings = quickSettings.section == "Settings"
        val keepDismissed = onDismissed; onDismissed = null // An over-app host must not finish here.
        // Android delivers the old sheet's dismiss callback later; reopen only after its cleanup ran.
        afterDismiss = {
            onDismissed = keepDismissed
            if (wasSettings) showSettings() else show(restoreSection = true)
        }
        instantDismiss = true; dialog?.dismiss(); instantDismiss = false
    }
    private fun dismissNotification(key: String, adapter: Cards) {
        expandedKeys.remove(key)
        // Android won't remove these; don't pretend to. Keep it, quietly, with no badge.
        // Android won't let anyone remove these (USB, charging…): hide them here until they change.
        if (adapter.items.firstOrNull { it.key == key }?.isClearable == false) { HomeNotifications.quiet(setOf(key)); adapter.remove(setOf(key)); return }
        // Remove at once so the swiped card's exit animation completes; a refused dismissal
        // reappears with the next update from Android.
        adapter.remove(setOf(key))
        HomeNotifications.dismiss(key) { success ->
            if (!success && isShowing) Toast.makeText(activity, "This notification could not be dismissed", Toast.LENGTH_SHORT).show()
        }
    }
    private fun compactIcon(icon: ImageButton, size: Int) {
        icon.layoutParams = LinearLayout.LayoutParams(dp(size), dp(size))
        val padding = (size - 20) / 2
        icon.setPadding(dp(padding), dp(padding), dp(padding), dp(padding))
    }
    private val appLabels = HashMap<String, String>()
    private inner class Cards : RecyclerView.Adapter<Card>() {
        var items = emptyList<StatusBarNotification>()
        fun remove(keys: Set<String>) = submit(items.filter { it.key !in keys })
        fun submit(next: List<StatusBarNotification>) {
            val previous = items
            val diff = androidx.recyclerview.widget.DiffUtil.calculateDiff(object : androidx.recyclerview.widget.DiffUtil.Callback() {
                override fun getOldListSize() = previous.size
                override fun getNewListSize() = next.size
                override fun areItemsTheSame(old: Int, new: Int) = previous[old].key == next[new].key
                // Only redraw cards that really changed, so clearing others doesn't flash their text.
                override fun areContentsTheSame(old: Int, new: Int) = previous[old].postTime == next[new].postTime &&
                    previous[old].notification.`when` == next[new].notification.`when`
            })
            items = next; diff.dispatchUpdatesTo(this)
        }
        override fun getItemCount() = items.size
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Card {
            val root = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL; setPadding(dp(14), dp(10), dp(8), dp(12))
                background = android.graphics.drawable.GradientDrawable().apply { setColor(ControlCenter.SURFACE); cornerRadius = dp(20).toFloat(); setStroke(dp(1), ControlCenter.STROKE) }
                foreground = androidx.core.content.ContextCompat.getDrawable(activity, R.drawable.bg_drawer_item)
                clipToOutline = true; isFocusable = true; isClickable = true
                layoutParams = RecyclerView.LayoutParams(-1, -2).apply { bottomMargin = dp(8); if (PanelStyle.wide(activity)) { leftMargin = dp(4); rightMargin = dp(4) } }
            }
            val top = LinearLayout(activity).apply { gravity = Gravity.CENTER_VERTICAL }
            val label = TextView(activity).apply { textSize = 11f; setTextColor(0xffbdbdbd.toInt()); maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }
            val icon = ImageView(activity).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
            top.addView(icon, LinearLayout.LayoutParams(dp(16), dp(16)).apply { marginEnd = dp(8) })
            top.addView(label, LinearLayout.LayoutParams(0, -2, 1f))
            // Small, quiet buttons on the header line; they don't add height to the card.
            val close = ArtworkUi.plainIcon(activity, R.drawable.ic_close, "Dismiss notification") { }
            val expand = ArtworkUi.plainIcon(activity, R.drawable.ic_expand_more, "Expand notification") { }
            listOf(expand, close).forEach { b ->
                b.layoutParams = LinearLayout.LayoutParams(dp(28), dp(24)).apply { marginStart = dp(2) }
                b.setPadding(dp(5), dp(3), dp(5), dp(3)); b.alpha = .75f
            }
            top.addView(expand); top.addView(close)
            val title = TextView(activity).apply { textSize = 14f; setTextColor(-1); maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END; setTypeface(null, android.graphics.Typeface.BOLD) }
            val body = TextView(activity).apply { textSize = 13f; setTextColor(0xffe0e0e0.toInt()); maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END }
            val actions = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }
            val actionScroll = HorizontalScrollView(activity).apply { isHorizontalScrollBarEnabled = false; addView(actions) }
            root.addView(top); root.addView(title, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) }); root.addView(body); root.addView(actionScroll)
            return Card(root, label, title, body, close, icon, actions, actionScroll, expand)
        }
        override fun onViewRecycled(holder: Card) { holder.job?.cancel(); holder.key = null }
        override fun onBindViewHolder(holder: Card, position: Int) {
            // Recycled cards may carry an exit animation's offset or fade.
            // Never cancel the item animator here (it owns the view while animating); just undo a swipe.
            val quiet = HomeNotifications.isQuiet(items[position].key)
            if (!holder.itemView.isAnimating()) { holder.itemView.translationX = 0f; holder.itemView.alpha = if (quiet) .55f else 1f }
            holder.job?.cancel()
            val sbn = items[position]; val n = sbn.notification; val extras = n.extras
            holder.key = sbn.key
            val time = DateFormat.getTimeFormat(activity).format(Date(sbn.postTime))
            // Known names and icons are set at once (no placeholder text flashing on a rebind).
            val knownLabel = appLabels[sbn.packageName]; val knownIcon = app.anihome.launcher.data.IconCache.cachedAppIcon(sbn.packageName, null)
            holder.label.text = "${knownLabel ?: sbn.packageName.substringAfterLast('.')} · $time"
            holder.icon.setImageBitmap(knownIcon)
            if (knownLabel == null || knownIcon == null) holder.job = activity.lifecycleScope.launch {
                val (label, icon) = withContext(Dispatchers.IO) {
                    val label = runCatching { activity.packageManager.getApplicationLabel(activity.packageManager.getApplicationInfo(sbn.packageName, 0)).toString() }.getOrDefault(sbn.packageName)
                    label to app.anihome.launcher.data.IconCache.appIcon(activity.applicationContext, sbn.packageName, null)
                }
                appLabels[sbn.packageName] = label
                if (holder.key == sbn.key) { holder.label.text = "$label · $time"; holder.icon.setImageBitmap(icon) }
            }
            holder.title.text = extras.getCharSequence(Notification.EXTRA_TITLE)?.take(200)?.toString().orEmpty()
            val messages = androidx.core.app.NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(n)?.messages
            holder.body.text = (if (!messages.isNullOrEmpty()) messages.takeLast(3).joinToString("\n") { "${it.person?.name ?: it.sender ?: ""}: ${it.text}" }
                else extras.getCharSequence(Notification.EXTRA_BIG_TEXT) ?: extras.getCharSequence(Notification.EXTRA_TEXT)
                    ?: extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)?.joinToString("\n") ?: "").toString().take(4000)
            holder.title.visibility = if (holder.title.text.isEmpty()) View.GONE else View.VISIBLE
            holder.body.visibility = if (holder.body.text.isEmpty()) View.GONE else View.VISIBLE
            holder.close.visibility = if (sbn.isClearable) View.VISIBLE else View.GONE
            holder.close.setOnClickListener { dismissNotification(sbn.key, this) }
            holder.actions.removeAllViews()
            n.actions.orEmpty().filter { it.remoteInputs.isNullOrEmpty() && it.actionIntent != null }.take(3).forEach { action ->
                holder.actions.addView(ArtworkUi.textChip(activity, action.title.toString().take(32)) {
                    runCatching { action.actionIntent.send() }.onFailure { Toast.makeText(activity, "Action is no longer available", Toast.LENGTH_SHORT).show() }
                }, LinearLayout.LayoutParams(-2, dp(36)).apply { marginEnd = dp(6); topMargin = dp(8) })
            }
            // Expand only when there is more to show (actions, or text beyond two lines).
            holder.expand.visibility = View.GONE
            holder.body.post {
                val more = holder.actions.childCount > 0 || (holder.body.layout?.let { it.lineCount > 0 && it.getEllipsisCount(it.lineCount - 1) > 0 } == true) || sbn.key in expandedKeys
                if (holder.key == sbn.key) holder.expand.visibility = if (more) View.VISIBLE else View.GONE
            }
            fun updateExpanded() {
                val expanded = sbn.key in expandedKeys
                holder.body.maxLines = if (expanded) 20 else 2
                holder.actionScroll.visibility = if (expanded && holder.actions.childCount > 0) View.VISIBLE else View.GONE
                holder.expand.rotation = if (expanded) 180f else 0f
                holder.expand.contentDescription = if (expanded) "Collapse notification" else "Expand notification"
            }
            updateExpanded()
            holder.expand.setOnClickListener {
                MotionUi.expand(holder.itemView.parent as ViewGroup)
                if (!expandedKeys.add(sbn.key)) expandedKeys.remove(sbn.key)
                updateExpanded()
            }
            holder.itemView.setOnLongClickListener {
                val items = mutableListOf(
                    HomeMenu.Item(1, "Notification settings", R.drawable.ic_settings, inline = true, short = "Settings") {
                        val intent = Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                            .putExtra(Settings.EXTRA_APP_PACKAGE, sbn.packageName)
                            .putExtra(Settings.EXTRA_CHANNEL_ID, n.channelId)
                        runCatching { activity.startActivity(intent); dismiss() }
                            .onFailure { Toast.makeText(activity, "Notification settings unavailable", Toast.LENGTH_SHORT).show() }
                    })
                if (sbn.isClearable) items += HomeMenu.Item(2, "Snooze for 1 hour", R.drawable.ic_recents, inline = true, short = "Snooze 1h") {
                    if (!HomeNotifications.snooze(sbn.key)) Toast.makeText(activity, "This notification cannot be snoozed", Toast.LENGTH_SHORT).show()
                }
                if (sbn.isClearable) items += HomeMenu.Item(3, "Dismiss", R.drawable.ic_close, inline = true, short = "Dismiss") { dismissNotification(sbn.key, this) }
                HomeMenu.show(holder.itemView, holder.label.text.toString(), items); true
            }
            holder.itemView.setOnClickListener {
                val open = n.contentIntent
                if (open == null) {
                    MotionUi.expand(holder.itemView.parent as ViewGroup)
                    if (!expandedKeys.add(sbn.key)) expandedKeys.remove(sbn.key)
                    updateExpanded()
                } else open.let { intent ->
                    runCatching {
                        intent.send()
                        if (sbn.isClearable && n.flags and Notification.FLAG_AUTO_CANCEL != 0) HomeNotifications.dismiss(sbn.key)
                        dismiss()
                    }.onFailure { Toast.makeText(activity, "Notification is no longer available", Toast.LENGTH_SHORT).show() }
                }
            }
        }
    }
    /**
     * Single header (Control Center + section title) scrolling with the cards. The list only ever
     * sees a wrapper it owns; the shared content moves into whichever wrapper is bound, so it is
     * never pulled out of the RecyclerView behind its back (that corrupts its child state).
     */
    private class Header(private val content: View) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        override fun getItemCount() = 1
        override fun getItemViewType(position: Int) = 0x0cc
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            val wrapper = FrameLayout(parent.context).apply { layoutParams = RecyclerView.LayoutParams(-1, -2) }
            return object : RecyclerView.ViewHolder(wrapper) {}
        }
        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            val wrapper = holder.itemView as FrameLayout
            if (content.parent === wrapper) return
            (content.parent as? ViewGroup)?.removeView(content)
            wrapper.addView(content, FrameLayout.LayoutParams(-1, -2))
        }
    }
    private fun View.isAnimating() = (parent as? RecyclerView)?.itemAnimator?.isRunning == true
    private class Card(root: View, val label: TextView, val title: TextView, val body: TextView, val close: ImageButton, val icon: ImageView, val actions: LinearLayout, val actionScroll: View, val expand: ImageButton) : RecyclerView.ViewHolder(root) {
        var job: Job? = null; var key: String? = null
    }
}
