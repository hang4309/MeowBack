package dev.meowback.android

import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.OkHttpClient
import org.json.JSONObject
import java.io.InterruptedIOException
import org.junit.*
import org.junit.Assert.*

class ApiTest {
    private val server = MockWebServer()
    @Before fun before() { server.start() }
    @After fun after() { server.shutdown() }

    // Only JVM test code changes routing. Intercept before DNS and pin the request to loopback.
    private fun client():OkHttpClient = Api.transport.newBuilder().addInterceptor { chain ->
        val r=chain.request()
        assertTrue(r.url.isHttps)
        chain.proceed(r.newBuilder().url(server.url(r.url.encodedPath)).build())
    }.build()
    private fun api()=Api(client())
    private val profile=Profile(model="demo", stream=false)
    private val q=Prompt("这下真自由了",target="We cut the quota in half.",author="@example")
    private val valid="""{"status":"ok","questionZh":"","items":[{"kind":"faithful","en":"That is freedom.","zh":"这就叫自由。"},{"kind":"short","en":"So free!","zh":"好自由！😹"},{"kind":"idiomatic","en":"Love that freedom.","zh":"真爱这自由。"}]}"""
    private fun reply(t:String=valid)="""{"status":"completed","output":[{"type":"message","content":[{"type":"output_text","text":${JSONObject.quote(t)}}]}],"usage":{"input_tokens":73,"output_tokens":112}}"""
    private fun enqueue(s:String) = server.enqueue(MockResponse().setBody(s))
    private fun body() = JSONObject(server.takeRequest().body.readUtf8())
    private fun failure(block:()->Any):String {
        val ex=runCatching(block).exceptionOrNull()
        check(ex!=null)
        return ex.message.orEmpty()
    }

    @Test fun directAndCompatibility() {
        val app=api()
        enqueue(reply())
        val first=app.run(profile.copy(base="https://example.org/prefix/v1///",vision=true), "fake-A",
            q.copy(image=byteArrayOf(1,2,3)))
        assertEquals("short",first.items.last().kind)
        assertEquals(Usage(73,112),first.usage)
        val request=server.takeRequest()
        assertEquals("/prefix/v1/responses",request.path)
        assertEquals("Bearer fake-A",request.getHeader("Authorization"))
        val payload=JSONObject(request.body.readUtf8())
        assertFalse(payload.getBoolean("store"))
        assertFalse(payload.has("temperature"))
        assertFalse(payload.has("max_output_tokens"))
        val schema=payload.getJSONObject("text").getJSONObject("format")
        assertTrue(schema.getBoolean("strict"))
        assertFalse(schema.getJSONObject("schema").getBoolean("additionalProperties"))
        val msg=payload.getJSONArray("input").getJSONObject(0).getJSONArray("content")
        assertEquals("We cut the quota in half.",JSONObject(msg.getJSONObject(0).getString("text")).getJSONObject("target").getString("text"))
        assertEquals("data:image/jpeg;base64,AQID",msg.getJSONObject(1).getString("image_url"))

        enqueue("""{"choices":[{"finish_reason":"stop","message":{"content":${JSONObject.quote(valid)}}}],"usage":{"prompt_tokens":73,"completion_tokens":112}}""")
        val second=app.run(profile.copy(responses=false, maxTokens=1000,legacy=true, base="https://example.net/v2"),"fake-B",q)
        assertEquals(first,second)
        val chat=server.takeRequest()
        assertEquals("/v2/chat/completions",chat.path)
        assertEquals("Bearer fake-B",chat.getHeader("Authorization"))
        val body=JSONObject(chat.body.readUtf8())
        assertEquals(1000,body.getInt("max_tokens"))
        assertTrue(body.getJSONObject("response_format").has("json_schema"))
    }

    @Test fun longMainPostOrderedThreadAndImagesUseBothWireFormats() {
        val prompt = q.copy(
            target = "原帖😸".repeat(7500), quote = "引用 A", parents = listOf("上文一", "上文二"),
            thread = listOf(Target("@two", "第一段", "引用 B", true), Target("@one", "第二段\n😾")),
            image = byteArrayOf(1,2,3), extraImages = listOf(byteArrayOf(-119), byteArrayOf(4), byteArrayOf(5))
        )
        val expected = listOf("jpeg;base64,AQID", "png;base64,iQ==", "jpeg;base64,BA==", "jpeg;base64,BQ==")
        for (responses in listOf(true, false)) {
            enqueue(if (responses) reply() else
                """{"choices":[{"finish_reason":"stop","message":{"content":${JSONObject.quote(valid)}}}]}""")
            api().run(profile.copy(responses = responses, vision = true), "dummy", prompt)
            val payload = body()
            val user = if (responses) payload.getJSONArray("input").getJSONObject(0)
                else payload.getJSONArray("messages").getJSONObject(1)
            val content = user.getJSONArray("content")
            assertEquals(5, content.length())
            val text = JSONObject(content.getJSONObject(0).getString("text"))
            assertEquals(prompt.target, text.getJSONObject("target").getString("text"))
            assertEquals(prompt.author, text.getJSONObject("target").getString("author"))
            assertEquals(prompt.quote, text.getString("quote"))
            assertEquals("上文二", text.getJSONArray("parents").getString(1))
            val thread = text.getJSONArray("thread")
            assertEquals(2, thread.length())
            prompt.thread.forEachIndexed { index, t ->
                val post = thread.getJSONObject(index)
                assertEquals(setOf("author", "text", "quote"), post.keys().asSequence().toSet())
                assertEquals(t.author, post.getString("author"))
                assertEquals(t.text, post.getString("text"))
                assertEquals(t.quote, post.getString("quote"))
            }
            expected.forEachIndexed { index, suffix ->
                val item = content.getJSONObject(index + 1)
                assertEquals(if (responses) "input_image" else "image_url", item.getString("type"))
                val url = if (responses) item.getString("image_url") else item.getJSONObject("image_url").getString("url")
                assertEquals("data:image/$suffix", url)
            }
        }
    }

    @Test fun standaloneAndBackTranslationExcludeEverySourceEvenWithOldAttachments() {
        val prompt = q.copy(
            target = "private-main", author = "@private-main", quote = "private-quote",
            parents = listOf("private-parent"), thread = listOf(Target("@private-user","private-text")),
            image = byteArrayOf(1,2,3), extraImages = listOf(byteArrayOf(4,5))
        )
        for (responses in listOf(true, false)) for (mode in listOf("translateBack","standalone")) {
            val output = if (mode == "translateBack") """{"zh":"真的？"}""" else valid
            enqueue(if (responses) reply(output) else
                """{"choices":[{"finish_reason":"stop","message":{"content":${JSONObject.quote(output)}}}]}""")
            api().run(profile.copy(responses = responses, vision = false), "dummy",
                prompt.copy(mode = mode, previousEnglish = "Really?"))
            val packet = body()
            assertFalse(packet.toString().contains("private-"))
            assertFalse(packet.toString().contains("data:image"))
            val user = if (responses) {
                val content = packet.getJSONArray("input").getJSONObject(0).getJSONArray("content")
                assertEquals(1, content.length())
                JSONObject(content.getJSONObject(0).getString("text"))
            } else JSONObject(packet.getJSONArray("messages").getJSONObject(1).getString("content"))
            for (field in listOf("target", "quote", "parents", "thread")) assertFalse(user.has(field))
            if (mode == "translateBack") assertEquals(1, user.length())
        }
    }

    @Test fun aggregateTextBoundsIncludeAuthorsAndQuotesAndRejectBeforeNetwork() {
        val full = "a".repeat(30000)
        val exact = q.copy(target = full, author = "@a", quote = full, parents = listOf("p".repeat(6000)),
            thread = listOf(Target("@b", "c".repeat(8995), "q")))
        assertNull(exact.materialError())
        assertNull(q.copy(thread = List(12) { Target("@user", full.take(50)) }).materialError())
        assertNull(q.copy(thread = listOf(Target("@b",full,full))).materialError())
        val bad = listOf(
            exact.copy(author = "@aa"),
            exact.copy(thread = listOf(exact.thread.first().copy(author = "@bb"))),
            q.copy(target = full + "x"), q.copy(quote = full + "x"),
            q.copy(thread = listOf(Target("@b", full + "x"))),
            q.copy(thread = listOf(Target("@b", "x", full + "x"))),
            q.copy(thread = List(13) { Target("@b", "x") }),
            q.copy(parents = listOf("x".repeat(6001))),
            q.copy(intentZh = "x".repeat(6001))
        )
        for (prompt in bad) {
            assertNotNull(prompt.materialError())
            assertEquals(prompt.materialError(), failure { api().run(profile, "dummy", prompt) })
        }
        assertEquals(0, server.requestCount)
    }

    @Test fun perImageAndCombinedLimitsAreCheckedBeforeSendingAnything() {
        val mib = 1024 * 1024
        val large = ByteArray(3 * mib)
        val exact = q.copy(image = large, extraImages = listOf(large, ByteArray(2 * mib)))
        assertNull(exact.materialError())
        val bad = listOf(
            exact.copy(extraImages = exact.extraImages + listOf(byteArrayOf(1))),
            q.copy(image = ByteArray(3 * mib + 1)),
            q.copy(extraImages = listOf(ByteArray(0))),
            q.copy(image = byteArrayOf(1), extraImages = List(4) { byteArrayOf(2) }),
            q.copy(extraImages = List(5) { byteArrayOf(1) })
        )
        for (prompt in bad) {
            assertNotNull(prompt.materialError())
            assertEquals(prompt.materialError(), failure { api().run(profile.copy(vision = true), "dummy", prompt) })
        }
        val extraOnly = q.copy(extraImages = listOf(byteArrayOf(1)))
        assertTrue(failure { api().run(profile, "dummy", extraOnly) }.contains("支持图片"))
        assertEquals(0, server.requestCount)
    }

    @Test fun streamsSplitIntoSingleBytesWithMultilineData() {
        val parts=valid.chunked(34)
        for (r in listOf(false,true)) {
            val data=buildString {
                append(": ping\r\n\r\n")
                for (part in parts) {
                    val str=JSONObject.quote(part)
                    if (r) append("event: response.output_text.delta\r\ndata: {\r\ndata: \"delta\":$str}\r\n\r\n")
                    else append("data: {\"choices\":[{\"delta\":{\"content\":$str}}]}\n\n")
                }
                if (r) append("data: {\"type\":\"response.completed\",\"response\":${reply()}}\n\n")
                else append("""data: {"choices":[{"delta":{},"finish_reason":"stop"}]}

data: {"choices":[],"usage":{"prompt_tokens":73,"completion_tokens":112}}

data: [DONE]

""")
            }
            server.enqueue(MockResponse().setChunkedBody(data,1))
            val events=mutableListOf<Int>()
            val result=api().run(profile.copy(responses=r, stream=true),"dummy",q) { events.add(it) }
            assertEquals(valid.length,events.last())
            assertEquals("好自由！😹",result.items.last().zh)
            assertEquals(Usage(73,112),result.usage)
        }
    }

    @Test fun planUsageRequiresOfficialBaseAndCatalogOrdering() {
        val p=profile.copy(clientId="test-client",temp=1.0,maxTokens=456,responses=false)
        val app=api()
        failure { app.planModels(p.copy(base="https://example.org/v1"),"fake") }
        failure { app.run(p.copy(base="https://api.openai.com/v1/other"),"fake",q) }
        failure { app.planModels(p.copy(clientId=null),"fake") }
        assertEquals(0,server.requestCount)
        enqueue("""{"models":[{"slug":"z","display_name":"Z","visibility":"list"},{"slug":"hidden","visibility":"hide"},{"slug":"a","display_name":"A","visibility":"list"}]}""")
        assertEquals(listOf("z" to "Z","a" to "A"),app.planModels(p,"dummy"))
        assertEquals("/v1/models",server.takeRequest().path)
        enqueue("data: {\"type\":\"response.completed\",\"response\":${reply()}}\n\n")
        assertEquals(3,app.run(p,"dummy",q).items.size)
        val r=server.takeRequest()
        assertEquals("/v1/responses",r.path)
        val json=JSONObject(r.body.readUtf8())
        assertTrue(json.getBoolean("stream"))
        assertFalse(json.getBoolean("store"))
        assertEquals(setOf("stream","store","model","input","instructions"),json.keys().asSequence().toSet())
    }

    @Test fun limitsAndErrorsAreSafe() {
        for (u in listOf("http://localhost","https://a.test/v1/responses","https://@a.test","https://a.test?a","https://k@a.test/x","https://a.test/v1/chat/completions","https://a.test/#key"))
            failure { Api.normalizeBase(u) }
        val app=api()
        val codes=listOf(302,401,403,404,429,503)
        for (code in codes) {
            server.enqueue(MockResponse().setResponseCode(code).setBody("secret")
                .setHeader("Location",server.url("/do-not-follow")).setHeader("Retry-After","17"))
            val msg=failure { app.run(profile,"fake-secret",q) }
            assertTrue(msg.contains(code.toString()))
            assertFalse(msg.contains("secret"))
            if (code==429) assertTrue(msg.contains("17"))
        }
        assertEquals(codes.size,server.requestCount)
        val timeout=Api(Api.transport.newBuilder().addInterceptor { throw InterruptedIOException("secret") }.build())
        assertTrue(failure { timeout.run(profile,"dummy",q) }.contains("超时"))
    }

    @Test fun strictResultAndTruncation() {
        val app=api()
        for (s in listOf("{}", valid.dropLast(3),valid+"...",valid.replace("So free!","That is freedom."),
            valid.replace("short","x"),valid.replace("status","x"),valid.replace("So free!",""),
            valid.replace("So free!","bad\\nline"),valid.replaceFirst("{","{\"extra\":\"bad\","),
            valid.replaceFirst("{","{\"status\":\"ok\","))) {
            enqueue(reply(s))
            failure { app.run(profile,"dummy",q) }
        }
        enqueue("""{"output":[{"type":"message","content":[{"type":"refusal"}]}]}""")
        assertTrue(failure { app.run(profile,"dummy",q) }.contains("拒绝"))
        enqueue("data: {\"type\":\"response.output_text.delta\",\"delta\":${JSONObject.quote(valid)}}\n\n")
        failure { app.run(profile.copy(stream=true),"dummy",q) }
        enqueue("""{"status":"incomplete"}""")
        failure { app.run(profile,"dummy",q) }
        enqueue("data: {\"choices\":[{\"delta\":{\"content\":${JSONObject.quote(valid)}}}]}\n\ndata: [DONE]\n\n")
        failure { app.run(profile.copy(stream=true,responses=false),"dummy",q) }
    }

    @Test fun translateStandaloneAndClarify() {
        val app=api()
        enqueue(reply("""{"zh":"哪里自由了？"}"""))
        val back=app.run(profile,"dummy",q.copy(mode="translateBack",previousEnglish="Free?"))
        assertEquals("哪里自由了？",back.zh)
        assertFalse(body().toString().contains("quota"))
        enqueue("""{"output":[{"type":"message","content":[{"type":"output_text","text":"{\"status\":\"clarify\",\"questionZh\":\"谁？\",\"items\":[]}"}]}]}""")
        val ask=app.run(profile,"dummy",q.copy(mode="standalone",image=byteArrayOf(1)))
        assertEquals("谁？",ask.question)
        assertNull(ask.usage)
        assertFalse(body().toString().contains("quota"))
        app.cancel()
        assertTrue(failure { app.run(profile,"dummy",q) }.contains("取消"))
        assertEquals(2,server.requestCount)
    }

    @Test fun missingModelListDoesNotBlockManualIdOrLeakContent() {
        val app=api()
        server.enqueue(MockResponse().setResponseCode(404).setBody("do-not-print"))
        assertTrue(failure { app.models(profile,"dummy") }.contains("404"))
        assertEquals("/v1/models",server.takeRequest().path)
        val fence="\u0060\u0060\u0060"
        enqueue(reply(fence+"json\n"+valid+"\n"+fence))
        val manual=app.run(profile.copy(format="text"),"dummy",q)
        assertEquals(3,manual.items.size)
        val submitted=body()
        assertFalse(submitted.has("text"))
        assertEquals("demo",submitted.getString("model"))
        failure { app.run(profile,"dummy",q.copy(image=byteArrayOf(1))) }
        failure { app.run(profile,"dummy",q.copy(intentZh="")) }
        failure { app.run(profile,"dummy",q.copy(parents=listOf("a","b","c"))) }
        assertEquals(2,server.requestCount)
    }
}
