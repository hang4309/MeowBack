package dev.meowback.android

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import javax.crypto.KeyGenerator

class ProfileTest {
    @Test fun metadataRoundTrip() {
        val profiles = listOf(
            Profile(name = "主力", model = "test", format = "text", clientId = "registration-1"),
            Profile(name = "兼容", model = "test-2", responses = false, temp = 0.4, maxTokens = 211,
                legacy = true, inPrice = 1.5, outPrice = 4.0, vision = true)
        )
        val stored = JSONArray(profiles.map { it.metadata() }).toString()
        val values = JSONArray(stored)
        assertEquals(profiles, List(values.length()) { Profile.from(values.getJSONObject(it)) })
        for (word in listOf("secret", "access_token", "refresh_token", "cipher", "apiKey")) {
            assertFalse(stored.contains(word))
        }
    }

    @Test fun planCannotUseArbitraryHostsOrOptions() {
        val profile = Profile(clientId = "registration-1", format = "text")
        profile.checkPlan()
        val invalid = listOf(
            profile.copy(base = "https://example.test/v1"), profile.copy(base = profile.base + "/untrusted"),
            profile.copy(responses = false), profile.copy(clientId = null), profile.copy(format = "json"),
            profile.copy(stream = false), profile.copy(temp = 0.1), profile.copy(maxTokens = 100),
            profile.copy(inPrice = 0.01)
        )
        for (row in invalid) assertTrue(runCatching { row.checkPlan() }.isFailure)
    }

    @Test fun ciphertextBoundToEndpointAndProfile() {
        val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        val first = Profile(model = "one")
        val second = Profile(model = "two")
        val a = Envelope.seal(key, first, "fixture-alpha")
        val b = Envelope.seal(key, second, "fixture-beta")
        assertNotEquals(a, Envelope.seal(key, first, "fixture-alpha"))
        assertFalse(a.contains("fixture-alpha"))
        assertEquals("fixture-alpha", Envelope.open(key, first, a))
        assertEquals("fixture-beta", Envelope.open(key, second, b))
        assertTrue(runCatching { Envelope.open(key, first, b) }.isFailure)
        assertTrue(runCatching { Envelope.open(key, first.copy(base = "https://example.test/v1"), a) }.isFailure)
        assertTrue(runCatching { Envelope.open(key, first.copy(base = first.base + "/other"), a) }.isFailure)
    }

    @Test fun usageDoesNotRepriceOrTreatMissingAsFree() {
        val j = JSONObject()
        val p = Profile(inPrice = 1.0, outPrice = 2.0)
        Counters.add(j, p, Usage(100, 20))
        Counters.add(j, p.copy(inPrice = 3.0), Usage(200, 10))
        assertEquals(2L, j.getLong("calls"))
        assertEquals(300L, j.getLong("in"))
        assertEquals(30L, j.getLong("out"))
        assertEquals(0.00076, j.getDouble("cost"), 1e-12)
        Counters.add(j, p, null)
        assertTrue(Counters.summary(j).contains("费用未知"))
        assertTrue(Counters.summary(j).contains("用量不全"))
        val k = JSONObject()
        Counters.add(k, Profile(), Usage(10, 2))
        assertTrue(Counters.summary(k).contains("费用未知"))
    }
}
