package dev.meowback.android

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class CropPreviewTest {
    private fun frame() = Bitmap.createBitmap(160, 160, Bitmap.Config.ARGB_8888)
    private fun tree(v: View): List<View> = listOf(v) +
        if (v is ViewGroup) (0 until v.childCount).flatMap { tree(v.getChildAt(it)) } else emptyList()
    private fun CropView.button(name: String) = tree(this).filterIsInstance<Button>()
        .single { it.text.toString() == name }
    private fun CropView.board() = tree(this).single { it.contentDescription?.contains("可拖动") == true }

    private fun View.render(w: Int, h: Int) {
        layout(0, 0, w, h)
        val surface = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        try { draw(Canvas(surface)) } finally { surface.recycle() }
    }
    private fun View.drag() {
        for ((action, xy) in listOf(MotionEvent.ACTION_DOWN to 40f, MotionEvent.ACTION_UP to 100f)) {
            val e = MotionEvent.obtain(0L, 1L, action, xy, xy, 0)
            try { assertTrue(onTouchEvent(e)) } finally { e.recycle() }
        }
    }

    @Test fun immediatePreviewDoesNotCommitUntilTheUserChooses() {
        val replies = mutableListOf<ByteArray?>()
        val original = frame()
        val view = CropView(RuntimeEnvironment.getApplication(), original, wholeFrame = true) { replies.add(it) }
        assertTrue(view.button("使用整图").isEnabled)
        assertTrue(view.button("重选").isEnabled)
        assertTrue(replies.isEmpty())
        view.button("取消").performClick()
        view.cancel()
        view.button("使用整图").performClick()
        assertEquals(1, replies.size)
        assertNull(replies.single())
        assertTrue(original.isRecycled)
    }

    @Test fun switchingToManualCropNeedsAFreshSelection() {
        val view = CropView(RuntimeEnvironment.getApplication(), frame(), wholeFrame = true) {
            fail("Changing a selection must not send image bytes")
        }
        view.button("重选").performClick()
        assertFalse(view.button("预览").isEnabled)
        view.board().apply { render(160, 160); drag() }
        assertTrue(view.button("预览").isEnabled)
        view.button("预览").performClick()
        assertTrue(view.button("使用选区").isEnabled)
        view.button("返回").performClick()
        assertTrue(view.button("预览").isEnabled)
    }

    @Test fun wholeImageCanBeMaskedImmediatelyAndUndoSurvivesResizing() {
        val view = CropView(RuntimeEnvironment.getApplication(), frame(), wholeFrame = true) {
            fail("Redaction must remain local until confirmed")
        }
        view.board().apply { render(160, 160); drag(); render(240, 160) }
        assertTrue(view.button("撤销").isEnabled)
        view.button("撤销").performClick()
        assertTrue(view.button("重选").isEnabled)
        assertTrue(view.button("使用整图").isEnabled)
    }

    @Test fun sharedImageStillStartsUnselected() {
        val view = CropView(RuntimeEnvironment.getApplication(), frame()) { fail("No automatic submission") }
        assertFalse(view.button("预览").isEnabled)
        assertFalse(view.button("重选").isEnabled)
    }
}
