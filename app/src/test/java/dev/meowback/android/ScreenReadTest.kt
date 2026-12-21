@file:Suppress("DEPRECATION")

package dev.meowback.android

import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo as Node
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowAccessibilityNodeInfo

/** Exercise traversal itself with synthetic accessibility nodes on Android 16. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
@LooperMode(LooperMode.Mode.PAUSED)
class ScreenReadTest {
    private val screen = Rect(0, 0, 1080, 2400)

    private fun node(id: String = "", label: String = "", top: Int = 100, left: Int = 0) =
        Node.obtain().apply {
            packageName = "com.twitter.android"
            className = "android.widget.TextView"
            if (id.isNotBlank()) viewIdResourceName = "com.twitter.android:id/$id"
            if (label.isNotEmpty()) text = label
            isVisibleToUser = true
            setBoundsInScreen(Rect(left, top, 1060, top + 48))
        }

    private fun Node.with(vararg children: Node): Node = apply {
        val shadow = Shadow.extract<ShadowAccessibilityNodeInfo>(this)
        children.forEach { shadow.addChild(it) }
    }

    private fun scan(root: Node, privacy: Boolean = false): ScreenBridge.Snapshot =
        ScreenBridge.Snapshot(forRead = true, fieldsOnly = privacy).apply { visit(root, screen) }

    @Test fun authoritativeBodyOwnsItsLinksAndNonAsciiSpans() {
        val full = "😹😹😹 Thanks @bravo for sharing this #Launch\n42 views"
        val body = node("tweet_text").apply { contentDescription = full }
            .with(node(label = "@bravo"), node(label = "#Launch", left = 80))
        val root = node("tweet_row").with(node(label = "@alpha", top = 10), body)
        val result = scan(root)
        assertEquals(listOf("@alpha", full), result.parts.map { it.value })
        val target = TweetParser.parse(result.parts).single()
        assertEquals("@alpha", target.author)
        assertEquals(full, target.text)
        assertTrue(result.complete)
    }

    @Test fun bodyWithoutParentTextKeepsMentionCountersAndRepeatedEmoji() {
        val spans = node("tweet_body").with(
            node(label = "Thanks"), node(label = "@bravo", left = 140),
            node(label = "😾", top = 170), node(label = "😾", top = 170, left = 90),
            node(label = "42 views", top = 250))
        val result = scan(node("tweet_row").with(node(label = "@alpha", top = 10), spans))
        assertEquals("Thanks @bravo\n😾😾\n42 views", TweetParser.parse(result.parts).single().text)
    }

    @Test fun oversizedPostKeepsAUnicodeSafePrefixAndFollowingRow() {
        val value = "x".repeat(29_999) + "😹" + "more"
        val result = scan(node().with(node("tweet_text", value), node("tweet_text", "Next", top = 170)))
        assertTrue(result.truncated)
        assertEquals(29_999, result.parts.first().value.length)
        assertTrue(result.parts.first().clipped)
        assertEquals("Next", result.parts.last().value)
        assertTrue(result.complete)
    }

    @Test fun totalPageLimitIsIndependentFromThePerBodyLimit() {
        val root = node().with(*Array(4) { node("tweet_text", "Z".repeat(25_000), 100 + it * 100) })
        val result = scan(root)
        assertEquals(75_000, result.parts.sumOf { it.value.length })
        assertTrue(result.truncated)
        val write = ScreenBridge.Snapshot()
        write.visit(root, screen)
        assertTrue(write.truncated)
    }

    @Test fun rejectPrivateFieldsEvenBehindAParentBodyOrSkippedToolbar() {
        val secret = node(label = "not for the model").apply { isPassword = true }
        val root = node("tweet_text", "merged private content").with(node("toolbar").with(secret))
        val result = scan(root)
        assertTrue(result.privateField)
        assertTrue(result.parts.isEmpty())
        val privacy = scan(root, true)
        assertTrue(privacy.privateField)
        assertNull(privacy.editor)
        assertTrue(privacy.parts.isEmpty())
    }

    @Test fun ordinaryDraftDoesNotBecomeThePostThroughItsParent() {
        val editor = node("reply_text", "irrelevant draft").apply { isEditable = true }
        val root = node("tweet_text").apply { contentDescription = "irrelevant draft" }.with(editor)
        val result = scan(root)
        assertEquals(1, result.editorCount)
        assertFalse(result.privateField)
        assertNull(result.editor)
        assertTrue(result.parts.isEmpty())
    }

    @Test fun imageDescriptionIsMaterialOnlyAndCannotAuthorizeInsertion() {
        val image = node("tweet_photo").apply {
            className = "android.widget.ImageView"
            contentDescription = "A chart from @alpha #Launch"
        }
        val root = node("tweet_row").with(node(label = "@alpha", top = 10), image)
        val result = scan(root)
        val target = TweetParser.parse(result.parts).single()
        assertTrue(target.media)
        assertFalse(target.certain)
        assertTrue(target.text.contains("A chart"))
        assertFalse(TweetParser.canInsert(target, result.parts + Piece("Replying to @alpha", 220),
            "Post your reply", 1, true, true))
        assertTrue(scan(root, true).parts.isEmpty())
    }
}
