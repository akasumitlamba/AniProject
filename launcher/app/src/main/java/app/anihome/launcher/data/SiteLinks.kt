package app.anihome.launcher.data

import android.content.Context

/**
 * Pinned sites whose link was edited in AniHome. The browser's own shortcut still points at the
 * original address, so these open from the tile's link instead.
 */
object SiteLinks {
    private fun prefs(context: Context) = context.getSharedPreferences("site_links", Context.MODE_PRIVATE)
    private fun key(tile: HomeTile) = "${tile.packageName}|${tile.shortcutId}|${tile.shortcutUser}"
    fun edited(context: Context, tile: HomeTile) = tile.isShortcut && tile.url != null && prefs(context).getBoolean(key(tile), false)
    fun markEdited(context: Context, tile: HomeTile) { if (tile.isShortcut) prefs(context).edit().putBoolean(key(tile), true).apply() }
    fun forget(context: Context, tile: HomeTile) { if (tile.isShortcut) prefs(context).edit().remove(key(tile)).apply() }
}
