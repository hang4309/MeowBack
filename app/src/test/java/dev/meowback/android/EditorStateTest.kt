package dev.meowback.android

import org.junit.Test
import org.junit.Assert.*

class EditorStateTest {
    @Test fun onlyOneActiveRequestAndOneCompletion() {
        val state = EditorState()
        val p = Profile(model = "test")
        val q = Prompt("你好")
        val request = requireNotNull(state.start(p, q))
        assertTrue(state.busy)
        assertNull(state.start(p, q))
        assertTrue(state.finish(request))
        assertFalse(state.busy)
        assertFalse(state.finish(request))
    }

    @Test fun editsAndScreenLockRejectDelayedEvents() {
        val state = EditorState()
        val p = Profile(model = "first")
        val q = Prompt("你好", author = "@first", target = "old post")
        val old = requireNotNull(state.start(p, q))
        state.cancel()
        val fresh = requireNotNull(state.start(p.copy(model = "second"), q.copy(author = "@other")))
        assertNotEquals(old.targetFingerprint, fresh.targetFingerprint)
        assertNotEquals(old.revision, fresh.revision)
        assertFalse(state.accepts(old))
        assertFalse(state.finish(old))
        assertTrue(state.accepts(fresh))
        state.reset()
        val next = requireNotNull(state.start(p, q))
        assertNotEquals(old.session, next.session)
        assertFalse(state.finish(fresh))
        assertTrue(state.finish(next))
    }

    @Test fun linksAreNotPostBodies() {
        assertTrue(isLinkOnly(" https://x.com/me/status/123 "))
        assertTrue(isLinkOnly("x.com/user/status/1\n https://t.co/share"))
        assertFalse(isLinkOnly("text https://x.com/example"))
        assertFalse(isLinkOnly("  "))
    }

    @Test fun priceIsKnownOnlyWithCompleteUsageAndRates() {
        val p = Profile(inPrice = 5.0, outPrice = 20.0)
        assertNull(profileEstimate(p, null))
        assertNull(profileEstimate(p.copy(inPrice = null), Usage(25, 100)))
        assertEquals(0.002125, requireNotNull(profileEstimate(p, Usage(25, 100))), 0.00000001)
    }
}
