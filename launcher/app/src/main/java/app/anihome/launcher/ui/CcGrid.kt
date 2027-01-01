package app.anihome.launcher.ui

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.view.View
import android.view.ViewGroup
import android.view.animation.PathInterpolator

/**
 * The Control Center grid. Each control spans any number of columns and rows and is packed, in
 * [order], into the first place it fits.
 *
 * The grid never scrolls. It shows as many rows as fit the height it is given (or [rowLimit]),
 * and anything more goes onto further pages, side by side, which the panel turns with a
 * sideways swipe, as Android's quick settings do. Dots under the grid show the pages. A control
 * never straddles two pages.
 *
 * Every change of place or size animates while [animateChanges] is on: when a control is
 * resized, moved, added or removed the others glide to their new spots. A control being dragged
 * ([floating]) follows the finger, and one being resized ([stretching]) follows its corner
 * handle, while the rest reflow around them.
 */
internal class CcGrid(context: Context) : ViewGroup(context) {
    class Params(val key: String, var cols: Int, var rows: Int) : LayoutParams(WRAP_CONTENT, WRAP_CONTENT)

    /** Columns; zero picks an even count giving cells close to [CELL_DP] (square, as in iOS's Control Center). */
    var fixedColumns = 4
    private val density = resources.displayMetrics.density
    private val gap = (8 * density).toInt()
    /** The smallest row; rows grow to fill the page when it is full. */
    private var row = (CELL_DP * density).toInt()
    private var cell = 1
    private var columns = 4
    /** At most this many rows per page (0 = as many as fit); the folded panel shows two. */
    var rowLimit = 0
    /** Room kept under the grid for the page dots. */
    private val dotsGutter = (18 * density).toInt()
    /** Height kept for the page dots while paging is on. */
    val pageGutter get() = if (pagingEnabled) dotsGutter else 0
    /** The module size aimed for, and the tallest a row may get (the full-screen panel is roomier). */
    var cellDp = CELL_DP.toFloat()
    var maxCellDp = MAX_CELL_DP.toFloat()
    /**
     * Fit mode: choose the column count and cell size so every control fits the space on one
     * page, as big as possible up to [fitMaxDp] (few controls spread out, many shrink), and page
     * only when even [fitMinDp] cells don't fit. [fitColumns] limits the choices (phones: four).
     */
    var fitAll = false
    var fitMinDp = 48f
    var fitMaxDp = 104f
    var fitColumns: IntRange = 3..10
    /** Reserve the dots' gutter even with one page, so columns don't change as pages come and go. */
    var pagingEnabled = true

    /**
     * The page each control belongs to (missing = the first page). A control is placed in the
     * first free spot of its own page, so moving one never pushes the others onto another page;
     * only a control that truly doesn't fit spills over.
     */
    val pageOf = HashMap<String, Int>()
    /** Which page every control is on right now (after any spill-over). */
    fun actualPages(): Map<String, Int> = targets.entries.associate { (child, rect) ->
        (child.layoutParams as Params).key to rect.left / maxOf(1, measuredWidth)
    }

    /** Keys in display order; children not listed keep their child order after the listed ones. */
    var order: List<String> = emptyList()
    /** Changes animate only while this is on (edit mode, folding); otherwise everything snaps. */
    var animateChanges = false

    /** A control being dragged: drawn at [floatX], [floatY] (grid coordinates) instead of its slot. */
    var floating: View? = null
        set(value) { field?.let(::settle); field = value }
    var floatX = 0f; var floatY = 0f
    /** A control being resized: drawn from its slot's top-left at [stretchW] × [stretchH]. */
    var stretching: View? = null
        set(value) { field?.let(::settle); field = value }
    var stretchW = 0; var stretchH = 0

    /** Rows on one page, and how many pages the controls fill. */
    var pageRows = 1; private set
    var pageCount = 1; private set
    var page = 0; private set
    var onPagesChanged: (() -> Unit)? = null
    private var pageAnimator: ValueAnimator? = null

    private val targets = HashMap<View, Rect>()
    private val shown = HashMap<String, Rect>()
    private val from = HashMap<String, Rect>()
    private val heading = HashMap<String, Rect>()
    private var progress = 1f
    private var animator: ValueAnimator? = null
    private val ease = PathInterpolator(.2f, 0f, 0f, 1f)
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG)

    init { setWillNotDraw(false) }

    val columnCount get() = columns
    /** Width of one column and height of one row, for turning a handle drag into a size. */
    val cellWidth get() = cell
    val rowPitch get() = row + gap
    val colPitch get() = cell + gap
    fun spanWidth(cols: Int) = cols * cell + (cols - 1) * gap
    fun spanHeight(rows: Int) = rows * row + (rows - 1) * gap
    /** Pages sit side by side, one grid width apart. */
    private val pageStride get() = width.coerceAtLeast(1)
    /** Where a child currently sits (its slot, not where it is being dragged). */
    fun slotOf(child: View): Rect? = targets[child]
    /** The page under grid x-coordinate [x]. */
    fun pageAt(x: Int) = Math.floorDiv(x, pageStride)
    /** True when (x, y) lies after the last control on that page (below it, or to its right). */
    fun isAfterEnd(x: Int, y: Int, except: View? = null): Boolean {
        val atPage = pageAt(x)
        val last = targets.filter { it.key !== except && it.value.left / pageStride == atPage }.values
            .maxWithOrNull(compareBy<Rect> { it.top }.thenBy { it.left }) ?: return true
        return y > last.bottom || y > last.top && x > last.right
    }

    /** Forget where controls were drawn, so the next layout appears without animating. */
    fun forgetPlaces() { animator?.cancel(); shown.clear(); heading.clear(); from.clear(); progress = 1f }

    /** Turns to [target], sliding the pages; false when there is no such page. */
    fun showPage(target: Int, animate: Boolean = true): Boolean {
        if (target !in 0 until pageCount || target == page && pageAnimator == null) return false
        page = target
        val end = page * pageStride
        pageAnimator?.cancel()
        val duration = if (animate) MotionUi.duration(this, 380) else 0L
        if (duration == 0L) { scrollTo(end, 0); pageAnimator = null; invalidate(); onPagesChanged?.invoke(); return true }
        pageAnimator = ValueAnimator.ofInt(scrollX, end).apply {
            this.duration = duration; interpolator = ease
            addUpdateListener { scrollTo(it.animatedValue as Int, 0); invalidate() }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: android.animation.Animator) { if (pageAnimator === animation) pageAnimator = null }
            })
            start()
        }
        onPagesChanged?.invoke()
        return true
    }

    /** Automatic columns come in pairs, so two-wide controls always fill a row edge to edge. */
    private fun columnsFor(width: Int): Int {
        if (fixedColumns > 0) return fixedColumns
        val target = cellDp * density
        return (4..16 step 2).minByOrNull { c -> val size = (width - gap * (c - 1)) / c.toFloat(); if (size < target * .8f) Float.MAX_VALUE - c else kotlin.math.abs(size - target) } ?: 4
    }

    private fun ordered(): List<View> {
        val kids = (0 until childCount).map(::getChildAt)
        val rank = order.withIndex().associate { it.value to it.index }
        return kids.sortedBy { rank[(it.layoutParams as? Params)?.key] ?: (order.size + indexOfChild(it)) }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val usable = width
        if (fitAll && MeasureSpec.getMode(heightMeasureSpec) != MeasureSpec.UNSPECIFIED && measureToFit(width, MeasureSpec.getSize(heightMeasureSpec))) return
        columns = columnsFor(usable)
        cell = ((usable - gap * (columns - 1)) / columns).coerceAtLeast(1)
        // Rows that fit the height on offer; unlimited height (or none) means one long page.
        val mode = MeasureSpec.getMode(heightMeasureSpec)
        val available = MeasureSpec.getSize(heightMeasureSpec) - pageGutter
        // Square cells: every control shares one module size, whatever the panel's width.
        val base = minOf(cell, (maxCellDp * density).toInt())
        row = base
        val bounded = mode != MeasureSpec.UNSPECIFIED
        val fitAt = { size: Float -> ((available + gap) / (size + gap)).toInt().coerceAtLeast(1) }
        var fit = if (!bounded) 64 else fitAt(base.toFloat())
        if (rowLimit > 0) fit = minOf(fit, rowLimit)
        pageRows = fit
        var spots = pack()
        var rows = spots.values.maxOfOrNull { it[1] + it[3] } ?: 0
        // Spatial awareness: when the controls fill the page, use the height exactly. Rows may
        // shrink a little (to 85%) if that fits one more row (often saving a page), or stretch a
        // little so no strip is left empty under a full page.
        if (bounded && rowLimit == 0 && rows > pageRows) {
            val tight = fitAt(base * .85f)
            if (tight > pageRows) { pageRows = tight; spots = pack(); rows = spots.values.maxOfOrNull { it[1] + it[3] } ?: 0 }
        }
        if (bounded && rowLimit == 0 && rows >= pageRows)
            row = ((available - gap * (pageRows - 1)) / pageRows).coerceIn((base * .85f).toInt(), (base * 1.2f).toInt())
        pageCount = if (rows == 0) 1 else (rows + pageRows - 1) / pageRows
        targets.clear()
        var bottom = 0
        for (child in ordered()) {
            val spot = spots[child] ?: continue
            // Page n sits n grid-widths to the right; rows restart on each page.
            val left = spot[1] / pageRows * width + spot[0] * (cell + gap); val top = spot[1] % pageRows * (row + gap)
            val rect = Rect(left, top, left + spanWidth(spot[2]), top + spanHeight(spot[3]))
            targets[child] = rect
            val mw = if (child === stretching) stretchW else rect.width()
            val mh = if (child === stretching) stretchH else rect.height()
            if (child === stretching) bottom = maxOf(bottom, top + stretchH)
            child.measure(MeasureSpec.makeMeasureSpec(mw, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(mh, MeasureSpec.EXACTLY))
        }
        if (page >= pageCount) { page = pageCount - 1; pageAnimator?.cancel(); pageAnimator = null }
        val shownRows = if (pageCount > 1) pageRows else rows
        setMeasuredDimension(width, maxOf(if (shownRows == 0) 0 else spanHeight(shownRows), bottom) + pageGutter)
    }

    /** Fit mode: every control on one page, as large as the space allows. False when it can't fit. */
    private fun measureToFit(width: Int, height: Int): Boolean {
        val kids = ordered().filter { it.visibility != View.GONE }
        val n = kids.size; if (n == 0) return false
        val min = fitMinDp * density; val max = fitMaxDp * density
        var best = -1f; var bestCols = 0; var bestRows = 0
        for (c in fitColumns) {
            if (c < 1) continue
            val rows = (n + c - 1) / c
            val cw = (width - gap * (c - 1)) / c.toFloat()
            val rh = (height - gap * (rows - 1)) / rows.toFloat()
            val size = minOf(cw, rh, max)
            // Prefer the larger buttons; on a tie, fewer columns (less spread-out rows).
            if (size >= min && size > best + 1) { best = size; bestCols = c; bestRows = rows }
        }
        if (bestCols == 0) return false
        columns = bestCols
        cell = ((width - gap * (columns - 1)) / columns).coerceAtLeast(1)
        row = best.toInt()
        pageRows = bestRows; pageCount = 1
        if (page != 0) { page = 0; pageAnimator?.cancel(); pageAnimator = null }
        val spots = pack()
        // A short last row is centred, so a few controls look arranged rather than left over.
        val lastRow = spots.values.maxOfOrNull { it[1] } ?: 0
        val inLast = spots.values.count { it[1] == lastRow }
        val shift = if (bestRows > 1 && inLast < columns) (columns - inLast) * (cell + gap) / 2 else 0
        targets.clear()
        for (child in kids) {
            val spot = spots[child] ?: continue
            val left = spot[0] * (cell + gap) + if (spot[1] == lastRow) shift else 0; val top = spot[1] * (row + gap)
            val rect = Rect(left, top, left + spanWidth(spot[2]), top + spanHeight(spot[3]))
            targets[child] = rect
            child.measure(MeasureSpec.makeMeasureSpec(rect.width(), MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(rect.height(), MeasureSpec.EXACTLY))
        }
        setMeasuredDimension(width, spanHeight(bestRows))
        return true
    }

    /** Places every control: column, row, width and height in cells, never across a page break. */
    private fun pack(): Map<View, IntArray> {
        val taken = hashSetOf<Long>()
        fun key(x: Int, y: Int) = (y.toLong() shl 32) or x.toLong()
        val result = LinkedHashMap<View, IntArray>()
        for (child in ordered()) {
            if (child.visibility == View.GONE) continue
            val p = child.layoutParams as? Params ?: continue
            val w = p.cols.coerceIn(1, columns); val h = p.rows.coerceIn(1, minOf(MAX_ROWS, pageRows))
            var placed: IntArray? = null
            var y = (pageOf[p.key] ?: 0).coerceAtLeast(0) * pageRows
            while (placed == null) {
                if (y % pageRows + h <= pageRows) for (x in 0..columns - w) {
                    if ((y until y + h).all { r -> (x until x + w).all { c -> key(c, r) !in taken } }) { placed = intArrayOf(x, y, w, h); break }
                }
                y++
            }
            for (r in placed[1] until placed[1] + h) for (c in placed[0] until placed[0] + w) taken += key(c, r)
            result[child] = placed
        }
        return result
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        // Stay on the current page when sizes change (rotation, more controls).
        if (pageAnimator == null && (scrollX != page * pageStride || scrollY != 0)) scrollTo(page * pageStride, 0)
        startAnimationIfMoved()
        placeChildren()
        onPagesChanged?.invoke()
    }

    /** Begins a glide when any control's slot differs from where it was heading. */
    private fun startAnimationIfMoved() {
        val moved = targets.any { (child, rect) ->
            val key = (child.layoutParams as Params).key
            child !== floating && child !== stretching && (heading[key] ?: shown[key]).let { it != null && it != rect }
        }
        // Remember slots even when not animating, so the next change glides from the right place.
        if (!moved) { targets.forEach { (child, rect) -> heading[(child.layoutParams as Params).key] = Rect(rect) }; return }
        val duration = if (animateChanges) MotionUi.duration(this, 300) else 0L
        if (duration == 0L) { animator?.cancel(); progress = 1f; heading.clear(); targets.forEach { (c, r) -> heading[(c.layoutParams as Params).key] = Rect(r) }; return }
        from.clear(); from.putAll(shown.mapValues { Rect(it.value) })
        heading.clear(); targets.forEach { (c, r) -> heading[(c.layoutParams as Params).key] = Rect(r) }
        animator?.cancel()
        progress = 0f
        animator = ValueAnimator.ofFloat(0f, 1f).apply {
            this.duration = duration
            interpolator = ease
            addUpdateListener { progress = it.animatedValue as Float; placeChildren() }
            start()
        }
    }

    private fun placeChildren() {
        val f = progress
        val hadAny = shown.isNotEmpty()
        for ((child, slot) in targets) {
            val key = (child.layoutParams as Params).key
            val rect = when {
                child === floating -> Rect(floatX.toInt(), floatY.toInt(), floatX.toInt() + slot.width(), floatY.toInt() + slot.height())
                child === stretching -> Rect(slot.left, slot.top, slot.left + stretchW, slot.top + stretchH)
                else -> {
                    val start = from[key]
                    if (start == null || f >= 1f) slot
                    else Rect(lerp(start.left, slot.left, f), lerp(start.top, slot.top, f), lerp(start.right, slot.right, f), lerp(start.bottom, slot.bottom, f))
                }
            }
            if (child.measuredWidth != rect.width() || child.measuredHeight != rect.height())
                child.measure(MeasureSpec.makeMeasureSpec(rect.width(), MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(rect.height(), MeasureSpec.EXACTLY))
            child.layout(rect.left, rect.top, rect.right, rect.bottom)
            // A new control fades in where it lands.
            if (animateChanges && hadAny && !shown.containsKey(key)) { child.alpha = 0f; child.animate().alpha(1f).setDuration(MotionUi.duration(this, 220)).start() }
            shown[key] = rect
        }
        shown.keys.retainAll(targets.keys.map { (it.layoutParams as Params).key }.toSet())
    }

    /** Page dots under the grid, as on Android: the current page bright, the others dim. */
    override fun onDrawForeground(canvas: Canvas) {
        super.onDrawForeground(canvas)
        if (!pagingEnabled || pageCount < 2) return
        val r = 3 * density; val pitch = 12 * density
        val y = height - dotsGutter / 2f
        val left = scrollX + (width - pitch * (pageCount - 1)) / 2f
        for (i in 0 until pageCount) {
            dot.color = if (i == page) -1 else 0x59FFFFFF
            canvas.drawCircle(left + i * pitch, y, if (i == page) r * 1.15f else r, dot)
        }
    }

    /** A released control glides from where it was let go into its slot. */
    private fun settle(child: View) { (child.layoutParams as? Params)?.key?.let(heading::remove) }

    private fun lerp(a: Int, b: Int, f: Float) = (a + (b - a) * f).toInt()

    override fun shouldDelayChildPressedState() = false

    companion object {
        const val MAX_ROWS = 4
        /** The module size the grid aims for; columns land between about 48 and 75 dp wide. */
        const val CELL_DP = 60
        /** Rows never get taller than this, however wide the columns are. */
        const val MAX_CELL_DP = 64
        /** A width that always means "the whole row". */
        const val FULL_WIDTH = 16
    }
}
