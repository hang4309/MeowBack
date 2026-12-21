package dev.meowback.android

import android.content.Context
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.TextView
import kotlin.math.abs
import kotlin.math.max

/** Only surrounds the floating editor. Cropping, the ball and the host app keep their own gestures. */
internal class SwipeSheet(
    context: Context,
    val onTouchActivity: () -> Unit,
    val close: () -> Unit,
    val reposition: () -> Unit
) : FrameLayout(context) {
    private val slop = max(ViewConfiguration.get(context).scaledTouchSlop, context.dp(12))
    private val distance = context.dp(64)
    private val header = context.dp(54)
    private var x0 = 0f
    private var y0 = 0f
    private var mayDrag = false
    private var dragging = false
    private var upward = false

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.keyCode != KeyEvent.KEYCODE_BACK) return super.dispatchKeyEvent(event)
        if (event.action == KeyEvent.ACTION_UP && !event.isCanceled) close()
        return true
    }

    // Decide once, at DOWN. A scroll that reaches the first row must not also dismiss the editor.
    private fun childOwns(view: View, x: Float, y: Float): Boolean {
        if (view.canScrollVertically(-1)) return true
        if (view is TextView && view.hasSelection()) return true
        if (view is EditText && view.canScrollVertically(1)) return true
        if (view !is ViewGroup) return false
        for (i in view.childCount - 1 downTo 0) {
            val child = view.getChildAt(i)
            if (child.visibility != VISIBLE) continue
            val cx = x + view.scrollX - child.x
            val cy = y + view.scrollY - child.y
            if (cx >= 0 && cy >= 0 && cx < child.width && cy < child.height)
                return childOwns(child, cx, cy)
        }
        return false
    }

    override fun dispatchTouchEvent(e: MotionEvent): Boolean {
        onTouchActivity()
        if (e.actionMasked == MotionEvent.ACTION_OUTSIDE) { close(); return true }
        if (e.actionMasked == MotionEvent.ACTION_DOWN) {
            animate().cancel()
            translationY = 0f
            x0 = e.x
            y0 = e.y
            dragging = false
            mayDrag = e.pointerCount == 1 && !childOwns(this, x0, y0)
        }
        if (e.pointerCount != 1 || e.actionMasked == MotionEvent.ACTION_CANCEL) mayDrag = false
        val dx = abs(e.x - x0)
        val dy = e.y - y0
        val elapsed = e.eventTime - e.downTime
        if (mayDrag && !dragging && e.actionMasked == MotionEvent.ACTION_MOVE) {
            when {
                elapsed >= ViewConfiguration.getLongPressTimeout() -> mayDrag = false
                max(dx, abs(dy)) < slop -> Unit
                abs(dy) < dx * 1.45f || (dy < 0 && y0 > header) -> mayDrag = false
                else -> {
                    // Stop the original button/editor before taking the rest of the gesture.
                    val cancel = MotionEvent.obtain(e)
                    cancel.action = MotionEvent.ACTION_CANCEL
                    try { super.dispatchTouchEvent(cancel) } finally { cancel.recycle() }
                    dragging = true
                    upward = dy < 0
                }
            }
        }
        if (!dragging) {
            val handled = super.dispatchTouchEvent(e)
            return handled || mayDrag || e.actionMasked == MotionEvent.ACTION_DOWN
        }
        val travel = if (upward) -dy else dy
        if (e.actionMasked == MotionEvent.ACTION_MOVE && mayDrag) {
            translationY = dy.coerceIn(-distance * 2f, distance * 2f) * .4f
        }
        if (e.actionMasked == MotionEvent.ACTION_UP || e.actionMasked == MotionEvent.ACTION_CANCEL) {
            dragging = false
            val quick = elapsed in 1..230 && travel >= context.dp(40)
            if (mayDrag && travel > dx * 1.45f && (travel >= distance || quick)) {
                translationY = 0f
                if (upward) reposition() else close()
            } else {
                animate().translationY(0f).setDuration(120).start()
            }
            mayDrag = false
        }
        return true
    }
}
