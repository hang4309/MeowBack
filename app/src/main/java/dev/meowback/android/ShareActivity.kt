package dev.meowback.android

import android.app.Activity
import android.content.*
import android.net.Uri
import android.os.*
import android.view.*
import android.widget.FrameLayout
import kotlin.concurrent.thread

/** Preserve selected whitespace, but never retain the calling Intent, its spans or the source draft. */
internal class SelectionResult(original: String) {
    private val prefix = original.takeWhile { it.isWhitespace() }
    private val suffix = original.takeLastWhile { it.isWhitespace() }

    fun forCandidate(text: String): Intent? {
        if (text.isBlank() || text.length > 12000) return null
        val replacement: CharSequence = prefix + text.trim() + suffix
        return Intent().putExtra(Intent.EXTRA_PROCESS_TEXT, replacement)
    }
}

/** No automatic network calls. Sender-controlled data only reaches an editable preview. */
class ShareActivity : Activity(), Host {
    override val ctx: Context get() = this
    private lateinit var root: FrameLayout
    private lateinit var editor: Panel
    private var crop: CropView? = null
    private var ended = false
    private var selection: SelectionResult? = null
    override val canReplaceSelection: Boolean get() = selection != null && !ended
    private val timer = Handler(Looper.getMainLooper())
    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            when (i.action) {
                Intent.ACTION_SCREEN_OFF -> collapse()
                UPDATE_ACTION -> editor.changed()
            }
        }
    }
    private fun touch() {
        timer.removeCallbacksAndMessages(null)
        timer.postDelayed({ collapse() }, IDLE_MS)
    }
    override fun onUserInteraction() { super.onUserInteraction(); touch() }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        window.setDecorFitsSystemWindows(false)
        root = FrameLayout(this)
        root.setOnApplyWindowInsetsListener { v, i ->
            val a = i.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.ime() or WindowInsets.Type.displayCutout())
            v.setPadding(a.left,a.top,a.right,a.bottom)
            i
        }
        setContentView(root)
        editor = Panel(this)
        root.addView(editor)
        listen(receiver)
        touch()
        if (Build.VERSION.SDK_INT >= 33)
            onBackInvokedDispatcher.registerOnBackInvokedCallback(android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT) { back() }
        editor.opened(emptyList())
        val origin = intent
        setIntent(Intent())
        if (state != null) {
            // Never return a different draft after the OS has discarded the original selection.
            if (origin.action == Intent.ACTION_PROCESS_TEXT) collapse()
            return
        }
        if (origin.action == Intent.ACTION_PROCESS_TEXT) {
            openSelection(origin)
            return
        }
        runCatching {
            when {
                origin.action == "dev.meowback.android.MANUAL" -> {
                    if (origin.getBooleanExtra("sample", false)) editor.demo()
                }
                origin.action != Intent.ACTION_SEND -> collapse()
                origin.type == "text/plain" -> {
                    val value = origin.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString().orEmpty()
                    if (value.isBlank() || value.length > 30000) hint("请分享简短的正文，或手动粘贴")
                    else editor.setText(value)
                }
                origin.type?.startsWith("image/") == true -> {
                    @Suppress("DEPRECATION")
                    val uri = origin.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)
                    if (uri?.scheme != "content" || origin.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION == 0)
                        hint("没有图片读取授权，请从相册重新分享")
                    else loadImage(requireNotNull(uri))
                }
                else -> hint("支持分享纯文本或图片")
            }
        }.onFailure { hint("分享内容无效，请重新分享或手动粘贴") }
    }

    private fun openSelection(origin: Intent) {
        val selected = runCatching {
            require(origin.type == "text/plain")
            val text = origin.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)?.toString().orEmpty()
            require(text.isNotBlank() && text.length <= 6000)
            text to origin.getBooleanExtra(Intent.EXTRA_PROCESS_TEXT_READONLY, true)
        }.getOrNull()
        if (selected == null) {
            hint("请选择 1 至 6000 个字符的纯文本")
            collapse()
            return
        }
        val (text, readOnly) = selected
        if (readOnly) {
            editor.setText(text)
        } else {
            if (callingPackage != null) selection = SelectionResult(text)
            else hint("当前应用没有请求返回选中的文字，无法直接替换")
            editor.setSelectionDraft(text.trim())
        }
    }

    override fun replaceSelection(text: String) {
        if (!canReplaceSelection || isFinishing || isDestroyed) return
        val result = selection?.forCandidate(text) ?: run {
            hint("请选择有效的英文草稿")
            return
        }
        // Only Android delivers the plain result to the activity that requested it.
        setResult(RESULT_OK, result)
        collapse()
    }

    private fun loadImage(uri: Uri) {
        val loading = label("正在本机加载图片…").apply { gravity = Gravity.CENTER }
        editor.visibility = View.GONE
        root.addView(loading)
        thread(name="image-share") {
            val result = runCatching { ImageInput.load(this,uri) }
            runOnUiThread {
                if (ended || isFinishing) { result.getOrNull()?.recycle(); return@runOnUiThread }
                root.removeView(loading)
                result.onSuccess { image ->
                    crop = CropView(this,image) { bytes ->
                        crop?.let(root::removeView)
                        crop = null
                        editor.visibility = View.VISIBLE
                        if (bytes != null) editor.setImage(bytes)
                    }.also(root::addView)
                }.onFailure {
                    editor.visibility = View.VISIBLE
                    hint(if (it is IllegalArgumentException) it.message ?: "图片无效" else "无法读取图片，请重新分享不超过 12 MiB 的图片")
                }
            }
        }
    }
    private fun back() { crop?.cancel() ?: collapse() }
    // API 33+ uses OnBackInvokedDispatcher, registered in onCreate. This is for API 30–32.
    @android.annotation.SuppressLint("GestureBackNavigation")
    @Deprecated("Compatibility with Android 11 and 12")
    override fun onBackPressed() = back()
    override fun collapse() {
        if (ended) return
        ended = true
        selection = null
        editor.dispose()
        finish()
    }
    override fun expand() {}
    override fun settings() { startActivity(Intent(this, SettingsActivity::class.java)) }
    override fun capture() { hint("请从系统相册分享截图") }
    override fun fill(target:Target, english:String) = copy(english, true)
    override fun copy(text:String, collapse:Boolean) {
        if (copyDraft(text) && collapse) collapse()
    }
    override fun onDestroy() {
        timer.removeCallbacksAndMessages(null)
        unregisterReceiver(receiver)
        selection = null
        if (!ended) editor.dispose()
        ended = true
        super.onDestroy()
    }
}
