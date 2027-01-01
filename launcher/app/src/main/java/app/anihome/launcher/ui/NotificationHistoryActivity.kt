package app.anihome.launcher.ui

import android.content.Context
import android.content.Intent
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.TextUtils
import android.text.format.DateUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import app.anihome.launcher.R
import app.anihome.launcher.notifications.NotificationHistory
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Date

/**
 * Notifications kept by notification history, newest first and grouped by day. Swipe one away
 * or tap × to delete it, or clear everything; tapping an entry opens its app.
 */
class NotificationHistoryActivity : AppCompatActivity() {
    private val adapter = Rows()
    private lateinit var empty: TextView
    private lateinit var clear: View
    private val labels = HashMap<String, String>()

    private fun dp(v: Int) = ArtworkUi.dp(this, v)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(MaterialUi.SURFACE))
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(MaterialUi.SURFACE) }
        val bar = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(dp(8), dp(8), dp(8), dp(8)) }
        bar.addView(ArtworkUi.icon(this, R.drawable.ic_back, "Back") { finish() })
        bar.addView(MaterialUi.title(this, "Notification history").apply { setPadding(dp(8), 0, 0, 0) }, LinearLayout.LayoutParams(0, -2, 1f))
        clear = ArtworkUi.icon(this, R.drawable.ic_clear_all, "Clear history") { confirmClear() }
        bar.addView(clear)
        root.addView(bar)
        val note = TextView(this).apply {
            textSize = 13f; setTextColor(MaterialUi.ON_SURFACE_VARIANT); setPadding(dp(24), 0, dp(24), dp(8))
            text = keepText()
        }
        root.addView(note)
        val list = RecyclerView(this).apply {
            layoutManager = LinearLayoutManager(this@NotificationHistoryActivity); adapter = this@NotificationHistoryActivity.adapter
            clipToPadding = false; setPadding(dp(16), dp(4), dp(16), dp(16))
        }
        empty = TextView(this).apply {
            textSize = 15f; setTextColor(MaterialUi.ON_SURFACE_VARIANT); gravity = Gravity.CENTER; setPadding(dp(32), 0, dp(32), dp(48))
        }
        val area = FrameLayout(this).apply {
            addView(list, FrameLayout.LayoutParams(-1, -1)); addView(empty, FrameLayout.LayoutParams(-1, -1))
        }
        root.addView(area, LinearLayout.LayoutParams(-1, 0, 1f))
        ItemTouchHelper(object : ItemTouchHelper.SimpleCallback(0, ItemTouchHelper.LEFT or ItemTouchHelper.RIGHT) {
            override fun onMove(r: RecyclerView, a: RecyclerView.ViewHolder, b: RecyclerView.ViewHolder) = false
            override fun getSwipeDirs(r: RecyclerView, h: RecyclerView.ViewHolder) = if (h is EntryHolder) super.getSwipeDirs(r, h) else 0
            override fun onSwiped(h: RecyclerView.ViewHolder, direction: Int) { (adapter.rows.getOrNull(h.bindingAdapterPosition) as? NotificationHistory.Entry)?.let(::remove) }
        }).attachToRecyclerView(list)
        setContentView(root)
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            v.setPadding(bars.left, bars.top, bars.right, 0); list.setPadding(dp(16), dp(4), dp(16), dp(16) + bars.bottom); insets
        }
        lifecycleScope.launch { repeatOnLifecycle(Lifecycle.State.STARTED) { NotificationHistory.changed.collect { load() } } }
    }

    private fun keepText(): String {
        val days = NotificationHistory.keepDays(this)
        val keep = if (days == 0) "Kept until you delete them" else "Kept for ${if (days == 1) "1 day" else "$days days"}"
        return if (NotificationHistory.enabled(this)) "$keep · Only on this device" else "History is off · Turn it on in AniHome settings › Notification panel"
    }

    private suspend fun load() {
        val entries = withContext(Dispatchers.IO) {
            NotificationHistory.all(this@NotificationHistoryActivity).also { list ->
                list.map { it.packageName }.distinct().filter { it !in labels }.forEach { pkg ->
                    labels[pkg] = runCatching { packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString() }.getOrDefault(pkg.substringAfterLast('.'))
                }
            }
        }
        // Day headers between entries.
        val rows = mutableListOf<Any>()
        var day: String? = null
        entries.forEach { e ->
            val label = dayLabel(e.posted)
            if (label != day) { rows += label; day = label }
            rows += e
        }
        adapter.rows = rows; adapter.notifyDataSetChanged()
        empty.text = if (NotificationHistory.enabled(this)) "No notifications yet.\nThey'll appear here as they arrive." else "Notification history is off."
        empty.visibility = if (entries.isEmpty()) View.VISIBLE else View.GONE
        clear.isEnabled = entries.isNotEmpty(); clear.alpha = if (entries.isEmpty()) .4f else 1f
    }

    private fun dayLabel(time: Long): String = when {
        DateUtils.isToday(time) -> "Today"
        DateUtils.isToday(time + DateUtils.DAY_IN_MILLIS) -> "Yesterday"
        else -> DateUtils.formatDateTime(this, time, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_ABBREV_ALL)
    }

    private fun remove(entry: NotificationHistory.Entry) {
        val at = adapter.rows.indexOf(entry)
        if (at >= 0) { adapter.rows = adapter.rows.toMutableList().also { it.removeAt(at) }; adapter.notifyItemRemoved(at) }
        NotificationHistory.delete(this, entry.id)
    }

    private fun confirmClear() {
        MaterialAlertDialogBuilder(this).setTitle("Clear notification history?")
            .setMessage("Every saved notification is deleted from this device. This can't be undone.")
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Clear") { _, _ -> NotificationHistory.clear(this) }.show()
    }

    private inner class Rows : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        var rows: List<Any> = emptyList()
        override fun getItemCount() = rows.size
        override fun getItemViewType(position: Int) = if (rows[position] is String) 0 else 1
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            if (viewType == 0) return object : RecyclerView.ViewHolder(TextView(this@NotificationHistoryActivity).apply {
                textSize = 13f; setTextColor(MaterialUi.PRIMARY); setPadding(dp(8), dp(16), dp(8), dp(8))
                typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
                layoutParams = RecyclerView.LayoutParams(-1, -2)
            }) {}
            val card = LinearLayout(this@NotificationHistoryActivity).apply {
                gravity = Gravity.TOP; setPadding(dp(14), dp(12), dp(4), dp(12)); isClickable = true; isFocusable = true
                background = GradientDrawable().apply { setColor(MaterialUi.SURFACE_CONTAINER); cornerRadius = dp(20).toFloat() }
                foreground = androidx.core.content.ContextCompat.getDrawable(context, R.drawable.bg_drawer_item)
                layoutParams = RecyclerView.LayoutParams(-1, -2).apply { bottomMargin = dp(8) }
            }
            val icon = ImageView(this@NotificationHistoryActivity)
            card.addView(icon, LinearLayout.LayoutParams(dp(32), dp(32)).apply { topMargin = dp(2) })
            val text = LinearLayout(this@NotificationHistoryActivity).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(12), 0, dp(4), 0) }
            val meta = TextView(this@NotificationHistoryActivity).apply { textSize = 12f; setTextColor(MaterialUi.ON_SURFACE_VARIANT); maxLines = 1; ellipsize = TextUtils.TruncateAt.END }
            val title = TextView(this@NotificationHistoryActivity).apply { textSize = 15f; setTextColor(MaterialUi.ON_SURFACE); maxLines = 2; ellipsize = TextUtils.TruncateAt.END
                typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL) }
            val body = TextView(this@NotificationHistoryActivity).apply { textSize = 14f; setTextColor(0xFFD0D2DA.toInt()); maxLines = 4; ellipsize = TextUtils.TruncateAt.END }
            text.addView(meta); text.addView(title); text.addView(body)
            card.addView(text, LinearLayout.LayoutParams(0, -2, 1f))
            val delete = ArtworkUi.plainIcon(this@NotificationHistoryActivity, R.drawable.ic_close, "Delete from history") { }
            delete.setPadding(dp(12), dp(12), dp(12), dp(12))
            card.addView(delete, LinearLayout.LayoutParams(dp(44), dp(44)))
            return EntryHolder(card, icon, meta, title, body, delete)
        }
        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            val row = rows[position]
            if (row is String) { (holder.itemView as TextView).text = row; return }
            val e = row as NotificationHistory.Entry; val h = holder as EntryHolder
            val appName = labels[e.packageName] ?: e.packageName
            h.meta.text = "$appName · ${android.text.format.DateFormat.getTimeFormat(this@NotificationHistoryActivity).format(Date(e.posted))}"
            h.title.text = e.title; h.title.visibility = if (e.title.isBlank()) View.GONE else View.VISIBLE
            h.body.text = e.text; h.body.visibility = if (e.text.isBlank()) View.GONE else View.VISIBLE
            h.icon.clearColorFilter(); h.icon.setPadding(0, 0, 0, 0)
            h.icon.setImageBitmap(app.anihome.launcher.data.IconCache.cachedAppIcon(e.packageName, null))
            if (h.icon.drawable == null) lifecycleScope.launch {
                val bitmap = withContext(Dispatchers.IO) { app.anihome.launcher.data.IconCache.appIcon(applicationContext, e.packageName, null) }
                if (h.bindingAdapterPosition != position) return@launch
                if (bitmap != null) h.icon.setImageBitmap(bitmap) else { h.icon.setImageResource(R.drawable.ic_notifications); h.icon.setColorFilter(MaterialUi.ON_SURFACE_VARIANT); h.icon.setPadding(dp(4), dp(4), dp(4), dp(4)) }
            }
            h.delete.setOnClickListener { remove(e) }
            h.itemView.contentDescription = "$appName, ${e.title}, ${e.text}"
            h.itemView.setOnClickListener {
                val open = packageManager.getLaunchIntentForPackage(e.packageName)
                if (open != null) runCatching { startActivity(open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            }
        }
    }
    private class EntryHolder(view: View, val icon: ImageView, val meta: TextView, val title: TextView, val body: TextView, val delete: View) : RecyclerView.ViewHolder(view)

    companion object { fun intent(context: Context) = Intent(context, NotificationHistoryActivity::class.java) }
}
