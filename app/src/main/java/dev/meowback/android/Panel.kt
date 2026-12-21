package dev.meowback.android

import android.app.Activity
import android.content.ClipboardManager
import android.content.Context
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.Editable
import android.text.InputType
import android.text.TextUtils
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.widget.*
import org.json.JSONObject
import java.net.URI
import java.util.Locale

/** Shared editor. All screen material and drafts only live in this view and its current call. */
class Panel(val host: Host) : FrameLayout(host.ctx) {
    private val c = host.ctx
    private val app = c.applicationContext
    private val palette = Palette(c)
    private val prefs = c.getSharedPreferences("editor", Context.MODE_PRIVATE)
    private val main = Handler(Looper.getMainLooper())
    private val state = EditorState()
    private val share = c is Activity
    private val match = ViewGroup.LayoutParams.MATCH_PARENT
    private val wrap = ViewGroup.LayoutParams.WRAP_CONTENT
    private var disposed = false
    private var filling = false
    private var localDemo = false
    private var standalone = false
    private var source = "手动"
    private var image: ByteArray? = null
    private var lock: Target? = null
    private var api: Api? = null
    private var stale = false
    private var pendingUntil = 0L
    private var prepared: Pair<Target, String>? = null
    private var waitingForTarget = false
    private var needsKeyboard = false
    private var lastProfile: Profile? = null
    private var hasResults = false
    private val toneLabels = linkedMapOf("natural" to "自然", "dry" to "冷幽默", "sarcastic" to "阴阳怪气", "blunt" to "直接开骂", "custom" to "自定义")
    private var tone = prefs.getString("tone", "natural") ?: "natural"
    private var british = prefs.getBoolean("british", false)
    private fun Int.d() = c.dp(this)
    private fun View.pad(x: Int, y: Int) = setPadding(x.d(), y.d(), x.d(), y.d())
    private fun column() = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
    private fun row() = LinearLayout(c).apply { gravity = Gravity.CENTER_VERTICAL }
    private fun card() = column().apply { background = c.box(palette.card); pad(12, 10) }
    private fun LinearLayout.put(v: View, top: Int = 0) {
        addView(v, LinearLayout.LayoutParams(match, wrap).apply { topMargin = top.d() })
    }
    private fun LinearLayout.cell(v: View, weight: Float = 0f, gap: Int = 6) {
        addView(v, LinearLayout.LayoutParams(if (weight > 0) 0 else wrap, wrap, weight).apply {
            marginStart = if (childCount > 0) gap.d() else 0
        })
    }
    private fun strip(content: LinearLayout) = HorizontalScrollView(c).apply {
        isHorizontalScrollBarEnabled = false
        addView(content)
    }
    private fun action(title: String, on: Boolean = false, click: () -> Unit): Button =
        c.btn(title, on, click).apply {
            minWidth = 0
            minimumWidth = 0
            textSize = 14f
            pad(12, 5)
        }
    private fun View.show(yes: Boolean) { visibility = if (yes) VISIBLE else GONE }
    private fun TextView.watch(fn: () -> Unit) {
        addTextChangedListener(object : TextWatcher {
            override fun afterTextChanged(s: Editable?) { if (!filling && !disposed) fn() }
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
        })
    }
    private fun field(title: String, n: Int = 1) = c.field(title, n).apply {
        isSaveEnabled = false
        importantForAutofill = IMPORTANT_FOR_AUTOFILL_NO
        imeOptions = imeOptions or android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
    }
    private fun EditText.value() = text.toString().trim()
    private val body = column()
    private val scroll = ScrollView(c)
    private val badge = c.label("", 14, true)
    private val notice = c.label("", 13, true, palette.warn)
    private val destination = c.label("", 12, false, palette.muted)
    private val submit = action("生成 3 条", true) { generate() }
    private val cancel = action("取消") { abort(); message("已取消，已产生的用量可能计费") }
    private val discard = row()
    private val discardLabel = c.label("", 14, true, palette.warn)
    private var discardAll = false
    private val contextCard = card()
    private val preview = c.label("", 15, true)
    private val contextInputs = column()
    private val candidates = column()
    private val read = action("读 X 原帖", true) {
        if (ScreenBridge.current == null) host.linkSettings() else host.readPost()
    }
    private val manual = action("只翻译我的话") { choose(null, "独立表达", true) }
    private val author = field("回复对象 · @用户名")
    private val original = field("输入或粘贴原帖正文", 6)
    private val quotation = field("被引用内容（可选）", 4)
    private val parents = listOf(field("上文 1（可选）", 3), field("上文 2（可选）", 3))
    private val extra = column()
    private val photo = column()
    private val intent = field("用中文写下观点，或用输入法听写", 5)
    private val tones = row()
    private val options = card()
    private val presets = row()
    private val styleTitle = field("给这套风格起个名字")
    private val style = field("个人偏好、禁用词、表情习惯与风格示例", 5)
    private val limit = field("目标码点数")
    private val modelList = column()
    private val replies = column()
    private val version = c.label("旧结果 · 上下文或设置已变，请重新生成", 13, true, palette.warn)
    private val formatHint = c.label("", 13, false, palette.muted)

    init {
        isSaveFromParentEnabled = false
        importantForAutofill = IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
        background = c.box(palette.bg, 24)
        clipToOutline = true
        val root = column()
        addView(root, LayoutParams(match, match))
        val top = row().apply { pad(12, 5) }
        top.cell(ImageView(c).apply {
            setImageDrawable(c.cat()); adjustViewBounds = true; maxWidth = 28.d(); maxHeight = 28.d()
            minimumWidth = 24.d(); minimumHeight = 24.d()
            contentDescription = "喵击"
        })
        badge.maxLines = 2
        badge.ellipsize = TextUtils.TruncateAt.END
        badge.setOnClickListener { chooseModel() }
        top.cell(badge, 1f)
        top.cell(action("新一条") { askToClear(true) })
        if (!share) top.cell(action("缩放") { host.expand() })
        top.cell(action(if (share) "关闭" else "收起") { host.collapse() })
        root.put(top)
        scroll.isFillViewport = true
        body.pad(12, 0)
        scroll.addView(body, FrameLayout.LayoutParams(match, wrap))
        root.addView(scroll, LinearLayout.LayoutParams(match, 0, 1f))
        body.put(modelList); modelList.show(false)
        body.put(contextCard)
        preview.maxLines = 2
        preview.ellipsize = TextUtils.TruncateAt.END
        preview.setOnClickListener { contextInputs.show(contextInputs.visibility != VISIBLE) }
        contextCard.put(preview)
        contextCard.put(candidates)
        contextCard.put(photo)
        val sourceTools = row()
        if (!share) sourceTools.cell(read)
        sourceTools.cell(action("编辑") {
            if (standalone) choose(null, "手动")
            contextInputs.show(contextInputs.visibility != VISIBLE)
        })
        sourceTools.cell(manual)
        sourceTools.cell(action("粘贴原帖") { paste() })
        if (!share) sourceTools.cell(action("圈图") {
            if (ScreenBridge.current == null) message("请在设置中启用识屏，或从相册分享截图")
            else { abort(); host.capture() }
        })
        contextCard.put(strip(sourceTools), 6)
        contextCard.put(contextInputs)
        contextInputs.put(author, 8)
        contextInputs.put(original, 6)
        contextInputs.put(quotation, 6)
        contextInputs.put(action("更多上文 · 最多两段") { extra.show(extra.visibility != VISIBLE) }, 6)
        parents.forEach { extra.put(it, 6) }
        contextInputs.put(extra)
        extra.show(false); contextInputs.show(false)
        (listOf(author, original, quotation) + parents).forEach { f ->
            f.watch {
                lock = null
                if (standalone) standalone = false
                source = if (image == null) "手动" else "图文"
                edited()
                updateSummary()
            }
        }
        val promptHead = row()
        promptHead.cell(c.label("我的观点", 16, true), 1f)
        promptHead.cell(action("清空") { askToClear(false) })
        promptHead.cell(action("风格设置") { options.show(options.visibility != VISIBLE) })
        body.put(promptHead, 6)
        body.put(intent, 4)
        intent.watch { edited() }
        body.put(strip(tones), 8)
        drawTones()
        configureOptions()
        body.put(options, 6)
        options.show(false)
        body.put(formatHint, 6); formatHint.show(false)
        body.put(version, 8); version.show(false)
        body.put(replies, 6)
        notice.accessibilityLiveRegion = ACCESSIBILITY_LIVE_REGION_POLITE
        notice.maxLines = 3
        notice.pad(14, 3)
        root.put(notice); notice.show(false)
        discard.pad(12, 3)
        discard.cell(discardLabel, 1f)
        discard.cell(action("保留", true) { discard.show(false) })
        discard.cell(action("确认清空") {
            if (discard.visibility == VISIBLE) {
                discard.show(false)
                if (discardAll) clearRound() else intent.setText("")
            }
        })
        root.put(discard)
        discard.show(false)
        val bottom = row().apply { pad(12, 7) }
        destination.setOnClickListener { chooseModel() }
        destination.maxLines = 3
        bottom.cell(destination, 1f)
        bottom.cell(cancel); cancel.show(false)
        bottom.cell(submit)
        root.put(bottom)
        updateSummary()
    }

    private fun clearRound() {
        reset()
        if (!share) host.collapse()
    }

    private fun askToClear(all: Boolean) {
        if (disposed) return
        if (all && !hasDraft()) { clearRound(); return }
        if (!all && intent.length() == 0) return
        revokePending()
        discardAll = all
        discardLabel.text = if (all) "清空本轮？" else "清空观点？"
        discard.show(true)
    }

    private fun message(s: String) {
        notice.text = s
        notice.show(s.isNotBlank())
    }

    private fun drawTones() {
        tones.removeAllViews()
        toneLabels.forEach { (k, v) ->
            tones.cell(action(v, tone == k) {
                tone = k
                prefs.edit().putString("tone", tone).apply()
                edited()
                drawTones()
                if (k == "custom") options.show(true)
            })
        }
    }

    private fun configureOptions() {
        options.put(c.label("写作偏好", 16, true))
        val dialect = row()
        val us = action("美式英语") { british = false; changedDialect() }
        val gb = action("英式英语") { british = true; changedDialect() }
        dialect.cell(us, 1f); dialect.cell(gb, 1f)
        options.put(dialect, 8)
        options.put(c.label("目标长度按 Unicode 码点提示，X 计数可能不同", 13, false, palette.muted), 6)
        limit.inputType = InputType.TYPE_CLASS_NUMBER
        limit.setText(prefs.getInt("limit", 240).toString())
        options.put(limit, 5)
        limit.watch {
            limit.value().toIntOrNull()?.takeIf { it in 1..10000 }?.let { prefs.edit().putInt("limit", it).apply() }
            edited()
        }
        options.put(strip(presets), 6)
        options.put(styleTitle, 6)
        style.setText(prefs.getString("style", ""))
        options.put(style, 6)
        style.watch { edited() }
        val edit = row()
        edit.cell(action("保存风格") {
            val title = styleTitle.value()
            if (title.isEmpty()) message("先填写风格名称")
            else {
                val list = styles()
                list.put(title, style.value())
                prefs.edit().putString("styles", list.toString()).putString("style", style.value()).apply()
                drawStyles()
                message("已在本机保存，同名风格会更新")
            }
        })
        edit.cell(action("删除") {
            val list = styles()
            if (!list.has(styleTitle.value())) message("请先选一个已保存的风格")
            else {
                list.remove(styleTitle.value())
                prefs.edit().putString("styles", list.toString()).remove("style").apply()
                styleTitle.setText(""); style.setText("")
                drawStyles()
                message("已删除")
            }
        })
        edit.cell(action("恢复默认") {
            styleTitle.setText(""); style.setText(""); limit.setText("240")
            tone = "natural"; british = false
            prefs.edit().putString("tone", tone).remove("style").apply()
            drawTones(); changedDialect()
        })
        options.put(strip(edit), 8)
        options.put(c.label("偏好内容随生成请求发送。仅点击保存时才持久保存自定义内容。", 12, false, palette.muted), 6)
        options.tag = dialect
        drawStyles()
        drawDialect()
    }
    private fun styles() = JSONObject(prefs.getString("styles", "{}") ?: "{}")
    private fun drawStyles() {
        val list = styles()
        presets.removeAllViews()
        list.keys().forEach { k ->
            presets.cell(action(k) {
                styleTitle.setText(k)
                style.setText(list.optString(k))
            })
        }
    }
    private fun drawDialect() {
        val dialect = options.tag as LinearLayout
        (dialect.getChildAt(0) as Button).text = if (british) "美式英语" else "✓ 美式英语"
        (dialect.getChildAt(1) as Button).text = if (british) "✓ 英式英语" else "英式英语"
    }
    private fun changedDialect() {
        prefs.edit().putBoolean("british", british).apply()
        drawDialect(); edited()
    }
    private fun profile() = Profiles.active(c, image != null)
    private fun chooseModel() {
        if (modelList.visibility == VISIBLE) { modelList.show(false); return }
        modelList.removeAllViews()
        modelList.put(c.label("切换本次使用的连接", 15, true))
        Profiles.all(c).filter { image == null || it.vision }.forEach { p ->
            modelList.put(action("${p.name} · ${p.model}", profile()?.id == p.id) {
                Profiles.select(c, p.id, image != null)
                modelList.show(false)
                changed()
            }, 5)
        }
        modelList.put(action("管理连接与密钥") { host.settings() }, 5)
        modelList.show(true)
        scroll.smoothScrollTo(0, 0)
    }
    private fun updateSummary() {
        val p = profile()
        lastProfile = p
        val who = author.value().ifBlank { "原帖" }
        val quoteTag = if (quotation.value().isBlank()) "" else " · 含引用"
        preview.text = when {
            standalone -> "独立表达 · 只翻译我的话"
            original.value().isNotEmpty() -> "$who$quoteTag   ${original.value()}"
            image != null -> "已选裁剪图 · 生成时发送"
            candidates.childCount > 0 -> "选择要回复的帖子 · 仅含可见部分"
            !share && ScreenBridge.current == null -> "开启 X 联动，点猫就能读取当前帖子"
            !share -> "打开 X 的回复框，再点「读 X 原帖」"
            else -> "原帖 · 可编辑正文或选择独立表达"
        }
        read.text = when {
            ScreenBridge.current == null -> "开启 X 联动"
            lock != null -> "换帖"
            else -> "读 X 原帖"
        }
        manual.text = if (standalone) "✓ 独立表达" else "只翻译我的话"
        badge.text = "$source · ${p?.model ?: "选模型"}"
        destination.text = if (p == null) {
            if (image == null) "设置模型连接  ›" else "需要视觉连接  ›"
        } else {
            val domain = runCatching { URI(p.base).authority }.getOrNull() ?: p.base
            "${if (image == null) "文字" else "含图"} · 切换连接 ›\n$domain"
        }
        if (localDemo) {
            badge.text = "本地样例"
            destination.text = "本地预览 · 不联网"
        } else if (p != null) {
            destination.text = (if (p.clientId != null) "订阅 · " else "API · ") + destination.text
        }
        submit.text = when {
            localDemo -> "退出样例"
            p == null -> "配置模型"
            hasResults -> "换三条"
            else -> "生成 3 条"
        }
    }

    private fun paste() {
        if (!hasWindowFocus()) { message("请先点输入框，再点粘贴"); return }
        val text = runCatching { c.getSystemService(ClipboardManager::class.java).primaryClip?.getItemAt(0)?.text?.toString() }.getOrNull()
        if (text.isNullOrBlank()) message("剪贴板内没有可粘贴的文字") else setText(text)
    }
    private fun choose(t: Target?, from: String, solo: Boolean = false, bytes: ByteArray? = null) {
        edited()
        waitingForTarget = false
        filling = true
        lock = t?.takeIf { from == "X" }
        standalone = solo
        source = from
        author.setText(t?.author.orEmpty())
        original.setText(t?.text.orEmpty())
        quotation.setText(t?.quote.orEmpty())
        parents.forEach { it.setText("") }
        photo.removeAllViews()
        image = bytes
        if (bytes != null) {
            val thumb = ImageView(c)
            thumb.setImageBitmap(BitmapFactory.decodeByteArray(bytes, 0, bytes.size))
            thumb.contentDescription = "即将发送的裁剪图"
            thumb.adjustViewBounds = true
            thumb.maxHeight = 164.d()
            photo.put(thumb, 6)
            photo.put(action("移除图片") {
                image = null; photo.removeAllViews(); source = "手动"; edited(); updateSummary()
            }, 4)
        }
        extra.show(false)
        contextInputs.show(false)
        candidates.removeAllViews()
        if (from == "X") needsKeyboard = !hasResults && intent.value().isEmpty()
        filling = false
        updateSummary()
        scroll.scrollTo(0, 0)
    }
    fun opened(targets: List<Target>) {
        if (disposed) return
        if (profile() != lastProfile) changed()
        if (share) { updateSummary(); return }
        onRead(ReadResult(targets), false)
    }

    fun setSelectionDraft(text: String) {
        if (disposed || !share) return
        choose(null, "选中文字", true)
        intent.setText(text)
        intent.setSelection(text.length)
        message("生成后点「替换选中内容」，只改选中的文字。")
    }

    // The original remains pinned once the user has started writing. A later
    // explicit refresh can change the post without dropping their opinion.
    internal fun shouldInspect(): Boolean = !state.busy && !standalone && image == null &&
        (lock != null || (original.value().isBlank() && author.value().isBlank() &&
            quotation.value().isBlank() && parents.all { it.value().isBlank() }))

    private fun matches(a: Target, b: Target) =
        a.author.equals(b.author, true) && a.text == b.text && a.quote == b.quote

    internal fun onRead(result: ReadResult, force: Boolean) {
        if (disposed || share) return
        if (profile() != lastProfile) changed()
        val targets = result.targets
        waitingForTarget = false
        val pinned = lock
        val active = hasResults || state.busy || intent.value().isNotBlank()
        candidates.removeAllViews()
        if (!force && (!shouldInspect() || (pinned != null && active))) {
            updateSummary()
            if (pinned != null && active && targets.isNotEmpty() && targets.none { matches(it, pinned) }) {
                message("保留了上一帖的草稿。点「换帖」可带着观点重新读帖。")
            }
            return
        }
        if (targets.isEmpty()) {
            if (!active && pinned != null && !force) choose(null, "手动")
            updateSummary()
            message(result.message)
            return
        }
        if (targets.size == 1 && targets[0].certain) {
            if (pinned != null && matches(pinned, targets[0])) {
                updateSummary()
                message("已核对当前原帖")
            } else choose(targets[0], "X")
            return
        }
        if (pinned != null && !active && !force) choose(null, "手动")
        waitingForTarget = true
        targets.forEachIndexed { i, t ->
            val summary = t.text.replace('\n', ' ').take(105)
            candidates.put(action("${i+1} · ${t.author}  $summary${if (t.quote.isNotBlank()) "  [引用]" else ""}") {
                choose(t, "X")
                focusOpinion()
            }, 5)
        }
        if (force && hasDraft()) candidates.put(action("取消换帖，保留原内容") {
            candidates.removeAllViews()
            waitingForTarget = false
            updateSummary()
            message("")
        }, 5)
        updateSummary()
        message(result.message.ifBlank { "点选要回复的帖子，只会使用你选中的内容。" })
        scroll.scrollTo(0, 0)
    }

    internal fun focusOpinion() {
        if (!needsKeyboard || disposed || !isAttachedToWindow || !hasWindowFocus()) return
        needsKeyboard = false
        if (lock == null || waitingForTarget || state.busy || hasResults || intent.value().isNotEmpty()) return
        if (intent.requestFocus()) {
            c.getSystemService(InputMethodManager::class.java).showSoftInput(intent, InputMethodManager.SHOW_IMPLICIT)
        }
    }

    override fun onWindowFocusChanged(focused: Boolean) {
        super.onWindowFocusChanged(focused)
        if (focused && needsKeyboard) post { focusOpinion() }
    }

    internal fun reportFill(reason: String) { message(reason) }

    fun setImage(bytes: ByteArray) { if (!disposed) choose(null, "图片", bytes = bytes) }
    fun setText(text: String) {
        if (disposed) return
        choose(Target("", text.trim()), "文本")
        if (isLinkOnly(text)) {
            message("这里收到的是链接，请粘贴正文或分享截图")
            contextInputs.show(true)
        }
    }
    fun changed() {
        if (disposed) return
        modelList.show(false)
        edited(); updateSummary()
    }
    fun hasDraft(): Boolean = standalone || lock != null || image != null || hasResults || state.busy ||
        listOf(intent, author, original, quotation).plus(parents).any { it.value().isNotBlank() }

    private fun edited() {
        discard.show(false)
        val cancelled = state.busy
        abort()
        revokePending()
        if (hasResults) {
            stale = true
            version.show(true)
        }
        message(if (cancelled) "编辑已取消上次请求，已产生的用量可能计费" else "")
    }

    private fun abort() {
        api?.cancel()
        api = null
        state.cancel()
        submit.show(true)
        cancel.show(false)
    }

    private fun generate(note: String = "", previous: String = "") {
        if (disposed || state.busy) return
        discard.show(false)
        if (localDemo) { reset(); return }
        if (waitingForTarget) {
            message("请先点选要回复的帖子")
            scroll.smoothScrollTo(0, 0)
            return
        }
        val p = profile() ?: return host.settings()
        if (p != lastProfile) { changed(); message("连接已变化，请确认发送地址后重试"); return }
        if (intent.value().isBlank()) { message("先输入你的观点"); intent.requestFocus(); return }
        if (intent.length() > 6000) { message("请将观点缩短到 6000 字符以内"); return }
        if (!standalone && image == null && original.value().isBlank()) {
            message("请选择原帖，或点「只翻译我的话」")
            scroll.smoothScrollTo(0,0); return
        }
        if (isLinkOnly(original.value())) {
            message("这里收到的是链接，请粘贴正文或分享截图"); return
        }
        val amount = limit.value().toIntOrNull()
        if (amount == null || amount !in 1..10000) {
            options.show(true); limit.requestFocus(); message("长度需在 1–10000 之间"); return
        }
        if (tone == "custom" && style.value().isBlank()) {
            options.show(true); style.requestFocus(); message("请填写自定义偏好"); return
        }
        if (original.value().length > 6000 || (listOf(quotation) + parents).any { it.length() > 6000 }) {
            message("请将每段上下文裁短至 6000 字符以内"); return
        }
        // Drop unselected targets before handing the request to a worker.
        candidates.removeAllViews()
        val data = Prompt(
            intentZh = intent.value(), target = original.value(), author = author.value(),
            quote = quotation.value(), parents = parents.map { it.value() }.filter { it.isNotBlank() },
            image = image, tone = tone, locale = if (british) "en-GB" else "en-US",
            style = style.value(), softLimit = amount,
            mode = when { note.isNotEmpty() -> "revise"; standalone -> "standalone"; else -> "reply" },
            revisionNote = note, previousEnglish = previous
        )
        request(p, data) { r ->
            if (r.question.isNotBlank()) {
                message("请在观点中补充后再生成")
                formatHint.text = r.question
                intent.requestFocus()
                scroll.post { scroll.smoothScrollTo(0, intent.top) }
            } else {
                drawResults(r.items)
                scroll.post { scroll.smoothScrollTo(0, formatHint.top) }
            }
        }
    }

    private fun request(p: Profile, q: Prompt, complete: (ResultData) -> Unit) {
        if (disposed || localDemo) return
        if (p != lastProfile) { changed(); message("请先确认更改后的模型"); return }
        val ticket = state.start(p, q) ?: return
        revokePending()
        val client = Api()
        api = client
        cancel.show(true)
        submit.show(false)
        message(if (q.mode == "translateBack") "正在回译英文…" else "正在连接模型…")
        c.getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(windowToken, 0)
        kotlin.concurrent.thread(name = "reply") {
            val result = runCatching {
                val key = Profiles.key(app, p)
                var lastTime = 0L
                client.run(p, key, q) { length ->
                    val now = SystemClock.elapsedRealtime()
                    if (now - lastTime >= 180) {
                        lastTime = now
                        main.post {
                            if (state.accepts(ticket)) message("正在生成 · 已接收 $length 字符")
                        }
                    }
                }
            }
            main.post {
                if (!state.finish(ticket) || disposed) return@post
                api = null
                cancel.show(false); submit.show(true)
                if (profile() != p) { changed(); return@post }
                result.fold(onSuccess = { reply ->
                    runCatching { Profiles.record(app, p, reply.usage) }
                    message("")
                    val count = reply.usage?.let { "输入 ${it.input} · 输出 ${it.output}" } ?: "用量未知"
                    val cost = if (p.clientId != null) "订阅" else profileEstimate(p, reply.usage)?.let {
                        "粗估 $" + String.format(Locale.US, "%.6f", it)
                    } ?: "费用未知"
                    formatHint.text = "$count · $cost"
                    formatHint.show(true)
                    complete(reply)
                }, onFailure = {
                    message(it.message ?: "生成失败，请核对连接后重试")
                })
            }
        }
    }

    private fun drawResults(items: List<Item>) {
        discard.show(false)
        replies.removeAllViews()
        stale = false
        version.show(false)
        hasResults = true
        updateSummary()
        val selected = lock
        items.forEachIndexed { index, item ->
            val block = card()
            val kind = when (item.kind) {
                "faithful" -> "贴近原意"
                "idiomatic" -> "地道改写"
                else -> "短句"
            }
            val styleName = if (localDemo) "本地样例" else toneLabels[tone].orEmpty()
            val header = c.label("", 13, true, palette.muted)
            block.put(header)
            val english = field("英文草稿", 8).apply {
                setText(item.en)
                textSize = 17f
                contentDescription = "$kind · 编辑英文草稿"
                textDirection = TEXT_DIRECTION_LTR
            }
            block.put(english, 6)
            val translated = c.label(item.zh, 14, false, palette.muted)
            block.put(translated, 6)
            var oldEnglish = item.en
            var zh = item.zh
            lateinit var back: Button
            back = action("刷新回译") {
                val p = profile()
                if (p == null) host.settings()
                else if (english.value().isNotBlank()) {
                    val en = english.value()
                    request(p, Prompt("", mode = "translateBack", previousEnglish = en)) { r ->
                        oldEnglish = en
                        zh = r.zh
                        translated.text = r.zh
                        back.show(false)
                    }
                }
            }
            block.put(back, 6)
            fun update() {
                val en = english.value()
                val n = en.codePointCount(0, en.length)
                val goal = limit.value().toIntOrNull() ?: 240
                header.text = "0${index+1}  $kind · $styleName    $n / $goal 码点"
                header.setTextColor(if (n > goal) palette.warn else palette.muted)
                translated.text = (if (en == oldEnglish) "" else "回译对应旧版本 · ") + zh
                back.show(!localDemo && en != oldEnglish)
            }
            english.watch {
                discard.show(false)
                if (state.busy) { abort(); message("已取消请求，已产生的用量可能计费") }
                revokePending()
                update()
            }
            update()
            fun withDraft(requireCurrent: Boolean = false, action: (String) -> Unit) {
                val en = english.value()
                when {
                    en.isBlank() -> message("英文草稿为空")
                    requireCurrent && stale -> message("旧结果只可复制，请重新生成")
                    requireCurrent && state.busy -> message("请等待当前请求完成")
                    else -> action(en)
                }
            }
            val controls = row()
            val canFill = selected != null && !share && !localDemo
            val canReplace = host.canReplaceSelection && !localDemo
            if (canFill) {
                controls.cell(action("填入 X", true) {
                    withDraft(true) { text ->
                        if (waitingForTarget) message("请先完成换帖")
                        else if (!canInsert(selected)) message("请先确认保留本轮，或重新生成")
                        else if (ScreenBridge.current == null) host.linkSettings()
                        else { revokePending(); host.fill(selected, text) }
                    }
                })
            } else if (canReplace) {
                controls.cell(action("替换选中内容", true) {
                    withDraft(true) { text -> host.replaceSelection(text) }
                })
            }
            controls.cell(action(if (share) "复制并关闭" else "复制并收起", !canFill && !canReplace) {
                withDraft { text -> host.copy(text, true) }
            })
            controls.cell(action("复制") { withDraft { text -> host.copy(text, false) } })
            block.put(strip(controls), 8)
            if (!localDemo) {
                val revise = row()
                for (note in listOf("再短点", "更狠点", "更像口语")) {
                    revise.cell(action(note) { withDraft(true) { text -> generate(note, text) } })
                }
                block.put(strip(revise), 5)
            }
            replies.put(block, if (index == 0) 0 else 10)
        }
    }

    private val expire = Runnable {
        revokePending()
        host.pendingChanged()
    }

    // Recheck at handoff, including a retry after the keyboard releases focus.
    internal fun canInsert(target: Target): Boolean =
        !disposed && !stale && !state.busy && !waitingForTarget &&
            discard.visibility != VISIBLE && lock == target && lastProfile == profile()

    internal fun stage(target: Target, text: String) {
        revokePending()
        if (!canInsert(target) || text.isBlank()) return
        prepared = target to text
        pendingUntil = SystemClock.elapsedRealtime() + 60_000
        main.postDelayed(expire, 60_000)
    }

    internal fun awaitingTap(): Boolean =
        SystemClock.elapsedRealtime() < pendingUntil && prepared?.let { canInsert(it.first) } == true

    internal fun takePending(): Pair<Target, String>? {
        val result = if (awaitingTap()) prepared else null
        revokePending()
        return result
    }

    fun revokePending() {
        main.removeCallbacks(expire)
        pendingUntil = 0
        prepared = null
    }

    fun demo() {
        reset()
        choose(Target("@example", "We cut the quota in half to give you more flexibility."), "本地样例")
        intent.setText("额度砍了一半，管这叫给我更多自由？")
        localDemo = true
        formatHint.text = "本地样例 · 固定文案，不联网。可试改和复制。"
        formatHint.show(true)
        drawResults(listOf(
            Item("faithful", "You cut my quota in half and call that more flexibility?", "把我的额度砍半，还管这叫更灵活？"),
            Item("idiomatic", "Love the flexibility. I get to choose which half of my work to skip.", "真够灵活的，我可以自己挑哪一半活儿不干了。反讽。"),
            Item("short", "Half the quota. Twice the freedom?", "额度减半，自由翻倍？反问。")
        ))
    }

    private fun reset() {
        state.reset()
        needsKeyboard = false
        localDemo = false
        stale = false
        hasResults = false
        replies.removeAllViews()
        version.show(false)
        formatHint.text = ""; formatHint.show(false)
        intent.setText("")
        modelList.show(false); options.show(false)
        choose(null, "手动")
    }

    fun dispose() {
        disposed = true
        reset()
        main.removeCallbacksAndMessages(null)
        removeAllViews()
    }
}
