package app.anihome.launcher.ui

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.view.Gravity
import android.view.View
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.graphics.ColorUtils

/**
 * The look of AniHome's stores and menus, taken from its icon: two banners leaning together at
 * dusk. Evening ink, one ember accent, condensed poster lettering, artwork edge to edge, and a
 * single recurring shape, the lean. Rules: docs/design-language.md, "Stores and menus".
 */
internal object Marquee {
    const val INK = 0xFF14162F.toInt()
    const val DUSK = 0xFF1E2146.toInt()
    const val INDIGO = 0xFF333A80.toInt()
    const val EMBER = 0xFFFF9A62.toInt()
    const val CREAM = 0xFFFFF6E6.toInt()
    const val HAZE = 0xFFB4B3D1.toInt()
    const val CORAL = 0xFFFF8A8A.toInt()
    /** Horizontal shift per unit of height: the angle of the banners in the icon. */
    const val LEAN = .24f

    private val bold: Typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD)
    private val medium: Typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    fun dp(context: Context, v: Int) = ArtworkUi.dp(context, v)

    /** Poster lettering: screen titles, section names, menu names. */
    fun title(context: Context, value: String, size: Float = 30f) = TextView(context).apply {
        text = value; textSize = size; typeface = bold; setTextColor(CREAM); includeFontPadding = false
        maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END
    }
    fun note(context: Context, value: String) = TextView(context).apply { text = value; textSize = 13f; setTextColor(HAZE) }

    fun press(context: Context, content: Drawable? = null, mask: Drawable = ColorDrawable(-1)) =
        RippleDrawable(ColorStateList.valueOf(0x33FFF6E6), withFocus(context, content), mask)
    /** A visible frame for keyboard and D-pad focus. */
    private fun withFocus(context: Context, content: Drawable?): Drawable {
        val ring = android.graphics.drawable.StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_focused), GradientDrawable().apply { setStroke(dp(context, 2), EMBER) })
        }
        return if (content == null) ring else android.graphics.drawable.LayerDrawable(arrayOf(content, ring))
    }

    fun icon(context: Context, image: Int, label: String, action: (View) -> Unit) = ImageButton(context).apply {
        setImageResource(image); imageTintList = ColorStateList.valueOf(CREAM)
        contentDescription = label; tooltipText = label; background = press(context)
        dp(context, 12).let { setPadding(it, it, it, it) }
        layoutParams = LinearLayout.LayoutParams(dp(context, 48), dp(context, 48))
        setOnClickListener(action)
    }

    /** The screen's one main action: an ember slab with leaning ends. */
    fun action(context: Context, label: String, click: () -> Unit) = LeanButton(context).apply {
        text = label; setOnClickListener { click() }
    }
    class LeanButton(context: Context) : androidx.appcompat.widget.AppCompatButton(context) {
        init {
            isAllCaps = false; textSize = 17f; typeface = bold; stateListAnimator = null; minHeight = dp(context, 52)
            background = press(context, Lean(EMBER), Lean(-1)); setTextColor(INK)
            setPadding(dp(context, 24), 0, dp(context, 24), 0)
        }
        override fun setEnabled(enabled: Boolean) {
            super.setEnabled(enabled)
            background = press(context, Lean(if (enabled) EMBER else INDIGO), Lean(-1)); setTextColor(if (enabled) INK else HAZE)
        }
    }

    /** A row that opens or picks something: icon, words, nothing around it. */
    fun row(context: Context, image: Int, label: String, detail: String? = null, click: (TextView) -> Unit) = LinearLayout(context).apply {
        gravity = Gravity.CENTER_VERTICAL; minimumHeight = dp(context, 52); isClickable = true; isFocusable = true
        setPadding(dp(context, 8), dp(context, 6), dp(context, 8), dp(context, 6)); background = press(context)
        contentDescription = listOfNotNull(label, detail).joinToString(". ")
        addView(ImageView(context).apply { setImageResource(image); imageTintList = ColorStateList.valueOf(CREAM) }, LinearLayout.LayoutParams(dp(context, 24), dp(context, 24)))
        val name = TextView(context).apply { text = label; textSize = 15f; typeface = medium; setTextColor(CREAM); maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL; addView(name)
            detail?.let { addView(note(context, it).apply { textSize = 12f; maxLines = 2 }) }
        }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(context, 14) })
        setOnClickListener { click(name) }
    }

    /** One of a few views of the same list. The chosen one is lit and carries a leaning ember mark. */
    class Tab(context: Context, size: Float = 19f) : androidx.appcompat.widget.AppCompatTextView(context) {
        private val mark = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = EMBER }
        private val path = Path()
        init {
            typeface = bold; textSize = size; maxLines = 1; includeFontPadding = false; gravity = Gravity.CENTER_VERTICAL
            isClickable = true; isFocusable = true; minHeight = dp(context, 48); background = press(context)
            setPadding(dp(context, 20), 0, dp(context, 12), 0); isSelected = false
        }
        override fun setSelected(selected: Boolean) { super.setSelected(selected); setTextColor(if (selected) CREAM else HAZE); invalidate() }
        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            if (!isSelected) return
            val h = textSize * .95f; val top = (height - h) / 2f; val w = dp(context, 5).toFloat(); val x = dp(context, 4).toFloat()
            path.rewind(); path.moveTo(x + h * LEAN, top); path.lineTo(x + h * LEAN + w, top); path.lineTo(x + w, top + h); path.lineTo(x, top + h); path.close()
            canvas.drawPath(path, mark)
        }
    }

    /** A few equal choices side by side; the chosen one is filled. */
    class Choices(context: Context, labels: List<String>, private val changed: (Int) -> Unit) : LinearLayout(context) {
        private var chosen = -1
        init {
            setBackgroundColor(DUSK)
            labels.forEachIndexed { index, label ->
                addView(TextView(context).apply {
                    text = label; textSize = 14f; typeface = medium; gravity = Gravity.CENTER; maxLines = 1; minHeight = dp(context, 46)
                    isClickable = true; isFocusable = true; setOnClickListener { if (index != chosen) { select(index); changed(index) } }
                }, LayoutParams(0, -2, 1f))
            }
            select(0)
        }
        fun select(index: Int) {
            chosen = index
            for (i in 0 until childCount) (getChildAt(i) as TextView).apply {
                isSelected = i == index; setTextColor(if (isSelected) INK else HAZE)
                background = press(context, if (isSelected) ColorDrawable(CREAM) else null)
            }
        }
    }

    /** A slab whose ends lean. */
    class Lean(color: Int, private val leftToo: Boolean = true) : Drawable() {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }
        private val path = Path()
        override fun onBoundsChange(b: android.graphics.Rect) {
            val shift = minOf(b.height() * LEAN, b.width() / 3f)
            path.rewind(); path.moveTo(b.left + if (leftToo) shift else 0f, b.top.toFloat()); path.lineTo(b.right.toFloat(), b.top.toFloat())
            path.lineTo(b.right - shift, b.bottom.toFloat()); path.lineTo(b.left.toFloat(), b.bottom.toFloat()); path.close()
        }
        override fun draw(canvas: Canvas) = canvas.drawPath(path, paint)
        override fun setAlpha(alpha: Int) { paint.alpha = alpha }
        override fun setColorFilter(filter: ColorFilter?) { paint.colorFilter = filter }
        @Deprecated("Deprecated in Java") override fun getOpacity() = PixelFormat.TRANSLUCENT
    }

    /** The colour a picture is mostly made of; near-white, near-black and grey only win when nothing else is there. */
    fun colorOf(picture: Drawable?): Int {
        val pixels = sample(picture ?: return INDIGO) ?: return INDIGO
        return PictureColor.dominant(pixels) ?: INDIGO
    }
    private const val SAMPLE = 24
    private fun sample(source: Drawable): IntArray? {
        val small = Bitmap.createBitmap(SAMPLE, SAMPLE, Bitmap.Config.ARGB_8888)
        val old = android.graphics.Rect(source.bounds)
        val drawn = runCatching { source.setBounds(0, 0, SAMPLE, SAMPLE); source.draw(Canvas(small)) }.isSuccess
        source.bounds = old
        val pixels = IntArray(SAMPLE * SAMPLE).also { small.getPixels(it, 0, SAMPLE, 0, 0, SAMPLE, SAMPLE) }; small.recycle()
        return pixels.takeIf { drawn }
    }
    /** True for a mark with nothing behind it, which needs a light tile to stay readable on a colour. */
    fun isBare(picture: Drawable) = sample(picture)?.let { p -> p.count { it ushr 24 < 128 } > p.size * .4f } ?: false
    /** Ink or cream, whichever reads better on [color]. */
    fun on(color: Int) = if (ColorUtils.calculateContrast(CREAM, color) >= 3.2) CREAM else INK
    fun dim(color: Int, amount: Float) = ColorUtils.blendARGB(color, Color.BLACK, amount)
}
