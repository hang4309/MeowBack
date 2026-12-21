package dev.meowback.android

import android.content.*
import android.content.res.*
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.*
import android.os.Build
import android.os.PersistableBundle
import android.text.InputType
import android.view.*
import android.widget.*
import kotlin.math.roundToInt

fun Context.dp(n: Int): Int = (n * resources.displayMetrics.density).roundToInt()

class Palette(c: Context) {
    private val dark = c.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
    private fun tone(light: String, night: String) = Color.parseColor(if (dark) night else light)
    val bg = tone("#F6F7F2", "#111B1B")
    val card = tone("#FFFFFF", "#1F2C2C")
    val ink = tone("#132F2D", "#F2F6F1")
    val muted = tone("#506561", "#B1C6C1")
    val accent = tone("#00695A", "#007A67")
    val tint = tone("#DDF3E9", "#244A43")
    val line = tone("#D4DFD9", "#40524E")
    val warn = tone("#9D4022", "#FFAE86")
}

fun Context.box(color: Int, radius: Int = 16, stroke: Int = 0) = GradientDrawable().apply {
    setColor(color)
    cornerRadius = dp(radius).toFloat()
    if (stroke != 0) setStroke(dp(1), stroke)
}

fun Context.label(s: String, size: Int = 15, bold: Boolean = false, color: Int = Palette(this).ink) =
    TextView(this).apply {
        text = s
        textSize = size.toFloat()
        setTextColor(color)
        if (bold) typeface = Typeface.DEFAULT_BOLD
        setLineSpacing(0f, 1.09f)
    }

fun Context.btn(s: String, primary: Boolean = false, click: () -> Unit): Button {
    val p = Palette(this)
    val bg = box(if (primary) p.accent else p.tint, 14)
    return Button(this).apply {
        isAllCaps = false
        text = s
        setTextColor(if (primary) Color.WHITE else p.ink)
        textSize = 15f
        if (primary) typeface = Typeface.DEFAULT_BOLD
        minWidth = 0
        minimumWidth = 0
        minHeight = dp(44)
        minimumHeight = dp(44)
        stateListAnimator = null
        letterSpacing = 0f
        backgroundTintList = null
        background = RippleDrawable(ColorStateList.valueOf(0x3514AD8C), bg, null)
        setPadding(dp(14),dp(7),dp(14),dp(7))
        setOnClickListener { click() }
    }
}

fun Context.field(hintText: String, lines: Int = 1): EditText {
    val p = Palette(this)
    val bg = StateListDrawable().apply {
        addState(intArrayOf(android.R.attr.state_focused), box(p.card, 12, p.accent))
        addState(intArrayOf(), box(p.card, 12, p.line))
    }
    return EditText(this).apply {
        hint = hintText
        isSaveEnabled = false
        importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
        setHintTextColor(p.muted)
        setTextColor(p.ink)
        textSize = 16f
        minHeight = dp(48)
        gravity = Gravity.START or Gravity.CENTER_VERTICAL
        if (lines == 1) setSingleLine(true) else {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            maxLines = lines
        }
        backgroundTintList = null
        background = bg
        setPadding(dp(12),dp(10),dp(12),dp(10))
    }
}

fun Context.hint(s: String) = Toast.makeText(applicationContext, s, Toast.LENGTH_SHORT).show()
fun Context.cat(): Drawable = requireNotNull(getDrawable(R.drawable.cat))

interface Host {
    val ctx: Context
    val canReplaceSelection: Boolean get() = false
    fun replaceSelection(text: String) {}
    fun readPost() {}
    fun pendingChanged() {}
    fun linkSettings() = settings()
    fun collapse()
    fun expand()
    fun reposition() {}
    fun settings()
    fun capture()
    fun previewScreen() = capture()
    fun fill(target: Target, english: String)
    fun copy(text: String, collapse: Boolean)
}

fun Context.copyDraft(text: String): Boolean = runCatching {
    val draft = ClipData.newPlainText("MeowBack", text)
    draft.description.extras = PersistableBundle().apply { putBoolean("android.content.extra.IS_SENSITIVE", true) }
    getSystemService(ClipboardManager::class.java).setPrimaryClip(draft)
    if (Build.VERSION.SDK_INT < 33) hint("英文已复制，请自行粘贴")
    true
}.getOrElse { hint("无法复制，请重试"); false }

const val UPDATE_ACTION = "dev.meowback.android.UPDATE"
const val IDLE_MS = 600000L
@Suppress("UnspecifiedRegisterReceiverFlag")
fun Context.listen(receiver: BroadcastReceiver) {
    val system = IntentFilter(Intent.ACTION_SCREEN_OFF).apply { addAction(Intent.ACTION_USER_PRESENT) }
    if (Build.VERSION.SDK_INT >= 33) {
        registerReceiver(receiver, system, Context.RECEIVER_NOT_EXPORTED)
        registerReceiver(receiver, IntentFilter(UPDATE_ACTION), Context.RECEIVER_NOT_EXPORTED)
    } else {
        registerReceiver(receiver, system)
        registerReceiver(receiver, IntentFilter(UPDATE_ACTION), "$packageName.INTERNAL", null)
    }
}
