package dev.meowback.android

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.*
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.nio.ByteBuffer
import kotlin.concurrent.thread
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Data is read only once. File sizes reported by the sending provider aren't trusted. */
internal object ImageLimits {
    const val MAX_INPUT = 12 * 1024 * 1024
    const val MAX_OUTPUT = 3 * 1024 * 1024
    fun read(input: InputStream): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(16384)
        while (true) {
            if (Thread.currentThread().isInterrupted) throw InterruptedException()
            val n = input.read(buf)
            if (n < 0) break
            require(n > 0 && out.size() + n <= MAX_INPUT) { "图片超过 12 MiB，请先裁小再分享" }
            out.write(buf, 0, n)
        }
        require(out.size() > 0) { "收到了空图片，请重新分享" }
        return out.toByteArray()
    }

    fun fit(width: Int, height: Int, longest: Int = 1600): Pair<Int, Int> {
        require(width in 1..32768 && height in 1..32768 && width.toLong() * height <= 120_000_000L) {
            "图片尺寸异常，请先裁小再分享"
        }
        val scale = min(1.0, longest.toDouble() / max(width, height))
        return max(1, (width * scale).roundToInt()) to max(1, (height * scale).roundToInt())
    }
}

object ImageInput {
    private class BadImage(message: String) : IllegalArgumentException(message)

    fun load(c: Context, uri: Uri): Bitmap {
        try {
            if (uri.scheme != "content" || uri.authority.isNullOrBlank() ||
                c.checkUriPermission(uri, Process.myPid(), Process.myUid(),
                    Intent.FLAG_GRANT_READ_URI_PERMISSION) != PackageManager.PERMISSION_GRANTED
            ) throw BadImage("没有图片读取授权，请从相册重新分享")
            val resolver = c.contentResolver
            if (resolver.getType(uri)?.startsWith("image/", true) != true)
                throw BadImage("仅支持图片，请尝试分享截图")
            val bytes = resolver.openInputStream(uri)?.use {
                try { ImageLimits.read(it) } catch (_: IllegalArgumentException) {
                    throw BadImage("图片为空或超过 12 MiB，请裁小后重新分享")
                }
            } ?: throw BadImage("无法打开图片，请重新分享")
            return try {
                ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(bytes))) { decoder, info, _ ->
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    decoder.setTargetColorSpace(ColorSpace.get(ColorSpace.Named.SRGB))
                    val (w, h) = ImageLimits.fit(info.size.width, info.size.height, 2560)
                    decoder.setTargetSize(w, h)
                }
            } finally { bytes.fill(0) }
        } catch (e: BadImage) {
            throw e
        } catch (_: SecurityException) {
            throw BadImage("图片授权已失效，请从相册重新分享")
        } catch (_: Exception) {
            throw BadImage("图片无法解码或授权已失效，请换一张较小的截图")
        } catch (_: OutOfMemoryError) {
            throw BadImage("内存不足，请先裁小图片")
        }
    }
}

/** Source and crop coordinates are always in pixels. A preview contains only selected pixels.
 *  A separate opaque rendering, without EXIF or color layers from the source, goes to JPEG. */
class CropView(
    private val c: Context,
    private val source: Bitmap,
    wholeFrame: Boolean = false,
    private val done: (ByteArray?) -> Unit
) : FrameLayout(c) {
    private val colors = Palette(c)
    private val guide = c.label("", 14, true)
    private val pad = c.dp(10)
    private var preview: Bitmap? = null
    private var selection: Rect? = null
    private var fullPreview = false
    private val masks = mutableListOf<Rect>()
    private var busy = false
    private var closed = false
    private val main = Handler(Looper.getMainLooper())
    private val board = Board()
    private val cancelButton = c.btn("取消") { cancel() }
    private val secondary = c.btn("重选") {
        if (busy || closed) return@btn
        if (masks.isNotEmpty()) masks.removeAt(masks.lastIndex)
        else if (preview != null) {
            preview?.recycle()
            preview = null
            // A full-frame selection would intercept every drag as an attempt to move it.
            if (fullPreview) selection = null
            fullPreview = false
        } else selection = null
        refresh()
    }
    private val confirm = c.btn("预览", true) {
        if (busy || closed) return@btn
        try {
            if (preview == null) {
                if (preparePreview(selection ?: return@btn, false)) refresh()
            } else encode()
        } catch (_: OutOfMemoryError) {
            busy = false
            refresh()
            c.hint("内存不足，请缩小选区")
        } catch (_: Exception) {
            busy = false
            refresh()
            c.hint("处理图片失败，请缩小选区重试")
        }
    }

    /** Use the same bounded, opaque rendering for whole-frame and manual selection. */
    private fun preparePreview(area: Rect, full: Boolean): Boolean {
        var buffer: Bitmap? = null
        try {
            val (w, h) = ImageLimits.fit(area.width(), area.height())
            val cropped = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            buffer = cropped
            val canvas = Canvas(cropped)
            canvas.drawColor(Color.WHITE)
            // Nearest-neighbour sampling avoids interpolation with pixels outside the selection.
            canvas.drawBitmap(source, area, Rect(0, 0, w, h), Paint(0))
            preview = cropped
            selection = area
            fullPreview = full
            return true
        } catch (_: OutOfMemoryError) {
            c.hint("内存不足，请拖动选择较小的范围")
        } catch (_: Exception) {
            c.hint("无法预览，请拖动选择较小的范围")
        } finally {
            if (buffer !== preview) buffer?.recycle()
        }
        return false
    }

    init {
        setBackgroundColor(colors.bg)
        val layout = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
        }
        addView(layout, LayoutParams(-1, -1))
        guide.gravity = Gravity.CENTER
        guide.setPadding(0, 0, 0, pad)
        layout.addView(guide, LinearLayout.LayoutParams(-1, -2))
        layout.addView(board, LinearLayout.LayoutParams(-1, 0, 1f))
        val bar = LinearLayout(c).apply { setPadding(0, pad, 0, 0) }
        for (button in listOf(cancelButton, secondary, confirm)) {
            bar.addView(button, LinearLayout.LayoutParams(0, -2, 1f).apply {
                if (button === secondary) setMargins(pad / 2, 0, pad / 2, 0)
            })
        }
        layout.addView(bar, LinearLayout.LayoutParams(-1, -2))
        if (wholeFrame) preparePreview(Rect(0, 0, source.width, source.height), true)
        refresh()
    }

    private fun refresh() {
        val editing = preview != null
        guide.text = when {
            busy -> "正在本地处理图片…"
            fullPreview -> "整图预览 · 拖动涂黑隐私，点生成时才上传"
            editing -> "预览 · 拖动涂黑隐私信息，点生成时才上传"
            selection != null -> "可拖动边角微调，框内拖动移位"
            else -> "圈图 · 在图片上拖动，框出要回复的内容"
        }
        board.contentDescription = when {
            fullPreview -> "整图预览，可拖动涂黑"
            editing -> "裁剪预览，可拖动涂黑"
            else -> "原始图片，可拖动选择范围"
        }
        secondary.text = when {
            masks.isNotEmpty() -> "撤销"
            fullPreview -> "重选"
            editing -> "返回"
            else -> "重选"
        }
        secondary.isEnabled = selection != null && !busy
        confirm.isEnabled = selection != null && !busy
        confirm.alpha = if (confirm.isEnabled) 1f else .48f
        confirm.text = when {
            fullPreview -> "使用整图"
            editing -> "使用选区"
            else -> "预览"
        }
        board.reset()
    }

    private fun encode() {
        val input = preview ?: return
        val result = input.copy(Bitmap.Config.ARGB_8888, true)
        val solid = Paint(0).apply { color = Color.BLACK }
        val dst = Canvas(result)
        masks.forEach { dst.drawRect(it, solid) }
        busy = true
        refresh()
        thread(name = "MeowBack-JPEG") {
            val bytes = try {
                val stream = ByteArrayOutputStream()
                if (result.compress(Bitmap.CompressFormat.JPEG, 91, stream) &&
                    stream.size() in 1..ImageLimits.MAX_OUTPUT) stream.toByteArray() else null
            } catch (_: Exception) { null }
              catch (_: OutOfMemoryError) { null }
              finally { result.recycle() }
            main.post {
                if (closed) {
                    bytes?.fill(0)
                } else if (bytes == null) {
                    busy = false
                    refresh()
                    c.hint("编码失败或超过 3 MiB，请返回缩小选区")
                } else {
                    release()
                    done(bytes)
                }
            }
        }
    }

    fun cancel() {
        if (closed) return
        release()
        done(null)
    }

    private fun release() {
        if (closed) return
        closed = true
        masks.clear()
        selection = null
        preview?.recycle()
        preview = null
        source.recycle()
    }

    override fun onDetachedFromWindow() {
        release()
        super.onDetachedFromWindow()
    }

    private inner class Board : View(c) {
        private val visible = RectF()
        private val imagePaint = Paint(Paint.FILTER_BITMAP_FLAG)
        private val black = Paint(0).apply { color = Color.BLACK }
        private val border = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(103, 247, 212)
            style = Paint.Style.STROKE
            strokeWidth = c.dp(2).toFloat()
        }
        private var origin: Rect? = null
        private var moving: Rect? = null
        private var downX = 0f
        private var downY = 0f
        private var edgeX = 0
        private var edgeY = 0
        private var scale = 1f
        private var dragging = false

        fun reset() {
            dragging = false
            moving = null
            origin = null
            visible.setEmpty()
            invalidate()
        }

        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
            super.onSizeChanged(w, h, oldw, oldh)
            // Keep committed redactions in image coordinates. Abandon any partial gesture.
            reset()
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            if (closed) return
            val img = preview ?: source
            if (img.isRecycled || width < 1 || height < 1) return
            scale = min(width.toFloat() / img.width, height.toFloat() / img.height)
            val dx = (width - img.width * scale) / 2
            val dy = (height - img.height * scale) / 2
            visible.set(dx, dy, width - dx, height - dy)
            canvas.drawColor(0xff1a2428.toInt())
            canvas.drawBitmap(img, null, visible, imagePaint)
            canvas.save()
            canvas.translate(dx, dy)
            canvas.scale(scale, scale)
            if (preview == null) {
                val r = moving ?: selection
                if (r != null) {
                    canvas.save()
                    canvas.clipOutRect(r)
                    canvas.drawColor(0x99000000.toInt())
                    canvas.restore()
                    border.strokeWidth = c.dp(2) / scale
                    canvas.drawRect(r, border)
                    val radius = c.dp(4) / scale
                    for (x in listOf(r.left, r.right)) for (y in listOf(r.top, r.bottom))
                        canvas.drawCircle(x.toFloat(), y.toFloat(), radius, border)
                }
            } else {
                masks.forEach { canvas.drawRect(it, black) }
                moving?.let { canvas.drawRect(it, black) }
            }
            canvas.restore()
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            if (busy || closed || visible.isEmpty) return false
            val img = preview ?: source
            val x = ((event.x - visible.left) / scale).coerceIn(0f, img.width.toFloat())
            val y = ((event.y - visible.top) / scale).coerceIn(0f, img.height.toFloat())
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    val hit = c.dp(18) / scale
                    if (!visible.contains(event.x, event.y)) return false
                    dragging = true
                    downX = x
                    downY = y
                    edgeX = 0
                    edgeY = 0
                    origin = selection?.takeIf {
                        preview == null && x in (it.left - hit)..(it.right + hit) &&
                            y in (it.top - hit)..(it.bottom + hit)
                    }?.also { r ->
                        fun edge(v: Float, a: Int, b: Int): Int = when {
                            min(abs(v - a), abs(v - b)) > min(hit, (b - a) / 3f) -> 0
                            abs(v - a) < abs(v - b) -> -1
                            else -> 1
                        }
                        edgeX = edge(x, r.left, r.right)
                        edgeY = edge(y, r.top, r.bottom)
                    }
                }
                MotionEvent.ACTION_MOVE, MotionEvent.ACTION_UP -> {
                    if (!dragging) return true
                    val r = origin
                    val area = when {
                        r == null -> Rect(min(x, downX).toInt(), min(y, downY).toInt(),
                            ceil(max(x, downX)).toInt(), ceil(max(y, downY)).toInt())
                        edgeX == 0 && edgeY == 0 -> Rect(r).apply {
                            offset((x - downX).roundToInt().coerceIn(-r.left, img.width - r.right),
                                (y - downY).roundToInt().coerceIn(-r.top, img.height - r.bottom))
                        }
                        else -> Rect(r).apply {
                            if (edgeX == -1) left = x.toInt()
                            if (edgeX == 1) right = x.toInt()
                            if (edgeY == -1) top = y.toInt()
                            if (edgeY == 1) bottom = y.toInt()
                            sort()
                        }
                    }
                    moving = area
                    if (event.actionMasked == MotionEvent.ACTION_UP) {
                        if (preview == null) {
                            if (area.width() >= 8 && area.height() >= 8) selection = area
                            else c.hint("请拖动选择更大的范围")
                        } else if (!area.isEmpty) {
                            // Pad outward slightly to cover border pixels at any zoom.
                            area.inset(-2, -2)
                            if (area.intersect(0, 0, img.width, img.height)) masks.add(area)
                        }
                        refresh()
                        performClick()
                    }
                    invalidate()
                }
                MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_POINTER_DOWN -> reset()
            }
            return true
        }

        override fun performClick(): Boolean {
            super.performClick()
            return true
        }
    }
}
