package app.anihome.launcher.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.view.MotionEvent
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import kotlin.math.roundToInt

/**
 * The panel's slider control: a rounded tile like the other controls, holding an icon and a thin
 * track with a blue level and a round white thumb (the same style as the bars under the folded
 * controls). Wider than tall, it runs left to right with the icon at the start; taller than wide,
 * it runs bottom to top with the icon underneath. Drag anywhere on it; a tap jumps to that level.
 */
internal class VerticalSlider(context: Context, private val icon: Drawable?, label: String, private val tintIcon: Boolean = true) : View(context) {
    var max = 100
    var value = 0
        set(v) { field = v.coerceIn(0, max); invalidate() }
    var onChange: ((Int) -> Unit)? = null
    var onStart: (() -> Unit)? = null
    var onEnd: (() -> Unit)? = null
    private val density = resources.displayMetrics.density
    private fun dp(v: Float) = v * density
    private val tile = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ControlCenter.SURFACE_HIGH }
    private val rail = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x40FFFFFF; strokeCap = Paint.Cap.ROUND; style = Paint.Style.STROKE }
    private val level = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ControlCenter.ACCENT; strokeCap = Paint.Cap.ROUND; style = Paint.Style.STROKE }
    private val thumb = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = -1; setShadowLayer(dp(2f), 0f, dp(1f), 0x55000000) }
    private val rect = RectF()

    init { contentDescription = label; isFocusable = true; isClickable = true }

    /** Lies across when wider than tall. */
    private val horizontal get() = width >= height
    /** The track's start and end along its axis (left→right, or bottom→top). */
    private val trackStart get() = if (horizontal) dp(52f) else height - dp(52f)
    private val trackEnd get() = if (horizontal) width - dp(22f) else dp(22f)

    override fun onDraw(canvas: Canvas) {
        rect.set(0f, 0f, width.toFloat(), height.toFloat())
        val corner = minOf(dp(ControlCenter.CORNER.toFloat()), minOf(width, height) / 2f)
        canvas.drawRoundRect(rect, corner, corner, tile)
        val fraction = if (max == 0) 0f else value.toFloat() / max
        val thick = dp(4f); rail.strokeWidth = thick; level.strokeWidth = thick
        val r = dp(9f)
        val iconSize = (20 * density).toInt()
        if (horizontal) {
            val y = height / 2f; val x = trackStart + (trackEnd - trackStart) * fraction
            canvas.drawLine(trackStart, y, trackEnd, y, rail)
            if (fraction > 0f) canvas.drawLine(trackStart, y, x, y, level)
            canvas.drawCircle(x, y, r, thumb)
            icon?.let { val left = (18 * density).toInt(); val top = (height - iconSize) / 2; it.setBounds(left, top, left + iconSize, top + iconSize) }
        } else {
            val x = width / 2f; val y = trackStart + (trackEnd - trackStart) * fraction
            canvas.drawLine(x, trackStart, x, trackEnd, rail)
            if (fraction > 0f) canvas.drawLine(x, trackStart, x, y, level)
            canvas.drawCircle(x, y, r, thumb)
            icon?.let { val left = (width - iconSize) / 2; val bottom = height - (16 * density).toInt(); it.setBounds(left, bottom - iconSize, left + iconSize, bottom) }
        }
        icon?.let { if (tintIcon) it.setTint(-1); it.alpha = 0xD9; it.draw(canvas) }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> { parent?.requestDisallowInterceptTouchEvent(true); onStart?.invoke(); isPressed = true; set(event) }
            MotionEvent.ACTION_MOVE -> set(event)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { isPressed = false; onEnd?.invoke(); performClick() }
        }
        return true
    }
    override fun performClick(): Boolean { super.performClick(); return true }

    private fun set(event: MotionEvent) {
        val along = if (horizontal) event.x else event.y
        val f = ((along - trackStart) / (trackEnd - trackStart)).coerceIn(0f, 1f)
        val next = (f * max).roundToInt()
        if (next != value) { value = next; onChange?.invoke(next) }
    }

    // Accessibility: behaves like a seek bar with scroll actions.
    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        info.className = "android.widget.SeekBar"
        info.rangeInfo = AccessibilityNodeInfo.RangeInfo.obtain(AccessibilityNodeInfo.RangeInfo.RANGE_TYPE_INT, 0f, max.toFloat(), value.toFloat())
        info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD)
        info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD)
    }
    override fun performAccessibilityAction(action: Int, arguments: android.os.Bundle?): Boolean {
        val step = (max / 10).coerceAtLeast(1)
        return when (action) {
            AccessibilityNodeInfo.ACTION_SCROLL_FORWARD -> { value += step; onChange?.invoke(value); true }
            AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD -> { value -= step; onChange?.invoke(value); true }
            else -> super.performAccessibilityAction(action, arguments)
        }
    }
}
