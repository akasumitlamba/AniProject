package app.anihome.launcher.ui

import android.graphics.Rect
import android.view.MotionEvent
import android.view.View
import androidx.recyclerview.widget.RecyclerView
import app.anihome.launcher.R

/**
 * The × of an item sits centred on its corner, so part of it is outside the item, where Android
 * would not send it touches. This gives it the taps that land on that part.
 */
internal class CornerBadges : RecyclerView.OnItemTouchListener {
    private var pressed: View? = null
    fun at(recycler: RecyclerView, event: MotionEvent): View? {
        val place = IntArray(2); val area = Rect()
        for (i in 0 until recycler.childCount) {
            val badge = recycler.getChildAt(i).findViewById<View>(R.id.remove)?.takeIf { it.isShown && it.alpha > .5f } ?: continue
            badge.getLocationOnScreen(place)
            area.set(place[0], place[1], place[0] + badge.width, place[1] + badge.height)
            if (area.contains(event.rawX.toInt(), event.rawY.toInt())) return badge
        }
        return null
    }
    override fun onInterceptTouchEvent(recycler: RecyclerView, event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) pressed = at(recycler, event)
        return pressed != null
    }
    override fun onTouchEvent(recycler: RecyclerView, event: MotionEvent) {
        when (event.actionMasked) {
            MotionEvent.ACTION_UP -> { val badge = pressed; pressed = null; if (badge != null && at(recycler, event) === badge) badge.performClick() }
            MotionEvent.ACTION_CANCEL -> pressed = null
        }
    }
    override fun onRequestDisallowInterceptTouchEvent(disallow: Boolean) = Unit
}
