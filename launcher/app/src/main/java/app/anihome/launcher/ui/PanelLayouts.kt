package app.anihome.launcher.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout

/**
 * The Control Center's column. Every part (header, media, sliders) takes the height it needs and
 * the [flex] part (the grid) gets exactly what is left, so the controls always fit the panel and
 * never scroll; the grid turns extra controls into pages instead.
 *
 * Touches pass through [gestures] first, so a vertical swipe anywhere on the controls can turn a
 * page, fold or unfold them, even when it starts on a control.
 */
internal class FitColumn(context: Context) : LinearLayout(context) {
    var flex: View? = null
    /** The flex part takes all the height left (so what follows it sits at the bottom). */
    var fillFlex = false
    /** Never take more than this share of the height on offer (the rest stays for notifications). */
    var maxShare = 1f
    var gestures: ((MotionEvent) -> Boolean)? = null
    init { orientation = VERTICAL }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val mode = MeasureSpec.getMode(heightMeasureSpec)
        val target = flex
        if (mode == MeasureSpec.UNSPECIFIED || target == null || target.visibility == View.GONE) { super.onMeasure(widthMeasureSpec, heightMeasureSpec); return }
        val available = (MeasureSpec.getSize(heightMeasureSpec) * (if (mode == MeasureSpec.EXACTLY) 1f else maxShare)).toInt() - paddingTop - paddingBottom
        var used = 0
        var widest = 0
        for (i in 0 until childCount) {
            val child = getChildAt(i)
            if (child === target || child.visibility == View.GONE) continue
            measureChildWithMargins(child, widthMeasureSpec, 0, MeasureSpec.makeMeasureSpec(available.coerceAtLeast(0), MeasureSpec.AT_MOST), used)
            val lp = child.layoutParams as MarginLayoutParams
            used += child.measuredHeight + lp.topMargin + lp.bottomMargin
            widest = maxOf(widest, child.measuredWidth + lp.leftMargin + lp.rightMargin)
        }
        val lp = target.layoutParams as MarginLayoutParams
        measureChildWithMargins(target, widthMeasureSpec, 0, MeasureSpec.makeMeasureSpec((available - used).coerceAtLeast(0), if (fillFlex && mode == MeasureSpec.EXACTLY) MeasureSpec.EXACTLY else MeasureSpec.AT_MOST), 0)
        used += target.measuredHeight + lp.topMargin + lp.bottomMargin
        widest = maxOf(widest, target.measuredWidth + lp.leftMargin + lp.rightMargin)
        val width = resolveSize(widest + paddingLeft + paddingRight, widthMeasureSpec)
        val height = if (mode == MeasureSpec.EXACTLY) MeasureSpec.getSize(heightMeasureSpec) else used + paddingTop + paddingBottom
        setMeasuredDimension(width, height)
    }

    override fun onInterceptTouchEvent(ev: MotionEvent) = gestures?.invoke(ev) == true || super.onInterceptTouchEvent(ev)
    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean { gestures?.invoke(event); return true }
}

/**
 * Full-screen panel: controls and notifications sharing the screen. Landscape puts them side by
 * side (controls on the left); portrait stacks them (controls on top, notifications below). Each
 * orientation keeps its own share, half and half by default. In edit mode the gutter between
 * them shows a handle that drags the split; the controls reflow (and page) to whatever they get.
 */
internal class SplitRow(context: Context, landscapeRatio: Float, portraitRatio: Float) : ViewGroup(context) {
    private val density = resources.displayMetrics.density
    private val gutter = (24 * density).toInt()
    private var landscape = landscapeRatio.coerceIn(MIN, MAX)
    private var portrait = portraitRatio.coerceIn(MIN, MAX)
    /** Stacked (portrait) when taller than wide. */
    private var stacked = false
    private val ratio get() = if (stacked) portrait else landscape
    /** Called with the orientation (true = portrait) and the final share once the handle is let go. */
    var onRatioChosen: ((Boolean, Float) -> Unit)? = null
    var editing = false
        set(value) { field = value; handle.visibility = if (value) View.VISIBLE else View.GONE; handle.alpha = 0f; if (value) handle.animate().alpha(1f).setDuration(MotionUi.duration(this, 200)).start() }
    private val handle = Handle(context).apply { visibility = View.GONE; contentDescription = "Resize controls and notifications" }

    /** [first] holds the controls, [second] the notifications. */
    fun setPanes(first: View, second: View) { removeAllViews(); addView(first); addView(second); addView(handle) }

    private fun firstSize(length: Int) = ((length - gutter) * ratio).toInt()

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec); val h = MeasureSpec.getSize(heightMeasureSpec)
        stacked = h > w
        val exact = { size: Int -> MeasureSpec.makeMeasureSpec(size.coerceAtLeast(0), MeasureSpec.EXACTLY) }
        if (stacked) {
            val top = firstSize(h)
            getChildAt(0)?.measure(exact(w), exact(top))
            getChildAt(1)?.measure(exact(w), exact(h - gutter - top))
            handle.measure(exact(w), exact(gutter))
        } else {
            val left = firstSize(w)
            getChildAt(0)?.measure(exact(left), exact(h))
            getChildAt(1)?.measure(exact(w - gutter - left), exact(h))
            handle.measure(exact(gutter), exact(h))
        }
        setMeasuredDimension(w, h)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val w = r - l; val h = b - t
        if (stacked) {
            val top = firstSize(h)
            getChildAt(0)?.layout(0, 0, w, top)
            getChildAt(1)?.layout(0, top + gutter, w, h)
            handle.layout(0, top, w, top + gutter)
        } else {
            val left = firstSize(w)
            getChildAt(0)?.layout(0, 0, left, h)
            getChildAt(1)?.layout(left + gutter, 0, w, h)
            handle.layout(left, 0, left + gutter, h)
        }
    }

    /** A slim pill in the gutter; drag it across (landscape) or up and down (portrait). */
    private inner class Handle(context: Context) : View(context) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xCCFFFFFF.toInt() }
        private val rect = RectF()
        private var grabbed = false
        init { isClickable = true; isFocusable = true }
        override fun onDraw(canvas: Canvas) {
            val thick = (if (grabbed) 6 else 4) * density; val len = 56 * density
            if (stacked) rect.set((width - len) / 2f, (height - thick) / 2f, (width + len) / 2f, (height + thick) / 2f)
            else rect.set((width - thick) / 2f, (height - len) / 2f, (width + thick) / 2f, (height + len) / 2f)
            canvas.drawRoundRect(rect, thick, thick, paint)
        }
        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(event: MotionEvent): Boolean {
            val row = this@SplitRow
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> { parent?.requestDisallowInterceptTouchEvent(true); grabbed = true; invalidate(); performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK) }
                MotionEvent.ACTION_MOVE -> {
                    val at = IntArray(2).also(row::getLocationOnScreen)
                    val share = if (stacked) (event.rawY - at[1] - gutter / 2f) / (row.height - gutter).coerceAtLeast(1)
                        else (event.rawX - at[0] - gutter / 2f) / (row.width - gutter).coerceAtLeast(1)
                    if (stacked) portrait = share.coerceIn(MIN, MAX) else landscape = share.coerceIn(MIN, MAX)
                    row.requestLayout()
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { grabbed = false; invalidate(); onRatioChosen?.invoke(stacked, ratio) }
            }
            return true
        }
    }

    companion object { const val MIN = .25f; const val MAX = .75f }
}
