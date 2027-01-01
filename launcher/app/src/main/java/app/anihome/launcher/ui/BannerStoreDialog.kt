package app.anihome.launcher.ui

import android.graphics.BitmapFactory
import android.view.View
import android.graphics.drawable.ColorDrawable
import android.widget.ImageButton
import app.anihome.launcher.R
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.ViewGroup
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import app.anihome.launcher.banners.BannerApiException
import app.anihome.launcher.banners.BannerEntry
import app.anihome.launcher.banners.BannerRepository
import app.anihome.launcher.banners.BannerRules
import app.anihome.launcher.banners.SiteMatcher
import app.anihome.launcher.data.HomeTile
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** Browse locally. Selecting a banner only loads the existing crop editor; save remains explicit. */
class BannerStoreDialog(private val activity: AppCompatActivity, private val tile: HomeTile,
    private val onSelect: (File) -> Unit) {
    private val repository = BannerRepository(activity)
    private val scope = CoroutineScope(activity.lifecycleScope.coroutineContext + SupervisorJob(activity.lifecycleScope.coroutineContext[Job]))
    private var entries = emptyList<BannerEntry>()
    private var suggestedEntry: BannerEntry? = null
    private var suggestedFor: List<BannerEntry>? = null
    private var allowNetwork = false
    private var favouritesOnly = true
    private lateinit var status: TextView
    private lateinit var refreshButton: ImageButton
    private var statusDetails = ""
    private var retryOffered = false
    private var networkGeneration = 0
    private lateinit var adapter: Banners
    private lateinit var dialog: androidx.appcompat.app.AppCompatDialog
    private lateinit var query: EditText
    private lateinit var loading: android.widget.ProgressBar
    private fun dp(value: Int) = (value * activity.resources.displayMetrics.density).toInt()

    fun show() {
        val metrics = activity.resources.displayMetrics
        val widthDp = metrics.widthPixels / metrics.density
        val wide = widthDp >= 700
        val root = LinearLayout(activity).apply {
            orientation = if (wide) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL; setBackgroundColor(Marquee.INK)
        }
        // The banner made for this tile, on its own colour, ready to use. Hidden when the store has none.
        hero = Hero(wide)
        root.addView(hero.view, if (wide) LinearLayout.LayoutParams(dp(300), -1) else LinearLayout.LayoutParams(-1, dp(196)))
        val wall = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(12), dp(10), dp(12), 0) }
        root.addView(wall, if (wide) LinearLayout.LayoutParams(0, -1, 1f) else LinearLayout.LayoutParams(-1, 0, 1f))
        val toolbar = LinearLayout(activity).apply { gravity = Gravity.CENTER_VERTICAL }
        toolbar.addView(Marquee.title(activity, "Banner store").apply { setPadding(dp(4), 0, 0, 0) }, LinearLayout.LayoutParams(0, -2, 1f))
        refreshButton = Marquee.icon(activity, R.drawable.ic_refresh, "Refresh banners") { reload(true, retryOffered) }
        toolbar.addView(refreshButton)
        toolbar.addView(Marquee.icon(activity, R.drawable.ic_close, "Close banners") { dialog.dismiss() })
        wall.addView(toolbar)
        query = EditText(activity).apply {
            hint = "Search banners"; isSingleLine = true; textSize = 16f
            setTextColor(Marquee.CREAM); setHintTextColor(Marquee.HAZE); setBackgroundColor(Marquee.DUSK)
            setCompoundDrawablesWithIntrinsicBounds(R.drawable.ic_search, 0, 0, 0)
            compoundDrawablePadding = dp(10); setPadding(dp(14), 0, dp(14), 0)
        }
        val filters = LinearLayout(activity)
        fun tab(label: String, suggested: Boolean) = Marquee.Tab(activity).apply {
            text = label; isSelected = favouritesOnly == suggested
            setOnClickListener {
                favouritesOnly = suggested
                for (i in 0 until filters.childCount) filters.getChildAt(i).let { it.isSelected = it === this }
                filter()
            }
        }
        filters.addView(tab("Picks", true)); filters.addView(tab("All banners", false))
        if (wide) wall.addView(LinearLayout(activity).apply {
            gravity = Gravity.CENTER_VERTICAL; addView(filters); addView(query, LinearLayout.LayoutParams(0, dp(44), 1f).apply { marginStart = dp(12) })
        }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })
        else { wall.addView(query, LinearLayout.LayoutParams(-1, dp(46))); wall.addView(filters) }
        status = TextView(activity).apply {
            textSize = 12f; setTextColor(Marquee.HAZE); setPadding(dp(4), dp(8), dp(4), dp(8))
            visibility = View.GONE
            setOnClickListener {
                if (statusDetails.isNotBlank()) MaterialAlertDialogBuilder(activity).setTitle("Banner updates")
                    .setMessage(statusDetails).setPositiveButton("OK", null).show()
            }
        }
        wall.addView(status)
        adapter = Banners()
        val grid = RecyclerView(activity).apply {
            itemAnimator = null // Banners appear at once instead of fading in.
            layoutManager = GridLayoutManager(activity, if (widthDp >= 1100) 4 else if (wide) 3 else 2)
            this.adapter = this@BannerStoreDialog.adapter
            clipToPadding = false; setPadding(0, 0, 0, dp(16))
        }
        // The list comes from the online store; a spinner shows until it arrives.
        loading = android.widget.ProgressBar(activity).apply {
            isIndeterminate = true; indeterminateTintList = android.content.res.ColorStateList.valueOf(Marquee.EMBER)
            contentDescription = "Loading banners"; visibility = View.GONE
        }
        val listArea = android.widget.FrameLayout(activity).apply {
            addView(grid, android.widget.FrameLayout.LayoutParams(-1, -1))
            addView(loading, android.widget.FrameLayout.LayoutParams(dp(48), dp(48), Gravity.CENTER))
        }
        wall.addView(listArea, LinearLayout.LayoutParams(-1, 0, 1f))
        dialog = androidx.appcompat.app.AppCompatDialog(activity).apply { setContentView(root) }
        dialog.setOnDismissListener { scope.cancel() }
        query.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) { filter() }
            override fun afterTextChanged(s: Editable?) = Unit
        })
        dialog.show()
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Marquee.INK))
            setLayout(-1, -1); setDimAmount(0f)
            HomeFullscreen.apply(this)
            setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        }
        // Opening the store is a request to browse it: fetch the current list and let previews
        // download. Offline (or paused), it falls back to the saved list and cached banners.
        // Previously it opened offline-only, so any banner not already on the device stayed blank.
        openFast()
    }
    /**
     * Opens straight away from the list already on the device (saved from the last visit, or the
     * one that ships with the app), with previews downloading as they scroll into view; the store's
     * current list is fetched in the background and swapped in when it arrives. Only a first visit
     * with nothing saved waits, and it says what it is doing.
     */
    private fun openFast() {
        networkGeneration++
        val generation = networkGeneration
        repository.recent()?.let { entries = it; filter() }
        scope.launch {
            val saved = withContext(Dispatchers.IO) { runCatching { repository.catalog() }.getOrDefault(emptyList()) }
            val paused = withContext(Dispatchers.IO) { repository.cooldownReason() }
            if (generation != networkGeneration) return@launch
            if (saved.isNotEmpty()) {
                allowNetwork = paused == null
                if (entries !== saved) { entries = saved; filter() }
            } else { loading.visibility = View.VISIBLE; setStatus("Connecting to the banner store…") }
            if (paused != null) { loading.visibility = View.GONE; setStatus("Offline banners · Tap for details", "$paused Use the refresh icon to retry. Banners you already downloaded still work."); return@launch }
            val fresh = withContext(Dispatchers.IO) { runCatching { repository.catalog(refresh = true) } }
            if (generation != networkGeneration) return@launch
            loading.visibility = View.GONE
            fresh.onSuccess { latest ->
                allowNetwork = true; retryOffered = false; refreshLabel(false)
                if (latest != entries) { entries = latest; filter() } else setStatus(null)
                if (status.text == "Connecting to the banner store…") setStatus(null)
            }.onFailure { error -> if (entries.isEmpty()) showFailure(error) else setStatus(null) }
        }
    }
    private fun setStatus(message: String?, details: String = "") {
        status.text = message; statusDetails = details
        status.visibility = if (message.isNullOrBlank()) View.GONE else View.VISIBLE
        status.contentDescription = if (details.isBlank()) message else "$message. Tap for details."
    }
    private fun refreshLabel(retry: Boolean) {
        refreshButton.contentDescription = if (retry) "Retry banner updates" else "Refresh banners"
        refreshButton.tooltipText = refreshButton.contentDescription
    }
    /** The banner the matching rules pick for this tile (same rules as automatic banners). */
    private fun filter() {
        val prepared = opening?.takeIf { it.catalog === entries && it.tile == tile }
        if (suggestedFor !== entries) { suggestedEntry = if (prepared != null) prepared.suggestion else suggestion(entries, tile); suggestedFor = entries }
        val text = BannerRules.normalizedName(query.text.toString())
        val visible = if (prepared != null && text.isEmpty() && favouritesOnly) prepared.items
            else arrange(entries, tile, suggestedEntry, text, favouritesOnly)
        hero.show(suggestedEntry ?: entries.firstOrNull { BannerRules.matches(it, tile.packageName, tile.label, tile.url) })
        adapter.items = visible
        adapter.notifyDataSetChanged()
        if (entries.isNotEmpty() && visible.isEmpty()) setStatus("No banners found")
        else if (status.text == "No banners found") setStatus(null)
    }
    private fun showFailure(error: Throwable) {
        val api = error as? BannerApiException
        allowNetwork = false
        retryOffered = true; refreshLabel(true)
        val reason = api?.friendlyReason ?: "The online banner source is unavailable."
        setStatus("Offline banners · Tap for details", "$reason Banners you already downloaded still work. Online checks are paused; use the refresh icon to retry. No account or access token is needed.")
    }
    private fun reload(refresh: Boolean, retry: Boolean = false) {
        if (refresh) { allowNetwork = false; networkGeneration++ }
        val generation = networkGeneration
        setStatus(null)
        loading.visibility = View.VISIBLE
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                if (retry) repository.clearCooldown()
                runCatching { repository.catalog(refresh) }
            }
            if (generation != networkGeneration) return@launch
            loading.visibility = View.GONE
            entries = result.getOrNull() ?: withContext(Dispatchers.IO) { runCatching { repository.catalog() }.getOrDefault(emptyList()) }
            if (refresh && result.isSuccess) { allowNetwork = true; retryOffered = false; refreshLabel(false) }
            filter()
            setStatus(if (entries.isEmpty()) "No banners available · Use Your photos on the previous screen" else null)
            val pausedReason = withContext(Dispatchers.IO) { repository.cooldownReason() }
            if (result.isFailure && refresh) showFailure(result.exceptionOrNull()!!)
            else if (pausedReason != null) {
                retryOffered = true; refreshLabel(true)
                setStatus("Offline banners · Tap for details", "$pausedReason Use the refresh icon to retry. Banners you already downloaded still work.")
            }
        }
    }
    companion object {
        /** What the store opens with for a tile: its suggested banner and the suggested list, in order. */
        private class Opening(val catalog: List<BannerEntry>, val tile: HomeTile, val suggestion: BannerEntry?, val items: List<BannerEntry>)
        @Volatile private var opening: Opening? = null
        private const val FIRST_SCREEN = 16

        /** Called from the editor in front of the store, so that opening it has nothing left to wait for. */
        suspend fun prepare(context: android.content.Context, tile: HomeTile) = withContext(Dispatchers.IO) {
            runCatching {
                val repository = BannerRepository(context.applicationContext)
                val catalog = repository.catalog()
                val suggestion = suggestion(catalog, tile)
                val items = arrange(catalog, tile, suggestion, "", favouritesOnly = true)
                opening = Opening(catalog, tile, suggestion, items)
                items.take(FIRST_SCREEN).filter { pictures.get(it.sha256) == null }
                    .forEach { entry -> repository.preview(entry)?.let { pictures.put(entry.sha256, it) } }
            }
            Unit
        }
        private fun suggestion(catalog: List<BannerEntry>, tile: HomeTile) =
            if (tile.isApp) null else SiteMatcher.match(catalog, tile.url, tile.label)
        private fun isMatch(entry: BannerEntry, suggestion: BannerEntry?, tile: HomeTile) =
            entry == suggestion || BannerRules.matches(entry, tile.packageName, tile.label, tile.url)
        private fun arrange(catalog: List<BannerEntry>, tile: HomeTile, suggestion: BannerEntry?, text: String, favouritesOnly: Boolean): List<BannerEntry> {
            val visible = catalog.filter { entry ->
                if (text.isNotEmpty()) BannerRules.normalizedName(entry.name).contains(text) || entry.aliases.any { name -> BannerRules.normalizedName(name).contains(text) }
                else !favouritesOnly || entry.tabletPriority >= 60 || isMatch(entry, suggestion, tile)
            }
            return BannerRules.ordered(visible, tile.packageName, tile.label, tile.url).sortedByDescending { it == suggestion }
        }
        /** Decoded previews, shared between openings of the store so scrolling back is instant. */
        private val pictures = object : android.util.LruCache<String, android.graphics.Bitmap>(24 * 1024) {
            override fun sizeOf(key: String, value: android.graphics.Bitmap) = value.byteCount / 1024
        }
    }
    private lateinit var hero: Hero
    /** The tile's own banner, large, flooding its side of the store with its colour. */
    private inner class Hero(private val wide: Boolean) {
        private val picture = ImageView(activity).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP; clipToOutline = true; elevation = dp(10).toFloat()
            // Shown as it will look on Home, with Home's corners.
            background = android.graphics.drawable.GradientDrawable().apply { setColor(Marquee.DUSK); cornerRadius = activity.resources.getDimension(R.dimen.tile_radius) }
        }
        private val title = Marquee.title(activity, tile.label, if (wide) 34f else 24f).apply { maxLines = 2 }
        private val note = Marquee.note(activity, "Made for ${tile.label}").apply { textSize = 14f; maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END }
        private val use = Marquee.action(activity, "Use this banner") { entry?.let { choose(it) } }
        private val streaks = object : View(activity) {
            private val slab = Marquee.Lean(0x14FFFFFF)
            override fun onDraw(canvas: android.graphics.Canvas) {
                // The icon's leaning banners, large and faint, behind the artwork.
                val w = (width * .42f).toInt()
                for (x in intArrayOf((width * .16f).toInt(), (width * .72f).toInt())) { slab.setBounds(x, 0, x + w, height); slab.draw(canvas) }
            }
        }
        private var entry: BannerEntry? = null
        private var job: Job? = null
        val view = android.widget.FrameLayout(activity).apply {
            visibility = View.GONE; addView(streaks, android.widget.FrameLayout.LayoutParams(-1, -1))
            val words = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL; gravity = if (wide) Gravity.NO_GRAVITY else Gravity.CENTER_VERTICAL
                addView(title); addView(note, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4) })
                if (wide) addView(View(activity), LinearLayout.LayoutParams(-1, 0, 1f))
                addView(use, LinearLayout.LayoutParams(-1, dp(52)).apply { if (!wide) topMargin = dp(12) })
            }
            addView(LinearLayout(activity).apply {
                orientation = if (wide) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(20), dp(if (wide) 40 else 16), dp(20), dp(20)); clipToPadding = false
                if (wide) { addView(picture, LinearLayout.LayoutParams(dp(260), dp(160))); addView(words, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = dp(24) }) }
                else { addView(picture, LinearLayout.LayoutParams(0, dp(104), 1f)); addView(words, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(16) }) }
            }, android.widget.FrameLayout.LayoutParams(-1, -1))
        }
        fun show(next: BannerEntry?) {
            if (next?.sha256 == entry?.sha256 && next != null) return
            entry = next; job?.cancel()
            if (next == null) { view.visibility = View.GONE; return }
            view.visibility = View.VISIBLE; title.text = next.name
            pictures.get(next.sha256)?.let(::paint) ?: run { job = scope.launch {
                withContext(Dispatchers.IO) { runCatching { repository.preview(next) }.getOrNull() }?.let { pictures.put(next.sha256, it); if (entry === next) paint(it) }
            } }
        }
        private fun paint(bitmap: android.graphics.Bitmap) {
            picture.setImageBitmap(bitmap); picture.contentDescription = entry?.name
            val color = Marquee.dim(Marquee.colorOf(android.graphics.drawable.BitmapDrawable(activity.resources, bitmap)), .18f)
            view.setBackgroundColor(color); title.setTextColor(Marquee.on(color)); note.setTextColor(androidx.core.graphics.ColorUtils.setAlphaComponent(Marquee.on(color), 210))
            // Cream or ink, not ember: it has to stand out on any brand's colour.
            val face = Marquee.on(color)
            use.background = Marquee.press(activity, Marquee.Lean(face), Marquee.Lean(-1)); use.setTextColor(Marquee.on(face))
        }
    }
    private fun choose(entry: BannerEntry, holder: Holder? = null) {
        scope.launch {
            if (holder?.id == entry.id) holder.spinner.visibility = View.VISIBLE
            val result = withContext(Dispatchers.IO) { runCatching { repository.image(entry, allowNetwork) } }
            val file = result.getOrNull()
            val error = result.exceptionOrNull()
            if (holder?.id == entry.id) holder.spinner.visibility = View.GONE
            if (file != null) { dialog.dismiss(); onSelect(file) }
            else if ((error as? BannerApiException)?.paused == true) showFailure(error)
            else if (allowNetwork) setStatus("Couldn't load ${entry.name}", (error as? BannerApiException)?.friendlyReason ?: "Check your connection, then tap the banner again.")
            else setStatus("Banner unavailable offline", "Refresh to update, or use Your photos on the previous screen.")
        }
    }
    private inner class Banners : RecyclerView.Adapter<Holder>() {
        var items = emptyList<BannerEntry>()
        override fun getItemCount() = items.size
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
            // A wall of posters: the artwork alone, nearly touching. Its name is on it already.
            val image = object : androidx.appcompat.widget.AppCompatImageView(activity) {
                override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                    val width = View.MeasureSpec.getSize(widthMeasureSpec)
                    super.onMeasure(widthMeasureSpec, View.MeasureSpec.makeMeasureSpec((width / 1.62f).toInt(), View.MeasureSpec.EXACTLY))
                }
            }.apply { scaleType = ImageView.ScaleType.CENTER_CROP; setBackgroundColor(Marquee.DUSK) }
            val spinner = android.widget.ProgressBar(activity).apply {
                isIndeterminate = true; indeterminateTintList = android.content.res.ColorStateList.valueOf(0x99FFFFFF.toInt())
            }
            val missing = Marquee.title(activity, "", 16f).apply { setTextColor(Marquee.HAZE); gravity = Gravity.CENTER; maxLines = 2; setPadding(dp(8), 0, dp(8), 0) }
            val card = android.widget.FrameLayout(activity).apply {
                isFocusable = true; isClickable = true; foreground = Marquee.press(activity)
                layoutParams = RecyclerView.LayoutParams(-1, -2).apply { setMargins(dp(2), dp(2), dp(2), dp(2)) }
                addView(image, android.widget.FrameLayout.LayoutParams(-1, -2))
                addView(spinner, android.widget.FrameLayout.LayoutParams(dp(28), dp(28), Gravity.CENTER))
                addView(missing, android.widget.FrameLayout.LayoutParams(-1, -2, Gravity.CENTER))
            }
            return Holder(card, image, spinner, missing)
        }
        override fun onBindViewHolder(holder: Holder, position: Int) {
            val entry = items[position]
            val generation = networkGeneration
            holder.job?.cancel(); holder.id = entry.id
            val ready = pictures.get(entry.sha256)
            holder.image.setImageBitmap(ready)
            holder.spinner.visibility = View.GONE; holder.missing.visibility = View.GONE
            val matched = isMatch(entry, suggestedEntry, tile)
            holder.missing.text = entry.name; holder.card.tooltipText = entry.name
            holder.card.contentDescription = if (matched) "${entry.name}, suggested for ${tile.label}" else "${entry.name}, preview banner"
            holder.card.setOnClickListener { choose(entry, holder) }
            if (ready != null) return
            holder.job = scope.launch {
                val result = withContext(Dispatchers.IO) {
                    runCatching {
                        // Packed with the app: no download needed to browse. Only a banner newer
                        // than this app version has to come from the store (with a spinner).
                        repository.preview(entry)?.let { return@runCatching it }
                        withContext(Dispatchers.Main) { if (holder.id == entry.id) holder.spinner.visibility = View.VISIBLE }
                        val file = repository.image(entry, allowNetwork)
                        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                        BitmapFactory.decodeFile(file.absolutePath, bounds)
                        require(bounds.outWidth > 0 && bounds.outHeight > 0)
                        var sample = 1
                        while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 512) sample *= 2
                        BitmapFactory.decodeFile(file.absolutePath, BitmapFactory.Options().apply { inSampleSize = sample })
                    }
                }
                val bitmap = result.getOrNull()
                // Only a paused/limited source takes the store offline; one missing banner just stays blank.
                val error = result.exceptionOrNull()
                if (generation == networkGeneration && (error as? BannerApiException)?.paused == true) showFailure(error)
                if (bitmap != null) pictures.put(entry.sha256, bitmap)
                if (holder.id == entry.id) {
                    holder.image.setImageBitmap(bitmap)
                    holder.spinner.visibility = View.GONE
                    holder.missing.visibility = if (bitmap == null) View.VISIBLE else View.GONE
                }
            }
        }
        override fun onViewRecycled(holder: Holder) { holder.job?.cancel(); holder.id = null; holder.image.setImageDrawable(null) }
    }
    private class Holder(val card: View, val image: ImageView, val spinner: View, val missing: TextView) : RecyclerView.ViewHolder(card) {
        var id: String? = null; var job: Job? = null
    }
}
