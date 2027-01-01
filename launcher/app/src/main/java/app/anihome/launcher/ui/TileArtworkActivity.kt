package app.anihome.launcher.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.os.Build
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import app.anihome.launcher.R
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import app.anihome.launcher.data.TileEvents
import app.anihome.launcher.data.TileStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** Copies a selected photo to private storage; no long-lived gallery permission is needed. */
class TileArtworkActivity : AppCompatActivity() {
    private lateinit var crop: TileCropView
    private lateinit var save: Button
    private var tileId = -1L
    private var selectedUri: Uri? = null
    private var imageRequest = 0
    private val picker = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) load(uri)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        tileId = intent.getLongExtra(EXTRA_ID, -1)
        val tile = TileStore(this).byId(tileId) ?: run { finish(); return }
        lifecycleScope.launch { BannerStoreDialog.prepare(this@TileArtworkActivity, tile) }
        val wide = resources.displayMetrics.widthPixels / resources.displayMetrics.density >= 700
        val root = LinearLayout(this).apply { orientation = if (wide) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL; setBackgroundColor(Marquee.INK) }
        val toolbar = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        toolbar.addView(Marquee.icon(this, R.drawable.ic_back, "Cancel editing") { finish() })
        toolbar.addView(Marquee.title(this, tile.label), LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(4) })
        toolbar.addView(Marquee.icon(this, R.drawable.ic_refresh, "Reset crop") { crop.resetCrop() })
        // The banner as it will look on Home: same shape, same corners.
        crop = TileCropView(this)
        val columns = HomeLayout.columns(this).coerceAtLeast(1)
        val tileWidth = resources.displayMetrics.widthPixels / columns.toFloat()
        crop.cornerFraction = (resources.getDimension(R.dimen.tile_radius) / tileWidth).coerceIn(.02f, .12f)
        val stage = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(crop, LinearLayout.LayoutParams(-1, 0, 1f))
            addView(Marquee.note(this@TileArtworkActivity, "Drag to move, pinch to zoom").apply { gravity = Gravity.CENTER; setPadding(0, dp(8), 0, dp(8)) })
        }
        // Where the picture comes from.
        val sources = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        fun source(icon: Int, label: String, hint: String, action: (TextView) -> Unit) { sources.addView(Marquee.row(this, icon, label, hint, action)) }
        source(R.drawable.ic_settings_store, "Banner store", "Ready-made banners") {
            BannerStoreDialog(this@TileArtworkActivity, tile, onSelect = { file -> load(Uri.fromFile(file)) }).show()
        }
        // The banner on Home never changes by itself; this fetches the store's current one on request.
        var checking = false
        source(R.drawable.ic_refresh, "Get the latest", "The store's newest banner for ${tile.label}") { caption ->
            if (checking) return@source
            checking = true; caption.text = "Checking…"
            lifecycleScope.launch {
                val result = withContext(kotlinx.coroutines.Dispatchers.IO) { runCatching {
                    val repository = app.anihome.launcher.banners.BannerRepository(this@TileArtworkActivity)
                    val catalog = runCatching { repository.catalog(refresh = true) }.getOrElse { repository.catalog() }
                    app.anihome.launcher.banners.AutomaticBannerPolicy.match(catalog, tile) { pkg ->
                        app.anihome.launcher.banners.AutomaticBanners.isBrowser(this@TileArtworkActivity, pkg)
                    }?.let { repository.image(it, allowNetwork = true) }
                } }
                checking = false; caption.text = "Get the latest"
                val file = result.getOrNull()
                when {
                    file != null -> { load(Uri.fromFile(file)); Toast.makeText(this@TileArtworkActivity, "Latest banner loaded. Tap Use banner to apply it.", Toast.LENGTH_SHORT).show() }
                    result.isSuccess -> Toast.makeText(this@TileArtworkActivity, "The store has no banner for ${tile.label}. Pick one in Banner store.", Toast.LENGTH_LONG).show()
                    else -> Toast.makeText(this@TileArtworkActivity, (result.exceptionOrNull() as? app.anihome.launcher.banners.BannerApiException)?.friendlyReason ?: "Couldn't reach the banner store. Check your connection.", Toast.LENGTH_LONG).show()
                }
            }
        }
        source(R.drawable.ic_gallery, "Your photos", "Any picture on this device") { picker.launch("image/*") }
        source(R.drawable.ic_sparkles, "AI prompt", "Words to paste into an image generator") { showBannerPrompt(BannerPrompt.forTile(tile.label, tile.packageName ?: tile.url)) }
        save = Marquee.action(this, "Use banner") { saveArtwork() }.apply { isEnabled = false }
        val saveSize = LinearLayout.LayoutParams(-1, dp(52)).apply { topMargin = dp(12) }
        if (wide) {
            root.addView(LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL; addView(toolbar)
                addView(ScrollView(this@TileArtworkActivity).apply { addView(sources) }, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = dp(12) })
                addView(save, saveSize)
            }, LinearLayout.LayoutParams(dp(300), -1).apply { marginEnd = dp(20) })
            root.addView(stage, LinearLayout.LayoutParams(0, -1, 1f))
        } else { root.addView(toolbar); root.addView(stage, LinearLayout.LayoutParams(-1, 0, 1f)); root.addView(sources); root.addView(save, saveSize) }
        setContentView(root)
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            view.updatePadding(left = bars.left + dp(20), top = bars.top + dp(16), right = bars.right + dp(20), bottom = bars.bottom + dp(16))
            insets
        }
        ViewCompat.requestApplyInsets(root)
        val restored = savedInstanceState?.getString("uri")?.let(Uri::parse)
        if (restored != null) load(restored)
        else tile.artworkPath?.let(::File)?.takeIf { it.isFile }?.let { load(Uri.fromFile(it)) }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("uri", selectedUri?.toString())
        super.onSaveInstanceState(outState)
    }

    private fun showBannerPrompt(prompt: String) {
        // Instructions, then the prompt itself in its own box, ready to copy.
        val text = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(dp(24), dp(4), dp(24), dp(8))
            addView(TextView(this@TileArtworkActivity).apply {
                this.text = "Copy this prompt into any AI image generator. Attach the app icon for a closer match, then choose the saved image in Your photos."
                textSize = 14f; setTextColor(MaterialUi.ON_SURFACE_VARIANT)
            })
            addView(TextView(this@TileArtworkActivity).apply {
                this.text = prompt; textSize = 14f; setTextColor(MaterialUi.ON_SURFACE); setTextIsSelectable(true)
                setPadding(dp(16), dp(14), dp(16), dp(14))
                background = android.graphics.drawable.GradientDrawable().apply { setColor(MaterialUi.SURFACE_HIGH); cornerRadius = dp(4).toFloat() }
            }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(14) })
        }
        MaterialAlertDialogBuilder(this).setTitle("Generate a banner with AI")
            .setView(ScrollView(this).apply { addView(text) })
            .setNegativeButton("Close", null)
            .setPositiveButton("Copy prompt") { _, _ ->
                getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("AniHome banner prompt", prompt))
                Toast.makeText(this, "Prompt copied. Paste it into your AI, then choose the saved image here.", Toast.LENGTH_LONG).show()
            }.show()
    }

    private fun load(uri: Uri) {
        val request = ++imageRequest
        save.isEnabled = false
        lifecycleScope.launch {
            val bitmap = withContext(Dispatchers.IO) {
                runCatching {
                    if (Build.VERSION.SDK_INT >= 28) ImageDecoder.decodeBitmap(ImageDecoder.createSource(contentResolver, uri)) { decoder, info, _ ->
                        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                        val largest = maxOf(info.size.width, info.size.height)
                        if (largest > 2400) decoder.setTargetSampleSize((largest + 2399) / 2400)
                    } else decodeLegacy(uri)
                }.getOrNull()
            }
            if (request != imageRequest) { bitmap?.recycle(); return@launch }
            if (bitmap == null) Toast.makeText(this@TileArtworkActivity, "Couldn't read this image. Choose another image.", Toast.LENGTH_LONG).show()
            else { selectedUri = uri; crop.setImage(bitmap); save.isEnabled = true }
        }
    }

    private fun decodeLegacy(uri: Uri): Bitmap {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        contentResolver.openInputStream(uri).use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 2400) sample *= 2
        val image = contentResolver.openInputStream(uri).use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
        } ?: error("Invalid image")
        val orientation = contentResolver.openInputStream(uri).use {
            if (it == null) ExifInterface.ORIENTATION_NORMAL else ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
        }
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.setScale(-1f, 1f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.setRotate(180f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.setScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> { matrix.setRotate(90f); matrix.postScale(-1f, 1f) }
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.setRotate(90f)
            ExifInterface.ORIENTATION_TRANSVERSE -> { matrix.setRotate(-90f); matrix.postScale(-1f, 1f) }
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.setRotate(-90f)
        }
        if (matrix.isIdentity) return image
        return Bitmap.createBitmap(image, 0, 0, image.width, image.height, matrix, true).also { if (it != image) image.recycle() }
    }

    private fun saveArtwork() {
        val bitmap = crop.exportBitmap() ?: return
        save.isEnabled = false
        lifecycleScope.launch {
            val success = try { withContext(Dispatchers.IO) {
                val directory = File(filesDir, "tile-artwork").apply { mkdirs() }
                val file = File(directory, "tile-$tileId-${System.currentTimeMillis()}.jpg")
                runCatching {
                    file.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.JPEG, 94, it)) }
                    val store = TileStore(this@TileArtworkActivity)
                    if (store.byId(tileId) == null) { file.delete(); error("Tile removed") }
                    store.setArtwork(tileId, file.absolutePath)
                    TileEvents.notifyChanged()
                }.onFailure { file.delete() }.isSuccess
            } } finally { bitmap.recycle() }
            if (success) finish() else { save.isEnabled = true; Toast.makeText(this@TileArtworkActivity, "Couldn't save the tile image.", Toast.LENGTH_LONG).show() }
        }
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
    companion object {
        private const val EXTRA_ID = "tile_id"
        fun intent(context: Context, tileId: Long) = Intent(context, TileArtworkActivity::class.java).putExtra(EXTRA_ID, tileId)
    }
}
