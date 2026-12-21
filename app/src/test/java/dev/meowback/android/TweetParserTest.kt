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

    @Test fun composerWithoutExposedRowIdStillHasAnUnambiguousTarget() {
        val pieces = listOf(
            row("Cancel", 1, 0), row("Reply", 1, 0), row("Sample", 10, 0),
            row("@sample", 16, 0), row("The price went up again.", 30, 0),
            row("Replying to @sample", 50, 0)
        )
        val target = TweetParser.parse(pieces).single()
        assertEquals(Target("@sample", "The price went up again.", certain = true), target)
        assertTrue(TweetParser.canInsert(target, pieces, "reply_text Post your reply", 1, true, true))
        val wrong = pieces.dropLast(1) + row("Replying to @else", 50, 0)
        assertFalse(TweetParser.parse(wrong).single().certain)
        assertFalse(TweetParser.canInsert(target, wrong, "reply_text", 1, true, true))
    }

    @Test fun composerCanSplitTheRecipientIntoTwoLabels() {
        for (heading in listOf("正在回复", "回复给", "Replying to", "正在回覆")) {
            val pieces = visible.dropLast(1) + row(heading, 35, 0) +
                row("\u2066@Sample\u2069", 35, 0).copy(left = 120)
            assertEquals(post.copy(certain = true), TweetParser.parse(pieces).single())
            assertTrue(heading, ok(pieces, "reply_text"))
        }
        assertFalse(ok(visible.dropLast(1) + row("Replying to", 35, 0) + row("@another", 37, 0)))
        assertFalse(ok(visible + row("Replying to @sample and @else", 40)))
        assertFalse(ok(visible, "Replying to @else"))
        assertFalse(ok(visible + row("@else", 45)))
        assertFalse(ok(visible + row("@sample", 50, 2) + row(post.text, 60, 2)))
    }

    @Test fun multilinePostAndMergedDescriptionsKeepTheirLineBreaks() {
        val text = "Prices rise.\nAgain."
        val pieces = listOf(row("Sample @sample · 4h", 0), row(text, 15), row("Replying to @sample", 30, 0))
        val target = Target("@sample", text, certain = true)
        assertEquals(target, TweetParser.parse(pieces).single())
        val merged = listOf(row("@sample\n$text", 0).copy(merged = true), row("Replying to @sample", 50, 0))
        assertEquals(target, TweetParser.parse(merged).single())
        assertTrue(TweetParser.canInsert(target, merged, "发布回复", 1, true, true))
        val compact = listOf(row("Sample, @sample, 5h, Prices rise, again.", 0).copy(merged = true))
        assertEquals("Prices rise, again.", TweetParser.parse(compact).single().text)
    }

    @Test fun postBodyResourcePreventsMentionsFormattingAndCountsFromChangingTheTarget() {
        val text = "Replying to @someone\n@another\nFavorite\n42 views"
        val parts = listOf(
            row("@sample", 0, 0), row(text, 16, 0).copy(body = true),
            row("2 likes", 35, 0), row("Replying to @sample", 50, 0)
        )
        val target = Target("@sample", text, certain = true)
        assertEquals(target, TweetParser.parse(parts).single())
        assertTrue(TweetParser.canInsert(target, parts, "写下你的回复", 1, true, true))
        assertFalse(TweetParser.canInsert(target, parts.dropLast(1), "写下你的回复", 1, true, true))
        assertFalse(ok(visible.dropLast(1) + row("Replying to @sample", 35).copy(quoted = true)))
    }

    @Test fun followingPostFromSameAuthorRemainsSeparate() {
        val parts = visible.take(2) + row("@sample", 50) + row("But not for everyone.", 66)
        assertEquals(listOf(post, Target("@sample", "But not for everyone.")), TweetParser.parse(parts))
        assertTrue(TweetParser.stillVisible(post, parts))
        assertFalse(TweetParser.stillVisible(post.copy(author = "@x"), parts))
        assertFalse(ok(parts + row("Replying to @sample", 88)))
    }

    @Test fun refuseAmbiguousOrPrivateEditorsAndClippedContent() {
        assertFalse(ok(visible.map { if (it.value == post.text) it.copy(clipped = true) else it }))
        assertFalse(ok(visible.map { if (it.value == post.text) it.copy(value = it.value + "…") else it }))
        assertFalse(ok(label = "post_reply private"))
        assertFalse(ok(label = "搜索回复"))
        assertFalse(ok(label = "私訊 回覆"))
        assertTrue(ok(label = "tweet_reply_text"))
        assertTrue(ok(label = "回覆"))
    }
}
