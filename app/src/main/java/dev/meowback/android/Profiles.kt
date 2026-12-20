package dev.meowback.android

import android.content.Context
import android.content.Intent
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import org.json.JSONArray
import org.json.JSONObject
import java.security.KeyStore
import java.time.LocalDate
import java.util.Base64
import java.util.Locale
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

data class Profile(
    val id: String = UUID.randomUUID().toString(),
    val name: String = "",
    val base: String = "https://api.openai.com/v1",
    val model: String = "",
    val responses: Boolean = true,
    val vision: Boolean = false,
    val format: String = "schema",
    val stream: Boolean = true,
    val temp: Double? = null,
    val maxTokens: Int? = null,
    val legacy: Boolean = false,
    val inPrice: Double? = null,
    val outPrice: Double? = null,
    val clientId: String? = null
) {
    internal fun checkPlan() {
        require(!clientId.isNullOrBlank() && responses && stream && format == "text" &&
            base == "https://api.openai.com/v1" && temp == null && maxTokens == null && !legacy &&
            inPrice == null && outPrice == null) { "ChatGPT 连接设置不正确，请重新选择账号。" }
    }

    internal fun metadata(): JSONObject = JSONObject()
        .put("id", id).put("name", name).put("base", base).put("model", model)
        .put("responses", responses).put("vision", vision).put("format", format)
        .put("stream", stream).put("temp", temp).put("limit", maxTokens)
        .put("legacy", legacy).put("input", inPrice).put("output", outPrice).put("client", clientId)

    companion object {
        internal fun from(j: JSONObject) = Profile(
            j.getString("id"), j.getString("name"), j.getString("base"), j.getString("model"),
            j.getBoolean("responses"), j.getBoolean("vision"), j.getString("format"),
            j.getBoolean("stream"), j.optDouble("temp").takeIf { it.isFinite() },
            j.optInt("limit").takeIf { it > 0 }, j.getBoolean("legacy"),
            j.optDouble("input").takeIf { it.isFinite() }, j.optDouble("output").takeIf { it.isFinite() },
            j.optString("client", "").takeIf { it.isNotEmpty() }
        )
    }
}

// The AndroidKeyStore key never leaves the device. Each profile has its own alias.
// Separate helpers allow JVM tests of the ID + endpoint binding without a device.
internal object Envelope {
    private fun aad(p: Profile) = (p.id + "\u0000" + p.base).toByteArray()
    fun seal(k: SecretKey, p: Profile, secret: String): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, k)
        cipher.updateAAD(aad(p))
        check(cipher.iv.size == 12)
        val bytes = secret.toByteArray()
        return try {
            Base64.getEncoder().encodeToString(cipher.iv + cipher.doFinal(bytes))
        } finally { bytes.fill(0) }
    }

    fun open(k: SecretKey, p: Profile, source: String): String {
        val bytes = Base64.getDecoder().decode(source)
        require(bytes.size > 28)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, k, GCMParameterSpec(128, bytes, 0, 12))
        cipher.updateAAD(aad(p))
        val out = cipher.doFinal(bytes, 12, bytes.size - 12)
        return try { String(out, Charsets.UTF_8) } finally { out.fill(0) }
    }
}

private object SecretVault {
    private fun store() = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
    private fun alias(p: Profile) = "mb.credentials." + p.id
    fun remove(p: Profile) = store().deleteEntry(alias(p))
    fun seal(p: Profile, secret: String): String {
        val k = runCatching { store().getKey(alias(p), null) as? SecretKey }.getOrNull()
            ?: KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
                init(KeyGenParameterSpec.Builder(alias(p),
                    KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256).setRandomizedEncryptionRequired(true).build())
                generateKey()
            }
        return Envelope.seal(k, p, secret)
    }
    fun open(p: Profile, source: String) =
        Envelope.open(store().getKey(alias(p), null) as SecretKey, p, source)
}

// Prices are applied at request time. A later model or price edit must not
// silently change the estimated cost of previous requests.
internal object Counters {
    fun add(j: JSONObject, p: Profile, u: Usage?) {
        j.put("calls", j.optLong("calls") + 1)
        if (u == null) j.put("missing", true)
        else {
            j.put("in", j.optLong("in") + u.input)
            j.put("out", j.optLong("out") + u.output)
        }
        if (u == null || p.inPrice == null || p.outPrice == null) j.put("unknown", true)
        else j.put("cost", j.optDouble("cost", 0.0) + (u.input * p.inPrice + u.output * p.outPrice) / 1e6)
    }
    fun summary(j: JSONObject): String {
        val count = j.optLong("calls")
        if (count == 0L) return "暂无记录"
        val qty = if (j.optBoolean("missing")) "用量不全" else "入 ${j.optLong("in")} / 出 ${j.optLong("out")}"
        val cost = if (j.optBoolean("unknown")) "费用未知" else "约 $" + String.format(Locale.US, "%.6f", j.optDouble("cost"))
        return "$count 次 · $qty · $cost"
    }
}

object Profiles {
    private fun prefs(c: Context) = c.getSharedPreferences("connections", Context.MODE_PRIVATE)
    private fun stats(c: Context) = c.getSharedPreferences("totals", Context.MODE_PRIVATE)
    private fun slot(image: Boolean) = if (image) "vision" else "text"
    private fun signal(c: Context) {
        c.sendBroadcast(Intent("dev.meowback.android.UPDATE").setPackage(c.packageName))
    }

    @Synchronized
    fun all(c: Context): List<Profile> = runCatching {
        val json = JSONArray(prefs(c).getString("profiles", "[]") ?: "[]")
        List(json.length()) { Profile.from(json.getJSONObject(it)) }
    }.getOrDefault(emptyList())

    @Synchronized
    fun active(c: Context, image: Boolean): Profile? {
        val id = prefs(c).getString(slot(image), null)
        return all(c).firstOrNull { it.id == id && (!image || it.vision) }
    }

    @Synchronized
    fun select(c: Context, id: String, image: Boolean) {
        if (all(c).none { it.id == id && (!image || it.vision) }) return
        prefs(c).edit().putString(slot(image), id).apply()
        signal(c)
    }

    fun key(c: Context, p: Profile): String {
        check(all(c).any { it.id == p.id && it.base == p.base && it.clientId == p.clientId }) {
            "连接已更改，请重新选择。"
        }
        if (p.clientId != null) {
            p.checkPlan()
            return ChatAuth.access(c, p.clientId)
        }
        return try {
            SecretVault.open(p, requireNotNull(prefs(c).getString("cipher." + p.id, null)))
        } catch (_: Exception) {
            throw IllegalStateException("密钥失效或连接已更改，请编辑连接并重新输入密钥。")
        }
    }
    @Synchronized
    internal fun usePlan(c: Context, p: Profile) {
        p.checkPlan()
        require(p.model.isNotBlank() && ChatAuth.accounts(c).any { it.clientId == p.clientId && it.signedIn })
        val list = all(c).toMutableList()
        val idx = list.indexOfFirst { it.id == p.id }
        if (idx == -1) list.add(p) else {
            require(list[idx].clientId == p.clientId)
            list[idx] = p
        }
        val edit = prefs(c).edit().putString("text", p.id)
        if (p.vision) edit.putString("vision", p.id)
        else if (active(c, true)?.id == p.id) edit.remove("vision")
        edit.putString("profiles", JSONArray(list.map { it.metadata() }).toString()).apply()
        signal(c)
    }

    @Synchronized
    internal fun save(c: Context, p: Profile, secret: String) {
        require(p.clientId == null && Api.normalizeBase(p.base) == p.base && p.model.isNotBlank())
        require(all(c).none { it.id == p.id && it.clientId != null })
        val list = all(c).toMutableList()
        val idx = list.indexOfFirst { it.id == p.id }
        if (idx == -1) list.add(p) else list[idx] = p
        val edit = prefs(c).edit()
        if (secret.isEmpty()) key(c, p) else edit.putString("cipher." + p.id, SecretVault.seal(p, secret))
        if (active(c, false) == null) edit.putString("text", p.id)
        if (p.vision && active(c, true) == null) edit.putString("vision", p.id)
        if (!p.vision && active(c, true)?.id == p.id) edit.remove("vision")
        edit.putString("profiles", JSONArray(list.map { it.metadata() }).toString()).apply()
        signal(c)
    }

    @Synchronized
    internal fun remove(c: Context, p: Profile) {
        val rest = all(c).filterNot { it.id == p.id }
        val edit = prefs(c).edit().remove("cipher." + p.id)
        for (image in listOf(false, true)) if (active(c, image)?.id == p.id) edit.remove(slot(image))
        edit.putString("profiles", JSONArray(rest.map { it.metadata() }).toString()).apply()
        if (p.clientId == null) runCatching { SecretVault.remove(p) }
        signal(c)
    }

    private fun bucket(p: Profile, period: String) = JSONArray(listOf(p.id, p.model, period)).toString()
    @Synchronized
    fun record(c: Context, p: Profile, usage: Usage?) {
        val today = LocalDate.now().toString()
        val db = stats(c)
        val edit = db.edit()
        for (period in listOf(today, today.take(7))) {
            val id = bucket(p, period)
            val j = JSONObject(db.getString(id, "{}") ?: "{}").put("period", period)
                .put("name", p.name).put("model", p.model)
            Counters.add(j, p, usage)
            edit.putString(id, j.toString())
        }
        edit.apply()
    }

    @Synchronized
    internal fun summaries(c: Context): List<Pair<String, String>> {
        val date = LocalDate.now().toString()
        val data = stats(c).all.values.mapNotNull { runCatching { JSONObject(it as String) }.getOrNull() }
        return listOf("今天" to date, "本月" to date.take(7)).map { (label, period) ->
            val rows = data.filter { it.optString("period") == period }
                .sortedBy { it.optString("name") }
                .joinToString("\n\n") { "${it.optString("name")} · ${it.optString("model")}\n${Counters.summary(it)}" }
            label to rows.ifBlank { "暂无记录" }
        }
    }

    @Synchronized
    internal fun clear(c: Context) = stats(c).edit().clear().apply()
}
