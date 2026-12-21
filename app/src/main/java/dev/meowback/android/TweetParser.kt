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
    val clipped: Boolean = false,
    val body: Boolean = false
)

internal object TweetParser {
    private val user = Regex("""(?<![\w@])@[A-Za-z0-9_]{1,15}(?![\w@])""")
    private val action = Regex("""(?i)^(?:[0-9.,万萬KMB]+\s*)?(?:repl(?:y|ies)|reposts?|retweets?|bookmarks?|likes?|views?|share|more|follow|following|home|explore|notifications|messages|for you|post|verified(?: account)?|cancel|post your reply|tweet your reply|回复|回覆|喜欢|转推|转帖|查看|分享|主页|关注|通知|私信|推荐|书签|更多|已认证|帖子|取消|发布回复|發佈回覆|撰写回复|发帖|·|•)(?:[ ,，:：]*[0-9.,万萬KMB]+)?$""")
    private val time = Regex("""(?i)^\s*[·•,，]?\s*(?:now|just now|刚刚|\d+\s*(?:s|m|h|d|mo|y|seconds?|minutes?|hours?|days?|秒钟?|分钟|小时|天)(?: ago|前)?|[a-z]{3} \d{1,2})\s*$""")
    private val more = Regex("""(?i)show more|read more|展开全文|显示更多|…$|\.\.\.$""")
    private val quote = Regex("""(?i)^(?:quote(?:d)?(?: (?:post|tweet))?|引用(?:推文|帖子)?)[：:]?$""")
    private val prefix = """(?:replying\s+to|(?:正在)?(?:回复|回覆)(?:给|給)?)\s*[:：]?\s*"""
    private val replying = Regex("""(?i)^$prefix(@[a-z0-9_]{1,15})[.。]?\s*$""")
    private val replyStart = Regex("""(?i)^$prefix@""")
    private val splitHeading = Regex("""(?i)^(?:replying\s+to|(?:正在)(?:回复|回覆)(?:给|給)?|(?:回复|回覆)(?:给|給))\s*[:：]?$""")
    private val denyEditor = Regex("""(?i)search|query|direct.?message|private|message|(?:^|[_ /])dm(?:[_ /]|$)|url|address|password|搜索|搜尋|私信|私訊|消息|网址|地址|密码""")
    private val replyEditor = Regex("""(?i)\brepl(?:y|ies|ying)\b|(?:^|[_/ ])reply(?:_|$)|回复|回覆""")
    private val spaces = Regex("\\s+")
    private val controls = Regex("[\u200e\u200f\u2066-\u2069]")

    /** Keep reply recipient metadata separate from both quoted handles and post text. */
    private data class Lines(val content: List<Piece>, val recipients: List<String>)
    private fun lines(parts: List<Piece>): Lines {
        val sorted = parts.sortedWith(compareBy<Piece>({ it.top }, { it.left }))
            .distinctBy { Triple(it.value.trim(), it.group, it.top / 6) }
            .flatMap { part ->
                if (part.body) listOf(part.copy(value = part.value.trim()))
                else part.value.lines().map { part.copy(value = it.replace(controls, "").trim()) }
            }.filter { it.value.isNotEmpty() }
        val recipients = mutableListOf<String>()
        val content = mutableListOf<Piece>()
        var i = 0
        while (i < sorted.size) {
            val part = sorted[i++]
            val value = part.value
            if (part.body || part.quoted) {
                content.add(part)
                continue
            }
            if (splitHeading.matches(value)) {
                val next = sorted.getOrNull(i)
                if (next != null && !next.quoted && !next.body && user.matches(next.value)) {
                    recipients.add(next.value)
                    i++
                } else recipients.add("")
            } else if (replyStart.containsMatchIn(value)) {
                // Empty sentinel for partial/multi-recipient headings. Never accept one for a write.
                recipients.add(replying.matchEntire(value)?.groupValues?.get(1).orEmpty())
            } else content.add(part)
        }
        return Lines(content, recipients)
    }

    fun parse(parts: List<Piece>, incomplete: Boolean = false): List<Target> =
        parseLines(lines(parts), incomplete)

    private fun parseLines(lines: Lines, incomplete: Boolean, forWrite: Boolean = false): List<Target> {
        val blocks = mutableListOf<Target>()
        var ambiguous = incomplete
        var group = 0
        var author = ""
        var identities = 0
        var quoting = false
        var grouped = false
        var explicitBody = false
        var merged = false
        val body = mutableListOf<String>()
        val quoted = mutableListOf<String>()
        fun finish() {
            val text = body.joinToString("\n")
            if (text.isNotBlank()) {
                blocks += Target(author, text, quoted.joinToString("\n"))
            } else if (author.isNotEmpty() || quoted.isNotEmpty()) ambiguous = true
            author = ""
            body.clear()
            quoted.clear()
            quoting = false
            explicitBody = false
        }
        for (p in lines.content) {
            val s = p.value
            if (!p.body && (time.matches(s) || action.matches(s))) continue
            if (p.group != group) {
                finish()
                group = p.group
            }
            if (p.clipped || more.containsMatchIn(s)) ambiguous = true
            if (!p.body && quote.matches(s)) {
                ambiguous = true
                quoting = true
                continue
            }
            if (p.quoted || quoting) {
                quoted.add(s)
                continue
            }
            if (p.body) {
                explicitBody = true
                grouped = true
                body.add(s)
                continue
            }
            val handle = user.find(s)
            val suffix = handle?.let { s.substring(it.range.last + 1).trim() }.orEmpty()
            val header = handle != null && handle.range.first <= 65 &&
                (suffix.isEmpty() || time.matches(suffix) || (p.merged && suffix.first() in ",，·"))
            if (header) {
                if (author.isNotEmpty() && (author != handle!!.value || body.isNotEmpty())) finish()
                // A standalone display name before the first handle is not itself a post.
                if (author.isEmpty() && body.isNotEmpty()) {
                    if (body.size == 1 && body.first().length <= 48 && !explicitBody) body.clear()
                    else finish()
                }
                if (author.isEmpty()) identities++
                author = handle!!.value
                grouped = grouped || group != 0
                if (suffix.isNotEmpty() && !time.matches(suffix)) {
                    // A merged accessibility description can contain a timestamp and the post.
                    val text = suffix.trimStart(' ', ',', '，', '·')
                    val separator = text.indexOfAny(charArrayOf(',', '，'))
                    body.add(if (separator > 0 && time.matches(text.take(separator)))
                        text.substring(separator + 1).trim() else text)
                    ambiguous = true
                }
            } else {
                if (user.containsMatchIn(s)) ambiguous = true
                body.add(s)
            }
            if (p.merged) merged = true
        }
        finish()
        // A dangling second handle (for example, another recipient without a post)
        // must not vanish in finish() or be conflated by distinct() when matching a write.
        if (forWrite && (identities != 1 || blocks.size != 1)) return emptyList()
        return blocks.distinct().map { b ->
            val paired = lines.recipients.singleOrNull()?.equals(b.author, true) == true
            b.copy(certain = !ambiguous && blocks.size == 1 && b.author.isNotEmpty() &&
                b.text.length <= 6000 && b.quote.isEmpty() && (grouped && !merged || paired) &&
                (lines.recipients.isEmpty() || paired))
        }
    }

    fun forbiddenEditor(label: String): Boolean = denyEditor.containsMatchIn(label)
    fun isReplyEditor(label: String): Boolean = !forbiddenEditor(label) && replyEditor.containsMatchIn(label)

    private fun matches(target: Target, data: Lines): Boolean {
        if (!user.matches(target.author)) return false
        val original = parseLines(data, incomplete = false, forWrite = true).singleOrNull() ?: return false
        if (!target.author.equals(original.author, ignoreCase = true)) return false
        fun norm(s: String) = s.trim().replace(spaces, " ")
        val expected = norm(target.text)
        val actual = norm(original.text)
        return expected.isNotEmpty() && expected == actual && !more.containsMatchIn(actual) &&
            norm(target.quote) == norm(original.quote)
    }

    fun stillVisible(target: Target, visible: List<Piece>): Boolean =
        user.matches(target.author) && parse(visible).any { candidate ->
            candidate.author.equals(target.author, true) && candidate.text == target.text &&
                candidate.quote == target.quote
        }

    /** A reply heading alone is never evidence that this is the intended post. */
    fun canInsert(
        target: Target, visible: List<Piece>, editorLabel: String,
        editorCount: Int, empty: Boolean, complete: Boolean
    ): Boolean {
        if (!complete || editorCount != 1 || !empty || !isReplyEditor(editorLabel)) return false
        val data = lines(visible)
        if (visible.any { it.clipped && !action.matches(it.value.trim()) }) return false
        val recipient = data.recipients.singleOrNull() ?: return false
        if (!recipient.equals(target.author, ignoreCase = true)) return false
        if (user.findAll(editorLabel).any { !it.value.equals(recipient, true) }) return false
        return matches(target, data)
    }
}
