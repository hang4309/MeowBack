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

data class ReadResult(
    val targets: List<Target> = emptyList(), val message: String = "", val retryIfEmpty: Boolean = false
)

enum class InsertResult(val message: String) {
    FILLED("已填入 X 草稿，请核对后自行发送"),
    UNVERIFIED("已尝试写入，请检查 X 回复框。不会再写一次"),
    RETRY("回复框还没有焦点。点一下 X 里的空回复框后再试"),
    WINDOW_PENDING("还没识别到 X 窗口。请全屏打开原帖，待页面稳定后再试"),
    OPEN_REPLY("请在 X 打开这条帖子的回复框"),
    UNSAFE("当前不是唯一可写的 X 回复框，请打开原帖的空白回复框"),
    OCCUPIED("回复框里已有内容，喵击不会覆盖草稿"),
    WRONG_TARGET("原帖或回复对象未匹配，请让原帖和回复对象显示在屏幕上"),
    NO_ACCESS("请检查喵击的无障碍权限，并全屏打开 X");

    // Both cases occur before any attempt to write. Never replay ACTION_SET_TEXT.
    internal val mayRecheck: Boolean get() = this == RETRY || this == WINDOW_PENDING

    internal fun nextInspection(attempt: Int, elapsed: Long): Long? {
        if (!mayRecheck || elapsed !in 0..3000) return null
        val delay = when (attempt) {
            0 -> 250L
            1 -> 400L
            2 -> 600L
            3 -> 900L
            else -> return null
        }
        return delay.takeIf { elapsed + it <= 3000 }
    }
}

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
        private val rowId = Regex("""(?i)^(?:tweet|tweet_view|tweet_row|tweet_container|timeline_item|post_card|status_row|tweet_cell|tweet_detail|tweet_item|post_row)$""")
        private val skipId = Regex("""(?i)toolbar|bottom_nav|navigation_bar|tab_bar|action_bar|like_count|retweet_count|reply_count|view_count|bookmark_count|tweet_stats?(?:$|_)|timestamp|tweet_actions|composer_controls|bottom_bar|navigation_rail|tab_layout|tweet_footer|tweet_metrics|tweet_action_bar|verified_badge|profile_image|profile_avatar""")
        private val bodyId = Regex("""(?i)^(?:tweet_text|tweet_body|tweet_content_text|post_text|status_text|tweet_text_view|tweet_detail_text|tweet_text_content|tweet_text_container|post_body|tweet_text_block|tweet_text_layout|longform_text|article_body)$""")
        private val mediaId = Regex("""(?i)^(?:(?:tweet|post|status|inline|attachment)_)?(?:photo|image|media|gallery|video_thumbnail)(?:_view|_image|_photo|_container|_thumbnail|_preview|_alt_text)?$""")
        private val decorativeId = Regex("""(?i)avatar|profile|toolbar|badge|action|verified|icon|button|logo|sticker_picker""")
        private fun editorLabel(n: Node): String = listOfNotNull(
            n.viewIdResourceName?.substringAfterLast('/'), n.hintText, n.contentDescription,
            if (n.isShowingHintText) n.text else null
        ).joinToString(" ")
    }

    private var session = 0L
    private var pendingCapture = false
    override fun onServiceConnected() {
        current = this
        LinkStatus.changed()
    }
    override fun onInterrupt() = revoke()
    private fun revoke() {
        session++
        onLeave?.invoke()
    }
    private fun disconnect() {
        if (current === this) {
            current = null
            LinkStatus.changed()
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
    private fun permitted(list: List<Win>, allowSheet: Boolean = false): Win? {
        if (current !== this || getSystemService(KeyguardManager::class.java).isKeyguardLocked) return null
        val apps = list.filter { it.type == Win.TYPE_APPLICATION }
        val app = apps.singleOrNull() ?: run {
            // A separate, focused reply sheet can sit above the same X activity. Never read
            // the underlying tree, combine windows, or permit a second app or split screen.
            if (!allowSheet || apps.size != 2) return null
            val sheet = apps.singleOrNull { it.isFocused } ?: return null
            val behind = apps.single { it.id != sheet.id }
            if (behind.isInPictureInPictureMode || behind.layer >= sheet.layer) return null
            val outer = Rect().also { behind.getBoundsInScreen(it) }
            val inner = Rect().also { sheet.getBoundsInScreen(it) }
            if (inner.isEmpty || !outer.contains(inner)) return null
            val base = behind.root ?: return null
            try {
                if (base.packageName?.toString() != X || base.windowId != behind.id) return null
            } finally { base.recycle() }
            sheet
        }
        if (!app.isFocused && !app.isActive) return null
        if (app.isInPictureInPictureMode) return null
        return app
    }
    private fun <T> withX(f: (Node, Rect) -> T): T? = useWindows { list ->
        val w = permitted(list, allowSheet = true) ?: return@useWindows null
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
    internal class Snapshot(
        private val forRead: Boolean = false,
        private val fieldsOnly: Boolean = false
    ) {
        val parts = mutableListOf<Piece>()
        var count = 0
        var editorCount = 0
        var privateField = false
        var editor: Node? = null
        var complete = true
        var chars = 0
        var truncated = false
        private var editorsSeen = 0
        private val maxChars = if (forRead) 75_000 else 28_000
        private val maxNodes = if (forRead) 900 else 450
        private val maxDepth = if (forRead) 44 else 30
        private val until = SystemClock.uptimeMillis() + if (forRead) 460 else 280

        private fun append(piece: Piece) {
            val remaining = minOf(maxChars - chars, 30_000)
            val text = clippedText(piece.value, remaining.coerceAtLeast(0))
            val cut = text.length < piece.value.length
            if (cut) truncated = true
            if (text.isEmpty()) return
            chars += text.length
            parts += piece.copy(value = text, clipped = piece.clipped || cut)
        }

        // Text spans may each be an accessibility node. Preserve repeated emoji,
        // links and mentions as literal body text, including lines resembling UI.
        private fun joinSpans(spans: List<Piece>): String = buildString {
            var previous: Piece? = null
            for (span in spans.sortedWith(compareBy<Piece>({ it.top }, { it.left }))) {
                val last = previous
                if (last != null) {
                    if (span.top - last.top > 5) append('\n')
                    else if (last.value.last().isLetterOrDigit() || span.value.first().isLetterOrDigit() ||
                        span.value.startsWith('@') || span.value.startsWith('#')) append(' ')
                }
                append(span.value)
                previous = span
            }
        }

        fun visit(n: Node, screen: Rect, depth: Int = 0, row: Int = 0, quote: Boolean = false,
                  inBody: Boolean = false, ignoreLabels: Boolean = false) {
            if (++count > maxNodes || depth > maxDepth || SystemClock.uptimeMillis() >= until) {
                complete = false
                return
            }
            if (n.packageName?.toString() != X) return
            val bounds = Rect().also { n.getBoundsInScreen(it) }
            val visible = n.isVisibleToUser && Rect.intersects(bounds, screen)
            if (n.isEditable || n.isPassword) {
                // A merged parent label can include its editor. Never use it even
                // when the editor itself is outside the visible rectangle.
                editorsSeen++
                if (visible) {
                    editorCount++
                    if (n.isPassword || TweetParser.forbiddenEditor(editorLabel(n))) privateField = true
                    else if (!forRead && !fieldsOnly && editorCount == 1 && n.isEditable) editor = Node.obtain(n)
                }
                return
            }
            val id = n.viewIdResourceName.orEmpty().substringAfterLast('/')
            val rowNode = rowId.matches(id) || n.collectionItemInfo != null
            // Skip off-screen timeline rows on text reads only. Never prune a
            // subtree during the write check or a capture privacy check.
            if (forRead && !fieldsOnly && rowNode && !visible && !bounds.isEmpty &&
                !Rect.intersects(bounds, screen)) return
            val skip = fieldsOnly || ignoreLabels || skipId.containsMatchIn(id) || n.className?.endsWith("Toolbar") == true
            val quoted = quote || id.contains("quote", true)
            val group = if (!quoted && !inBody && row == 0 && rowNode) count else row
            val container = bodyId.matches(id)
            val body = inBody || container
            val before = parts.size
            val editorsBefore = editorsSeen
            val oldChars = chars
            for (i in 0 until n.childCount) {
                if (!complete || (fieldsOnly && privateField)) break
                val child = n.getChild(i) ?: continue
                try { visit(child, screen, depth + 1, group, quoted, body, skip) } finally { child.recycle() }
            }
            if (skip || !visible || n.isCheckable || editorsSeen != editorsBefore || !complete) return
            if (parts.size != before && !container) return
            val text = n.text?.toString()?.trim().orEmpty()
            val desc = n.contentDescription?.toString()?.trim().orEmpty()
            val media = !body && desc.isNotEmpty() && !decorativeId.containsMatchIn(id) &&
                (mediaId.matches(id) || (group != 0 && n.className?.endsWith("ImageView") == true))
            val fromDescription = text.isEmpty() || media ||
                (container && desc.length > text.length && desc.contains(text))
            var value = if (fromDescription) desc else text
            var clipped = !screen.contains(bounds)
            if (parts.size > before) {
                val spans = parts.subList(before, parts.size)
                if (spans.any { it.quoted != quoted || it.media || it.group != group }) return
                // Only a known post-body container may replace its own link nodes.
                // A missing or shorter generic label must not erase the spans.
                val joined = joinSpans(spans)
                if (value.isBlank() || (joined.length > value.length && spans.any { !value.contains(it.value) })) {
                    value = joined
                    clipped = clipped || spans.any { it.clipped }
                }
                spans.clear()
                chars = oldChars
            }
            if (value.isBlank()) return
            if (n.className?.endsWith("Button") == true && !value.contains('@') && !body && !media) return
            append(Piece(value, bounds.top, bounds.left, group, quoted, fromDescription && !body && !media,
                clipped, body || media, media = media))
        }
    }

    private fun <T> scan(forRead: Boolean = false, block: (Snapshot, Int) -> T): T? = withX { root, rect ->
        val snapshot = Snapshot(forRead)
        try {
            snapshot.visit(root, rect)
            block(snapshot, root.windowId)
        } finally {
            snapshot.editor?.recycle()
        }
    }

    fun inspect(): ReadResult = runCatching {
        scan(forRead = true) { s, _ ->
            if (s.privateField) return@scan ReadResult(message = "已跳过搜索、私信或密码输入界面。请打开要回复的帖子")
            val targets = TweetParser.parse(s.parts, !s.complete || s.truncated || s.editorCount > 1)
            val message = when {
                targets.isEmpty() -> "没读到正文。可以点「看图」，或展开帖子后再读"
                !s.complete || s.truncated -> "页面内容较多，请核对要回复的片段"
                targets.size > 1 -> "选一条要回复的帖子"
                !targets.first().certain -> "请核对当前可见的帖子"
                else -> ""
            }
            ReadResult(targets, message, retryIfEmpty = targets.isEmpty())
        } ?: ReadResult(message = "请全屏打开 X 的帖子或回复框，再读取当前帖", retryIfEmpty = true)
    }.getOrElse { ReadResult(message = "X 画面正在变化，请稍后重新读取", retryIfEmpty = true) }

    private fun Node.writable(window: Int): Boolean =
        windowId == window && packageName?.toString() == X && isEnabled && isVisibleToUser &&
            isEditable && isFocused && !isPassword && actionList.any { it.id == Node.ACTION_SET_TEXT }

    /** No node survives this call. Once ACTION_SET_TEXT is attempted, callers must not retry. */
    fun insert(target: Target, english: String): InsertResult {
        if (target.partial || target.media) return InsertResult.WRONG_TARGET
        if (english.isBlank() || english.length > 12000 || english.any { it.isISOControl() && it != '\n' }) return InsertResult.UNSAFE
        var attempted = false
        return try {
            scan { s, window ->
                if (!s.complete || s.truncated || s.privateField || s.editorCount > 1) return@scan InsertResult.UNSAFE
                val e = s.editor ?: return@scan if (TweetParser.stillVisible(target, s.parts))
                    InsertResult.OPEN_REPLY else InsertResult.WRONG_TARGET
                if (!e.refresh()) return@scan InsertResult.RETRY
                val label = editorLabel(e)
                if (!TweetParser.isReplyEditor(label)) return@scan InsertResult.UNSAFE
                if (!(e.text.isNullOrEmpty() || e.isShowingHintText)) return@scan InsertResult.OCCUPIED
                if (!TweetParser.canInsert(target, s.parts, label, s.editorCount, true, s.complete))
                    return@scan InsertResult.WRONG_TARGET
                if (!e.isFocused) return@scan InsertResult.RETRY
                if (!e.writable(window)) return@scan InsertResult.UNSAFE
                // The overlay and the IME can hand off focus while the bounded traversal runs.
                if (withX { root, _ -> root.windowId } != window ||
                    !e.refresh() || !e.writable(window)) return@scan InsertResult.RETRY
                if (label != editorLabel(e)) return@scan InsertResult.UNSAFE
                if (!(e.text.isNullOrEmpty() || e.isShowingHintText)) return@scan InsertResult.OCCUPIED
                val args = Bundle().apply { putCharSequence(Node.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, english) }
                attempted = true
                val accepted = e.performAction(Node.ACTION_SET_TEXT, args)
                if (accepted && e.refresh() && e.writable(window) && e.text?.toString() == english)
                    InsertResult.FILLED else InsertResult.UNVERIFIED
            } ?: if (current === this) InsertResult.WINDOW_PENDING else InsertResult.NO_ACCESS
        } catch (_: Exception) { if (attempted) InsertResult.UNVERIFIED else InsertResult.NO_ACCESS }
    }

    private data class Frame(val id: Int, val bounds: Rect, val safe: Rect)
    private fun frame(): Frame? = useWindows { list ->
        val app = permitted(list) ?: return@useWindows null
        val bounds = Rect().also { app.getBoundsInScreen(it) }
        val root = app.root ?: return@useWindows null
        try {
            if (root.packageName?.toString() != X || root.windowId != app.id) return@useWindows null
            // Check before capture and again before exposing the resulting frame.
            // Do not collect post or editor text in a screenshot privacy check.
            val fields = Snapshot(forRead = true, fieldsOnly = true)
            fields.visit(root, bounds)
            if (fields.privateField || !fields.complete) return@useWindows null
        } finally { root.recycle() }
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
        val expected = runCatching { frame() }.getOrNull() ?: return callback(null, "请全屏打开 X 帖子并收起键盘。搜索、私信、密码框或无法核对的页面不支持圈图。")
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
