@file:Suppress("DEPRECATION")
package dev.meowback.android

import android.app.*
import android.content.*
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.os.*
import android.provider.Settings
import android.view.*
import android.view.WindowManager.LayoutParams as W
import android.view.inputmethod.InputMethodManager
import android.widget.*
import android.window.OnBackInvokedDispatcher
import kotlin.math.*

/** All view and session transitions occur on the main thread. No service restart on boot or kill. */
class OverlayService : Service(), Host {
    companion object {
        var running = false
            private set
        private const val CHANNEL = "editor"
        private const val NOTIFY = 28
        private const val PAUSE = "pause"
        private const val RESUME = "resume"
        private const val CLOSE = "close"
    }
    override lateinit var ctx: Context
        private set
    private lateinit var wm: WindowManager
    private val main = Handler(Looper.getMainLooper())
    private val prefs by lazy { getSharedPreferences("float", MODE_PRIVATE) }
    private val notices by lazy { getSystemService(NotificationManager::class.java) }
    private var layer: View? = null
    private var dialog: AlertDialog? = null
    private var editor: Panel? = null
    private var paused = false
    private var locked = false
    private var expanded = false
    private var top = false
    private var epoch = 0L
    private val timeout = Runnable {
        clear()
        showBall()
    }
    private fun touch() {
        main.removeCallbacks(timeout)
        if (editor != null) main.postDelayed(timeout, IDLE_MS)
    }
    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(c:Context, i:Intent) {
            when(i.action) {
                Intent.ACTION_SCREEN_OFF -> { locked = true; clear() }
                Intent.ACTION_USER_PRESENT -> { locked = false; showBall() }
                UPDATE_ACTION -> {
                    editor?.changed()
                    if (!Settings.canDrawOverlays(c)) stopSelf() else pendingChanged()
                }
            }
        }
    }
    private val appOps by lazy { getSystemService(AppOpsManager::class.java) }
    private val watcher = AppOpsManager.OnOpChangedListener { _, pkg ->
        if (pkg == packageName) main.post {
            if (running && !Settings.canDrawOverlays(this)) { clear(); stopSelf() }
        }
    }
    override fun onBind(intent: Intent?) = null
    override fun onCreate() {
        super.onCreate()
        val display = getSystemService(android.hardware.display.DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY)
        val wc = createDisplayContext(display).createWindowContext(W.TYPE_APPLICATION_OVERLAY, null)
        ctx = ContextThemeWrapper(wc, R.style.Meow)
        wm = ctx.getSystemService(WindowManager::class.java)
        notices.createNotificationChannel(NotificationChannel(CHANNEL, "悬浮编辑器", NotificationManager.IMPORTANCE_LOW))
        listen(receiver)
        runCatching { appOps.startWatchingMode(AppOpsManager.OPSTR_SYSTEM_ALERT_WINDOW,packageName,watcher) }
        ScreenBridge.onLeave = {
            editor?.revokePending()
            editor?.cancelCollection()
            if (editor != null && running && !paused && !locked) collapse()
        }
    }

    private fun notification(): Notification {
        fun command(action: String) = PendingIntent.getService(this,0,
            Intent(this,OverlayService::class.java).setAction(action),PendingIntent.FLAG_IMMUTABLE)
        val settings = PendingIntent.getActivity(this,0,Intent(this,SettingsActivity::class.java),PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.status).setContentTitle(if (paused) "喵击已暂停" else "喵击悬浮球已开启")
            .setShowWhen(false).setOnlyAlertOnce(true).setOngoing(true)
            .setVisibility(Notification.VISIBILITY_SECRET).setContentIntent(settings)
            .setContentText("长按悬浮球可清空本轮或进入设置")
            .addAction(Notification.Action.Builder(null as android.graphics.drawable.Icon?,
                if (paused) "恢复" else "暂停", command(if (paused) RESUME else PAUSE)).build())
            .addAction(Notification.Action.Builder(null as android.graphics.drawable.Icon?, "结束", command(CLOSE)).build())
            .build()
    }
    override fun onStartCommand(intent:Intent?, flags:Int, startId:Int):Int {
        if (intent?.action == CLOSE) { clear(); stopSelf(); return START_NOT_STICKY }
        paused = intent?.action == PAUSE
        locked = getSystemService(KeyguardManager::class.java).isKeyguardLocked
        try {
            startForeground(NOTIFY, notification())
            running = true
            LinkStatus.changed()
            if (!Settings.canDrawOverlays(this)) {
                hint("请在设置里允许喵击显示在其他应用上层")
                stopSelf()
            } else if (paused || locked) clear() else showBall()
        } catch (_: RuntimeException) {
            hint("未能启动悬浮球，请从喵击设置页重新开启")
            stopSelf()
        }
        return START_NOT_STICKY
    }
    override fun onDestroy() {
        running = false
        LinkStatus.changed()
        ScreenBridge.onLeave = null
        runCatching { appOps.stopWatchingMode(watcher) }
        unregisterReceiver(receiver)
        clear()
        main.removeCallbacksAndMessages(null)
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }
    private fun removeLayer() {
        val v = layer ?: return
        layer = null
        if (v.hasWindowFocus()) runCatching { ctx.getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(v.windowToken,0) }
        runCatching { wm.removeViewImmediate(v) }
        (v as? ViewGroup)?.removeAllViews()
    }
    private fun clear() {
        epoch++
        dialog?.dismiss()
        dialog = null
        main.removeCallbacks(timeout)
        removeLayer()
        editor?.dispose()
        editor = null
    }
    private fun ready() = running && !paused && !locked && !getSystemService(KeyguardManager::class.java).isKeyguardLocked
    private fun params(w:Int,h:Int,focus:Boolean) =
        W(w,h,W.TYPE_APPLICATION_OVERLAY,W.FLAG_NOT_TOUCH_MODAL or W.FLAG_SECURE or
            (if (focus) 0 else W.FLAG_NOT_FOCUSABLE), PixelFormat.TRANSLUCENT).apply {
                gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
                softInputMode = W.SOFT_INPUT_ADJUST_RESIZE
                title = "MeowBack"
                setFitInsetsTypes(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            }
    private fun mount(v:View, p:W, back:(()->Unit)?=null) {
        removeLayer()
        if (!ready()) return
        try {
            wm.addView(v,p)
            layer = v
            if (back != null && Build.VERSION.SDK_INT >= 33) v.post {
                if (layer === v) v.findOnBackInvokedDispatcher()?.registerOnBackInvokedCallback(
                    OnBackInvokedDispatcher.PRIORITY_DEFAULT) { if (layer === v) back() }
            }
        } catch (_: RuntimeException) { hint("浮窗不可用，可从分享菜单使用喵击"); stopSelf() }
    }
    private fun update(v:View,p:W) {
        if (v === layer && v.isAttachedToWindow) runCatching { wm.updateViewLayout(v,p) }.onFailure { stopSelf() }
    }
    private val bars get() = WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout()
    private fun room(): Pair<Int,Int> {
        val m = wm.currentWindowMetrics
        val b = m.windowInsets.getInsetsIgnoringVisibility(bars)
        return max(1,m.bounds.width()-b.left-b.right) to max(1,m.bounds.height()-b.top-b.bottom)
    }
    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (!running) return
        if (layer is ImageButton) showBall()
        else if (layer is SwipeSheet) sheet()
        else if (layer != null) collapse()
    }
    private fun showBall() {
        if (!ready()) return
        val size = ctx.dp(52)
        val (width,height) = room()
        val mx = max(0,width-size)
        val my = max(0,height-size)
        val p = params(size,size,false)
        p.gravity = Gravity.TOP or Gravity.LEFT
        p.x = if (prefs.getBoolean("right",true)) mx else 0
        p.y = (prefs.getFloat("y",0.47f)*my).roundToInt().coerceIn(0,my)
        val staged = editor?.awaitingTap() == true
        val collecting = editor?.collecting == true
        val ball = ImageButton(ctx).apply {
            setImageDrawable(when {
                staged -> ctx.getDrawable(R.drawable.fill_badge)
                collecting -> ctx.getDrawable(R.drawable.collect_badge)
                else -> ctx.cat()
            })
            contentDescription = when {
                staged -> "确认填入 X 草稿，长按可撤销"
                collecting -> "接着读当前屏，长按取消"
                else -> "喵击，点开回复，长按管理"
            }
            background = null
            setPadding(ctx.dp(5),ctx.dp(5),ctx.dp(5),ctx.dp(5))
            setOnClickListener { open() }
            setOnLongClickListener { menu(); true }
        }
        var downX=0f; var downY=0f; var sx=0; var sy=0; var moved=false
        var longPress=false
        val hold = Runnable { if (!moved && layer === ball) { longPress=true; ball.performLongClick() } }
        ball.setOnTouchListener { v,e ->
            when(e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX=e.rawX; downY=e.rawY; sx=p.x; sy=p.y; moved=false; longPress=false
                    v.postDelayed(hold,ViewConfiguration.getLongPressTimeout().toLong())
                }
                MotionEvent.ACTION_MOVE -> if (!longPress) {
                    val dx=(e.rawX-downX).roundToInt(); val dy=(e.rawY-downY).roundToInt()
                    if (abs(dx)+abs(dy)>ViewConfiguration.get(ctx).scaledTouchSlop) moved=true
                    if (moved) {
                        v.removeCallbacks(hold)
                        p.x=(sx+dx).coerceIn(0,mx); p.y=(sy+dy).coerceIn(0,my); update(v,p)
                    }
                }
                MotionEvent.ACTION_UP,MotionEvent.ACTION_CANCEL -> {
                    v.removeCallbacks(hold)
                    if (moved) {
                        val right = p.x > mx/2
                        p.x=if (right) mx else 0
                        prefs.edit().putBoolean("right",right).putFloat("y", p.y / max(1f,my.toFloat())).apply()
                        update(v,p)
                    } else if (!longPress && e.actionMasked==MotionEvent.ACTION_UP) v.performClick()
                }
            }
            true
        }
        mount(ball,p)
    }
    private fun show(d:AlertDialog) {
        dialog?.dismiss()
        dialog=d
        d.window?.apply { setType(W.TYPE_APPLICATION_OVERLAY); addFlags(W.FLAG_SECURE) }
        runCatching { d.show() }.onFailure { hint("请检查悬浮权限"); stopSelf() }
    }
    private fun menu() {
        if (editor?.collecting == true) {
            editor?.cancelCollection()
            showBall()
            hint("已取消接着读，已选内容仍在")
            return
        }
        if (editor?.awaitingTap() == true) {
            editor?.revokePending()
            showBall()
            hint("已撤销待填，英文稿仍在")
            return
        }
        show(AlertDialog.Builder(ctx).setTitle("喵击").setItems(arrayOf("暂停悬浮球","清空本轮","设置","关闭悬浮球")) { _,i ->
            when(i) {
                0 -> { paused=true; clear(); startForeground(NOTIFY,notification()); hint("从通知或设置页恢复") }
                1 -> { clear(); showBall(); hint("本轮已清空") }
                2 -> settings()
                3 -> stopSelf()
            }
        }.create())
    }
    override fun pendingChanged() {
        if (layer is ImageButton && ready()) showBall()
    }
    private fun open() {
        if (!ready()) return
        val panel = editor ?: Panel(this).also { editor = it }
        val confirmed = panel.takePending()
        if (confirmed != null) {
            insert(confirmed.first, confirmed.second, allowStage = false)
            return
        }
        if (panel.shouldInspect()) {
            inspectAndShow(panel, false)
        } else {
            panel.opened(emptyList())
            sheet()
        }
    }
    override fun readPost() {
        if (!ready()) return
        val panel = editor ?: return
        panel.revokePending()
        inspectAndShow(panel, true)
    }

    // Before taking focus, allow one empty read to settle. Never merge two snapshots.
    private fun inspectAndShow(panel: Panel, force: Boolean) {
        val bridge = ScreenBridge.current
        val ticket = ++epoch
        removeLayer()
        fun inspect(retry: Boolean) {
            if (ticket != epoch || !ready() || editor !== panel) return
            if (bridge !== ScreenBridge.current) { collapse(); return }
            val result = bridge?.inspect() ?: ReadResult(message = "请先开启 X 联动")
            if (retry && result.retryIfEmpty && result.targets.isEmpty()) {
                main.postDelayed({ inspect(false) }, 200)
                return
            }
            panel.onRead(result, force)
            sheet()
        }
        if (force) main.postDelayed({ inspect(true) }, 200) else inspect(true)
    }

    private fun sheet() {
        val panel = editor ?: return
        removeLayer()
        touch()
        val (width,height) = room()
        val desired = min(height, max(ctx.dp(340), (height*(if (expanded) .85 else .65)).roundToInt()))
        val p=params(min(ctx.dp(580),width),desired,true)
        p.y=if (top) 0 else height-desired
        val frame = SwipeSheet(ctx, ::touch, ::collapse, ::reposition)
        frame.addView(panel)
        frame.setOnApplyWindowInsetsListener { v,ins ->
            val ime = wm.currentWindowMetrics.windowInsets.getInsets(WindowInsets.Type.ime()).bottom
            val cap = max(ctx.dp(120),height-ime)
            val h = if (ime>0) cap else desired
            val y = if (top) 0 else (cap-h).coerceAtLeast(0)
            if (p.height!=h || p.y!=y) {
                p.height=h; p.y=y
                v.post { update(v,p) }
            }
            ins
        }
        mount(frame,p) { collapse() }
    }
    override fun reposition() { top = !top; sheet() }
    override fun expand() { expanded = !expanded; sheet() }
    override fun collapse() { epoch++; removeLayer(); showBall() }
    override fun settings() {
        if (editor!=null) collapse()
        runCatching { startActivity(Intent(this,SettingsActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            .onFailure { hint("请从桌面打开喵击设置") }
    }
    override fun linkSettings() {
        collapse()
        runCatching {
            startActivity(Intent(this, SettingsActivity::class.java)
                .setAction(SettingsActivity.OPEN_LINK).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP))
        }.onFailure { hint("请在喵击联动里开启「X 读帖与填入」") }
    }
    override fun capture() = captureFrame(false)
    override fun previewScreen() = captureFrame(true)

    private fun captureFrame(wholeFrame: Boolean) {
        val service = ScreenBridge.current ?: run { hint("请先开启 X 联动"); return }
        val panel = editor ?: return
        fun preview() {
            if (!ready() || editor !== panel || ScreenBridge.current !== service) return
            panel.revokePending()
            removeLayer()
            val ticket = ++epoch
            main.postDelayed({
                if (ticket != epoch || !ready() || editor !== panel) return@postDelayed
                service.capture { image, error ->
                    if (ticket != epoch || !ready() || editor !== panel || ScreenBridge.current !== service) {
                        image?.recycle()
                    } else if (image == null) {
                        panel.reportFill(error)
                        sheet()
                    } else {
                        val root = object : FrameLayout(ctx) {
                            override fun dispatchKeyEvent(e: KeyEvent): Boolean {
                                if (e.keyCode == KeyEvent.KEYCODE_BACK) {
                                    if (e.action == KeyEvent.ACTION_UP) sheet()
                                    return true
                                }
                                return super.dispatchKeyEvent(e)
                            }
                            override fun dispatchTouchEvent(e: MotionEvent): Boolean {
                                touch()
                                return super.dispatchTouchEvent(e)
                            }
                        }
                        root.addView(CropView(ctx, image, wholeFrame = wholeFrame) { bytes ->
                            if (ticket == epoch && editor === panel) {
                                if (bytes != null) panel.setImage(bytes)
                                sheet()
                            }
                        })
                        mount(root, params(-1,-1,true)) { sheet() }
                    }
                }
            }, 340)
        }
        if (wholeFrame && prefs.getBoolean("visualPreviewExplained", false)) {
            preview()
            return
        }
        show(AlertDialog.Builder(ctx)
            .setTitle(if (wholeFrame) "预览当前 X 画面？" else "圈选 X 画面？")
            .setMessage(if (wholeFrame) "每点一次「看图」只读取一帧，先在本机预览。你可以涂黑隐私或重新圈选。只有确认加入后，再点生成，才发给所选视觉模型。下次点看图直接预览。"
                else "只截一次。圈选后可遮挡隐私。点生成才会发送已确认的图片。")
            .setNegativeButton("取消", null)
            .setPositiveButton(if (wholeFrame) "本机预览" else "开始圈图") { _, _ ->
                if (wholeFrame) prefs.edit().putBoolean("visualPreviewExplained", true).apply()
                preview()
            }.create())
    }
    override fun copy(text:String,collapse:Boolean) {
        if (ctx.copyDraft(text) && collapse) collapse()
    }
    override fun fill(target: Target, english: String) = insert(target, english, allowStage = true)

    // Never put a rejected reply on the clipboard. A retry is permitted only
    // during focus handoff and only before any ACTION_SET_TEXT was attempted.
    private fun insert(target: Target, english: String, allowStage: Boolean) {
        if (!ready()) return
        val panel = editor ?: return
        val bridge = ScreenBridge.current ?: run {
            panel.reportFill(InsertResult.NO_ACCESS.message)
            sheet()
            return
        }
        panel.revokePending()
        removeLayer()
        val ticket = ++epoch
        val started = SystemClock.elapsedRealtime()
        fun attempt(number: Int) {
            if (ticket != epoch || !ready() || editor !== panel || ScreenBridge.current !== bridge) return
            if (SystemClock.elapsedRealtime() - started > 3000L) {
                panel.reportFill(InsertResult.WINDOW_PENDING.message)
                sheet()
                return
            }
            if (!panel.canInsert(target)) {
                panel.reportFill("内容或连接已变化，已停止填入，请重新确认")
                sheet()
                return
            }
            val outcome = bridge.insert(target, english)
            val delay = outcome.nextInspection(number, SystemClock.elapsedRealtime() - started)
            when {
                outcome == InsertResult.FILLED -> {
                    clear()
                    showBall()
                    hint(outcome.message)
                }
                outcome == InsertResult.UNVERIFIED -> {
                    hint(outcome.message)
                    showBall()
                }
                delay != null -> main.postDelayed({ attempt(number + 1) }, delay)
                allowStage && (outcome == InsertResult.OPEN_REPLY || outcome == InsertResult.RETRY) -> {
                    panel.stage(target, english)
                    showBall()
                    hint("打开这条帖子的空回复框，60 秒内点绿色箭头确认填入。长按撤销。")
                }
                else -> {
                    panel.reportFill(outcome.message)
                    sheet()
                }
            }
        }
        main.postDelayed({ attempt(0) }, 180)
    }
}
