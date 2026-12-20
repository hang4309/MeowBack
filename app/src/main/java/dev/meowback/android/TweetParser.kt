package dev.meowback.android

/** Immutable, short-lived data independent of Android. Never put source nodes in a draft. */
data class Target(val author: String, val text: String, val quote: String = "", val certain: Boolean = false)

internal data class Piece(
    val value: String,
    val top: Int,
    val left: Int = 0,
    val group: Int = 0,
    val quoted: Boolean = false,
    val merged: Boolean = false,
    val clipped: Boolean = false
)

internal object TweetParser {
    private val user = Regex("""(?<![\w@])@[A-Za-z0-9_]{1,15}(?![\w@])""")
    private val action = Regex("""(?i)^(?:[0-9.,万KMB]+\s*)?(?:repl(?:y|ies)|reposts?|retweets?|bookmarks?|likes?|views?|share|more|follow|following|home|explore|notifications|messages|for you|post|回复|喜欢|转推|转帖|查看|分享|主页|关注|通知|私信|推荐|书签|更多)(?:[ ,，:：]*[0-9.,万KMB]+)?$""")
    private val time = Regex("""(?i)^\s*[·•,，]?\s*(?:now|just now|刚刚|\d+\s*(?:s|m|h|d|mo|y|seconds?|minutes?|hours?|days?|秒钟?|分钟|小时|天)(?: ago|前)?|[a-z]{3} \d{1,2})\s*$""")
    private val more = Regex("""(?i)show more|read more|展开全文|显示更多|…$|\.\.\.$""")
    private val quote = Regex("""(?i)^(?:quote(?:d)?(?: (?:post|tweet))?|引用(?:推文|帖子)?)[：:]?$""")
    private val replying = Regex("""(?i)^(?:replying to|回复给|正在回复|回复)\s*[:：]?\s*(@[a-z0-9_]{1,15})[.。]?\s*$""")
    private val denyEditor = Regex("""(?i)search|query|direct.?message|private|message|(?:^|[_ /])dm(?:[_ /]|$)|url|address|password|搜索|私信|消息|网址|地址|密码""")
    private val replyEditor = Regex("""(?i)\brepl(?:y|ies)\b|[_/]reply(?:_|$)|回复|回覆""")
    private val spaces = Regex("\\s+")

    fun parse(parts: List<Piece>, incomplete: Boolean = false): List<Target> {
        val blocks = mutableListOf<Target>()
        val pieces = parts.sortedWith(compareBy<Piece>({ it.top }, { it.left }))
            .distinctBy { Triple(it.value.trim(), it.group, it.top / 6) }
        var ambiguous = incomplete || pieces.any { it.clipped || it.merged }
        var group = 0
        var author = ""
        var quoting = false
        val body = linkedSetOf<String>()
        val quoted = linkedSetOf<String>()
        fun finish() {
            val text = body.joinToString("\n")
            if (text.isNotBlank()) {
                blocks += Target(author, text, quoted.joinToString("\n"))
            } else if (author.isNotEmpty() || quoted.isNotEmpty()) ambiguous = true
            author = ""
            body.clear()
            quoted.clear()
            quoting = false
        }
        for (p in pieces) {
            if (p.group != group) {
                finish()
                group = p.group
            }
            for (raw in p.value.lineSequence()) {
                val s = raw.trim()
                if (s.isEmpty() || time.matches(s) || replying.matches(s)) continue
                if (more.containsMatchIn(s)) ambiguous = true
                if (quote.matches(s)) {
                    ambiguous = true
                    quoting = true
                    continue
                }
                if (action.matches(s)) continue
                val handle = user.find(s)
                val suffix = handle?.let { s.substring(it.range.last + 1).trim() }.orEmpty()
                val header = handle != null && handle.range.first <= 65 &&
                    (suffix.isEmpty() || time.matches(suffix) || (p.merged && suffix.first() in ",，·"))
                if (p.quoted || quoting) {
                    quoted.add(s)
                    continue
                }
                if (header) {
                    if (author.isNotEmpty() && author != handle!!.value) finish()
                    // A standalone display name before the first handle is not itself a post.
                    if (author.isEmpty() && body.isNotEmpty()) {
                        if (body.size == 1 && body.first().length <= 48) body.clear()
                        else finish()
                    }
                    author = handle!!.value
                    if (suffix.isNotEmpty() && !time.matches(suffix)) {
                        body.add(suffix.trimStart(' ', ',', '，', '·'))
                        ambiguous = true
                    }
                } else {
                    if (user.containsMatchIn(s)) ambiguous = true
                    body.add(s)
                }
            }
        }
        finish()
        return blocks.distinct().map { b ->
            b.copy(certain = !ambiguous && blocks.size == 1 && b.author.isNotEmpty() &&
                b.text.length <= 6000 && b.quote.isEmpty() && group != 0)
        }
    }

    /** A reply heading alone is never evidence that this is the intended post. */
    fun canInsert(
        target: Target, visible: List<Piece>, editorLabel: String,
        editorCount: Int, empty: Boolean, complete: Boolean
    ): Boolean {
        if (!complete || editorCount != 1 || !empty || !user.matches(target.author)) return false
        if (denyEditor.containsMatchIn(editorLabel) || !replyEditor.containsMatchIn(editorLabel)) return false
        val labels = visible.flatMap { it.value.lines() }.map { it.trim() }
        val headings = labels.filter { Regex("""(?i)^(?:replying to|回复给|正在回复|回复)\s*[:：]?\s*@""").containsMatchIn(it) }
        val replyTo = headings.singleOrNull()?.let { replying.matchEntire(it)?.groupValues?.get(1) } ?: return false
        if (!replyTo.equals(target.author, ignoreCase = true)) return false
        val original = parse(visible).singleOrNull() ?: return false
        if (!target.author.equals(original.author, ignoreCase = true)) return false
        fun norm(s: String) = s.trim().replace(spaces, " ")
        val expected = norm(target.text)
        val actual = norm(original.text)
        // Refuse shortened or already ambiguous fragments, even when they share a prefix.
        return expected.isNotEmpty() && expected == actual && !more.containsMatchIn(actual) &&
            norm(target.quote) == norm(original.quote)
    }
}
