package app.anihome.launcher.notifications

import android.app.Notification
import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.service.notification.StatusBarNotification
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.util.concurrent.Executors

/**
 * Notification history: an opt-in, on-device record of notifications that arrived, kept after
 * they are dismissed. Off by default. It lives in the no-backup folder, so it is never backed up
 * or moved to another device, and is never sent anywhere. Entries older than the chosen period
 * are deleted ([KEEP_DAYS]; 0 keeps them until the user clears them).
 */
object NotificationHistory {
    data class Entry(val id: Long, val packageName: String, val title: String, val text: String, val posted: Long)

    private const val PREFS = "anihome"
    const val ENABLED = "notif_history"
    const val KEEP_DAYS = "notif_history_days"
    /** Choices offered for how long to keep history; 0 = never delete. */
    val keepChoices = listOf(1, 7, 14, 28, 0)

    private val io = Executors.newSingleThreadExecutor()
    private val changes = MutableStateFlow(0)
    /** Bumps whenever history changes, so an open history screen can reload. */
    val changed = changes.asStateFlow()
    @Volatile private var helper: Helper? = null
    private var lastPrune = 0L

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    fun enabled(context: Context) = prefs(context).getBoolean(ENABLED, false)
    fun setEnabled(context: Context, on: Boolean) = prefs(context).edit().putBoolean(ENABLED, on).apply()
    /** Apps whose notifications are never kept (the user unticked them). */
    const val EXCLUDED = "notif_history_excluded"
    fun excluded(context: Context): Set<String> = prefs(context).getStringSet(EXCLUDED, emptySet()).orEmpty()
    fun setExcluded(context: Context, packages: Set<String>) = prefs(context).edit().putStringSet(EXCLUDED, packages).apply()
    fun keepDays(context: Context) = prefs(context).getInt(KEEP_DAYS, 7).takeIf { it in keepChoices } ?: 7
    fun setKeepDays(context: Context, days: Int) {
        prefs(context).edit().putInt(KEEP_DAYS, days).apply()
        io.execute { prune(context, force = true) }
    }

    private fun db(context: Context): SQLiteDatabase =
        (helper ?: synchronized(this) { helper ?: Helper(context.applicationContext).also { helper = it } }).writableDatabase

    /** Records a posted notification when history is on (skips ongoing ones, group summaries and repeats). */
    fun record(context: Context, sbn: StatusBarNotification) {
        if (!enabled(context)) return
        val n = sbn.notification
        if (n.flags and (Notification.FLAG_ONGOING_EVENT or Notification.FLAG_FOREGROUND_SERVICE or Notification.FLAG_GROUP_SUMMARY) != 0) return
        if (sbn.packageName == context.packageName || sbn.packageName in excluded(context)) return
        val extras = n.extras
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty().take(300)
        val text = (extras.getCharSequence(Notification.EXTRA_BIG_TEXT) ?: extras.getCharSequence(Notification.EXTRA_TEXT)
            ?: extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)?.joinToString("\n"))?.toString().orEmpty().take(2000)
        if (title.isBlank() && text.isBlank()) return
        val app = context.applicationContext
        io.execute {
            runCatching {
                val db = db(app)
                // An app updating the same notification with the same words is not a new entry.
                db.rawQuery("SELECT title, body FROM entries WHERE nkey = ? ORDER BY posted DESC LIMIT 1", arrayOf(sbn.key)).use { c ->
                    if (c.moveToFirst() && c.getString(0) == title && c.getString(1) == text) return@runCatching
                }
                db.insert("entries", null, ContentValues().apply {
                    put("nkey", sbn.key); put("pkg", sbn.packageName); put("title", title); put("body", text); put("posted", sbn.postTime)
                })
                prune(app)
                changes.value++
            }
        }
    }

    /** Drops entries older than the chosen period (at most hourly unless [force]). */
    private fun prune(context: Context, force: Boolean = false) {
        val now = System.currentTimeMillis()
        if (!force && now - lastPrune < 3_600_000) return
        lastPrune = now
        val days = keepDays(context)
        if (days == 0) return
        runCatching { db(context).delete("entries", "posted < ?", arrayOf((now - days * 86_400_000L).toString())) }
        changes.value++
    }

    /** Newest first. Call off the main thread. */
    fun all(context: Context): List<Entry> {
        prune(context)
        return runCatching {
            db(context).rawQuery("SELECT id, pkg, title, body, posted FROM entries ORDER BY posted DESC LIMIT 5000", null).use { c ->
                buildList { while (c.moveToNext()) add(Entry(c.getLong(0), c.getString(1), c.getString(2), c.getString(3), c.getLong(4))) }
            }
        }.getOrDefault(emptyList())
    }

    fun delete(context: Context, id: Long) { val app = context.applicationContext; io.execute { runCatching { db(app).delete("entries", "id = ?", arrayOf(id.toString())) }; changes.value++ } }
    fun clear(context: Context) { val app = context.applicationContext; io.execute { runCatching { db(app).delete("entries", null, null) }; changes.value++ } }

    private class Helper(context: Context) : SQLiteOpenHelper(context, File(context.noBackupFilesDir, "notification_history.db").path, null, 1) {
        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL("CREATE TABLE entries (id INTEGER PRIMARY KEY AUTOINCREMENT, nkey TEXT NOT NULL, pkg TEXT NOT NULL, title TEXT NOT NULL, body TEXT NOT NULL, posted INTEGER NOT NULL)")
            db.execSQL("CREATE INDEX entries_posted ON entries(posted)")
            db.execSQL("CREATE INDEX entries_key ON entries(nkey)")
        }
        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
    }
}
