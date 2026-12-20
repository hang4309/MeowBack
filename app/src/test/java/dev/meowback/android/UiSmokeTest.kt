package dev.meowback.android

import android.content.Intent
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import android.widget.EditText
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Exercise the native views without a network connection or an X installation. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class UiSmokeTest {
    private fun walk(view: View): List<View> {
        if (view.visibility != View.VISIBLE) return emptyList()
        return listOf(view) + if (view is ViewGroup) (0 until view.childCount).flatMap {
            walk(view.getChildAt(it))
        } else emptyList()
    }
    private fun android.app.Activity.labels() = walk(window.decorView).filterIsInstance<TextView>()
    @Test fun settingsFirstRunAndManualProfile() {
        val controller = Robolectric.buildActivity(SettingsActivity::class.java).setup()
        val a = controller.get()
        assertTrue(a.labels().any { it.text.toString() == "Continue with ChatGPT" })
        assertTrue(a.labels().any { it.text.toString() == "离线样例" })
        a.labels().first { it.text.toString() == "API 连接" }.performClick()
        a.labels().first { it.text.toString() == "添加连接" }.performClick()
        assertTrue(a.labels().any { it.text.toString() == "保存连接" })
        controller.pause().stop().destroy()
    }
    @Test fun sampleIsLocalAndEditable() {
        val i = Intent("dev.meowback.android.MANUAL").putExtra("sample", true)
        val controller = Robolectric.buildActivity(ShareActivity::class.java, i).setup()
        val a = controller.get()
        assertEquals(3, a.labels().count { it.text.toString() == "复制并关闭" })
        val en = a.labels().filterIsInstance<EditText>().first { it.text.startsWith("Half the quota") }
        en.setText("Half the freedom?")
        assertTrue(a.labels().any { it.text.startsWith("回译对应旧版本") })
        controller.pause().stop().destroy()
    }
    @Test fun linkIsNeverFetched() {
        val i = Intent(Intent.ACTION_SEND).setType("text/plain")
            .putExtra(Intent.EXTRA_TEXT, "https://example.org/post/123")
        val controller = Robolectric.buildActivity(ShareActivity::class.java,i).setup()
        assertTrue(controller.get().labels().any { it.text.contains("这里收到的是链接") })
        controller.pause().stop().destroy()
    }

    @Test fun floatingEditorLifecycle() {
        org.robolectric.shadows.ShadowSettings.setCanDrawOverlays(true)
        val service = Robolectric.buildService(OverlayService::class.java).create()
        try {
            val instance = service.get()
            instance.onStartCommand(Intent(), 0, 1)
            assertTrue(OverlayService.running)
            val windows = org.robolectric.shadow.api.Shadow.extract<org.robolectric.shadows.ShadowWindowManagerImpl>(
                instance.ctx.getSystemService(android.view.WindowManager::class.java))
            val cat = windows.views.single { it is android.widget.ImageButton }
            cat.performClick()
            val panel = windows.views.flatMap { walk(it) }.filterIsInstance<Panel>().single()
            val input = walk(panel).filterIsInstance<EditText>().first { it.hint.toString().contains("中文") }
            input.setText("保留这条草稿")
            instance.collapse()
            windows.views.single { it is android.widget.ImageButton }.performClick()
            assertTrue(windows.views.flatMap { walk(it) }.any { it is EditText && it.text.toString() == "保留这条草稿" })
            instance.onStartCommand(Intent("pause"),0,2)
            assertTrue(windows.views.isEmpty())
        } finally {
            service.destroy()
            org.robolectric.shadows.ShadowSettings.setCanDrawOverlays(false)
        }
        assertFalse(OverlayService.running)
    }
}
