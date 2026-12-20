@file:Suppress("DEPRECATION")

package dev.meowback.android

import android.accessibilityservice.AccessibilityService
import android.app.KeyguardManager
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.Display
import android.view.WindowInsets
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo as Node
import android.view.accessibility.AccessibilityWindowInfo as Win

/**
 * No text-event subscription, scrolling, stored nodes or background snapshots.
 * Calls arrive only from the app's own explicit overlay actions on the main thread.
 */
class ScreenBridge : AccessibilityService() {
    companion object {
        private const val X = "com.twitter.android"
        var current: ScreenBridge? = null
            private set
        var onLeave: (() -> Unit)? = null
        private val rowId = Regex("""(?i)^(?:tweet|tweet_view|tweet_row|tweet_container|timeline_item|post_card|status_row)$""")
        private val skipId = Regex("""(?i)toolbar|bottom_nav|navigation_bar|tab_bar|action_bar|like_count|retweet_count|reply_count|view_count|bookmark_count|tweet_stat|timestamp""")
    }

    private var session = 0L
    private var pendingCapture = false
    override fun onServiceConnected() { current = this }
    override fun onInterrupt() = revoke()
    private fun revoke() {
        session++
        onLeave?.invoke()
    }
    private fun disconnect() {
        if (current === this) {
            current = null
            revoke()
        }
    }
    override fun onUnbind(intent: Intent): Boolean {
        disconnect()
        return super.onUnbind(intent)
    }
    override fun onDestroy() {
        disconnect()
        super.onDestroy()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        // Only the app identity matters here. Never fetch event.source or event.text.
        if (event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val pkg = event.packageName?.toString() ?: return
        if (pkg == X || pkg == packageName || (onLeave == null && !pendingCapture)) return
        val type = runCatching {
            useWindows { ws -> ws.firstOrNull { it.id == event.windowId }?.type }
        }.getOrNull()
        if (type == Win.TYPE_INPUT_METHOD || type == Win.TYPE_ACCESSIBILITY_OVERLAY) return
        if (type == Win.TYPE_APPLICATION || pkg == "com.android.systemui") revoke()
    }

    private fun <T> useWindows(f: (List<Win>) -> T): T {
        val list = windows
        return try { f(list) } finally { list.forEach { it.recycle() } }
    }
    private fun permitted(list: List<Win>): Win? {
        if (current !== this || getSystemService(KeyguardManager::class.java).isKeyguardLocked) return null
        val app = list.singleOrNull { it.type == Win.TYPE_APPLICATION } ?: return null
        if (!app.isFocused && !app.isActive) return null
        if (app.isInPictureInPictureMode) return null
        return app
    }
    private fun <T> withX(f: (Node, Rect) -> T): T? = useWindows { list ->
        val w = permitted(list) ?: return@useWindows null
        val root = w.root ?: return@useWindows null
        try {
            if (root.packageName?.toString() != X || root.windowId != w.id) return@useWindows null
            val area = Rect().also { w.getBoundsInScreen(it) }
            if (area.isEmpty) return@useWindows null
            f(root, area)
        } finally {
            root.recycle()
        }
    }

    /** Fresh bounded traversal. Keep at most one editable node until this call returns. */
    private class Snapshot {
        val parts = mutableListOf<Piece>()
        var count = 0
        var editorCount = 0
        var editor: Node? = null
        var complete = true
        var chars = 0
        private val until = SystemClock.uptimeMillis() + 280
        fun visit(n: Node, screen: Rect, depth: Int = 0, row: Int = 0, quote: Boolean = false) {
            if (++count > 450 || depth > 30 || chars > 28000 || SystemClock.uptimeMillis() >= until) {
                complete = false
                return
            }
            if (n.packageName?.toString() != X) return
            val bounds = Rect().also { n.getBoundsInScreen(it) }
            val visible = n.isVisibleToUser && Rect.intersects(bounds, screen)
            if (n.isEditable || n.isPassword) {
                if (visible) {
                    editorCount++
                    if (editorCount == 1 && !n.isPassword && n.isEditable) editor = Node.obtain(n)
                }
                return
            }
            val id = n.viewIdResourceName.orEmpty().substringAfterLast('/')
            if (skipId.containsMatchIn(id) || n.className?.endsWith("Toolbar") == true) return
            val quoted = quote || id.contains("quote", true)
            val group = if (!quoted && (rowId.matches(id) || n.collectionItemInfo != null)) count else row
            val before = parts.size
            for (i in 0 until n.childCount) {
                if (!complete) break
                val child = n.getChild(i) ?: continue
                try { visit(child, screen, depth + 1, group, quoted) } finally { child.recycle() }
            }
            if (!visible || n.className?.endsWith("Button") == true || n.isCheckable) return
            // Prefer actual leaf labels to merged parent descriptions to suppress duplicates.
            val text = n.text?.toString()?.trim().orEmpty()
            val desc = if (parts.size == before && text.isEmpty()) n.contentDescription?.toString()?.trim().orEmpty() else ""
            val value = text.ifBlank { desc }
            if (value.isNotBlank()) {
                if (value.length > 28000 || chars + value.length > 28000) {
                    complete = false
                    return
                }
                chars += value.length
                parts += Piece(value, bounds.top, bounds.left, group, quoted,
                    desc.isNotEmpty() || value.contains('\n'), !screen.contains(bounds))
            }
        }
    }

    private fun <T> scan(block: (Snapshot, Int) -> T): T? = withX { root, rect ->
        val snapshot = Snapshot()
        try {
            snapshot.visit(root, rect)
            block(snapshot, root.windowId)
        } finally {
            snapshot.editor?.recycle()
        }
    }

    fun targets(): List<Target> = runCatching {
        scan { s, _ -> TweetParser.parse(s.parts, !s.complete || s.editorCount > 0) }.orEmpty()
    }.getOrDefault(emptyList())

    private fun Node.writable(window: Int): Boolean =
        windowId == window && packageName?.toString() == X && isEnabled && isVisibleToUser &&
            isEditable && isFocused && !isPassword && actionList.any { it.id == Node.ACTION_SET_TEXT }

    /**
     * 0 means no write attempted, 1 means verified, 2 means a write was attempted and
     * its result must be checked manually. Do not repeat an unverified write.
     */
    fun fill(target: Target, english: String): Int {
        if (english.isBlank() || english.length > 12000 || english.any { it.isISOControl() }) return 0
        var attempted = false
        return try {
            scan { s, window ->
                val e = s.editor ?: return@scan 0
                if (!e.refresh() || !e.writable(window)) return@scan 0
                val label = listOfNotNull(e.viewIdResourceName, e.hintText, e.contentDescription).joinToString(" ")
                if (!TweetParser.canInsert(target, s.parts, label, s.editorCount, e.text.isNullOrEmpty() || e.isShowingHintText, s.complete))
                    return@scan 0
                // Re-check the foreground window and editor after reading surrounding text.
                if (withX { root, _ -> root.windowId } != window ||
                    !e.refresh() || !e.writable(window) || !(e.text.isNullOrEmpty() || e.isShowingHintText)) return@scan 0
                val args = Bundle().apply { putCharSequence(Node.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, english) }
                attempted = true
                val accepted = e.performAction(Node.ACTION_SET_TEXT, args)
                if (accepted && e.refresh() && e.writable(window) && e.text?.toString() == english) 1 else 2
            } ?: 0
        } catch (_: Exception) { if (attempted) 2 else 0 }
    }

    private data class Frame(val id: Int, val bounds: Rect, val safe: Rect)
    private fun frame(): Frame? = useWindows { list ->
        val app = permitted(list) ?: return@useWindows null
        val root = app.root ?: return@useWindows null
        try {
            if (root.packageName?.toString() != X || root.windowId != app.id) return@useWindows null
        } finally { root.recycle() }
        val bounds = Rect().also { app.getBoundsInScreen(it) }
        val metrics = getSystemService(WindowManager::class.java).currentWindowMetrics
        val safe = Rect(metrics.bounds)
        val inset = metrics.windowInsets.getInsetsIgnoringVisibility(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
        safe.set(safe.left + inset.left, safe.top + inset.top, safe.right - inset.right, safe.bottom - inset.bottom)
        if (!safe.intersect(bounds)) return@useWindows null
        for (other in list) {
            if (other.layer <= app.layer || other.id == app.id) continue
            val area = Rect().also { other.getBoundsInScreen(it) }
            if (!Rect.intersects(safe, area)) continue
            if (other.type == Win.TYPE_INPUT_METHOD) {
                safe.bottom = minOf(safe.bottom, area.top)
            } else if (Build.VERSION.SDK_INT < 34) {
                // Android 11–13 can only take a display screenshot. Refuse overlays.
                return@useWindows null
            }
        }
        if (safe.width() < 80 || safe.height() < 80) null else Frame(app.id, bounds, safe)
    }

    private fun convert(result: ScreenshotResult, expected: Frame, ticket: Long): Bitmap? {
        return result.hardwareBuffer.use { buffer ->
            if (ticket != session || expected != frame()) return@use null
            val hardware = Bitmap.wrapHardwareBuffer(buffer, result.colorSpace) ?: return@use null
            val soft = try { hardware.copy(Bitmap.Config.ARGB_8888, false) } finally { hardware.recycle() }
            if (soft == null) return@use null
            val r = Rect(expected.safe)
            if (Build.VERSION.SDK_INT >= 34) {
                if (expected.bounds.width() != soft.width || expected.bounds.height() != soft.height) {
                    soft.recycle()
                    return@use null
                }
                r.offset(-expected.bounds.left, -expected.bounds.top)
            }
            var cropped: Bitmap? = null
            try {
                if (!Rect(0, 0, soft.width, soft.height).contains(r)) return@use null
                cropped = Bitmap.createBitmap(soft, r.left, r.top, r.width(), r.height())
                val b = cropped
                val dark = (0..15).all { y ->
                    (0..15).all { x ->
                        (b.getPixel(x * (b.width - 1) / 15, y * (b.height - 1) / 15) and 0x00ffffff) == 0
                    }
                }
                if (dark) { b.recycle(); return@use null }
                b
            } finally { if (soft !== cropped) soft.recycle() }
        }
    }

    fun capture(callback: (Bitmap?, String) -> Unit) {
        if (pendingCapture) return callback(null, "上一次截图尚未完成")
        val expected = runCatching { frame() }.getOrNull() ?: return callback(null, "请全屏打开 X，收起键盘和其他浮窗后再圈图，或分享截图。")
        val ticket = session
        pendingCapture = true
        val listener = object : TakeScreenshotCallback {
            override fun onSuccess(screenshot: ScreenshotResult) {
                pendingCapture = false
                val image = runCatching { convert(screenshot, expected, ticket) }.getOrNull()
                callback(image, if (image == null) "画面已变化、受保护或内容为空。请重新选择或分享图片。" else "")
            }
            override fun onFailure(errorCode: Int) {
                pendingCapture = false
                callback(null, when (errorCode) {
                    ERROR_TAKE_SCREENSHOT_INTERVAL_TIME_SHORT -> "截图间隔太短，请稍后再试。"
                    ERROR_TAKE_SCREENSHOT_NO_ACCESSIBILITY_ACCESS -> "识屏权限已失效，可改用系统分享图片。"
                    ERROR_TAKE_SCREENSHOT_SECURE_WINDOW -> "当前窗口受保护，无法截图。"
                    else -> "无法截取 X 窗口，请使用系统分享图片。"
                })
            }
        }
        try {
            if (Build.VERSION.SDK_INT >= 34) takeScreenshotOfWindow(expected.id, mainExecutor, listener)
            else takeScreenshot(Display.DEFAULT_DISPLAY, mainExecutor, listener)
        } catch (_: Exception) {
            pendingCapture = false
            callback(null, "系统拒绝了截图，请检查识屏授权或分享图片。")
        }
    }
}
