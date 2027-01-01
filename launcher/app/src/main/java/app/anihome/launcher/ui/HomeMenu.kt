package app.anihome.launcher.ui

import android.content.res.ColorStateList
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.AccessibilityDelegateCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import app.anihome.launcher.R

/**
 * The menu of one thing: headed by its name on its own colour, then what can be done with it.
 * Anchored to what opened it; keyboard/D-pad focus is retained.
 */
object HomeMenu {
    data class Item(val id: Int, val title: String, val icon: Int, val detail: String? = null,
        val checked: Boolean? = null, val drawable: android.graphics.drawable.Drawable? = null,
        /** Inline items render as a compact icon row (with [short] as the caption) above the list. */
        val inline: Boolean = false, val short: String? = null, val action: () -> Unit) {
        val danger get() = icon == R.drawable.ic_delete
    }

    private fun tint(item: Item) = if (item.danger) Marquee.CORAL else Marquee.CREAM
    /** Name on the left, normal app icon on the right, on the colour of what the menu belongs to. */
    private fun header(context: android.content.Context, title: String, icon: android.graphics.drawable.Drawable?, tone: android.graphics.drawable.Drawable?): View {
        val color = Marquee.colorOf(tone ?: icon)
        return LinearLayout(context).apply {
            setBackgroundColor(color); gravity = Gravity.CENTER_VERTICAL; setPadding(Marquee.dp(context, 16), 0, Marquee.dp(context, 10), 0)
            addView(Marquee.title(context, title, 19f).apply {
                setTextColor(Marquee.on(color)); ViewCompat.setAccessibilityHeading(this, true)
            }, LinearLayout.LayoutParams(0, -2, 1f))
            if (icon != null) addView(ImageView(context).apply {
                setImageDrawable(icon)
                if (Marquee.isBare(icon)) {
                    background = GradientDrawable().apply { setColor(Marquee.CREAM); cornerRadius = Marquee.dp(context, 8).toFloat() }
                    Marquee.dp(context, 3).let { setPadding(it, it, it, it) }
                }
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }, LinearLayout.LayoutParams(Marquee.dp(context, 32), Marquee.dp(context, 32)).apply { marginStart = Marquee.dp(context, 12) })
        }
    }
    private var active: PopupWindow? = null
    fun dismiss() { active?.dismiss(); active = null }
    fun finishGesture() { active?.let { if (!it.isFocusable) { it.isFocusable = true; it.update() } } }
    /** Show at a touch point (screen coordinates), e.g. a long press on empty Home. */
    fun showAt(anchor: View, screenX: Int, screenY: Int, title: String, items: List<Item>,
        icon: android.graphics.drawable.Drawable? = null, tone: android.graphics.drawable.Drawable? = null) =
        show(anchor, title, items, keepGesture = false, at = android.graphics.Point(screenX, screenY), icon = icon, tone = tone)
    fun show(anchor: View, title: String, items: List<Item>, keepGesture: Boolean = false, at: android.graphics.Point? = null,
        /** Shown in the header, which takes its colour from [tone], or from the icon itself. */
        icon: android.graphics.drawable.Drawable? = null, tone: android.graphics.drawable.Drawable? = null) {
        if (!anchor.isAttachedToWindow || items.isEmpty()) return
        dismiss()
        val context = anchor.context
        fun dp(value: Int) = (value * context.resources.displayMetrics.density).toInt()
        val bounds = Rect().also(anchor::getWindowVisibleDisplayFrame)
        val width = minOf(dp(308), (bounds.width() - dp(24)).coerceAtLeast(dp(180)))
        val list = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; setPadding(0, 0, 0, dp(6)) }
        list.addView(header(context, title, icon, tone), LinearLayout.LayoutParams(-1, dp(48)).apply { bottomMargin = dp(4) })
        val scroll = ScrollView(context).apply {
            addView(list); isFillViewport = false; isVerticalScrollBarEnabled = false
            background = GradientDrawable().apply { setColor(Marquee.DUSK); cornerRadius = dp(4).toFloat() }; clipToOutline = true
        }
        val popup = PopupWindow(scroll, width, ViewGroup.LayoutParams.WRAP_CONTENT, !keepGesture).apply {
            setBackgroundDrawable(android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT))
            elevation = dp(20).toFloat(); isOutsideTouchable = true; isClippingEnabled = true
            inputMethodMode = PopupWindow.INPUT_METHOD_NOT_NEEDED
        }
        // Compact icon actions first, so common actions never need scrolling.
        val actions = items.filter { it.inline }
        if (actions.isNotEmpty()) {
            // Fixed grid so actions line up the same way in every menu, however many there are.
            val columns = if (actions.size > 5) (actions.size + 1) / 2 else 4.coerceAtLeast(actions.size)
            val row = android.widget.GridLayout(context).apply { columnCount = columns; setPadding(dp(6), 0, dp(6), 0) }
            actions.forEach { item ->
                val cell = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL
                    setPadding(dp(1), dp(10), dp(1), dp(10)); isClickable = true; isFocusable = true
                    background = Marquee.press(context)
                    contentDescription = item.title; tooltipText = item.title
                    setOnClickListener { popup.dismiss(); item.action() }
                }
                cell.addView(ImageView(context).apply {
                    setImageResource(item.icon); imageTintList = ColorStateList.valueOf(tint(item))
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                }, LinearLayout.LayoutParams(dp(26), dp(26)))
                cell.addView(TextView(context).apply {
                    text = item.short ?: item.title; textSize = 11f; maxLines = 1; ellipsize = TextUtils.TruncateAt.END
                    gravity = Gravity.CENTER; setTextColor(if (item.danger) Marquee.CORAL else Marquee.CREAM)
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })
                row.addView(cell, android.widget.GridLayout.LayoutParams(android.widget.GridLayout.spec(android.widget.GridLayout.UNDEFINED),
                    android.widget.GridLayout.spec(android.widget.GridLayout.UNDEFINED, 1f)).apply { this.width = 0 })
            }
            list.addView(row, LinearLayout.LayoutParams(-1, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        items.filterNot { it.inline }.forEach { item ->
            val row = LinearLayout(context).apply {
                id = View.generateViewId()
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                minimumHeight = dp(52); setPadding(dp(10), dp(4), dp(14), dp(4))
                isClickable = true; isFocusable = true; isSelected = item.checked == true
                background = Marquee.press(context, if (item.checked == true) android.graphics.drawable.ColorDrawable(0x14FFF6E6) else null)
                contentDescription = listOfNotNull(item.title, item.detail).joinToString(", ")
                item.checked?.let { ViewCompat.setStateDescription(this, if (it) "On" else "Off") }
                setOnClickListener { popup.dismiss(); item.action() }
            }
            ViewCompat.setAccessibilityDelegate(row, object : AccessibilityDelegateCompat() {
                override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfoCompat) {
                    super.onInitializeAccessibilityNodeInfo(host, info)
                    info.className = "android.widget.Button"
                    info.isCheckable = item.checked != null
                    info.isChecked = item.checked == true
                }
            })
            // App-provided shortcut artwork keeps its own colours.
            if (item.drawable != null) row.addView(ImageView(context).apply {
                setImageDrawable(item.drawable); scaleType = ImageView.ScaleType.FIT_CENTER
                setPadding(dp(6), dp(6), dp(6), dp(6))
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }, LinearLayout.LayoutParams(dp(40), dp(40)))
            else if (item.icon != 0) row.addView(ImageView(context).apply {
                setImageResource(item.icon)
                imageTintList = ColorStateList.valueOf(if (item.checked == true) Marquee.EMBER else tint(item))
                setPadding(dp(8), dp(8), dp(8), dp(8))
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }, LinearLayout.LayoutParams(dp(40), dp(40)))
            row.addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL; setPadding(dp(6), 0, dp(6), 0)
                addView(TextView(context).apply {
                    text = item.title; textSize = 15f; maxLines = 1; ellipsize = TextUtils.TruncateAt.END
                    setTextColor(tint(item))
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                })
                item.detail?.let { detail -> addView(TextView(context).apply {
                    text = detail; textSize = 11f; maxLines = 1; ellipsize = TextUtils.TruncateAt.END
                    setTextColor(Marquee.HAZE)
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                }) }
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            if (item.checked != null) row.addView(ImageView(context).apply {
                if (item.checked) setImageResource(R.drawable.ic_check)
                imageTintList = ColorStateList.valueOf(Marquee.EMBER)
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }, LinearLayout.LayoutParams(dp(20), dp(20)))
            list.addView(row, LinearLayout.LayoutParams(-1, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        scroll.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec((bounds.height() * 0.7f).toInt(), View.MeasureSpec.AT_MOST))
        popup.height = scroll.measuredHeight
        popup.setOnDismissListener { if (active === popup) active = null; if (!keepGesture && anchor.isAttachedToWindow) anchor.requestFocus() }
        active = popup
        val location = at?.let { intArrayOf(it.x, it.y) } ?: IntArray(2).also(anchor::getLocationOnScreen)
        val anchorWidth = if (at != null) 0 else anchor.width
        val anchorHeight = if (at != null) 0 else anchor.height
        val preferredX = if (at != null) location[0] - width / 2 else location[0] + anchorWidth - width
        val x = preferredX.coerceIn(bounds.left + dp(12), (bounds.right - width - dp(12)).coerceAtLeast(bounds.left + dp(12)))
        val below = location[1] + anchorHeight + dp(8)
        val y = (if (below + popup.height <= bounds.bottom) below else location[1] - popup.height - dp(8))
            .coerceIn(bounds.top + dp(8), (bounds.bottom - popup.height - dp(8)).coerceAtLeast(bounds.top + dp(8)))
        popup.showAtLocation(anchor.rootView, Gravity.TOP or Gravity.LEFT, x, y)
        if (android.animation.ValueAnimator.areAnimatorsEnabled()) {
            scroll.pivotX = (location[0] - x).toFloat().coerceIn(0f, width.toFloat())
            scroll.pivotY = if (y >= location[1]) 0f else popup.height.toFloat()
            scroll.alpha = 0f; scroll.scaleX = .92f; scroll.scaleY = .92f
            scroll.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(180).setInterpolator(MotionUi.EMPHASIZED_DECELERATE).start()
        }
    }
}
