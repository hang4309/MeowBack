package dev.meowback.android

import org.junit.Test
import org.junit.Assert.*

class TweetParserTest {
    private fun row(value: String, y: Int, group: Int = 1) = Piece(value, y, group = group)

    @Test fun threeRowsWithQuotationAndActionNoise() {
        val blocks = TweetParser.parse(listOf(
            row("For you", 0, 0), row("@alpha", 10), row("8h", 15),
            row("Price: 32", 20), row("Price: 32", 20), row("52 likes", 25),
            row("Ben @bravo · 2h", 50, 2), row("I disagree.", 60, 2),
            row("Quote", 70, 2), row("@quoted", 80, 2), row("Prices will double.", 90, 2),
            row("@charlie", 110, 3), row("72 to 74", 120, 3), row("分享", 130, 3)
        ))
        assertEquals(listOf(
            Target("@alpha", "Price: 32"),
            Target("@bravo", "I disagree.", "@quoted\nPrices will double."),
            Target("@charlie", "72 to 74")
        ), blocks)
    }

    @Test fun conservativeAutoSelect() {
        val good = listOf(row("@sample", 0), row("Our quota was halved.", 15))
        assertTrue(TweetParser.parse(good).single().certain)
        assertFalse(TweetParser.parse(good, true).single().certain)
        assertFalse(TweetParser.parse(good + row("Show more", 30)).single().certain)
        assertFalse(TweetParser.parse(listOf(row("Missing author", 10))).single().certain)
        assertFalse(TweetParser.parse(listOf(row("@merged\nExample", 0).copy(merged = true))).single().certain)
        assertFalse(TweetParser.parse(good + row("Quoted", 40).copy(quoted = true)).single().certain)
    }

    private val post = Target("@sample", "Our quota was halved.")
    private val visible = listOf(row("@sample", 10), row(post.text, 20), row("Replying to @sample", 35))
    private fun ok(
        pieces: List<Piece> = visible, label: String = "Post your reply", count: Int = 1,
        empty: Boolean = true, complete: Boolean = true
    ) = TweetParser.canInsert(post, pieces, label, count, empty, complete)

    @Test fun acceptsOnlyUnambiguousReply() {
        assertTrue(ok())
        assertTrue(ok(visible.dropLast(1) + row("正在回复 @sample", 35), "回复"))
        assertFalse(ok(visible.dropLast(1)))
        assertFalse(ok(visible.takeLast(1)))
        assertFalse(ok(visible.dropLast(1) + row("Replying to @another", 35)))
        assertFalse(ok(visible + row("Replying to @another", 45)))
        assertFalse(ok(visible + row("Other post", 50, 2)))
        assertFalse(ok(visible.map { if (it.value == post.text) it.copy(value = "Other text") else it }))
    }

    @Test fun failClosedWhenUnsafe() {
        assertFalse(ok(count = 0))
        assertFalse(ok(count = 2))
        assertFalse(ok(empty = false))
        assertFalse(ok(complete = false))
        for (name in listOf("search", "message_reply", "地址栏回复", "DM reply", "Compose", "私信 回复"))
            assertFalse(name, ok(label = name))
    }
}
