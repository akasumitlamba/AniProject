package app.anihome.launcher.data

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.net.Uri
import java.io.File
import java.util.Locale

/** CRUD for home tiles. All calls are synchronous; callers run them off the main thread. */
class TileStore(context: Context, private val databaseOverride: android.database.sqlite.SQLiteDatabase? = null) {
    private val app = context.applicationContext
    private val db get() = databaseOverride ?: LauncherDb.get(app).writableDatabase

    fun all(): List<HomeTile> = db.query(TABLE, null, null, null, null, null, "position ASC, id ASC").use { c ->
        buildList { while (c.moveToNext()) add(c.toTile()) }
    }

    fun byId(id: Long): HomeTile? = db.query(TABLE, null, "id=?", arrayOf(id.toString()), null, null, null).use { c ->
        if (c.moveToFirst()) c.toTile() else null
    }

    fun hasApp(packageName: String, activityName: String?): Boolean {
        val selection = if (activityName == null) "kind=? AND package_name=?" else "kind=? AND package_name=? AND activity_name=?"
        val args = listOfNotNull(HomeTile.Kind.APP.name, packageName, activityName).toTypedArray()
        return db.query(TABLE, arrayOf("id"), "$selection AND shortcut_id IS NULL", args, null, null, null).use { it.count > 0 }
    }

    fun hasUrl(url: String): Boolean =
        db.query(TABLE, arrayOf("id"), "kind=? AND lower(url)=lower(?)", arrayOf(HomeTile.Kind.WEB.name, url), null, null, null)
            .use { it.count > 0 }

    fun hasHost(host: String): Boolean {
        val wanted = host.lowercase(Locale.ROOT).removePrefix("www.")
        return all().any { tile ->
            tile.url?.let { Uri.parse(it).host }?.lowercase(Locale.ROOT)?.removePrefix("www.") == wanted
        }
    }

    private fun newAppsAsIcons() = app.getSharedPreferences("anihome", Context.MODE_PRIVATE).getString(NEW_APP_STYLE, "banner") == "icon"

    fun addApp(label: String, packageName: String, activityName: String, color: Int?): HomeTile {
        val values = ContentValues().apply {
            put("kind", HomeTile.Kind.APP.name)
            put("label", label)
            put("package_name", packageName)
            put("activity_name", activityName)
            // AniHome Settings → Home screen → "Add apps as": banner (default) or icon.
            if (newAppsAsIcons()) { put("tile_style", "icon"); put("artwork_origin", "manual") }
            else put("artwork_origin", "pending")
            put("color", color)
            put("position", nextPosition())
            put("created_at", System.currentTimeMillis())
        }
        val id = db.insert(TABLE, null, values)
        return byId(id)!!
    }

    /** Platform shortcut identity is package + ID + user, independent of the normal app tile. */
    fun addShortcut(label: String, packageName: String, shortcutId: String, user: Long, iconPath: String?, siteUrl: String? = null): HomeTile {
        require(label.isNotBlank() && packageName.isNotBlank() && shortcutId.isNotBlank() && user >= 0)
        val selection = "package_name=? AND shortcut_id=? AND shortcut_user=?"
        val args = arrayOf(packageName, shortcutId, user.toString())
        val existing = db.query(TABLE, arrayOf("id"), selection, args, null, null, null).use { if (it.moveToFirst()) it.getLong(0) else null }
        val previousIcon = existing?.let { byId(it)?.iconPath }
        val values = ContentValues().apply {
            put("kind", HomeTile.Kind.APP.name)
            // Re-pinning updates the shortcut, but must preserve the user's Home name.
            if (existing == null) put("label", label.trim().take(200))
            put("package_name", packageName)
            put("shortcut_id", shortcutId); put("shortcut_user", user)
            // Website shortcuts (e.g. AniBrave fullscreen sites) may name their site; used only to
            // pick the matching store banner. Opening still goes through the shortcut itself.
            siteUrl?.takeIf { it.startsWith("https://") || it.startsWith("http://") }?.let { put("url", it.take(2048)) }
            if (iconPath != null) put("icon_path", iconPath)
        }
        val id = if (existing != null) { db.update(TABLE, values, "id=?", arrayOf(existing.toString())); existing }
        else {
            values.put("position", nextPosition()); values.put("created_at", System.currentTimeMillis())
            values.put("artwork_origin", "pending") // A matching store banner may replace the shortcut icon.
            db.insertOrThrow(TABLE, null, values)
        }
        if (iconPath != null && previousIcon != null && previousIcon != iconPath) {
            IconCache.invalidateFile(previousIcon); File(previousIcon).delete()
        }
        return byId(id)!!
    }

    fun addWeb(label: String, url: String, color: Int?): HomeTile {
        val values = ContentValues().apply {
            put("kind", HomeTile.Kind.WEB.name)
            put("label", label)
            put("url", url)
            put("artwork_origin", "pending") // A store banner for this site replaces the favicon.
            put("color", color)
            put("position", nextPosition())
            put("created_at", System.currentTimeMillis())
        }
        val id = db.insert(TABLE, null, values)
        return byId(id)!!
    }

    /** Batch additions are atomic and skip existing tiles rather than replacing artwork. */
    fun addApps(apps: List<InstalledApp>): Int {
        val database = db
        database.beginTransaction()
        try {
            var added = 0
            apps.distinctBy { it.component }.forEach { app ->
                if (!hasApp(app.packageName, app.activityName)) {
                    addApp(app.label, app.packageName, app.activityName, null); added++
                }
            }
            database.setTransactionSuccessful()
            return added
        } finally { database.endTransaction() }
    }

    fun addSites(sites: List<Pair<String, String>>): List<HomeTile> {
        val database = db
        database.beginTransaction()
        try {
            val added = sites.mapNotNull { (url, label) -> if (hasUrl(url)) null else addWeb(label, url, null) }
            database.setTransactionSuccessful()
            return added
        } finally { database.endTransaction() }
    }

    fun rename(id: Long, label: String) {
        if (label.isBlank()) return
        db.update(TABLE, ContentValues().apply { put("label", label.trim().take(200)) }, "id=?", arrayOf(id.toString()))
    }

    fun setUrl(id: Long, url: String) {
        require(url.startsWith("https://", true) || url.startsWith("http://", true))
        db.update(TABLE, ContentValues().apply { put("url", url.take(2048)) }, "id=?", arrayOf(id.toString()))
    }

    fun addedAt(id: Long): Long = db.query(TABLE, arrayOf("created_at"), "id=?", arrayOf(id.toString()), null, null, null)
        .use { if (it.moveToFirst()) it.getLong(0) else 0L }

    fun setIcon(id: Long, iconPath: String?, color: Int?) {
        val values = ContentValues().apply {
            put("icon_path", iconPath)
            if (color != null) put("color", color)
        }
        db.update(TABLE, values, "id=?", arrayOf(id.toString()))
    }

    /** A late colour computation must never restore an outdated icon or colour. */
    fun backfillColor(id: Long, expectedIconPath: String?, color: Int): Boolean = db.update(
        TABLE, ContentValues().apply { put("color", color) },
        "id=? AND color IS NULL AND " + if (expectedIconPath == null) "icon_path IS NULL" else "icon_path=?",
        if (expectedIconPath == null) arrayOf(id.toString()) else arrayOf(id.toString(), expectedIconPath)
    ) == 1

    fun setArtwork(id: Long, path: String?) {
        val previous = byId(id)?.artworkPath
        db.update(TABLE, ContentValues().apply { put("artwork_path", path); put("artwork_origin", "manual") }, "id=?", arrayOf(id.toString()))
        previous?.let { IconCache.invalidateFile(it); if (it != path) File(it).delete() }
    }

    /**
     * Icon keeps any banner the tile had, so switching back restores it. A tile that never had
     * one (added as an icon) is queued for the store's banner when it becomes a banner tile.
     */
    fun setTileStyle(id: Long, icon: Boolean) {
        db.update(TABLE, ContentValues().apply {
            put("tile_style", if (icon) "icon" else "banner")
            if (icon) put("artwork_origin", "manual")
        }, "id=? AND kind=? AND shortcut_id IS NULL", arrayOf(id.toString(), HomeTile.Kind.APP.name))
        if (!icon) db.update(TABLE, ContentValues().apply { put("artwork_origin", "pending") },
            "id=? AND artwork_path IS NULL", arrayOf(id.toString()))
    }

    /** Compare-and-set protects a manual selection/reset, including a late download race. */
    fun finishAutomaticArtwork(id: Long, path: String?): Boolean = db.update(TABLE, ContentValues().apply {
        put("artwork_path", path); put("artwork_origin", if (path == null) "icon" else "automatic")
    }, "id=? AND artwork_origin='pending' AND tile_style='banner' AND artwork_path IS NULL",
        arrayOf(id.toString())) == 1

    /**
     * One-time backfill: website and shortcut tiles predating automatic banners were never
     * checked. Only tiles without chosen artwork are queued; manual images are untouched.
     */
    fun queueMissingBanners(): Int = db.update(TABLE, ContentValues().apply { put("artwork_origin", "pending") },
        "artwork_path IS NULL AND tile_style='banner' AND artwork_origin<>'pending' AND (kind=? OR shortcut_id IS NOT NULL)",
        arrayOf(HomeTile.Kind.WEB.name))

    fun remove(id: Long, updatePins: Boolean = true, preserveAssets: Boolean = false) {
        val removed = byId(id) ?: return
        if (removed.isShortcut && updatePins) {
            val user = app.getSystemService(android.os.UserManager::class.java)
                .getUserForSerialNumber(removed.shortcutUser ?: -1)
                ?: error("Shortcut profile is unavailable")
            val remaining = all().filter { it.id != id && it.packageName == removed.packageName && it.shortcutUser == removed.shortcutUser }.mapNotNull { it.shortcutId }
            app.getSystemService(android.content.pm.LauncherApps::class.java).pinShortcuts(removed.packageName!!, remaining, user)
        }
        db.delete(TABLE, "id=?", arrayOf(id.toString()))
        SiteLinks.forget(app, removed)
        if (!preserveAssets) discardAssets(removed)
    }

    fun discardAssets(removed: HomeTile) {
        removed.artworkPath?.let { IconCache.invalidateFile(it); File(it).delete() }
        removed.iconPath?.let { runCatching { File(it).delete() } }
    }

    /** Restores the same identity, placement and artwork after an ordinary removal. */
    fun restore(tile: HomeTile) {
        require(!tile.isShortcut) { "Platform shortcuts require pin approval" }
        db.insertOrThrow(TABLE, null, ContentValues().apply {
            put("id", tile.id); put("kind", tile.kind.name); put("label", tile.label)
            put("package_name", tile.packageName); put("activity_name", tile.activityName)
            put("url", tile.url); put("icon_path", tile.iconPath); put("artwork_path", tile.artworkPath); put("artwork_origin", tile.artworkOrigin); put("tile_style", tile.tileStyle)
            put("color", tile.color); put("position", tile.position); put("created_at", System.currentTimeMillis())
        })
    }

    fun removePackage(packageName: String): Int {
        val removed = db.query(TABLE, arrayOf("id"), "package_name=?", arrayOf(packageName), null, null, null).use { c ->
            buildList { while (c.moveToNext()) add(c.getLong(0)) }
        }
        removed.forEach { remove(it, updatePins = false) }
        return removed.size
    }

    /** Persist a new order after a drag; [orderedIds] is the complete grid order. */
    fun reorder(orderedIds: List<Long>) {
        val database = db
        database.beginTransaction()
        try {
            orderedIds.forEachIndexed { index, id ->
                database.update(TABLE, ContentValues().apply { put("position", index) }, "id=?", arrayOf(id.toString()))
            }
            database.setTransactionSuccessful()
        } finally {
            database.endTransaction()
        }
    }

    private fun nextPosition(): Int = db.rawQuery("SELECT COALESCE(MAX(position), -1) + 1 FROM $TABLE", null).use { c ->
        if (c.moveToFirst()) c.getInt(0) else 0
    }

    private fun Cursor.toTile() = HomeTile(
        id = getLong(getColumnIndexOrThrow("id")),
        kind = HomeTile.Kind.valueOf(getString(getColumnIndexOrThrow("kind"))),
        label = getString(getColumnIndexOrThrow("label")),
        packageName = getStringOrNull("package_name"),
        activityName = getStringOrNull("activity_name"),
        shortcutId = getStringOrNull("shortcut_id"),
        shortcutUser = getColumnIndexOrThrow("shortcut_user").let { if (isNull(it)) null else getLong(it) },
        url = getStringOrNull("url"),
        iconPath = getStringOrNull("icon_path"),
        artworkPath = getStringOrNull("artwork_path"),
        artworkOrigin = getString(getColumnIndexOrThrow("artwork_origin")),
        tileStyle = getString(getColumnIndexOrThrow("tile_style")),
        color = getColumnIndexOrThrow("color").let { if (isNull(it)) null else getInt(it) },
        position = getInt(getColumnIndexOrThrow("position")),
    )

    private fun Cursor.getStringOrNull(column: String): String? =
        getColumnIndexOrThrow(column).let { if (isNull(it)) null else getString(it) }

    companion object {
        /** Preference: how newly added apps appear on Home ("banner" or "icon"). */
        const val NEW_APP_STYLE = "new_app_style"
        private const val TABLE = "tiles"
    }
}
