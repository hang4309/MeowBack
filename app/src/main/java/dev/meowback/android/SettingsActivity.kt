package dev.meowback.android

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import android.widget.*
import java.util.UUID
import kotlin.concurrent.thread

/** In-process only. All three components run on the main thread. */
internal object LinkStatus {
    private val listeners = mutableSetOf<() -> Unit>()
    fun observe(refresh: () -> Unit) { listeners.add(refresh) }
    fun remove(refresh: () -> Unit) { listeners.remove(refresh) }
    fun changed() { listeners.toList().forEach { it() } }
}

class SettingsActivity : Activity() {
    companion object { const val OPEN_LINK = "dev.meowback.android.linked.SETUP" }
    private val colors by lazy { Palette(this) }
    private lateinit var body: LinearLayout
    private lateinit var scroll: ScrollView
    private var back: (() -> Unit)? = null
    private var call: Api? = null
    private var waiting = false
    private var resultMessage = ""
    private var secretField: EditText? = null
    private var statusOverlay: TextView? = null
    private var toggleOverlay: Button? = null
    private var statusRead: TextView? = null

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        window.setDecorFitsSystemWindows(false)
        scroll = ScrollView(this).apply {
            setBackgroundColor(colors.bg)
            setOnApplyWindowInsetsListener { view, insets ->
                val pad = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.ime() or WindowInsets.Type.displayCutout())
                view.setPadding(pad.left, pad.top, pad.right, pad.bottom)
                insets
            }
        }
        setContentView(scroll)
        if (Build.VERSION.SDK_INT >= 33) {
            onBackInvokedDispatcher.registerOnBackInvokedCallback(0) { goBack() }
        }
        home()
        if (state == null && intent.action == OPEN_LINK && ScreenBridge.current == null) explainLink()
    }

    private fun goBack() { back?.invoke() ?: finish() }
    // API 33+ uses OnBackInvokedDispatcher, registered in onCreate. This is for API 30–32.
    @android.annotation.SuppressLint("GestureBackNavigation")
    @Deprecated("Legacy Android back dispatch")
    override fun onBackPressed() = goBack()

    private val refreshStatus: () -> Unit = { refreshPermissions() }

    override fun onStart() {
        super.onStart()
        LinkStatus.observe(refreshStatus)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        refreshPermissions()
        if (intent.action == OPEN_LINK && ScreenBridge.current == null) explainLink()
    }

    override fun onResume() {
        super.onResume()
        refreshPermissions()
        scroll.postDelayed({ if (!isDestroyed && !isFinishing) refreshPermissions() }, 500)
    }

    override fun onStop() {
        LinkStatus.remove(refreshStatus)
        secretField?.text?.clear()
        super.onStop()
    }

    override fun onDestroy() {
        cancelCall()
        if (waiting) ChatAuth.cancel()
        super.onDestroy()
    }

    private fun cancelCall() {
        val old = call
        call = null
        old?.cancel()
    }

    private fun LinearLayout.add(v: View, gap: Int = 8) {
        addView(v, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(gap) })
    }

    private fun LinearLayout.row(vararg views: View) {
        val row = LinearLayout(this@SettingsActivity).apply { gravity = Gravity.CENTER_VERTICAL }
        views.forEachIndexed { i, view ->
            row.addView(view, LinearLayout.LayoutParams(0, -2, 1f).apply { if (i > 0) marginStart = dp(8) })
        }
        add(row)
    }

    private fun LinearLayout.note(s: String) = add(label(s, 14, false, colors.muted), 5)

    private fun card(title: String, block: LinearLayout.() -> Unit) {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(17), dp(16), dp(17), dp(16))
            background = box(colors.card, 21, colors.line)
            if (title.isNotEmpty()) add(label(title, 18, true), 0)
            block()
        }
        body.add(card, 13)
    }

    private fun page(title: String, parent: (() -> Unit)? = null) {
        cancelCall()
        secretField?.text?.clear()
        secretField = null
        statusOverlay = null
        toggleOverlay = null
        statusRead = null
        back = parent
        getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(scroll.windowToken, 0)
        scroll.removeAllViews()
        body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            isFocusableInTouchMode = true
            setPadding(dp(17), dp(17), dp(17), dp(28))
        }
        scroll.addView(body, -1, -2)
        val header = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        if (parent == null) header.addView(ImageView(this).apply { setImageDrawable(cat()) }, dp(53), dp(53))
        else header.addView(btn("返回") { goBack() })
        header.addView(label(title, 24, true), LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(12) })
        body.add(header, 0)
        body.requestFocus()
        scroll.scrollTo(0, 0)
    }

    private fun confirm(title: String, detail: String, yes: String, action: () -> Unit) {
        AlertDialog.Builder(this).setTitle(title).setMessage(detail).setNegativeButton("取消", null)
            .setPositiveButton(yes) { _, _ -> action() }.show()
    }

    private fun home() {
        page("喵击联动  ·  1.2")
        val active = Profiles.active(this, false)
        val image = Profiles.active(this, true)
        val accounts = ChatAuth.accounts(this)
        body.add(label("在 X 打开空回复框，点小猫读帖。写中文，选英文，自己发送。", 16, false, colors.muted), 10)
        card("模型连接") {
            if (active == null) note("还没选择模型。登录 ChatGPT 或配置自己的 API。")
            else {
                add(label(active.name + "  ·  " + active.model, 16, true))
                note(Uri.parse(active.base).authority.orEmpty())
            }
            image?.let { note("图片用 ${it.name} · ${it.model}") }
            if (waiting) {
                note("请在系统浏览器中完成登录，再回到喵击。")
                add(btn("取消登录") { ChatAuth.cancel() })
            } else {
                add(btn("Continue with ChatGPT", active == null) {
                    if (accounts.isEmpty()) login(null) else chooseAccount()
                })
                if (resultMessage.isNotEmpty()) note(resultMessage)
                note("仅在你授权后使用 ChatGPT 套餐或符合条件的点数，实际可用范围由 OpenAI 决定。")
                row(btn("账号与模型") { chooseAccount() }, btn("API 连接") { connections() })
            }
        }
        card("悬浮球") {
            statusOverlay = label("", 14, false, colors.muted).also { add(it) }
            toggleOverlay = btn("", true) { toggleBall() }.also { add(it) }
            note("长按小猫可暂停或关闭。系统回收服务后，可在这里重新开启。")
        }
        card("X 读帖与填入") {
            statusRead = label("", 14, false, colors.muted).also { add(it) }
            add(btn("管理 X 联动权限") { explainLink() })
            note("也可以在支持选中文字的输入框里选中中文，点「喵击 · 翻译」，选好英文后替换选区。无需无障碍权限。")
        }
        card("直接试用") {
            row(btn("手动输入") { manual(false) }, btn("离线样例") { manual(true) })
            note("这两个入口无需悬浮权限。样例为固定文案，不联网。")
            add(btn("查看用量与隐私") { usagePage() })
        }
        refreshPermissions()
    }

    private fun explainLink() {
        confirm("开启 X 读帖与填入", "在系统无障碍设置里选择「喵击联动 · X 读帖与填入」。点猫时读取当前 X 帖子，点填入时重新核对原帖和空白回复框。不会自动发送、覆盖草稿或自动截图。\n\n点「看图」预览当前 X 画面，或点「圈图」手动选区。每次只截取一帧，确认的图片才会加入本轮。点生成会把选定材料和观点发给所选模型。可以随时在同一位置关闭。", "去系统设置") {
            openSystem(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }
    }

    private fun manual(sample: Boolean) {
        startActivity(Intent(this, ShareActivity::class.java).setPackage(packageName)
            .setAction("dev.meowback.android.MANUAL").putExtra("sample", sample))
    }

    private fun openSystem(intent: Intent) {
        try { startActivity(intent) } catch (_: Exception) { hint("请在系统设置中找到喵击并手动管理权限。") }
    }

    private fun refreshPermissions() {
        val allowed = Settings.canDrawOverlays(this)
        val live = allowed && OverlayService.running
        statusOverlay?.text = when {
            live -> "服务已启动。浮窗中间下滑即可收起，正文滚动时可从顶部下滑。"
            allowed -> "权限已就绪。开启后可在其他应用上方写回复。"
            else -> "需要允许显示在其他应用上层，才能随时点开小猫。"
        }
        toggleOverlay?.text = if (live) "关闭悬浮球" else if (allowed) "开启悬浮球" else "允许悬浮显示"
        statusRead?.text = if (ScreenBridge.current == null) "未开启 · 在无障碍设置里启用「喵击联动 · X 读帖与填入」" else "已连接 · 点猫自动读帖，选好英文点「填入 X」"
    }

    private fun toggleBall() {
        val service = Intent(this, OverlayService::class.java)
        try {
            when {
                OverlayService.running -> stopService(service)
                !Settings.canDrawOverlays(this) -> openSystem(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
                else -> {
                    startForegroundService(service)
                    if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                        requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
                    }
                }
            }
        } catch (_: Exception) { hint("操作未完成，请检查悬浮显示和后台运行权限。") }
        scroll.postDelayed({ if (!isDestroyed) refreshPermissions() }, 500)
    }

    private fun usagePage() {
        page("用量与隐私", ::home)
        Profiles.summaries(this).forEach { (title, summary) -> card(title) { note(summary) } }
        body.note("仅统计本机已收到结果的请求。入 / 出为 token 数。仅按自填单价估算美元费用，不含图像附加费与缓存折扣。实际账单及套餐用量请看提供商。")
        body.add(btn("清空统计") {
            confirm("清空本机统计？", "不会更改连接和提供商账单。", "清空") {
                Profiles.clear(this)
                usagePage()
            }
        })
        card("数据去向") {
            note("按下生成时，所选文字、裁剪图、观点、个人风格和必要的改写材料会发往面板标明的服务。听写由当前输入法处理。")
            note("喵击不保存原帖、观点或生成历史。手动保存的风格、模型设置和用量统计留在本机。服务商可能保留请求日志。")
            note("关闭悬浮球后，也可在系统设置中撤销悬浮与无障碍权限。")
        }
    }

    private fun login(id: String?) {
        if (waiting) return
        confirm("使用 ChatGPT 登录", "将在系统浏览器打开 OpenAI 登录页。请核对授权范围。登录成功后，喵击会读取可用模型，只有点生成等操作才会发送回复材料。", "继续") {
            waiting = true
            resultMessage = ""
            home()
            ChatAuth.signIn(this, id) { issued, message ->
                waiting = false
                if (isDestroyed || isFinishing) return@signIn
                resultMessage = message
                if (issued == null) home() else planPage(issued)
            }
        }
    }

    private fun chooseAccount() {
        page("ChatGPT 账号", ::home)
        val accounts = ChatAuth.accounts(this)
        val selected = Profiles.active(this, false)?.clientId
        accounts.forEachIndexed { i, account ->
            val id = account.clientId
            card("账号 ${i+1}" + if (selected == id) "   ·   正在使用" else "") {
                note(account.email)
                if (account.signedIn) {
                    add(btn("选择模型", true) { planPage(id) })
                    row(btn("重新授权") { login(id) }, btn("退出") { dropAccount(id, false) })
                } else add(btn("重新登录", true) { login(id) })
                add(btn("移除账号") { dropAccount(id, true) })
            }
        }
        body.add(btn("Continue with ChatGPT", accounts.isEmpty()) { login(null) }, 16)
        body.note("每个账号单独授权。退出会清除本机登录令牌，移除还会清除这里的账号标记。")
    }

    private fun dropAccount(id: String, forget: Boolean) {
        confirm(if (forget) "移除这个账号？" else "退出这个账号？", "相关模型连接将移除。你可以重新登录或选择其他连接。", "确认") {
            if (forget) ChatAuth.forget(this, id) else ChatAuth.signOut(this, id)
            Profiles.all(this).filter { it.clientId == id }.forEach { Profiles.remove(this, it) }
            resultMessage = ""
            chooseAccount()
        }
    }

    private fun planPage(id: String) {
        page("套餐模型", ::chooseAccount)
        val existing = Profiles.all(this).firstOrNull { it.clientId == id }
        val p = existing ?: Profile(name = "ChatGPT", clientId = id, format = "text")
        val accounts = ChatAuth.accounts(this)
        val account = accounts.firstOrNull { it.clientId == id && it.signedIn } ?: return chooseAccount()
        body.add(label(account.email, 16, true), 15)
        body.note("通过 api.openai.com 使用套餐。选定模型后用于文字，可单独开启图片。")
        val vision = check("同时用于图片（需模型支持）", p.vision)
        body.add(vision)
        val status = label("正在获取可用模型…", 14, false, colors.muted)
        body.add(status)
        val api = Api()
        call = api
        body.add(btn("刷新模型列表") { planPage(id) })
        thread {
            val result = runCatching { api.planModels(p, ChatAuth.access(applicationContext, id)) }
            runOnUiThread {
                if (isDestroyed || call !== api) return@runOnUiThread
                call = null
                val models = result.getOrElse {
                    status.text = it.message ?: "无法读取列表，请重新授权或稍后再试。"
                    return@runOnUiThread
                }
                status.text = if (models.isEmpty()) "当前账号没有返回可用模型。" else "请选择一个模型"
                for ((slug, title) in models) {
                    val name = if (slug == title) title else "$title   ·   $slug"
                    body.add(btn(name, slug == p.model) {
                        runCatching {
                            Profiles.usePlan(this, p.copy(model = slug, vision = vision.isChecked,
                                name = "ChatGPT ${id.takeLast(5)}"))
                        }.onSuccess {
                            resultMessage = ""
                            home()
                        }.onFailure { hint("连接未保存，请检查登录状态。") }
                    })
                }
            }
        }
    }

    private fun check(s: String, checked: Boolean) = CheckBox(this).apply {
        text = s
        textSize = 15f
        minHeight = dp(42)
        setTextColor(colors.ink)
        isChecked = checked
    }

    private fun connections() {
        page("API 连接", ::home)
        body.note("API 与 ChatGPT 套餐分开计费。连接自己的服务时，请核对主机，只用受限密钥。长期密钥保存在终端仍有被提取的风险。")
        body.add(btn("添加连接", true) { editor(Profile(), false) }, 15)
        val text = Profiles.active(this, false)
        val picture = Profiles.active(this, true)
        Profiles.all(this).filter { it.clientId == null }.forEach { p ->
            card(p.name) {
                note(p.model + " · " + if (p.responses) "Responses" else "Chat Completions")
                note(p.base)
                val use = btn(if (text == p) "✓ 文字" else "用于文字") {
                    Profiles.select(this@SettingsActivity, p.id, false)
                    connections()
                }
                if (p.vision) row(use, btn(if (picture == p) "✓ 图片" else "用于图片") {
                    Profiles.select(this@SettingsActivity, p.id, true)
                    connections()
                }) else add(use)
                row(btn("编辑") { editor(p, true) }, btn("复制配置") {
                    editor(p.copy(id = UUID.randomUUID().toString(), name = p.name + " 副本"), false)
                })
                add(btn("删除连接") {
                    val detail = if (p == text || p == picture) "这条连接正在使用。删除后需重新选择对应模型。" else "将同时清除保存在本机的对应密钥。"
                    confirm("删除这条连接？", detail, "删除") {
                        Profiles.remove(this@SettingsActivity, p)
                        connections()
                    }
                })
            }
        }
    }

    private fun watch(view: EditText, action: () -> Unit) {
        view.addTextChangedListener(object : TextWatcher {
            override fun afterTextChanged(s: Editable?) { action() }
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
        })
    }

    private fun picker(options: List<String>, selected: Int): Button {
        val control = btn(options[selected]) {}
        control.tag = selected
        control.setOnClickListener {
            AlertDialog.Builder(this).setItems(options.toTypedArray()) { _, i ->
                control.text = options[i]
                control.tag = i
            }.show()
        }
        return control
    }

    private fun editor(original: Profile, saved: Boolean) {
        page(if (saved) "编辑连接" else "新增 API 连接", ::connections)
        fun input(label: String, value: Any?) = field(label).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            setText(value?.toString().orEmpty())
        }
        val name = input("例如  主力模型", original.name)
        val address = input("HTTPS 服务根地址", original.base)
        val model = input("手填模型 ID 或从下方选择", original.model)
        val key = field(if (saved) "留空沿用当前密钥" else "粘贴 API Key").apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            importantForContentCapture = View.IMPORTANT_FOR_CONTENT_CAPTURE_NO
            imeOptions = imeOptions or android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
        }
        secretField = key
        val destination = label("", 14, true, colors.muted)
        fun showHost() {
            val base = runCatching { Api.normalizeBase(address.text.toString()) }.getOrNull()
            val current = saved && base == original.base
            key.hint = if (current) "留空沿用当前密钥" else "请填写此地址对应的密钥"
            destination.text = if (base == null) "请核对 HTTPS 根地址" else "接收方  " + Uri.parse(base).authority
        }
        watch(address) {
            key.text.clear()
            showHost()
        }
        showHost()
        val protocol = picker(listOf("OpenAI Responses", "兼容 Chat Completions"), if (original.responses) 0 else 1)
        val formats = listOf("schema", "json", "text")
        val format = picker(listOf("严格 JSON Schema", "JSON 对象", "文本内 JSON"), formats.indexOf(original.format).coerceAtLeast(0))
        val streaming = check("流式进度", original.stream)
        val vision = check("允许发送裁剪图（需模型支持）", original.vision)
        val oldLimit = check("兼容协议使用 max_tokens", original.legacy)
        val temp = input("temperature（可选）", original.temp)
        val limit = input("最大输出 token（可选）", original.maxTokens)
        val inRate = input("每百万输入 token 单价", original.inPrice)
        val outRate = input("每百万输出 token 单价", original.outPrice)
        val status = label("读取模型会向上方主机发送认证请求。试一句会发送固定的测试句，可能产生费用。", 14, false, colors.muted)

        fun EditText.value() = text.toString().trim()
        fun EditText.number(): Double? {
            if (value().isEmpty()) return null
            return value().toDoubleOrNull()?.takeIf { it.isFinite() && it in 0.0..1e9 }
                ?: throw IllegalArgumentException("请填写有效的非负数或留空。")
        }
        fun configure(list: Boolean, next: (Profile, String) -> Unit) {
            if (call != null) { hint("请等待本次请求完成或取消。"); return }
            val p = try {
                val base = Api.normalizeBase(address.value())
                require(list || model.value().isNotEmpty()) { "请填写模型 ID。" }
                require(model.value().length <= 256 && name.value().length <= 100) { "名称或模型 ID 过长。" }
                require(key.value().isNotEmpty() || saved && base == original.base) { "请填写此地址对应的密钥。" }
                require(key.value().all { it.code in 33..126 }) { "密钥中含空格或不支持的字符。" }
                val max = limit.value().toIntOrNull()?.takeIf { it > 0 }
                require(limit.value().isBlank() || max != null) { "输出上限需为正整数。" }
                require((temp.number() ?: 0.0) <= 2.0) { "temperature 需介于 0 和 2 之间。" }
                original.copy(name = name.value().ifEmpty { model.value() }, base = base, model = model.value(),
                    responses = protocol.tag == 0, format = formats[format.tag as Int],
                    stream = streaming.isChecked, vision = vision.isChecked, legacy = oldLimit.isChecked,
                    temp = temp.number(), maxTokens = max, inPrice = inRate.number(), outPrice = outRate.number())
            } catch (e: Exception) { hint(e.message ?: "请检查参数。"); return }
            next(p, key.value())
        }
        fun probe(list: Boolean) = configure(list) { p, typed ->
            val title = if (list) "读取模型列表？" else "试一句，可能计费"
            val details = if (list) "只读取模型 ID。列表不可用时也可手填。" else "将发送固定测试句「今天的天气真不错」。"
            confirm(title, p.base + "\n" + details, "继续") {
                if (call != null) return@confirm
                val api = Api()
                call = api
                val start = SystemClock.elapsedRealtime()
                status.text = "正在连接 " + Uri.parse(p.base).authority
                thread {
                    val result = runCatching {
                        val token = typed.ifEmpty { Profiles.key(applicationContext, p) }
                        if (list) api.models(p, token)
                        else {
                            val result = api.run(p, token, Prompt("今天的天气真不错。", mode = "standalone")) { n ->
                                runOnUiThread { if (call === api) status.text = "正在接收 · $n 字符" }
                            }
                            Profiles.record(applicationContext, p, result.usage)
                            emptyList()
                        }
                    }
                    runOnUiThread {
                        if (isDestroyed || call !== api) return@runOnUiThread
                        call = null
                        val elapsed = " · ${SystemClock.elapsedRealtime() - start} ms"
                        val ids = result.getOrElse {
                            status.text = (it.message ?: "连接失败，请检查参数。") + elapsed
                            return@runOnUiThread
                        }
                        status.text = when {
                            !list -> "测试通过，已收到完整回复"
                            ids.isEmpty() -> "没有返回模型，可手动输入 ID"
                            else -> "读到 ${ids.size} 个模型，权限和图片支持以实际调用为准"
                        } + elapsed
                        if (list && ids.isNotEmpty() && !isFinishing) {
                            AlertDialog.Builder(this).setTitle("选择模型 ID").setItems(ids.toTypedArray()) { _, i ->
                                model.setText(ids[i])
                            }.show()
                        }
                    }
                }
            }
        }
        card("服务与凭据") {
            note("连接名称")
            add(name)
            note("协议")
            add(protocol)
            note("服务根地址")
            add(address)
            add(destination)
            add(key)
            note("模型 ID")
            add(model)
            row(btn("读取模型") { probe(true) }, btn("试一句") { probe(false) })
            add(status)
            add(btn("取消请求") {
                if (call != null) {
                    cancelCall()
                    status.text = "已取消，已处理的用量仍可能计费。"
                } else hint("当前没有请求")
            })
        }
        card("模型能力") {
            note("输出格式")
            add(format)
            add(streaming)
            add(vision)
        }
        card("可选参数") {
            note("不确定时请留空，不发送额外参数。")
            add(temp)
            add(limit)
            add(oldLimit)
            note("费用粗估 · 美元")
            add(inRate)
            add(outRate)
        }
        body.add(btn("保存连接", true) {
            configure(false) { p, secret ->
                confirm("确认接收地址", "${p.base}\n${p.model}\n\n生成时，你的观点、已选材料及请求凭据会传给该服务。", "保存") {
                    runCatching { Profiles.save(this, p, secret) }.onSuccess {
                        hint("已保存，可在连接列表切换使用。")
                        connections()
                    }.onFailure { hint("保存失败，请重新填写密钥并检查设备安全设置。") }
                }
            }
        }, 16)
    }
}
