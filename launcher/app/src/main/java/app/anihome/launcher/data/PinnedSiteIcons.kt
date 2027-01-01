package app.anihome.launcher.data

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File

/**
 * A pinned site arrives with the icon its browser gave the shortcut, usually marked with, or
 * simply being, the browser's own. This saves the website's icon in its place, once. Until that
 * works (offline, or a site without a usable icon) the shortcut's icon stays.
 */
object PinnedSiteIcons {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Mutex()
    /** Tried since AniHome started; a site that failed gets another chance next time. */
    private val tried = HashSet<Long>()

    fun needsIcon(tile: HomeTile) = tile.isShortcut && tile.url != null && tile.iconPath?.let { File(it).name.startsWith("web-") } != true

    /** [again] after pinning a site anew: its shortcut icon has just replaced the saved one. */
    fun ensure(context: Context, tiles: List<HomeTile>, again: Boolean = false) {
        val app = context.applicationContext
        val waiting = tiles.filter { needsIcon(it) && synchronized(tried) { tried.add(it.id) || again } }
        if (waiting.isEmpty()) return
        scope.launch {
            lock.withLock {
                val store = TileStore(app)
                for (tile in waiting) {
                    val path = SiteIcons.fetch(app, tile.id, tile.url!!) ?: continue
                    val now = store.byId(tile.id)
                    if (now == null || !now.isShortcut) { File(path).delete(); continue } // Removed meanwhile.
                    store.setIcon(tile.id, path, TileColors.fromIcon(IconCache.fileIcon(path)))
                    now.iconPath?.takeIf { it != path }?.let { IconCache.invalidateFile(it); File(it).delete() }
                    TileEvents.notifyChanged()
                }
            }
        }
    }
}
