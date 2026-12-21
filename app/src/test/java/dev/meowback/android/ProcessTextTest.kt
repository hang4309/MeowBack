package dev.meowback.android

import android.app.Activity
import android.content.Intent
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.TextView
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowActivity

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ProcessTextTest {
    private fun request(text: String) = Intent(Intent.ACTION_PROCESS_TEXT)
        .setType("text/plain").putExtra(Intent.EXTRA_PROCESS_TEXT, text)

    private fun fromEditor(input: Intent) = Robolectric.buildActivity(ShareActivity::class.java, input)
        .apply { Shadow.extract<ShadowActivity>(get()).setCallingPackage("example.editor") }
        .setup()

    private fun visible(view: View): List<TextView> {
        if (view.visibility != View.VISIBLE) return emptyList()
        return when (view) {
            is TextView -> listOf(view)
            is ViewGroup -> (0 until view.childCount).flatMap { visible(view.getChildAt(it)) }
            else -> emptyList()
        }
    }

    @Test fun editableSelectionIsLoadedAsMyOwnWordsAndCancelReturnsNothing() {
        val input = request(" 这是我的观点😸 ").putExtra(Intent.EXTRA_PROCESS_TEXT_READONLY, false)
        val controller = fromEditor(input)
        val a = controller.get()
        assertTrue(a.canReplaceSelection)
        assertTrue(visible(a.window.decorView).filterIsInstance<EditText>().any { it.text.toString() == "这是我的观点😸" })
        assertFalse(a.intent.hasExtra(Intent.EXTRA_PROCESS_TEXT))
        a.collapse()
        assertFalse(a.canReplaceSelection)
        a.replaceSelection("Stale")
        val shadow = Shadow.extract<ShadowActivity>(a)
        assertEquals(Activity.RESULT_CANCELED, shadow.resultCode)
        assertNull(shadow.resultIntent)
        controller.pause().stop().destroy()
    }

    @Test fun explicitReplacementReturnsExactlyOneResultToAnEditableCaller() {
        val input = request(" 原句 ").putExtra(Intent.EXTRA_PROCESS_TEXT_READONLY, false)
        val controller = fromEditor(input)
        val a = controller.get()
        assertTrue(a.canReplaceSelection)
        a.replaceSelection("My choice")
        a.replaceSelection("Ignored")
        assertTrue(a.isFinishing)
        val shadow = Shadow.extract<ShadowActivity>(a)
        assertEquals(Activity.RESULT_OK, shadow.resultCode)
        assertEquals(" My choice ", requireNotNull(shadow.resultIntent).getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT))
        controller.pause().stop().destroy()
    }

    @Test fun readOnlyAndMissingFlagTreatTextAsThePostAndNeverReturnAnEdit() {
        listOf(request("Visible post"), request("Visible post").putExtra(Intent.EXTRA_PROCESS_TEXT_READONLY, true)).forEach { input ->
            val controller = fromEditor(input)
            val a = controller.get()
            assertFalse(a.canReplaceSelection)
            assertTrue(visible(a.window.decorView).any { it !is EditText && it.text.contains("Visible post") })
            a.replaceSelection("Ignored")
            assertFalse(a.isFinishing)
            controller.pause().stop().destroy()
        }
    }

    @Test fun malformedInputDoesNotReadShareExtrasOrOpenAnEmptyEditor() {
        listOf(request(" "), request("x".repeat(6001)), request("ignored").setType("image/png"),
            Intent(Intent.ACTION_PROCESS_TEXT).setType("text/plain").putExtra(Intent.EXTRA_TEXT, "not selected")
        ).forEach { input ->
            val controller = Robolectric.buildActivity(ShareActivity::class.java, input).create()
            val a = controller.get()
            assertTrue(a.isFinishing)
            assertFalse(a.canReplaceSelection)
            assertNull(Shadow.extract<ShadowActivity>(a).resultIntent)
            controller.destroy()
        }
    }

    @Test fun onlyPlainReplacementTextWithOriginalSpacingGoesBackToTheCaller() {
        val selected = SelectionResult("  原文  \n")
        assertNull(selected.forCandidate("  "))
        assertNull(selected.forCandidate("a".repeat(12001)))
        val result = requireNotNull(selected.forCandidate(" New version 😼 "))
        assertEquals("  New version 😼  \n", result.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT))
        assertEquals(setOf(Intent.EXTRA_PROCESS_TEXT), result.extras!!.keySet())
        assertEquals(0, result.flags)
        assertNull(result.data)
        assertNull(result.clipData)
    }
}
