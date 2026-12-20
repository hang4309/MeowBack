package dev.meowback.android

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.widget.Toast
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.math.BigInteger
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.security.KeyFactory
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.Signature
import java.security.spec.RSAPublicKeySpec
import java.util.Base64
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import kotlin.concurrent.thread

data class ChatAccount(val clientId: String, val email: String, val signedIn: Boolean)
private class AuthProblem(val userMessage: String) : Exception(userMessage)

internal object Oidc {
    const val issuer = "https://auth.openai.com"
    const val resource = "https://api.openai.com/v1"
    const val dynamic = "dynamic_agent_client"
    const val direct = "chatgpt.tokens.use.direct"
    const val scopes = "openid profile email offline_access resource.invoke $direct"
    private val rng = SecureRandom()
    private val decoder = Base64.getUrlDecoder()
    private fun encode(bytes: ByteArray) = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    fun random() = encode(ByteArray(32).also { rng.nextBytes(it) })
    fun challenge(verifier: String) = encode(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray()))
    fun now() = System.currentTimeMillis() / 1000

    fun authorize(host: String, client: String?, redirect: String, verifier: String, state: String,
                  nonce: String, prior: JSONObject?): String {
        val url = "$issuer/api/accounts/authorize".toHttpUrl().newBuilder()
            .addQueryParameter("client_id", client ?: dynamic)
            .addQueryParameter("ext_agent_host_id", host)
            .addQueryParameter("response_type", "code")
            .addQueryParameter("redirect_uri", redirect)
            .addQueryParameter("scope", scopes)
            .addQueryParameter("resource", resource)
            .addQueryParameter("state", state)
            .addQueryParameter("nonce", nonce)
            .addQueryParameter("code_challenge_method", "S256")
            .addQueryParameter("code_challenge", challenge(verifier))
        if (client == null) url.addQueryParameter("agent_name_hint", "MeowBack")
        else prior?.optString("id_token")?.takeIf { it.isNotEmpty() }?.let {
            url.addQueryParameter("id_token_hint", it)
        }
        return url.build().toString()
    }

    /** Ignore unrelated loopback requests. Never accept an ambiguous security parameter. */
    fun callback(path: String, state: String, client: String?): Pair<String, String>? {
        if (!path.startsWith("/auth/callback?") || '#' in path) return null
        val url = ("http://127.0.0.1" + path).toHttpUrl()
        fun parameter(key: String) = url.queryParameterValues(key).singleOrNull()
        if (parameter("state") != state) return null
        if ("iss" in url.queryParameterNames && parameter("iss") != issuer) return null
        if ("error" in url.queryParameterNames) throw AuthProblem("未获授权，请在 ChatGPT 登录时允许使用套餐。")
        val id = if ("client_id" in url.queryParameterNames) parameter("client_id") else client
        if (id == null || id == dynamic || !id.matches(Regex("[A-Za-z0-9._-]{1,256}")) ||
            (client != null && client != id)) throw AuthProblem("登录注册信息不匹配，请重新授权。")
        return id to (parameter("code")?.takeIf { it.isNotBlank() } ?: return null)
    }

    /** Only the issuer's fixed JWKS is used. Never follow a URL from a JWT header. */
    fun verify(token: String, jwks: JSONObject, client: String, nonce: String?, sub: String?): JSONObject {
        val parts = token.split('.')
        require(parts.size == 3)
        fun read(s: String) = JSONObject(String(decoder.decode(s), Charsets.UTF_8))
        val header = read(parts[0])
        require(header.getString("alg") == "RS256" && !header.has("crit"))
        val kid = header.getString("kid")
        val keys = jwks.getJSONArray("keys")
        val jwk = (0 until keys.length()).map { keys.getJSONObject(it) }.single {
            it.optString("kid") == kid && it.optString("kty") == "RSA" &&
                it.optString("use", "sig") == "sig" && it.optString("alg", "RS256") == "RS256"
        }
        fun component(name: String) = BigInteger(1, decoder.decode(jwk.getString(name)))
        val publicKey = KeyFactory.getInstance("RSA").generatePublic(RSAPublicKeySpec(component("n"), component("e")))
        val signature = Signature.getInstance("SHA256withRSA")
        signature.initVerify(publicKey)
        signature.update((parts[0] + "." + parts[1]).toByteArray(Charsets.US_ASCII))
        require(signature.verify(decoder.decode(parts[2])))
        val claims = read(parts[1])
        require(claims.getString("iss") == issuer)
        val audience = claims.get("aud")
        if (audience is JSONArray) {
            require((0 until audience.length()).any { audience.getString(it) == client })
            if (audience.length() > 1) require(claims.getString("azp") == client)
        } else require(audience == client)
        require(!claims.has("azp") || claims.getString("azp") == client)
        require(claims.getLong("exp") > now() && claims.optLong("nbf", 0) <= now() + 30)
        require(claims.optLong("iat", 0) <= now() + 30)
        if (nonce != null) require(claims.getString("nonce") == nonce)
        val subject = claims.get("sub")
        require(subject is String && subject.isNotBlank() && (sub == null || sub == subject))
        return claims
    }

    fun checkScope(scope: String) {
        if (direct !in scope.split(' ')) throw AuthProblem("此账号未授权使用 ChatGPT 套餐，请重新登录授权。")
    }
}

object ChatAuth {
    private val client = OkHttpClient.Builder().retryOnConnectionFailure(false)
        .followRedirects(false).followSslRedirects(false)
        .connectTimeout(10, TimeUnit.SECONDS).callTimeout(25, TimeUnit.SECONDS).build()
    private val locks = ConcurrentHashMap<String, Any>()
    private val main by lazy { Handler(Looper.getMainLooper()) }
    private const val ALIAS = "meowback.oidc.v1"
    private const val BASE = Oidc.issuer + "/api/accounts/oauth"
    private fun db(c: Context) = c.getSharedPreferences("oidc-v1", Context.MODE_PRIVATE)
    private fun account(id: String) = Profile(id = "chatgpt:$id", base = Oidc.issuer)
    private fun slot(id: String) = "registration.$id"
    private fun host(c: Context) = db(c).getString("host", null)
        ?: "urn:uuid:${UUID.randomUUID()}".also { check(db(c).edit().putString("host", it).commit()) }
    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        return (store.getKey(ALIAS, null) as? SecretKey) ?:
            KeyGenerator.getInstance("AES", "AndroidKeyStore").run {
                init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256).setRandomizedEncryptionRequired(true).build())
                generateKey()
            }
    }

    @Synchronized private fun load(c: Context, id: String): JSONObject {
        val sealed = db(c).getString(slot(id), null) ?: throw AuthProblem("请先登录 ChatGPT。")
        return JSONObject(Envelope.open(key(), account(id), sealed))
    }

    @Synchronized private fun save(c: Context, id: String, data: JSONObject) {
        val value = Envelope.seal(key(), account(id), data.toString())
        check(db(c).edit().putString(slot(id), value).commit())
    }

    @Synchronized fun accounts(c: Context): List<ChatAccount> =
        db(c).all.keys.filter { it.startsWith("registration.") }.sorted().map { name ->
            val id = name.removePrefix("registration.")
            runCatching {
                val record = load(c, id)
                ChatAccount(id, record.optString("email").ifEmpty { "ChatGPT" }, record.has("access_token"))
            }.getOrElse { ChatAccount(id, "本机凭据失效，请移除后重连", false) }
        }

    private class Attempt(val done: (String?, String) -> Unit) {
        var server: ServerSocket? = null
    }
    private var pending: Attempt? = null

    @Synchronized fun cancel() {
        val task = pending ?: return
        pending = null
        runCatching { task.server?.close() }
        main.post { task.done(null, "已取消登录。") }
    }

    @Synchronized private fun finish(task: Attempt, id: String?, message: String) {
        if (pending !== task) return
        pending = null
        runCatching { task.server?.close() }
        main.post { task.done(id, message) }
    }

    @Synchronized fun signIn(a: Activity, clientId: String?, done: (String?, String) -> Unit) {
        if (pending != null) {
            main.post { done(null, "已有登录正在进行，请先完成或取消。") }
            return
        }
        val c = a.applicationContext
        val task = Attempt(done)
        pending = task
        thread(name = "ChatGPT-sign-in") {
            try {
                val nonce = Oidc.random()
                val state = Oidc.random()
                val verifier = Oidc.random()
                val prior = clientId?.let { load(c, it) }
                val (id, code, redirect) = ServerSocket(0, 4, InetAddress.getByName("127.0.0.1")).use { socket ->
                    synchronized(this) {
                        check(pending === task)
                        task.server = socket
                    }
                    val callbackUrl = "http://127.0.0.1:${socket.localPort}/auth/callback"
                    val url = Oidc.authorize(host(c), clientId, callbackUrl, verifier, state, nonce, prior)
                    main.post {
                        if (synchronized(this) { pending === task }) {
                            try {
                                check(!a.isDestroyed && !a.isFinishing)
                                a.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE))
                            } catch (_: Exception) { finish(task, null, "请安装系统浏览器后重新登录。") }
                        }
                    }
                    val (issued, authCode) = await(socket, state, clientId)
                    Triple(issued, authCode, callbackUrl)
                }
                synchronized(this) {
                    check(pending === task)
                    if (clientId == null && db(c).contains(slot(id))) throw AuthProblem("该注册已存在，请从已保存的账号重新登录。")
                }
                val grant = tokens(FormBody.Builder().add("grant_type", "authorization_code")
                    .add("client_id", id).add("code", code).add("code_verifier", verifier)
                    .add("redirect_uri", redirect).add("resource", Oidc.resource).build())
                val record = validated(grant, id, prior, nonce)
                synchronized(this) {
                    check(pending === task)
                    save(c, id, record)
                    finish(task, id, "ChatGPT 套餐授权成功。")
                }
            } catch (e: Exception) {
                finish(task, null, safe(e))
            }
        }
    }

    private fun safe(e: Exception) = when (e) {
        is AuthProblem -> e.userMessage
        is SocketTimeoutException -> "请求超时，请重新登录。"
        is IOException -> "连接 OpenAI 失败，请检查网络或浏览器的本机访问权限。"
        else -> "账号校验或凭据存取失败，请检查系统时间并重新登录。"
    }

    private fun await(server: ServerSocket, state: String, id: String?): Pair<String, String> {
        val end = SystemClock.elapsedRealtime() + 300_000
        while (true) {
            val left = end - SystemClock.elapsedRealtime()
            if (left <= 0) throw SocketTimeoutException()
            server.soTimeout = left.toInt()
            server.accept().use { socket ->
                socket.soTimeout = 1800
                val response = try { receive(socket, state, id) }
                    catch (e: AuthProblem) { reply(socket, false); throw e }
                    catch (_: Exception) { null }
                reply(socket, response != null)
                if (response != null) return response
            }
        }
    }

    private fun receive(socket: Socket, state: String, id: String?): Pair<String, String>? {
        val input = socket.getInputStream().buffered()
        val deadline = SystemClock.elapsedRealtime() + 2500
        var count = 0
        fun line(): String {
            val line = StringBuilder()
            while (++count <= 32768 && SystemClock.elapsedRealtime() <= deadline) {
                val c = input.read()
                if (c == 10) return line.toString().removeSuffix("\r")
                require(c >= 0)
                line.append(c.toChar())
            }
            throw IOException()
        }
        val fields = line().split(' ')
        if (fields.size != 3 || fields[0] != "GET") return null
        var hosts = 0
        while (true) {
            val line = line()
            if (line.isEmpty()) break
            if (line.substringBefore(':').equals("Host", true)) {
                hosts++
                require(line.substringAfter(':').trim() == "127.0.0.1:${socket.localPort}")
            }
        }
        return if (hosts == 1) Oidc.callback(fields[1], state, id) else null
    }

    private fun reply(socket: Socket, ok: Boolean) {
        runCatching {
            val status = if (ok) "200 OK" else "400 Bad Request"
            val text = if (ok) "已收到授权，请返回喵击查看登录结果。"
                       else "未能完成此授权，请返回喵击。"
            val data = "HTTP/1.1 $status\r\nContent-Type: text/plain; charset=utf-8\r\n" +
                "Cache-Control: no-store\r\nReferrer-Policy: no-referrer\r\n" +
                "Content-Security-Policy: default-src 'none'\r\nConnection: close\r\n\r\n$text"
            socket.getOutputStream().write(data.toByteArray())
        }
    }

    private fun json(request: Request): JSONObject = client.newCall(request).execute().use { res ->
        if (res.code == 400 || res.code == 401 || res.code == 403)
            throw AuthProblem("授权已失效或未获许可，请重新登录 ChatGPT。")
        if (!res.isSuccessful) throw AuthProblem("OpenAI 登录服务暂不可用（${res.code}），请稍后重试。")
        JSONObject(res.peekBody(512 * 1024L).string())
    }
    private fun tokens(body: FormBody) = json(Request.Builder().url("$BASE/token").post(body).build())

    private fun validated(data: JSONObject, id: String, previous: JSONObject?, nonce: String?): JSONObject {
        val refresh = nonce == null
        val old = if (refresh) requireNotNull(previous) else JSONObject()
        val scope = data.optString("scope", old.optString("scope"))
        Oidc.checkScope(scope)
        require(data.getString("token_type").equals("Bearer", true))
        val claims = if (!refresh || data.has("id_token")) {
            val keys = json(Request.Builder().url("${Oidc.issuer}/.well-known/jwks.json").build())
            Oidc.verify(data.getString("id_token"), keys, id, nonce, previous?.getString("sub"))
        } else old
        val expires = data.getLong("expires_in")
        require(expires in 1..31_536_000L)
        val bearer = data.getString("access_token")
        require(bearer.isNotBlank())
        return JSONObject().put("sub", claims.getString("sub"))
            .put("email", claims.optString("email", old.optString("email")))
            .put("scope", scope).put("access_token", bearer)
            .put("expires", Oidc.now() + expires)
            .put("refresh_token", data.optString("refresh_token", old.optString("refresh_token")))
            .put("id_token", data.optString("id_token", old.optString("id_token")))
    }

    /** Refresh once per registration. Never lock user-interface operations across a network call. */
    fun access(c: Context, clientId: String): String = try {
        synchronized(locks.getOrPut(clientId) { Any() }) {
            val before = db(c).getString(slot(clientId), null)
            val record = load(c, clientId)
            if (!record.has("access_token")) throw AuthProblem("请重新登录 ChatGPT。")
            Oidc.checkScope(record.getString("scope"))
            if (record.getLong("expires") > Oidc.now() + 90) record.getString("access_token")
            else {
                val refresh = record.optString("refresh_token")
                if (refresh.isBlank()) throw AuthProblem("授权到期，请重新登录 ChatGPT。")
                val form = FormBody.Builder().add("grant_type", "refresh_token")
                    .add("client_id", clientId).add("refresh_token", refresh).add("resource", Oidc.resource).build()
                val updated = validated(tokens(form), clientId, record, null)
                synchronized(this) {
                    if (db(c).getString(slot(clientId), null) != before) throw AuthProblem("账号已更改，请重新选择。")
                    save(c, clientId, updated)
                }
                updated.getString("access_token")
            }
        }
    } catch (e: Exception) {
        throw IllegalStateException(safe(e))
    }

    fun signOut(c: Context, clientId: String) = drop(c.applicationContext, clientId, false)
    fun forget(c: Context, clientId: String) = drop(c.applicationContext, clientId, true)

    @Synchronized private fun drop(c: Context, id: String, remove: Boolean) {
        cancel()
        val record = runCatching { load(c, id) }.getOrNull()
        val refresh = record?.optString("refresh_token").orEmpty()
        try {
            if (remove || record == null) db(c).edit().remove(slot(id)).apply()
            else save(c, id, JSONObject().put("sub", record.getString("sub")).put("email", record.optString("email")))
        } catch (_: Exception) {
            db(c).edit().remove(slot(id)).apply()
        }
        if (refresh.isEmpty()) return
        thread(name = "ChatGPT-sign-out") {
            val body = FormBody.Builder().add("client_id", id).add("token", refresh)
                .add("token_type_hint", "refresh_token").build()
            val request = Request.Builder().url("$BASE/revoke").post(body).build()
            for (attempt in 0..1) {
                if (attempt > 0) Thread.sleep(1200)
                val status = runCatching { client.newCall(request).execute().use { it.code } }.getOrDefault(0)
                if (status == 200) return@thread
                if (status in 100..499) break
            }
            main.post { Toast.makeText(c, "已在本机退出。远程撤销未确认，可到 ChatGPT 设置断开连接。", Toast.LENGTH_LONG).show() }
        }
    }
}
