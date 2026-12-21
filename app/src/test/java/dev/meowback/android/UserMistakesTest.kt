package dev.meowback.android

import android.content.Intent
import android.content.res.Configuration
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.EditText
import android.widget.ImageButton
import android.widget.TextView
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowLooper
import org.robolectric.shadows.ShadowSettings
import org.robolectric.shadows.ShadowWindowManagerImpl
import java.util.concurrent.TimeUnit

/** Common mistakes on the way from the post picker to the one-shot draft confirmation. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
@LooperMode(LooperMode.Mode.PAUSED)
class UserMistakesTest {
    private val post = Target("@dev", "Ships today.", certain = true)
    private val another = Target("@dev", "Ships tomorrow.", certain = true)
    private class HostSpy : Host {
        override val ctx = RuntimeEnvironment.getApplication()
        var expirations = 0
        override fun pendingChanged() { expirations++ }
        override fun collapse() {}
        override fun expand() {}
        override fun settings() = error("Unexpected navigation")
        override fun capture() = error("Unexpected screenshot")
        override fun fill(target: Target, english: String) = error("Unexpected write")
        override fun copy(text: String, collapse: Boolean) = error("Unexpected clipboard access")
    }

    private fun visible(v: View): List<View> {
        if (v.visibility != View.VISIBLE) return emptyList()
        return listOf(v) + if (v is ViewGroup) (0 until v.childCount).flatMap { visible(v.getChildAt(it)) }
            else emptyList()
    }
    private fun Panel.labels() = visible(this).filterIsInstance<TextView>()
    private fun Panel.press(label: String) = labels().first { it.text.toString() == label }.performClick()
    private fun Panel.opinion() = labels().filterIsInstance<EditText>().single { it.hint.toString().contains("用中文写下观点") }
    private fun seconds(n: Long) = ShadowLooper.getShadowMainLooper().idleFor(n, TimeUnit.SECONDS)

    @Test fun delayedTapCannotFillAfterTheMinuteHasElapsed() {
        val host = HostSpy()
        val p = Panel(host)
        p.opened(listOf(post))
        p.stage(post, "The draft.")
        seconds(59)
        assertTrue(p.awaitingTap())
        seconds(1)
        assertFalse(p.awaitingTap())
        assertNull(p.takePending())
        assertEquals(1, host.expirations)
        p.dispose()
    }

    @Test fun correctingTheChoiceRestartsTheMinuteAndOnlyTheLastChoiceCanBeTaken() {
        val host = HostSpy()
        val p = Panel(host)
        p.opened(listOf(post))
        p.stage(post, "Wrong choice")
        seconds(45)
        p.stage(post, "Corrected choice")
        seconds(16)
        assertEquals(post to "Corrected choice", p.takePending())
        assertNull(p.takePending())
        seconds(60)
        assertEquals(0, host.expirations)
        p.dispose()
    }

    @Test fun cancellingAnAmbiguousPostChangeRestoresTheOriginalWithoutLosingMyWords() {
        val p = Panel(HostSpy())
        p.opened(listOf(post))
        p.opinion().setText("等不及了")
        p.onRead(ReadResult(listOf(another, another.copy(author = "@other"))), true)
        p.press("取消换帖，保留原内容")
        assertTrue(p.labels().any { it.text.contains(post.text) })
        assertFalse(p.labels().any { it.text.contains(another.text) })
        assertEquals("等不及了", p.opinion().text.toString())
        p.stage(post, "Can't wait.")
        assertTrue(p.awaitingTap())
        p.dispose()
        assertNull(p.takePending())
    }

    @Test fun manuallyEditingTheRecipientBreaksTheAutomaticTargetLock() {
        val p = Panel(HostSpy())
        p.opened(listOf(post))
        p.press("编辑")
        p.labels().filterIsInstance<EditText>().single { it.text.toString() == post.author }.setText("@another")
        assertFalse(p.shouldInspect())
        p.stage(post, "For the original author")
        assertNull(p.takePending())
        p.opened(listOf(another))
        assertTrue(p.labels().any { it.text.contains("@another") })
        assertFalse(p.labels().any { it.text.contains(another.text) })
        p.dispose()
    }

    @Test fun doubleNewPostCannotDiscardWritingUntilConfirmed() {
        val host = HostSpy()
        val p = Panel(host)
        p.opened(listOf(post))
        p.opinion().setText("上条草稿")
        p.stage(post, "Old draft")
        repeat(2) { p.press("新一条") }
        assertTrue(p.hasDraft())
        assertFalse(p.canInsert(post))
        assertEquals("上条草稿", p.opinion().text.toString())
        assertNull(p.takePending())
        p.press("保留")
        assertTrue(p.canInsert(post))
        p.press("新一条")
        p.press("确认清空")
        assertFalse(p.hasDraft())
        assertNull(p.takePending())
        p.opened(listOf(another))
        assertTrue(p.labels().any { it.text.contains(another.text) })
        assertTrue(p.opinion().text.isEmpty())
        seconds(61)
        assertEquals(0, host.expirations)
        p.dispose()
    }

    @Test fun typingAfterTappingClearDisarmsTheConfirmation() {
        val p = Panel(HostSpy())
        p.opened(listOf(post))
        p.opinion().setText("不小心点错了")
        p.press("清空")
        assertFalse(p.canInsert(post))
        p.opinion().append("，继续写")
        assertFalse(p.labels().any { it.text.toString() == "确认清空" })
        assertEquals("不小心点错了，继续写", p.opinion().text.toString())
        p.press("清空")
        p.press("确认清空")
        assertTrue(p.opinion().text.isEmpty())
        assertTrue(p.labels().any { it.text.contains(post.text) })
        p.dispose()
    }

    @Test fun handoffCannotWriteDuringAnUnresolvedTargetChangeOrAfterDisposal() {
        val p = Panel(HostSpy())
        p.opened(listOf(post))
        assertTrue(p.canInsert(post))
        assertFalse(p.canInsert(another))
        p.onRead(ReadResult(listOf(another, another.copy(author = "@other"))), true)
        assertFalse(p.canInsert(post))
        p.stage(post, "Hold it")
        assertNull(p.takePending())
        p.press("取消换帖，保留原内容")
        assertTrue(p.canInsert(post))
        p.dispose()
        assertFalse(p.canInsert(post))
    }

    @Test fun blankingAnEditedCandidateCannotReplaceTheClipboard() {
        val p = Panel(HostSpy())
        p.demo()
        val draft = p.labels().filterIsInstance<EditText>().first { it.hint.toString() == "英文草稿" }
        draft.setText("    ")
        p.press("复制")
        assertTrue(p.labels().any { it.text.toString() == "英文草稿为空" })
        assertTrue(p.hasDraft())
        p.dispose()
    }

    @Test fun orientationChangeRetainsOneEditorAndExplicitPauseClearsTheDraft() {
        ShadowSettings.setCanDrawOverlays(true)
        val controller = Robolectric.buildService(OverlayService::class.java).create()
        try {
            val service = controller.get()
            service.onStartCommand(Intent(), 0, 1)
            val wm = Shadow.extract<ShadowWindowManagerImpl>(service.ctx.getSystemService(WindowManager::class.java))
            fun panel() = wm.views.flatMap { visible(it) }.filterIsInstance<Panel>().single()
            fun open() = wm.views.single { it is ImageButton }.performClick()
            open()
            panel().opinion().setText("转屏保留")
            service.onConfigurationChanged(Configuration(service.resources.configuration).apply {
                orientation = Configuration.ORIENTATION_LANDSCAPE
            })
            assertEquals("转屏保留", panel().opinion().text.toString())
            service.onStartCommand(Intent("pause"), 0, 2)
            assertTrue(wm.views.isEmpty())
            service.onStartCommand(Intent("resume"), 0, 3)
            open()
            assertTrue(panel().opinion().text.isEmpty())
        } finally {
            controller.destroy()
            ShadowSettings.setCanDrawOverlays(false)
        }
    }
}
