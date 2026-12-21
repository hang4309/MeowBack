package dev.meowback.android

import android.content.Context
import android.content.Intent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.EditText
import android.widget.ImageButton
import android.widget.TextView
import org.json.JSONArray
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowLooper
import org.robolectric.shadows.ShadowSettings
import org.robolectric.shadows.ShadowWindowManagerImpl
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
@LooperMode(LooperMode.Mode.PAUSED)
class InterruptionTest {
    private val post = Target("@sample", "The forecast changed.", certain = true)
    private val main get() = ShadowLooper.getShadowMainLooper()
    private fun visible(v: View): List<View> {
        if (v.visibility != View.VISIBLE) return emptyList()
        return listOf(v) + if (v is ViewGroup) (0 until v.childCount).flatMap { visible(v.getChildAt(it)) }
            else emptyList()
    }
    private fun Panel.labels() = visible(this).filterIsInstance<TextView>()
    private fun Panel.opinion() = labels().filterIsInstance<EditText>().single { it.hint.toString().contains("用中文写下观点") }
    private fun ShadowWindowManagerImpl.openPanel(): Panel {
        views.single { it is ImageButton }.performClick()
        return views.flatMap { visible(it) }.filterIsInstance<Panel>().single()
    }

    private fun overlay(check: (OverlayService, ShadowWindowManagerImpl, Panel) -> Unit) {
        ShadowSettings.setCanDrawOverlays(true)
        val controller = Robolectric.buildService(OverlayService::class.java).create()
        val service = controller.get()
        val prefs = service.getSharedPreferences("connections", Context.MODE_PRIVATE)
        try {
            // Only metadata, with no credential and no live provider.
            val profiles = listOf("one", "two").map {
                Profile(id = it, name = it, model = it, base = "https://example.invalid/v1").metadata()
            }
            prefs.edit().clear().putString("profiles", JSONArray(profiles).toString()).putString("text", "one").apply()
            service.onStartCommand(Intent(), 0, 1)
            val wm = Shadow.extract<ShadowWindowManagerImpl>(service.ctx.getSystemService(WindowManager::class.java))
            val p = wm.openPanel()
            p.opened(listOf(post))
            assertTrue(p.canInsert(post))
            check(service, wm, p)
        } finally {
            controller.destroy()
            prefs.edit().clear().apply()
            ShadowSettings.setCanDrawOverlays(false)
        }
    }

    @Test fun permissionRevokedWhileSettingsIsAlreadyForegroundUpdatesImmediately() {
        ShadowSettings.setCanDrawOverlays(true)
        val activity = Robolectric.buildActivity(SettingsActivity::class.java).setup()
        val controller = Robolectric.buildService(OverlayService::class.java).create()
        fun shows(title: String) = visible(activity.get().window.decorView)
            .filterIsInstance<TextView>().any { it.text.toString() == title }
        try {
            assertTrue(shows("开启悬浮球"))
            controller.get().onStartCommand(Intent(), 0, 1)
            assertTrue(shows("关闭悬浮球"))
        } finally {
            ShadowSettings.setCanDrawOverlays(false)
            controller.destroy()
        }
        try {
            assertTrue(shows("允许悬浮显示"))
            assertFalse(shows("关闭悬浮球"))
        } finally {
            activity.pause().stop().destroy()
        }
    }

    @Test fun screenOffRevokesPendingAndUnlockDoesNotResurrectTheDraft() = overlay { s, wm, p ->
        p.opinion().setText("临时观点")
        p.stage(post, "Not sent.")
        s.collapse()
        assertTrue(p.awaitingTap())
        s.sendBroadcast(Intent(Intent.ACTION_SCREEN_OFF).setPackage(s.packageName))
        main.idle()
        assertTrue(wm.views.isEmpty())
        assertFalse(p.canInsert(post))
        assertNull(p.takePending())
        main.idleFor(1, TimeUnit.SECONDS)
        assertTrue(wm.views.isEmpty())
        s.sendBroadcast(Intent(Intent.ACTION_USER_PRESENT).setPackage(s.packageName))
        main.idle()
        val fresh = wm.openPanel()
        assertNotSame(p, fresh)
        assertFalse(fresh.hasDraft())
    }

    @Test fun tenMinutesOfInactivityDiscardsTheHiddenEditor() = overlay { s, wm, p ->
        p.opinion().setText("不要恢复这条")
        s.collapse()
        main.idleFor(599, TimeUnit.SECONDS)
        assertTrue(p.canInsert(post))
        main.idleFor(1, TimeUnit.SECONDS)
        assertFalse(p.canInsert(post))
        val fresh = wm.openPanel()
        assertNotSame(p, fresh)
        assertTrue(fresh.opinion().text.isEmpty())
    }

    @Test fun profileSwitchBlocksDelayedInsertionEvenBeforeTheBroadcast() = overlay { s, _, p ->
        p.stage(post, "It changed.")
        assertTrue(p.awaitingTap())
        // Simulate the instant after updating the preference, before UPDATE_ACTION is delivered.
        s.getSharedPreferences("connections", Context.MODE_PRIVATE).edit().putString("text", "two").apply()
        assertEquals("two", Profiles.active(s, false)?.id)
        assertFalse(p.canInsert(post))
        assertFalse(p.awaitingTap())
        assertNull(p.takePending())
    }

    @Test fun invalidOpinionsStayEditableWithoutEnteringRequestState() = overlay { s, _, p ->
        val input = p.opinion()
        for ((text, reason) in listOf("   " to "先输入你的观点", "文".repeat(6001) to "6000")) {
            input.setText(text)
            p.labels().single { it.text.toString() == "生成 3 条" }.performClick()
            assertTrue(p.labels().any { it.text.contains(reason) })
            assertEquals(text, input.text.toString())
            assertFalse(p.labels().any { it.text.toString() == "取消" })
            assertTrue(p.canInsert(post))
        }
        input.setText("改成短句")
        assertEquals("改成短句", input.text.toString())
        assertFalse(p.labels().any { it.text.contains("缩短到") })
        assertTrue(s.getSharedPreferences("totals", Context.MODE_PRIVATE).all.isEmpty())
    }

    @Test fun pausingDuringReadHandoffPreventsALateSheetReappearing() = overlay { s, wm, p ->
        p.opinion().setText("暂停时清除")
        s.readPost()
        s.onStartCommand(Intent("pause"), 0, 2)
        main.idleFor(1, TimeUnit.SECONDS)
        assertTrue(wm.views.isEmpty())
        assertFalse(p.canInsert(post))
    }
}
