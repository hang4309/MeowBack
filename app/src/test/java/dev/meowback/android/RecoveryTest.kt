package dev.meowback.android

import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import org.junit.Assert.*
import org.junit.Test

/** Uses only synthetic data, a loopback server and the production request implementation. */
class RecoveryTest {
    private fun loopback(server: MockWebServer) = Api(Api.transport.newBuilder().addInterceptor { chain ->
        val request = chain.request()
        chain.proceed(request.newBuilder().url(server.url(request.url.encodedPath)).build())
    }.build())
    private val connection = Profile(model = "offline-test", stream = false)
    private val prompt = Prompt("这涨幅有点大", target = "Prices rose again.")

    @Test fun onlyAWakingWindowOrAnUnfocusedEditorCanTriggerAnExtraInspection() {
        assertEquals(setOf(InsertResult.RETRY, InsertResult.WINDOW_PENDING),
            InsertResult.entries.filter { it.mayRecheck }.toSet())
        assertFalse(InsertResult.UNVERIFIED.mayRecheck)
        assertFalse(InsertResult.FILLED.mayRecheck)
        assertFalse(InsertResult.NO_ACCESS.mayRecheck)
        assertFalse(InsertResult.WRONG_TARGET.mayRecheck)
        assertFalse(InsertResult.WINDOW_PENDING.message.contains("权限"))
    }

    @Test fun reinspectionHasAHardDeadlineAndCannotRepeatAWritingAttempt() {
        for (result in InsertResult.entries) {
            if (!result.mayRecheck) {
                for (attempt in 0..5) assertNull(result.nextInspection(attempt, 200L))
                continue
            }
            var elapsed = 180L
            repeat(4) { n -> elapsed += requireNotNull(result.nextInspection(n, elapsed)) }
            assertTrue(elapsed in 2000..3000)
            assertNull(result.nextInspection(4, elapsed))
            assertNull(result.nextInspection(0, 2800L))
            assertNull(result.nextInspection(0, 3100L))
        }
    }

    @Test fun doubleTapDuringASlowResponseThenCancelMakesOnlyOneHttpRequest() {
        MockWebServer().use { server ->
            server.start()
            server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE))
            val worker = Executors.newSingleThreadExecutor()
            val api = loopback(server)
            try {
                val pending = worker.submit<String> {
                    runCatching { api.run(connection, "fake", prompt) }.exceptionOrNull()?.message.orEmpty()
                }
                assertNotNull(server.takeRequest(5, TimeUnit.SECONDS))
                val second = runCatching { api.run(connection, "fake", prompt) }.exceptionOrNull()
                assertTrue(second?.message.orEmpty().contains("另一项请求"))
                api.cancel()
                assertTrue(pending.get(5, TimeUnit.SECONDS).contains("取消"))
                assertEquals(1, server.requestCount)
            } finally {
                api.cancel()
                worker.shutdownNow()
            }
        }
    }

    @Test fun droppedConnectionDoesNotReplayOrFallBackToABilledApi() {
        MockWebServer().use { server ->
            server.start()
            server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AFTER_REQUEST))
            val api = loopback(server)
            val result = runCatching { api.run(connection.copy(clientId = "local-plan"), "fake", prompt) }
            assertTrue(result.isFailure)
            assertEquals(1, server.requestCount)
            assertEquals("/v1/responses", server.takeRequest().path)
        }
    }

    @Test fun preventMistypedCredentialsAndMalformedSetupBeforeAnyRequest() {
        MockWebServer().use { server ->
            server.start()
            val api = loopback(server)
            for (key in listOf("", "   ", "fake key", "fake\nkey", "sk-猫")) {
                assertTrue(runCatching { api.run(connection, key, prompt) }.isFailure)
            }
            for (p in listOf(connection.copy(model = " "), connection.copy(base = "http://example.invalid/v1"),
                             connection.copy(base = "https://example.invalid/v1/responses"))) {
                assertTrue(runCatching { api.run(p, "fake", prompt) }.isFailure)
            }
            assertEquals(0, server.requestCount)
        }
    }

    @Test fun recipientTextAndFieldMatrixAllowsOnlyOneIntendedCombinationPerLanguage() {
        var trials = 0
        var allowed = 0
        val target = Target("@dev", "New price.")
        for ((heading, field) in listOf("Replying to " to "Post your reply", "正在回复 " to "回复", "正在回覆 " to "回覆")) {
            for (recipient in listOf("@dev", "@other", "@dev and @other", "")) {
                for (body in listOf("New price.", "New price?", "New price.…", "")) {
                    for (label in listOf(field, "search $field", "DM $field", "password $field")) {
                        for (count in 0..2) for (empty in listOf(false, true)) for (complete in listOf(false, true)) {
                            val pieces = listOf(Piece("@dev", 10), Piece(body, 20, body = true),
                                Piece(heading + recipient, 30))
                            val actual = TweetParser.canInsert(target, pieces, label, count, empty, complete)
                            val expected = recipient == "@dev" && body == target.text && label == field &&
                                count == 1 && empty && complete
                            assertEquals(listOf(heading, recipient, body, label, count, empty, complete).toString(),
                                expected, actual)
                            if (actual) allowed++
                            trials++
                        }
                    }
                }
            }
        }
        assertEquals(2304, trials)
        assertEquals(3, allowed)
    }
}
