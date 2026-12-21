package dev.meowback.android

import android.graphics.Bitmap
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import java.io.ByteArrayOutputStream
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ThreadPanelTest {
    private class Offline : Host {
        override val ctx = RuntimeEnvironment.getApplication()
        var collapses = 0
        override fun collapse() { collapses++ }
        override fun expand() {}
        override fun settings() = error("Unexpected settings")
        override fun capture() = error("Unexpected screenshot")
        override fun fill(target: Target, english: String) = error("Unexpected write")
        override fun copy(text: String, collapse: Boolean) = error("Unexpected clipboard access")
    }

    private val host = Offline()
    private val panel = Panel(host)
    private val first = Target("@Alice", "Part one: how this started.")
    private val last = Target("@alice", "Part two: the actual update.", certain = true)
    private val outsider = Target("@bob", "An unrelated reply.", certain = true)
    private val opinion = "等一下，这里前后矛盾😾"

    @After fun dispose() { panel.dispose() }

    private fun visible(v: View = panel): List<TextView> = when {
        v.visibility != View.VISIBLE -> emptyList()
        v is TextView -> listOf(v)
        v is ViewGroup -> (0 until v.childCount).flatMap { visible(v.getChildAt(it)) }
        else -> emptyList()
    }
    private fun input() = visible().filterIsInstance<EditText>()
        .single { it.hint.toString().startsWith("用中文写下观点") }
    private fun has(s: String) = visible().any { it.text.contains(s) }
    private fun buttons(s: String) = visible().filterIsInstance<Button>().filter { it.text.toString() == s }
    private fun tap(s: String) {
        val button = buttons(s).singleOrNull() ?: error("Missing or ambiguous button: $s")
        assertTrue(button.isEnabled && button.performClick())
    }

    @Test fun sameAuthorSkipsOtherPeopleAndAllowsChangingTheReplyTarget() {
        panel.opened(listOf(first, outsider, last))
        tap("连读同作者")
        assertTrue(panel.canInsert(last))
        assertFalse(panel.canInsert(first))
        input().setText(opinion)
        tap("已加上文 · 1 条")
        assertTrue(has(first.text))
        assertFalse(has(outsider.text))
        tap("改为回复这条")
        assertTrue(panel.canInsert(first))
        assertFalse(panel.canInsert(last))
        tap("已加上文 · 1 条")
        assertTrue(has(last.text))
        tap("移除")
        assertFalse(has("已加上文 ·"))
        assertFalse(has(last.text))
        assertEquals(opinion, input().text.toString())
    }

    @Test fun addOneThenReadOverlappingScreensWithoutChangingTheRecipient() {
        panel.opened(listOf(first, last, outsider))
        tap("2 · ${last.cardLabel()}")
        input().setText(opinion)
        tap("加上文")
        tap("加入 · ${first.cardLabel()}")
        assertTrue(panel.canInsert(last))
        panel.stage(last, "Wait a minute.")
        assertTrue(panel.awaitingTap())
        tap("接着读")
        assertEquals(1, host.collapses)
        assertTrue(panel.collecting && panel.shouldInspect())
        assertNull(panel.takePending())
        panel.opened(listOf(last, first.copy(author = "@ALICE"), first))
        assertFalse(panel.collecting)
        assertFalse(has("取消添加"))
        assertTrue(has("已加上文 · 1 条"))
        tap("接着读")
        panel.opened(listOf(first, last, outsider, outsider))
        assertFalse(panel.canInsert(last))
        assertEquals(1, visible().count { it.text.startsWith("加入 · ") })
        tap("加入 · ${outsider.cardLabel()}")
        assertTrue(has("已加上文 · 2 条"))
        assertTrue(panel.canInsert(last))
        assertFalse(panel.canInsert(outsider))
        assertEquals(opinion, input().text.toString())
    }

    @Test fun backingOutBeforeAndAfterReadingOrFindingNothingPreservesTheDraft() {
        panel.opened(listOf(last))
        input().setText(opinion)
        tap("接着读")
        panel.cancelCollection()
        assertFalse(panel.collecting)
        panel.opened(listOf(outsider))
        assertFalse(has(outsider.text))
        tap("接着读")
        panel.onRead(ReadResult(), false)
        assertFalse(panel.collecting)
        assertTrue(panel.canInsert(last))
        tap("接着读")
        panel.opened(listOf(outsider))
        panel.opened(listOf(first))
        assertTrue(has(outsider.text))
        assertFalse(has(first.text))
        tap("取消添加")
        assertTrue(panel.canInsert(last))
        assertFalse(has("已加上文 ·"))
        assertEquals(opinion, input().text.toString())
    }

    @Test fun tooManyFragmentsCanBeReducedWithoutLosingTheExistingSelection() {
        panel.opened(listOf(last))
        tap("接着读")
        val parts = (1..12).map { Target("@alice", "Continuation $it") }
        panel.opened(parts)
        tap("加入同作者")
        tap("接着读")
        panel.opened(listOf(outsider))
        tap("加入 · ${outsider.cardLabel()}")
        assertTrue(has("最多添加 12 条"))
        tap("取消添加")
        tap("已加上文 · 12 条")
        buttons("移除").first().performClick()
        assertTrue(has("已加上文 · 11 条"))
        tap("加上文")
        tap("加入 · ${outsider.cardLabel()}")
        assertTrue(has("已加上文 · 12 条"))
        assertTrue(panel.canInsert(last))
    }

    @Test fun imageDuringPostChangeReplacesOldAuthorContextAndPhotos() {
        panel.opened(listOf(first, last))
        tap("连读同作者")
        input().setText(opinion)
        panel.setImage(photo(33))
        panel.onRead(ReadResult(listOf(outsider, first)), true)
        assertTrue(has("用图换帖"))
        assertFalse(panel.canInsert(last))
        panel.opened(emptyList())
        assertTrue(has("用图换帖"))
        panel.setImage(photo(34))
        assertEquals(1, buttons("移除图片").size)
        assertFalse(has(last.text))
        assertFalse(has("已加上文"))
        assertFalse(panel.canInsert(last))
        assertEquals(opinion, input().text.toString())
    }

    @Test fun failedSwitchCannotSilentlyReuseOldPostAndIsReversible() {
        panel.opened(listOf(last))
        input().setText(opinion)
        panel.onRead(ReadResult(message = "没有正文"), true)
        assertFalse(panel.canInsert(last))
        assertTrue(has("用图换帖"))
        tap("取消换帖，保留原内容")
        assertTrue(panel.canInsert(last))
        assertTrue(has(last.text))
        assertEquals(opinion, input().text.toString())
    }

    private fun photo(width: Int): ByteArray {
        val bitmap = Bitmap.createBitmap(width, 32, Bitmap.Config.ARGB_8888)
        val buffer = ByteArrayOutputStream()
        try { assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, buffer)) }
        finally { bitmap.recycle() }
        return buffer.toByteArray()
    }

    @Test fun picturesAreDeduplicatedAndRemovableWhileReadingAnotherScreen() {
        panel.opened(listOf(last))
        input().setText(opinion)
        val images = (32..36).map { photo(it) }
        panel.setImage(images.first())
        panel.setImage(images.first().copyOf())
        assertEquals(1, buttons("移除图片").size)
        images.drop(1).forEach { panel.setImage(it) }
        assertEquals(4, buttons("移除图片").size)
        assertTrue(has("最多使用 4 张图片"))
        assertFalse(panel.shouldInspect())
        tap("接着读")
        assertTrue(panel.shouldInspect())
        panel.opened(listOf(first))
        tap("加入 · ${first.cardLabel()}")
        buttons("移除图片")[1].performClick()
        assertEquals(3, buttons("移除图片").size)
        panel.setImage(images[1])
        assertEquals(4, buttons("移除图片").size)
        repeat(4) { buttons("移除图片").first().performClick() }
        assertTrue(buttons("移除图片").isEmpty())
        assertTrue(panel.shouldInspect())
        assertTrue(has("已加上文 · 1 条"))
        assertTrue(panel.canInsert(last))
        assertEquals(opinion, input().text.toString())
    }
}
