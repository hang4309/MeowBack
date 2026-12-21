package dev.meowback.android

/** Immutable, short-lived data independent of Android. Never put source nodes in a draft. */
data class Target(
    val author: String, val text: String, val quote: String = "", val certain: Boolean = false,
    val partial: Boolean = false, val media: Boolean = false
)

/** A UTF-16 budget must not cut between the two code units of an emoji. */
internal fun clippedText(value: String, limit: Int): String {
    if (value.length <= limit) return value
    if (limit <= 0) return ""
    val end = if (value[limit - 1].isHighSurrogate() && value[limit].isLowSurrogate()) limit - 1 else limit
    return value.substring(0, end)
}

internal data class Piece(
    val value: String,
    val top: Int,
    val left: Int = 0,
    val group: Int = 0,
    val quoted: Boolean = false,
    val merged: Boolean = false,
    val clipped: Boolean = false,
    val body: Boolean = false,
    val media: Boolean = false
)

internal object TweetParser {
    private const val MAX_TEXT = 30_000
    private val user = Regex("""(?<![\w@])@[A-Za-z0-9_]{1,15}(?![\w@])""")
    private val action = Regex("""(?i)^(?:[0-9.,万萬KMB]+\s*)?(?:repl(?:y|ies)|reposts?|retweets?|bookmarks?|likes?|views?|shares?|show this thread|show replies|translate post|translate tweet|more|follow|following|home|explore|notifications|messages|for you|post|verified(?: account)?|cancel|post your reply|tweet your reply|回复|回覆|喜欢|转推|转帖|查看|分享|主页|关注|通知|私信|推荐|书签|更多|已认证|已認證|轉發|轉推|轉帖|讚|次查看|次浏览|次瀏覽|浏览|瀏覽|收藏|显示此对话|翻译帖子|翻譯貼文|帖子|取消|发布回复|發佈回覆|撰写回复|发帖|·|•)(?:[ ,，:：]*[0-9.,万萬KMB]+)?$""")
    private val time = Regex("""(?i)^\s*[·•,，]?\s*(?:now|just now|刚刚|\d+\s*(?:s|m|h|d|mo|y|seconds?|minutes?|hours?|days?|mins?|hrs?|weeks?|months?|years?|秒钟?|分钟|小时|小時|天)(?:\s*ago|前)?|[a-z]{3} \d{1,2})\s*$""")
    private val more = Regex("""(?i)show more|read more|展开全文|展開全文|显示更多|顯示更多|…$|\.\.\.$""")
    private val quote = Regex("""(?i)^(?:quote(?:d)?(?: (?:post|tweet))?|引用(?:推文|帖子)?)[：:]?$""")
    private val prefix = """(?:replying\s+to|(?:正在)?(?:回复|回覆)(?:给|給)?)\s*[:：]?\s*"""
    private val replying = Regex("""(?i)^$prefix(@[a-z0-9_]{1,15})[.。]?\s*$""")
    private val replyStart = Regex("""(?i)^$prefix@""")
    private val splitHeading = Regex("""(?i)^(?:replying\s+to|(?:正在)(?:回复|回覆)(?:给|給)?|(?:回复|回覆)(?:给|給))\s*[:：]?$""")
    private val denyEditor = Regex("""(?i)search|query|direct.?message|private|message|(?:^|[_ /])dm(?:[_ /]|$)|url|address|password|搜索|搜尋|私信|私訊|消息|网址|地址|密码""")
    private val replyEditor = Regex("""(?i)\brepl(?:y|ies|ying)\b|(?:^|[_/ ])reply(?:_|$)|回复|回覆""")
    private val spaces = Regex("\\s+")
    private val controls = Regex("[\u200e\u200f\u2066-\u2069]")

    private val compactMetric = Regex(
        """(?i)^(?:[\d.,]+[KMB万萬]?\s*(?:repl(?:y|ies)|reposts?|retweets?|quotes?|bookmarks?|likes?|views?|shares?|次查看|次浏览|次瀏覽|条回复|次转帖|个喜欢)|(?:reply|replies|reposts?|likes?|views?)\s*[:：]\s*[\d.,]+[KMB万萬]?)$"""
    )
    private val verified = Regex("""(?i)^(?:verified(?: account)?|已认证|已認證|blue verified)$""")

    /** A single Android description can include author, timestamp, prose and metrics.
     * Never split real post text on commas or use the inferred body as a recipient. */
    private fun expand(piece: Piece): List<Piece> {
        if (piece.body || piece.quoted || piece.media)
            return listOf(piece.copy(value = piece.value.trim(), body = piece.body || piece.media))
        val rows = piece.value.lineSequence().map { it.replace(controls, "").trim() }
            .filter { it.isNotEmpty() }.toList()
        if (!piece.merged) return rows.map { piece.copy(value = it) }
        val result = mutableListOf<Piece>()
        for (line in rows) {
            val handle = user.find(line)
            val suffix = handle?.let { line.substring(it.range.last + 1).trim() }.orEmpty()
            if (handle == null || handle.range.first > 100 || (suffix.isEmpty() || suffix.first() !in ",，·") ||
                replyStart.containsMatchIn(line)) {
                result += piece.copy(value = line)
                continue
            }
            val tail = suffix.trimStart(' ', ',', '，', '·')
            val fields = tail.split(',', '，')
            var first = 0
            while (first < fields.size && verified.matches(fields[first].trim())) first++
            val stamped = first < fields.size && time.matches(fields[first].trim())
            if (stamped) first++
            // Leave ordinary sentences containing "@name, ..." intact.
            if (!stamped && handle.range.first != 0 &&
                !line.take(handle.range.first).trimEnd().endsWith(',') &&
                !line.take(handle.range.first).trimEnd().endsWith('，')) {
                result += piece.copy(value = line)
                continue
            }
            result += piece.copy(value = handle.value)
            var end = fields.size
            while (end > first && compactMetric.matches(fields[end - 1].trim())) end--
            if (first < end) {
                val startIndex = (0 until first).sumOf { fields[it].length + 1 }
                val endIndex = tail.length - (end until fields.size).sumOf { fields[it].length + 1 }
                val prose = tail.substring(startIndex, endIndex).trim()
                if (prose.isNotEmpty()) result += piece.copy(value = prose, body = true)
            }
        }
        return result
    }

    /** Keep reply recipient metadata separate from both quoted handles and post text. */
    private data class Lines(val content: List<Piece>, val recipients: List<String>, val unsafeHeading: Boolean)
    private fun lines(parts: List<Piece>): Lines {
        val sorted = parts.sortedWith(compareBy<Piece>({ it.top }, { it.left }))
            .distinctBy { it.copy(value = it.value.trim(), top = it.top / 6, left = 0) }
            .flatMap(::expand).filter { it.value.isNotEmpty() }
        val recipients = mutableListOf<String>()
        val content = mutableListOf<Piece>()
        var unsafeHeading = false
        var sawBody = false
        var i = 0
        while (i < sorted.size) {
            val part = sorted[i++]
            val value = part.value
            if (part.body || part.quoted) {
                if (part.body && !part.quoted) sawBody = true
                content.add(part)
                continue
            }
            val split = splitHeading.matches(value)
            val joined = replyStart.containsMatchIn(value)
            if (split || joined) {
                if (part.merged || !sawBody) unsafeHeading = true
            } else if (!action.matches(value) && !time.matches(value) && !compactMetric.matches(value)) {
                if (user.containsMatchIn(value)) sawBody = false
                else sawBody = true
            }
            if (split) {
                val next = sorted.getOrNull(i)
                if (next != null && !next.quoted && !next.body && user.matches(next.value)) {
                    recipients.add(next.value)
                    i++
                } else recipients.add("")
            } else if (joined) {
                // Empty sentinel for partial/multi-recipient headings. Never accept one for a write.
                recipients.add(replying.matchEntire(value)?.groupValues?.get(1).orEmpty())
            } else content.add(part)
        }
        return Lines(content, recipients, unsafeHeading)
    }

    fun parse(parts: List<Piece>, incomplete: Boolean = false): List<Target> =
        parseLines(lines(parts), incomplete)

    private fun parseLines(lines: Lines, incomplete: Boolean, forWrite: Boolean = false): List<Target> {
        val blocks = mutableListOf<Target>()
        var ambiguous = incomplete || lines.unsafeHeading
        var partial = false
        var media = false
        var uncertainIdentity = false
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
            val quoteText = quoted.joinToString("\n")
            if (text.isNotBlank()) {
                blocks += Target(author, clippedText(text, MAX_TEXT), clippedText(quoteText, MAX_TEXT),
                    partial = partial || incomplete || text.length > MAX_TEXT || quoteText.length > MAX_TEXT, media = media)
            } else if (quoteText.isNotBlank()) {
                blocks += Target("", clippedText(quoteText, MAX_TEXT), partial = true, media = media)
                ambiguous = true
            } else if (author.isNotEmpty()) ambiguous = true
            partial = false
            media = false
            author = ""
            body.clear()
            quoted.clear()
            quoting = false
            explicitBody = false
        }
        for ((index, p) in lines.content.withIndex()) {
            val s = p.value
            if (!p.body && !p.quoted && (time.matches(s) || action.matches(s) || compactMetric.matches(s))) continue
            if (p.group != group) {
                finish()
                group = p.group
            }
            if (p.clipped || more.containsMatchIn(s)) partial = true
            if (p.media) media = true
            if (p.merged) merged = true
            if (!p.body && !p.quoted && quote.matches(s)) {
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
            val header = handle != null && handle.range.first <= 100 &&
                (suffix.isEmpty() || time.matches(suffix))
            if (header) {
                // An untagged sentence ending in a mention is not evidence of a new author.
                if (author.isNotEmpty() && handle!!.range.first > 0 && suffix.isEmpty()) {
                    ambiguous = true
                    uncertainIdentity = true
                    body += s
                    continue
                }
                if (author.isNotEmpty() && (author != handle!!.value || body.isNotEmpty())) finish()
                // A standalone display name before the first handle is not itself a post.
                if (author.isEmpty() && body.isNotEmpty()) {
                    if (body.size == 1 && body.first().length <= 48 && !explicitBody) body.clear()
                    else finish()
                }
                if (author.isEmpty()) identities++
                author = handle!!.value
                grouped = grouped || group != 0
            } else {
                // On some builds the next row's display name is a sibling immediately
                // before its handle. Do not append it to the previous post.
                val next = lines.content.getOrNull(index + 1)
                if (body.isNotEmpty() && author.isNotEmpty() && next != null && !next.body &&
                    !next.quoted && next.group == p.group && next.top == p.top &&
                    user.matches(next.value) && s.length <= 80 && !user.containsMatchIn(s)) {
                    finish()
                    continue
                }
                if (user.containsMatchIn(s)) ambiguous = true
                body.add(s)
            }
        }
        finish()
        // A dangling second handle (for example, another recipient without a post)
        // must not vanish in finish() or be conflated by distinct() when matching a write.
        if (forWrite && (identities != 1 || blocks.size != 1 || uncertainIdentity ||
            lines.unsafeHeading || blocks.single().partial || blocks.single().media)) return emptyList()
        return blocks.distinct().map { b ->
            val paired = lines.recipients.singleOrNull()?.equals(b.author, true) == true
            b.copy(certain = !ambiguous && blocks.size == 1 && b.author.isNotEmpty() &&
                !b.partial && !b.media && b.quote.isEmpty() && (grouped && !merged || paired) &&
                (lines.recipients.isEmpty() || paired))
        }
    }

    fun forbiddenEditor(label: String): Boolean = denyEditor.containsMatchIn(label)
    fun isReplyEditor(label: String): Boolean = !forbiddenEditor(label) && replyEditor.containsMatchIn(label)

    private fun matches(target: Target, data: Lines): Boolean {
        if (!user.matches(target.author) || target.partial || target.media) return false
        val original = parseLines(data, incomplete = false, forWrite = true).singleOrNull() ?: return false
        if (!target.author.equals(original.author, ignoreCase = true)) return false
        fun norm(s: String) = s.trim().replace(spaces, " ")
        val expected = norm(target.text)
        val actual = norm(original.text)
        return expected.isNotEmpty() && expected == actual && !more.containsMatchIn(actual) &&
            norm(target.quote) == norm(original.quote)
    }

    fun stillVisible(target: Target, visible: List<Piece>): Boolean =
        !target.partial && !target.media && user.matches(target.author) && parse(visible).any { candidate ->
            !candidate.partial && !candidate.media && candidate.author.equals(target.author, true) && candidate.text == target.text &&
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
