package app.own.launcher

import android.content.Context
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.roundToInt

/** A measured, snapping page strip; only the current page and its neighbours are bound. */
class SessionAppPager(
    context: Context, private val count: Int, initialPage: Int,
    private val onPage: (Int) -> Unit
) : LinearLayout(context) {
    var bindPage: ((Int) -> View)? = null
    private var current = initialPage.coerceIn(0, (count - 1).coerceAtLeast(0))
    private val strip = LinearLayout(context).apply { orientation = HORIZONTAL }
    private val dots = LinearLayout(context).apply { gravity = Gravity.CENTER }
    private val scroller = object : HorizontalScrollView(context) {
        override fun onTouchEvent(event: MotionEvent): Boolean {
            val result = super.onTouchEvent(event)
            if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) {
                val width = width.coerceAtLeast(1)
                val visual = (scrollX.toFloat() / width).roundToInt()
                goTo(if (layoutDirection == View.LAYOUT_DIRECTION_RTL) count - 1 - visual else visual, true)
            }
            return result
        }
        override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
            super.onInitializeAccessibilityNodeInfo(info)
            info.contentDescription = context.getString(R.string.page_position, current + 1, count)
            info.isScrollable = count > 1
            if (current > 0) info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD)
            if (current < count - 1) info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD)
        }
        override fun performAccessibilityAction(action: Int, arguments: android.os.Bundle?): Boolean {
            return when (action) {
                AccessibilityNodeInfo.ACTION_SCROLL_FORWARD -> { goTo(current + 1, true); true }
                AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD -> { goTo(current - 1, true); true }
                else -> super.performAccessibilityAction(action, arguments)
            }
        }
    }.apply { isHorizontalScrollBarEnabled = false; isFillViewport = true; addView(strip) }

    init {
        orientation = VERTICAL
        addView(scroller, LayoutParams(-1, 0, 1f))
        if (count > 1) addView(dots, LayoutParams(-1, -2))
    }

    fun initialize() {
        scroller.post {
            if (scroller.width == 0) return@post
            repeat(count) { strip.addView(LinearLayout(context), LayoutParams(scroller.width, -1)) }
            bindNeighbours()
            // Wait until the new page strip is measured; scrolling before layout is
            // clamped to zero even though the indicator already points to page two.
            val observer = scroller.viewTreeObserver
            observer.addOnPreDrawListener(object : android.view.ViewTreeObserver.OnPreDrawListener {
                override fun onPreDraw(): Boolean {
                    if (!scroller.isAttachedToWindow || strip.width >= scroller.width * count) {
                        if (observer.isAlive) observer.removeOnPreDrawListener(this)
                        if (scroller.isAttachedToWindow) scroller.scrollTo(offsetFor(current), 0)
                    }
                    return true
                }
            })
            updateDots()
        }
    }

    private fun goTo(index: Int, animate: Boolean) {
        current = index.coerceIn(0, count - 1)
        bindNeighbours()
        if (animate) scroller.smoothScrollTo(offsetFor(current), 0)
        else scroller.scrollTo(offsetFor(current), 0)
        updateDots()
        onPage(current)
    }

    private fun offsetFor(index: Int): Int =
        (if (layoutDirection == View.LAYOUT_DIRECTION_RTL) count - 1 - index else index) * scroller.width

    private fun bindNeighbours() {
        for (index in 0 until strip.childCount) {
            val holder = strip.getChildAt(index) as LinearLayout
            val near = kotlin.math.abs(index - current) <= 1
            if (near && holder.childCount == 0) bindPage?.invoke(index)?.let { holder.addView(it, LayoutParams(-1, -1)) }
            if (!near && holder.childCount > 0) holder.removeAllViews()
        }
    }

    private fun updateDots() {
        dots.removeAllViews()
        if (count <= 1) return
        val first = (current - 2).coerceIn(0, (count - 5).coerceAtLeast(0))
        for (index in first until minOf(count, first + 5)) {
            val dot = TextView(context).apply {
                text = if (index == current) "●" else "○"
                textSize = 16f
                gravity = Gravity.CENTER
                setTextColor(context.getColor(R.color.ink))
                minWidth = (48 * resources.displayMetrics.density).roundToInt()
                minHeight = minWidth
                contentDescription = context.getString(R.string.page_position, index + 1, count)
                setOnClickListener { goTo(index, true) }
            }
            dots.addView(dot)
        }
    }
}
