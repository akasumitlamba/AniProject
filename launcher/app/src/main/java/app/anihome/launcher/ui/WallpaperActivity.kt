package app.anihome.launcher.ui

import android.app.WallpaperManager
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Point
import android.graphics.Rect
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.RecyclerView
import app.anihome.launcher.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Choose a wallpaper from AniHome's collection, the gallery or another app, then frame it for
 * this exact screen in portrait and in landscape (drag to move, pinch to zoom) and apply it.
 */
class WallpaperActivity : AppCompatActivity() {
    private val store by lazy { WallpaperStore(this) }
    private lateinit var grid: RecyclerView
    private lateinit var loading: ProgressBar
    private lateinit var message: TextView
    private lateinit var browse: View
    private lateinit var editor: View
    private lateinit var crop: WallpaperCropView
    private lateinit var orientationGroup: Marquee.Choices
    private lateinit var applyButton: android.widget.Button
    private var target = WallpaperManager.FLAG_SYSTEM or WallpaperManager.FLAG_LOCK
    private var image: Bitmap? = null
    private val items = mutableListOf<WallpaperStore.Item>()
    /** Collection headers and wallpapers, in display order. */
    private val rows = mutableListOf<Any>()
    /** null = all categories. Categories are the collection's folders on GitHub. */
    private var category: String? = null
    private lateinit var categories: LinearLayout
    private val thumbs = Dispatchers.IO.limitedParallelism(4)
    /** Decoded previews by content id; bounded, so a large collection doesn't fill memory. */
    private val previews = object : android.util.LruCache<String, Bitmap>(48 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount / 1024
    }

    private val picker = registerForActivityResult(ActivityResultContracts.GetContent()) { uri -> uri?.let(::edit) }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val (short, long) = screenSize()
        val widthDp = resources.displayMetrics.widthPixels / resources.displayMetrics.density
        val wide = widthDp >= 700
        val root = FrameLayout(this).apply { setBackgroundColor(Marquee.INK) }
        window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Marquee.INK))
        fun heading(text: String, back: () -> Unit) = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(Marquee.icon(this@WallpaperActivity, R.drawable.ic_back, "Back") { back() })
            addView(Marquee.title(this@WallpaperActivity, text), LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(4) })
        }

        // Browse: places down the side (across the top on phones), pictures filling the rest.
        val photos = Marquee.row(this, R.drawable.ic_gallery, "Your photos") { picker.launch("image/*") }
        val others = Marquee.row(this, R.drawable.ic_apps, "Other apps") {
            runCatching { startActivity(Intent.createChooser(Intent(Intent.ACTION_SET_WALLPAPER), "Choose wallpaper")) }
                .onFailure { Toast.makeText(this, "No other wallpaper apps are installed", Toast.LENGTH_SHORT).show() }
        }
        grid = RecyclerView(this).apply {
            itemAnimator = null
            layoutManager = androidx.recyclerview.widget.StaggeredGridLayoutManager(if (wide) 3 else 2, androidx.recyclerview.widget.StaggeredGridLayoutManager.VERTICAL)
            adapter = Thumbs(); clipToPadding = false; setPadding(0, 0, 0, dp(16))
        }
        loading = ProgressBar(this).apply { isIndeterminate = true; visibility = View.GONE; indeterminateTintList = android.content.res.ColorStateList.valueOf(Marquee.EMBER) }
        message = TextView(this).apply { textSize = 14f; setTextColor(Marquee.HAZE); gravity = Gravity.CENTER; visibility = View.GONE; setPadding(dp(24), 0, dp(24), 0) }
        val listArea = FrameLayout(this).apply {
            addView(grid, FrameLayout.LayoutParams(-1, -1))
            addView(loading, FrameLayout.LayoutParams(dp(48), dp(48), Gravity.CENTER))
            addView(message, FrameLayout.LayoutParams(-1, -2, Gravity.CENTER))
        }
        categories = LinearLayout(this).apply { orientation = if (wide) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL }
        val rail = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(heading("Wallpaper") { onBackPressedDispatcher.onBackPressed() })
            if (wide) {
                addView(android.widget.ScrollView(this@WallpaperActivity).apply { isVerticalScrollBarEnabled = false; addView(categories) }, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = dp(12) })
                addView(photos); addView(others)
            } else {
                addView(LinearLayout(this@WallpaperActivity).apply {
                    addView(photos, LinearLayout.LayoutParams(0, -2, 1f)); addView(others, LinearLayout.LayoutParams(0, -2, 1f))
                })
                addView(android.widget.HorizontalScrollView(this@WallpaperActivity).apply { isHorizontalScrollBarEnabled = false; addView(categories) })
            }
        }
        browse = LinearLayout(this).apply {
            orientation = if (wide) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
            addView(rail, if (wide) LinearLayout.LayoutParams(dp(236), -1).apply { marginEnd = dp(12) } else LinearLayout.LayoutParams(-1, -2))
            addView(listArea, if (wide) LinearLayout.LayoutParams(0, -1, 1f) else LinearLayout.LayoutParams(-1, 0, 1f))
        }
        root.addView(browse, FrameLayout.LayoutParams(-1, -1))

        // Edit: the whole picture with a portrait and a landscape frame at this screen's shape.
        crop = WallpaperCropView(this, short, long)
        val frameRow = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(12), 0, 0) }
        orientationGroup = Marquee.Choices(this, listOf("Portrait", "Landscape")) { index ->
            crop.orientation = if (index == 0) WallpaperCropView.Orientation.PORTRAIT else WallpaperCropView.Orientation.LANDSCAPE
        }
        crop.onSelect = { o -> orientationGroup.select(if (o == WallpaperCropView.Orientation.PORTRAIT) 0 else 1) }
        frameRow.addView(orientationGroup, LinearLayout.LayoutParams(0, -2, 1f))
        frameRow.addView(Marquee.icon(this, R.drawable.ic_refresh, "Reset this frame") { crop.reset() }, LinearLayout.LayoutParams(dp(48), dp(48)).apply { marginStart = dp(8) })
        val hint = TextView(this).apply {
            text = "Drag a frame to move it, pinch to resize it. Each one is what the screen shows when held that way."
            textSize = 13f; setTextColor(Marquee.HAZE); setPadding(dp(4), dp(10), dp(4), dp(16))
        }
        val targets = Marquee.Choices(this, listOf("Both", "Home", "Lock")) { index ->
            target = when (index) { 1 -> WallpaperManager.FLAG_SYSTEM; 2 -> WallpaperManager.FLAG_LOCK; else -> WallpaperManager.FLAG_SYSTEM or WallpaperManager.FLAG_LOCK }
        }
        applyButton = Marquee.action(this, "Set wallpaper") { apply() }
        val tools = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            if (wide) addView(heading("Frame it") { onBackPressedDispatcher.onBackPressed() })
            addView(frameRow); addView(hint)
            addView(Marquee.title(this@WallpaperActivity, "Show it on", 19f), LinearLayout.LayoutParams(-1, -2).apply { marginStart = dp(4); bottomMargin = dp(8) })
            addView(targets, LinearLayout.LayoutParams(-1, -2))
            if (wide) addView(View(this@WallpaperActivity), LinearLayout.LayoutParams(-1, 0, 1f))
            addView(applyButton, LinearLayout.LayoutParams(-1, dp(52)).apply { topMargin = dp(16) })
        }
        editor = LinearLayout(this).apply {
            orientation = if (wide) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL; visibility = View.GONE
            if (wide) { addView(tools, LinearLayout.LayoutParams(dp(300), -1).apply { marginEnd = dp(20) }); addView(crop, LinearLayout.LayoutParams(0, -1, 1f)) }
            else { addView(heading("Frame it") { onBackPressedDispatcher.onBackPressed() }); addView(crop, LinearLayout.LayoutParams(-1, 0, 1f)); addView(tools) }
        }
        root.addView(editor, FrameLayout.LayoutParams(-1, -1))
        setContentView(root)
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            view.updatePadding(left = bars.left + dp(16), top = bars.top + dp(12), right = bars.right + dp(16), bottom = bars.bottom + dp(12)); insets
        }
        onBackPressedDispatcher.addCallback(this, object : androidx.activity.OnBackPressedCallback(true) {
            override fun handleOnBackPressed() { if (editor.visibility == View.VISIBLE) showBrowse() else finish() }
        })
        loadCollection()
    }

    private fun screenSize(): Pair<Int, Int> {
        val bounds = if (Build.VERSION.SDK_INT >= 30) windowManager.maximumWindowMetrics.bounds else Rect().also {
            val m = android.util.DisplayMetrics(); @Suppress("DEPRECATION") windowManager.defaultDisplay.getRealMetrics(m); it.set(0, 0, m.widthPixels, m.heightPixels)
        }
        return minOf(bounds.width(), bounds.height()) to maxOf(bounds.width(), bounds.height())
    }

    private fun showBrowse() { editJob?.cancel(); applyButton.text = "Set wallpaper"; editor.visibility = View.GONE; browse.visibility = View.VISIBLE }

    /**
     * Opens straight away from the list on the device, with previews that ship with the app, and
     * swaps in the online list when it arrives and differs.
     */
    private fun loadCollection() {
        message.visibility = View.GONE
        lifecycleScope.launch {
            val saved = withContext(Dispatchers.IO) { store.saved() }
            if (saved.isNotEmpty()) show(saved) else loading.visibility = View.VISIBLE
            val fresh = withContext(Dispatchers.IO) { runCatching { store.list() } }
            loading.visibility = View.GONE
            fresh.onSuccess { if (it != items) show(it) }
            if (items.isEmpty()) {
                message.visibility = View.VISIBLE
                message.text = ((fresh.exceptionOrNull() as? NoSuchElementException)?.message ?: "Couldn't reach AniHome's wallpapers. Check your connection.") +
                    "\n\nYou can still use Your photos or Other apps."
            }
        }
    }
    private fun show(list: List<WallpaperStore.Item>) {
        items.clear(); items += list
        buildCategories(); showCategory(category, keepPlace = rows.isNotEmpty())
    }

    private fun label(group: String) = if (group.isEmpty()) "More" else WallpaperStore.title(group)

    /** One filter chip per folder, plus All. */
    private fun buildCategories() {
        categories.removeAllViews()
        val groups = items.map { it.group }.distinct()
        categories.visibility = if (groups.size > 1) View.VISIBLE else View.GONE
        (listOf<String?>(null) + groups).forEach { group ->
            val count = if (group == null) items.size else items.count { it.group == group }
            categories.addView(Marquee.Tab(this).apply {
                val name = group?.let(::label) ?: "Everything"
                text = android.text.SpannableString("$name  $count").apply {
                    setSpan(android.text.style.RelativeSizeSpan(.7f), name.length, length, 0)
                }
                contentDescription = "$name, $count wallpapers"; tag = group ?: ""
                setOnClickListener { showCategory(group) }
            })
        }
    }

    private fun showCategory(group: String?, keepPlace: Boolean = false) {
        category = group?.takeIf { g -> items.any { it.group == g } }
        for (i in 0 until categories.childCount) {
            categories.getChildAt(i).let { it.isSelected = it.tag == (category ?: "") }
        }
        rows.clear()
        items.filter { category == null || it.group == category }.groupBy { it.group }.forEach { (g, list) ->
            if (category == null) rows.add(label(g)) // Headers only when showing every category.
            rows.addAll(list)
        }
        grid.adapter?.notifyDataSetChanged()
        if (!keepPlace) grid.scrollToPosition(0)
    }

    /**
     * Opens the editor on the preview at once; the full picture replaces it when downloaded, with
     * the frames kept where they were put. Only then can it be set.
     */
    private fun open(item: WallpaperStore.Item) {
        val preview = previews.get(item.sha)
        if (preview != null) { startEditing(); crop.setImage(preview.copy(Bitmap.Config.ARGB_8888, false)); applyButton.text = "Loading full quality…" }
        editJob?.cancel()
        editJob = lifecycleScope.launch {
            val bitmap = withContext(Dispatchers.IO) { runCatching { decode(Uri.fromFile(store.image(item)), maxOf(screenSize().second, 1600)) }.getOrNull() }
            applyButton.text = "Set wallpaper"
            if (bitmap == null) { Toast.makeText(this@WallpaperActivity, "Couldn't download ${item.name}. Check your connection.", Toast.LENGTH_SHORT).show(); showBrowse(); return@launch }
            if (preview == null) { startEditing(); crop.setImage(bitmap) } else crop.sharpen(bitmap)
            image = bitmap; applyButton.isEnabled = true
        }
    }
    private fun startEditing() {
        browse.visibility = View.GONE; editor.visibility = View.VISIBLE
        image = null; applyButton.isEnabled = false
    }
    private var editJob: Job? = null

    /** Opens the editor with an image, sized to stay sharp on this screen without using too much memory. */
    private fun edit(uri: Uri) {
        startEditing()
        editJob?.cancel()
        editJob = lifecycleScope.launch {
            val bitmap = withContext(Dispatchers.IO) { runCatching { decode(uri, maxOf(screenSize().second, 1600)) }.getOrNull() }
            if (bitmap == null) { Toast.makeText(this@WallpaperActivity, "This image can't be opened", Toast.LENGTH_SHORT).show(); showBrowse(); return@launch }
            image = bitmap; crop.setImage(bitmap); applyButton.isEnabled = true
        }
    }

    private fun decode(uri: Uri, maxSide: Int): Bitmap {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        contentResolver.openInputStream(uri)!!.use { BitmapFactory.decodeStream(it, null, bounds) }
        require(bounds.outWidth > 0 && bounds.outHeight > 0)
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxSide) sample *= 2
        return contentResolver.openInputStream(uri)!!.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample }) }!!
    }

    private fun apply() {
        val bitmap = image ?: return
        val portrait = crop.crop(WallpaperCropView.Orientation.PORTRAIT) ?: return
        val landscape = crop.crop(WallpaperCropView.Orientation.LANDSCAPE) ?: return
        val (short, long) = screenSize()
        applyButton.isEnabled = false; applyButton.text = "Setting…"
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { setWallpaper(bitmap, portrait, landscape, short, long) } }
            applyButton.isEnabled = true; applyButton.text = "Set wallpaper"
            result.onSuccess { both ->
                Toast.makeText(this@WallpaperActivity,
                    if (both) "Wallpaper set" else "Wallpaper set. This Android version uses one framing for both orientations, so the ${if (resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE) "landscape" else "portrait"} one was used.",
                    Toast.LENGTH_LONG).show()
                finish()
            }.onFailure { Toast.makeText(this@WallpaperActivity, "Android didn't accept the wallpaper", Toast.LENGTH_LONG).show() }
        }
    }

    /**
     * Android 15 and newer keep a separate framing per screen shape. Older versions take one
     * framing, so the current orientation's is used. Returns true when both framings were applied.
     */
    private fun setWallpaper(bitmap: Bitmap, portrait: Rect, landscape: Rect, short: Int, long: Int): Boolean {
        val manager = WallpaperManager.getInstance(this)
        val crops = linkedMapOf(Point(short, long) to portrait, Point(long, short) to landscape)
        val perOrientation = runCatching {
            WallpaperManager::class.java.getMethod("setBitmapWithCrops", Bitmap::class.java, Map::class.java, Boolean::class.javaPrimitiveType, Int::class.javaPrimitiveType)
                .invoke(manager, bitmap, crops, true, target); true
        }.getOrDefault(false)
        if (perOrientation) return true
        val landscapeNow = resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
        // One framing only here: save both at the screen's exact size; Home shows the right one on
        // every rotation and keeps the system wallpaper (lock screen, other apps) in step.
        fun scaled(r: Rect, w: Int, h: Int) = Bitmap.createScaledBitmap(Bitmap.createBitmap(bitmap, r.left, r.top, r.width(), r.height()), w, h, true)
        val portraitShot = scaled(portrait, short, long); val landscapeShot = scaled(landscape, long, short)
        OrientationWallpaper.save(this, portraitShot, landscapeShot, target)
        val chosen = if (landscapeNow) landscapeShot else portraitShot
        manager.setBitmap(chosen, null, true, target)
        OrientationWallpaper.remember(this)
        portraitShot.recycle(); landscapeShot.recycle()
        return true
    }

    /** Shows the whole picture: its height follows the picture's own shape (square, 16:9…). */
    inner class AspectImage : androidx.appcompat.widget.AppCompatImageView(this@WallpaperActivity) {
        var aspect = 1f
            set(value) { if (field != value) { field = value; requestLayout() } }
        override fun onMeasure(w: Int, h: Int) {
            val width = View.MeasureSpec.getSize(w)
            super.onMeasure(w, View.MeasureSpec.makeMeasureSpec((width / aspect.coerceIn(.3f, 3f)).toInt(), View.MeasureSpec.EXACTLY))
        }
    }

    private inner class Thumbs : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        override fun getItemViewType(position: Int) = if (rows[position] is String) 1 else 0
        inner class Header(val text: TextView) : RecyclerView.ViewHolder(text)
        inner class Holder(val card: FrameLayout, val image: AspectImage, val label: TextView, val spinner: ProgressBar) : RecyclerView.ViewHolder(card) { var job: Job? = null }
        override fun getItemCount() = rows.size
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            fun params(full: Boolean) = androidx.recyclerview.widget.StaggeredGridLayoutManager.LayoutParams(-1, -2).apply { isFullSpan = full; if (!full) setMargins(dp(2), dp(2), dp(2), dp(2)) }
            if (viewType == 1) return Header(Marquee.title(this@WallpaperActivity, "", 26f).apply { setPadding(dp(4), dp(20), 0, dp(10)); layoutParams = params(true) })
            val image = AspectImage().apply { scaleType = ImageView.ScaleType.CENTER_CROP; setBackgroundColor(Marquee.DUSK) }
            // The name sits on the picture, on a shade deep enough to read over any sky.
            val label = Marquee.title(this@WallpaperActivity, "", 16f).apply {
                setPadding(dp(12), dp(28), dp(12), dp(10))
                background = android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.BOTTOM_TOP, intArrayOf(0xCC0B0C1C.toInt(), 0))
            }
            val spinner = ProgressBar(this@WallpaperActivity).apply { isIndeterminate = true; indeterminateTintList = android.content.res.ColorStateList.valueOf(0x99FFFFFF.toInt()) }
            val card = FrameLayout(this@WallpaperActivity).apply {
                layoutParams = params(false); isFocusable = true; isClickable = true; foreground = Marquee.press(this@WallpaperActivity)
                addView(image, FrameLayout.LayoutParams(-1, -2)); addView(label, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
                addView(spinner, FrameLayout.LayoutParams(dp(28), dp(28), Gravity.CENTER))
            }
            return Holder(card, image, label, spinner)
        }
        override fun onBindViewHolder(viewHolder: RecyclerView.ViewHolder, position: Int) {
            if (viewHolder is Header) { viewHolder.text.text = rows[position] as String; return }
            val holder = viewHolder as Holder
            val item = rows[position] as WallpaperStore.Item
            holder.job?.cancel()
            val ready = previews.get(item.sha)
            holder.image.aspect = ready?.let { it.width.toFloat() / it.height } ?: item.aspect
            holder.image.setImageBitmap(ready); holder.spinner.visibility = View.GONE
            if (ready == null) holder.job = lifecycleScope.launch {
                // Packed previews arrive within a frame or two; only a download shows a spinner.
                val spinner = launch { kotlinx.coroutines.delay(150); holder.spinner.visibility = View.VISIBLE }
                val bitmap = withContext(thumbs) { runCatching { store.thumbnail(item) }.getOrNull() }
                spinner.cancel(); holder.spinner.visibility = View.GONE
                if (bitmap != null) { previews.put(item.sha, bitmap); holder.image.aspect = bitmap.width.toFloat() / bitmap.height; holder.image.setImageBitmap(bitmap) }
            }
            holder.label.text = item.name; holder.card.contentDescription = "${item.name} wallpaper"
            holder.card.setOnClickListener { open(item) }
        }
        override fun onViewRecycled(holder: RecyclerView.ViewHolder) { if (holder is Holder) { holder.job?.cancel(); holder.image.setImageDrawable(null) } }
    }
}
