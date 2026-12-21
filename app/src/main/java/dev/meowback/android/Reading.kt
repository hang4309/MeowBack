package dev.meowback.android

import android.icu.text.BreakIterator
import java.util.Locale

/** Show both ends so that similar openings don't hide different conclusions. */
internal fun excerpt(text: String, limit: Int = 102): String {
    val s = text.replace('\n', ' ').replace('\r', ' ').trim()
    if (s.length <= limit) return s
    val breaks = BreakIterator.getCharacterInstance(Locale.ROOT)
    breaks.setText(s)
    val head = breaks.preceding(limit * 2 / 3 + 1).coerceAtLeast(0)
    val tail = breaks.following(s.length - limit / 3 - 1)
    return s.take(head) + " … " + if (tail < 0) "" else s.substring(tail)
}

internal fun Target.samePostAs(other: Target): Boolean =
    author.equals(other.author, true) && text == other.text && quote == other.quote

internal fun Target.cardLabel(): String {
    val tags = listOfNotNull(if (partial) "片段" else null, if (media) "图片说明" else null,
        if (quote.isNotBlank()) "含引用" else null, if (text.length > 280) "${text.length} 字符" else null)
    val who = author.ifBlank { "未显示作者" }
    return (listOf(who) + tags).joinToString(" · ") + "\n" + excerpt(text)
}

/** Keep independently attributed pieces. Never infer a reply target from the added context. */
internal fun newMaterial(pinned: Target?, existing: List<Target>, incoming: List<Target>): List<Target> {
    val accepted = mutableListOf<Target>()
    for (t in incoming) {
        if (t.text.isBlank() || pinned?.samePostAs(t) == true ||
            existing.any(t::samePostAs) || accepted.any(t::samePostAs)) continue
        accepted.add(t)
    }
    return accepted
}
