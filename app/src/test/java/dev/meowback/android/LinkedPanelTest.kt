package dev.meowback.android

import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.TextView
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class LinkedPanelTest {
    private val first = Target("@alpha", "The new price is here.", certain = true)
    private val next = Target("@second", "The new deadline is here.", certain = true)
    private class Offline : Host {
        override val ctx = RuntimeEnvironment.getApplication()
        override fun collapse() {}
        override fun expand() {}
        override fun settings() {}
        override fun capture() = error("Unexpected screenshot")
        override fun fill(target: Target, english: String) = error("Unexpected write")
        override fun copy(text: String, collapse: Boolean) = error("Unexpected clipboard access")
    }

    private fun visible(view: View): List<TextView> = when {
        view.visibility != View.VISIBLE -> emptyList()
        view is TextView -> listOf(view)
        view is ViewGroup -> (0 until view.childCount).flatMap { visible(view.getChildAt(it)) }
        else -> emptyList()
    }
    private fun Panel.opinion() = visible(this).filterIsInstance<EditText>()
        .single { it.hint.toString().startsWith("用中文写下观点") }
    private fun Panel.has(s: String) = visible(this).any { it.text.contains(s) }

    @Test fun followsTheScreenUntilIStartWriting() {
        val p = Panel(Offline())
        p.opened(listOf(first))
        assertTrue(p.has(first.text))
        p.opened(listOf(next))
        assertFalse(p.has(first.text))
        assertTrue(p.has(next.text))
        p.opinion().setText("涨得真快")
        p.opened(listOf(first))
        assertTrue(p.has(next.text))
        assertTrue(p.has("换帖"))
        p.onRead(ReadResult(listOf(first)), true)
        assertTrue(p.has(first.text))
        assertEquals("涨得真快", p.opinion().text.toString())
        p.dispose()
    }
    @Test fun selectingOneOfSeveralDoesNotExposeOtherPosts() {
        val p = Panel(Offline())
        p.opened(listOf(first, next))
        assertTrue(p.has(first.text) && p.has(next.text))
        visible(p).first { it.text.contains(next.text) }.performClick()
        assertTrue(p.has(next.text))
        assertFalse(p.has(first.text))
        p.dispose()
    }
    @Test fun oneTapConfirmationExpiresOnEditOrLeaveAndCannotRepeat() {
        val p = Panel(Offline())
        p.opened(listOf(first))
        p.stage(first, "Nearly double!")
        assertTrue(p.awaitingTap())
        assertEquals(first to "Nearly double!", p.takePending())
        assertNull(p.takePending())
        p.stage(first, "Again")
        p.opinion().setText("改一下")
        assertNull(p.takePending())
        p.stage(first, "Another")
        p.revokePending()
        assertNull(p.takePending())
        p.stage(next, "Wrong target")
        assertNull(p.takePending())
        p.dispose()
    }
    @Test fun standaloneInputIsNeverReplacedOrReadAsPost() {
        val p = Panel(Offline())
        visible(p).first { it.text.toString() == "只翻译我的话" }.performClick()
        p.opinion().setText("今晚很冷")
        assertFalse(p.shouldInspect())
        p.opened(listOf(first))
        assertFalse(p.has(first.text))
        assertEquals("今晚很冷", p.opinion().text.toString())
        p.dispose()
    }
}
