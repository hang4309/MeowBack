package dev.meowback.android

import java.math.BigInteger
import java.security.KeyPairGenerator
import java.security.Signature
import java.security.interfaces.RSAPublicKey
import java.util.Base64
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class ChatAuthTest {
    @Test fun registrationAndReauthenticationUrls() {
        val verifier = Oidc.random()
        val redirect = "http://127.0.0.1:6767/auth/callback"
        fun url(id: String?) = Oidc.authorize("urn:uuid:example", id, redirect, verifier,
            "state", "nonce", JSONObject().put("id_token","sample-hint")).toHttpUrl()
        val first = url(null)
        assertEquals("auth.openai.com", first.host)
        assertEquals("https", first.scheme)
        assertEquals("/api/accounts/authorize", first.encodedPath)
        assertEquals("dynamic_agent_client", first.queryParameter("client_id"))
        assertEquals("MeowBack", first.queryParameter("agent_name_hint"))
        assertEquals("urn:uuid:example", first.queryParameter("ext_agent_host_id"))
        assertEquals(redirect, first.queryParameter("redirect_uri"))
        assertEquals("https://api.openai.com/v1", first.queryParameter("resource"))
        assertEquals("S256", first.queryParameter("code_challenge_method"))
        assertEquals(Oidc.challenge(verifier), first.queryParameter("code_challenge"))
        assertFalse(first.toString().contains(verifier))
        assertNull(first.queryParameter("id_token_hint"))
        val again = url("client123")
        assertEquals("client123", again.queryParameter("client_id"))
        assertNull(again.queryParameter("agent_name_hint"))
        assertEquals("sample-hint", again.queryParameter("id_token_hint"))
        assertNotEquals(Oidc.random(), Oidc.random())
    }

    @Test fun pkceChallengeMatchesRfc7636AppendixB() {
        assertEquals("E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM",
            Oidc.challenge("dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk"))
    }

    @Test fun loopbackCallbackRequiresStatePathAndRegistrationBinding() {
        val base = "/auth/callback?code=code%2B2&state=rnd"
        val full = "$base&client_id=oaiapp_123"
        assertEquals("oaiapp_123" to "code+2", Oidc.callback(full,"rnd",null))
        assertEquals("oaiapp_123" to "code+2", Oidc.callback(base,"rnd","oaiapp_123"))
        assertNull(Oidc.callback("/wrong$full", "rnd", null))
        assertNull(Oidc.callback(full,"bad",null))
        assertNull(Oidc.callback("$full&state=rnd","rnd",null))
        assertNull(Oidc.callback("$full&code=other","rnd",null))
        assertNull(Oidc.callback("$full&iss=https%3A%2F%2Fexample.org","rnd",null))
        assertThrows(Exception::class.java) { Oidc.callback(base,"rnd",null) }
        assertThrows(Exception::class.java) { Oidc.callback(full,"rnd","wrong") }
        assertThrows(Exception::class.java) { Oidc.callback("$full&error=access_denied","rnd",null) }
        assertThrows(Exception::class.java) { Oidc.callback("$base&client_id=dynamic_agent_client","rnd",null) }
    }

    @Test fun directGrantRequired() {
        Oidc.checkScope(Oidc.scopes)
        assertThrows(Exception::class.java) { Oidc.checkScope("openid profile email") }
        assertThrows(Exception::class.java) { Oidc.checkScope("chatgpt.tokens.use.direct.fake") }
    }

    @Test fun validateIdTokenAndSubjectBeforeSavingCredentials() {
        // A throwaway test issuer exercises the same standard JCA verification as the client.
        val keys = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
        val publicKey = keys.public as RSAPublicKey
        fun encode(bytes: ByteArray) = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
        fun unsigned(value: BigInteger) = encode(value.toByteArray().dropWhile { it.toInt() == 0 }.toByteArray())
        val jwk = JSONObject().put("kid", "test").put("kty", "RSA")
            .put("n", unsigned(publicKey.modulus)).put("e", unsigned(publicKey.publicExponent))
        val jwks = JSONObject().put("keys", JSONArray().put(jwk))
        val header = JSONObject().put("alg", "RS256").put("kid", "test")
        val claims = JSONObject().put("iss", Oidc.issuer).put("aud", "client").put("nonce", "nonce")
            .put("exp", Oidc.now()+500).put("sub", "user")
        fun signed(): String {
            val body = encode(header.toString().toByteArray()) + "." + encode(claims.toString().toByteArray())
            val signer = Signature.getInstance("SHA256withRSA")
            signer.initSign(keys.private)
            signer.update(body.toByteArray())
            return body + "." + encode(signer.sign())
        }
        val token = signed()
        assertEquals("user", Oidc.verify(token, jwks, "client", "nonce", null).getString("sub"))
        assertThrows(Exception::class.java) { Oidc.verify(token, jwks, "other", "nonce", null) }
        assertThrows(Exception::class.java) { Oidc.verify(token, jwks, "client", "nonce", "another-user") }
        assertThrows(Exception::class.java) { Oidc.verify(token, jwks, "client", "unknown", null) }
        val bad = token.substringBeforeLast('.') + "." + encode(ByteArray(256))
        assertThrows(Exception::class.java) { Oidc.verify(bad, jwks, "client", "nonce", null) }
        claims.put("exp", Oidc.now() - 1)
        assertThrows(Exception::class.java) { Oidc.verify(signed(), jwks, "client", "nonce", null) }
        claims.put("exp", Oidc.now()+600).put("iss", "https://example.org")
        assertThrows(Exception::class.java) { Oidc.verify(signed(), jwks, "client", "nonce", null) }
        claims.put("iss", Oidc.issuer)
        header.put("alg", "HS256")
        assertThrows(Exception::class.java) { Oidc.verify(signed(), jwks, "client", "nonce", null) }
    }
}
