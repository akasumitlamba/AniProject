package app.anihome.launcher.ui

import android.app.WallpaperManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Build
import android.view.ViewGroup
import android.widget.ImageView
import androidx.appcompat.app.AppCompatActivity
import app.anihome.launcher.controls.RadioBridge

/**
 * Softly blurs the screen beside the side panel. Android 12+ does this itself (see [PanelBackdrop]);
 * before that a thumbnail of the screen, taken just before the panel appears, is blurred and laid
 * over it. The thumbnail comes from the Shizuku service (any app); without it, Home draws its own,
 * and other apps are only dimmed. It lives in memory only while the panel is open.
 */
internal class ScreenBlur(private val activity: AppCompatActivity) {
    private var view: ImageView? = null
    private var picture: Bitmap? = null
    private var opened = false
    private var closed = false
    private val width: Int
    private val height: Int
    init {
        val screenW = SidePanelLayout.screenWidth(activity); val screenH = SidePanelLayout.bounds(activity).height
        val scale = 240f / maxOf(screenW, screenH, 1)
        width = (screenW * scale).toInt().coerceAtLeast(1); height = (screenH * scale).toInt().coerceAtLeast(1)
        @Suppress("DEPRECATION") val rotation = activity.windowManager.defaultDisplay.rotation
        // Taken as the panel starts to build and faded in when it arrives: opening never waits for it.
        Thread({
            val taken = runCatching { RadioBridge.screenThumbnail(width, height, rotation)?.let(::soften) }.getOrNull()
            activity.window.decorView.post {
                picture = taken ?: if (activity is HomeActivity && !closed) runCatching { home() }.getOrNull() else null
                place()
            }
        }, "PanelBlur").start()
    }

    /** Call when the panel's window opens. */
    fun show() { opened = true; place() }
    private fun place() {
        val image = picture ?: return
        if (!opened || closed || view != null) return
        val parent = activity.window.decorView as? ViewGroup ?: return
        view = ImageView(activity).apply {
            scaleType = ImageView.ScaleType.FIT_XY; setImageBitmap(image); alpha = 0f
            importantForAccessibility = android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO
            parent.addView(this, ViewGroup.LayoutParams(-1, -1))
            animate().alpha(1f).setDuration(MotionUi.duration(this, 160)).start()
        }
    }
    fun fade() { view?.let { it.animate().alpha(0f).setDuration(MotionUi.duration(it, 200)).start() } }
    fun remove() {
        closed = true
        view?.let { it.animate().cancel(); (it.parent as? ViewGroup)?.removeView(it); it.setImageDrawable(null) }
        view = null; picture = null
    }

    private fun soften(source: Bitmap): Bitmap {
        val image = if (source.isMutable) source else source.copy(Bitmap.Config.ARGB_8888, true)
        repeat(2) { PanelBackdrop.boxBlur(image, 2) }
        return image
    }
    @android.annotation.SuppressLint("MissingPermission")
    private fun home(): Bitmap {
        val image = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(image)
        // Without the wallpaper behind the tiles, a sharp copy would show through the blurred one.
        val wallpaper = checkNotNull(WallpaperManager.getInstance(activity).drawable)
        val s = maxOf(width.toFloat() / wallpaper.intrinsicWidth.coerceAtLeast(1), height.toFloat() / wallpaper.intrinsicHeight.coerceAtLeast(1))
        val w = (wallpaper.intrinsicWidth * s).toInt(); val h = (wallpaper.intrinsicHeight * s).toInt()
        wallpaper.setBounds((width - w) / 2, (height - h) / 2, (width + w) / 2, (height + h) / 2)
        wallpaper.draw(canvas)
        val decor = activity.window.decorView
        canvas.scale(width.toFloat() / decor.width.coerceAtLeast(1), height.toFloat() / decor.height.coerceAtLeast(1))
        decor.draw(canvas)
        return soften(image)
    }
    companion object {
        /** Only beside the side panel, only where Android can't blur windows itself, and only with blur on. */
        fun wanted(activity: AppCompatActivity) = Build.VERSION.SDK_INT < 31 && PanelStyle.blur(activity) &&
            !PanelStyle.wide(activity) && !SidePanelLayout.phone(activity)
    }
}
