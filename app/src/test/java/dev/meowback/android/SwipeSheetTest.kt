package dev.meowback.android

import android.app.Activity
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ScrollView
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
@LooperMode(LooperMode.Mode.PAUSED)
class SwipeSheetTest {
    private val controller = Robolectric.buildActivity(Activity::class.java)
    private val activity get() = controller.get()
    private lateinit var sheet: SwipeSheet
    private var touches = 0
    private var clicks = 0
    private var closes = 0
    private var moves = 0
    private val main get() = shadowOf(Looper.getMainLooper())

    @Before fun create() {
        controller.setup()
        sheet = SwipeSheet(activity, { touches++ }, { closes++ }, { moves++ })
        val holder = FrameLayout(activity)
        holder.addView(sheet, activity.dp(360), activity.dp(500))
        activity.setContentView(holder)
        main.idle()
    }

    @After fun destroy() {
        controller.pause().stop().destroy()
    }

    private fun mount(child: View = View(activity).apply { setOnClickListener { clicks++ } }) {
        sheet.addView(child, -1, -1)
        val width = activity.dp(360)
        val height = activity.dp(500)
        sheet.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY))
        sheet.layout(0, 0, width, height)
        main.idle()
    }

    private fun gesture(dx: Int = 0, dy: Int = 105, y: Int = 200, hold: Int = 0, cancel: Boolean = false) {
        val down = SystemClock.uptimeMillis()
        fun step(action: Int, at: Int, progress: Float) {
            main.idleFor((down + at - SystemClock.uptimeMillis()).coerceAtLeast(0L), TimeUnit.MILLISECONDS)
            val event = MotionEvent.obtain(down, down + at, action,
                activity.dp(175) + activity.dp(dx) * progress, activity.dp(y) + activity.dp(dy) * progress, 0)
            try { sheet.dispatchTouchEvent(event) } finally { event.recycle() }
        }
        step(MotionEvent.ACTION_DOWN, 0, 0f)
        step(MotionEvent.ACTION_MOVE, hold + 55, .20f)
        step(MotionEvent.ACTION_MOVE, hold + 145, .60f)
        step(MotionEvent.ACTION_MOVE, hold + 210, .88f)
        step(if (cancel) MotionEvent.ACTION_CANCEL else MotionEvent.ACTION_UP, hold + 250, 1f)
        main.idle()
    }

    private fun scrollable(): ScrollView {
        val scroll = ScrollView(activity)
        // A ScrollView gives children an unspecified height. Supply intrinsic content
        // so this view is taller than the viewport even before the first gesture.
        scroll.addView(View(activity).apply {
            minimumHeight = activity.dp(1500)
            setOnClickListener { clicks++ }
        }, -1, -2)
        mount(scroll)
        return scroll
    }

    private fun assertNoAction() {
        assertEquals(0, closes)
        assertEquals(0, moves)
    }

    @Test fun middlePullAtTopClosesOnceAndCancelsChildClick() {
        val scroll = scrollable()
        assertFalse(scroll.canScrollVertically(-1))
        gesture()
        assertTrue(touches > 0)
        assertEquals(1, closes)
        assertEquals(0, moves)
        assertEquals(0, clicks)
    }

    @Test fun smallMotionStillClicksNormally() {
        mount()
        gesture(dx = 1, dy = 2)
        assertNoAction()
        assertEquals(1, clicks)
    }

    @Test fun sidewaysDiagonalAndUpwardMotionInBodyDoNotClose() {
        mount()
        gesture(dx = 140, dy = 3)
        gesture(dx = 110, dy = 105)
        gesture(dy = -105)
        assertNoAction()
    }

    @Test fun pullingDownToReadEarlierContentIsNotDismissal() {
        val scroll = scrollable()
        scroll.scrollTo(0, activity.dp(260))
        assertTrue("height=${scroll.height} content=${scroll.getChildAt(0).height} y=${scroll.scrollY}", scroll.canScrollVertically(-1))
        gesture()
        assertNoAction()
        assertTrue(scroll.scrollY < activity.dp(260))
    }

    @Test fun draggingASelectionDoesNotCollapseTheEditor() {
        val editor = EditText(activity).apply {
            setText("A draft being selected and corrected")
            setShowSoftInputOnFocus(false)
        }
        mount(editor)
        editor.requestFocus()
        editor.setSelection(2, 15)
        assertTrue(editor.hasSelection())
        gesture()
        assertNoAction()
    }

    @Test fun prolongedPressBeforeMovementDoesNotClose() {
        mount()
        gesture(hold = ViewConfiguration.getLongPressTimeout() + 100)
        assertNoAction()
    }

    @Test fun cancelledPullDoesNotCommitOrPoisonNextGesture() {
        mount()
        gesture(cancel = true)
        assertNoAction()
        assertEquals(0, clicks)
        gesture()
        assertEquals(1, closes)
        assertEquals(0, clicks)
    }

    @Test fun headerSwipeUpRepositionsAndSwipeDownCloses() {
        mount()
        gesture(y = 32, dy = -92)
        assertEquals(0, closes)
        assertEquals(1, moves)
        gesture(y = 32)
        assertEquals(1, closes)
        assertEquals(1, moves)
        assertEquals(0, clicks)
    }
}
