package com.jarvis.assistant.connectors

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.SocketTimeoutException

class ConnectorCatalogTest {
    @Test fun `every connector from the reference design is listed exactly once`() {
        val ids = ConnectorCatalog.all.map { it.id }
        for (id in listOf("gemini", "groq", "openai", "claude", "perplexity", "tavily", "deepseek", "openrouter", "elevenlabs",
            "slack", "microsoft", "youtube", "spotify", "telegram", "github", "homeassistant", "canva")) assertTrue(id, id in ids)
        assertEquals(ids.size, ids.toSet().size)
    }

    @Test fun `oauth connectors are never verifiable and have no request`() {
        for (id in listOf("canva", "microsoft", "spotify")) {
            val spec = ConnectorCatalog.byId.getValue(id)
            assertEquals(AuthKind.OAUTH_REQUIRED, spec.auth)
            assertFalse(spec.canVerify)
        }
    }

    @Test fun `unverifiable key connectors say so instead of pretending`() {
        for (id in listOf("perplexity", "tavily")) {
            val spec = ConnectorCatalog.byId.getValue(id)
            assertFalse(spec.canVerify)
            assertNotNull(spec.note)
        }
    }

    @Test fun `only connectors that really power a feature claim a usedBy`() {
        assertNotNull(ConnectorCatalog.byId.getValue("gemini").usedBy)
        for (id in listOf("groq", "openai", "claude", "deepseek", "openrouter", "elevenlabs", "slack", "github", "telegram"))
            assertNull(id, ConnectorCatalog.byId.getValue(id).usedBy)
    }

    @Test fun `verification requests use the documented endpoints and header styles`() {
        fun req(id: String, secret: String = "sk-test-1234567890", url: String? = null) =
            ConnectorCatalog.byId.getValue(id).requestBuilder!!(secret, url)!!
        assertEquals("Bearer sk-test-1234567890", req("openai").headers["Authorization"])
        assertEquals("https://api.openai.com/v1/models", req("openai").url)
        assertEquals("sk-test-1234567890", req("claude").headers["x-api-key"])
        assertEquals("2023-06-01", req("claude").headers["anthropic-version"])
        assertEquals("sk-test-1234567890", req("gemini").headers["x-goog-api-key"])
        assertFalse(req("gemini").url.contains("sk-test"))          // Gemini key goes in a header, not the URL
        assertEquals("sk-test-1234567890", req("elevenlabs").headers["xi-api-key"])
        assertEquals("POST", req("slack").method)
        assertTrue(req("slack").requireOkField)
    }

    @Test fun `telegram token format is enforced before it can reach a URL path`() {
        val build = ConnectorCatalog.byId.getValue("telegram").requestBuilder!!
        assertNull(build("123456/../../etc", null))
        assertNull(build("not-a-token-at-all", null))
        val ok = build("123456789:AAHdqTcvCH1vGWJxfSeofSAs0K5PALDsaw", null)
        assertNotNull(ok)
        assertTrue(ok!!.requireOkField)
    }

    @Test fun `youtube key is url encoded`() {
        val url = ConnectorCatalog.byId.getValue("youtube").requestBuilder!!("ab&cd=ef12345", null)!!.url
        assertTrue(url.endsWith("key=ab%26cd%3Def12345"))
    }

    @Test fun `home assistant needs a valid base url`() {
        val build = ConnectorCatalog.byId.getValue("homeassistant").requestBuilder!!
        assertNull(build("token-token-1", null))
        assertNull(build("token-token-1", "ftp://x"))
        assertNull(build("token-token-1", "https://user:pw@ha.local"))
        assertNull(build("token-token-1", "https://ha.local/?x=1"))
        assertEquals("https://ha.local:8123/api/", build("token-token-1", "https://ha.local:8123/")!!.url)
    }

    @Test fun `credential validation rejects short, long and whitespace keys`() {
        assertNotNull(ConnectorInput.validateSecret("short"))
        assertNotNull(ConnectorInput.validateSecret("has a space in it 123"))
        assertNotNull(ConnectorInput.validateSecret("a".repeat(600)))
        assertNotNull(ConnectorInput.validateSecret("line\nbreak12345"))
        assertNull(ConnectorInput.validateSecret("sk-abcdefghijklmnop"))
    }

    @Test fun `masking never reveals most of the secret`() {
        val masked = ConnectorInput.mask("sk-abcdefghijklmnopqrstuvwxyz")
        assertTrue(masked.startsWith("\u2022"))
        assertFalse(masked.contains("sk-abc"))
        assertTrue(masked.length <= 8)
        assertEquals("", ConnectorInput.mask(null))
    }
}

class ConnectorVerifierTest {
    private fun spec(id: String) = ConnectorCatalog.byId.getValue(id)
    private fun verifier(code: Int, body: String = "{}") = ConnectorVerifier { HttpOutcome(code, body) }

    @Test fun `2xx is a success`() = assertEquals(VerifyResult.Success, verifier(200).verify(spec("openai"), "sk-test-1234567890", null))

    @Test fun `401 and 403 are rejections, not network failures`() {
        assertTrue(verifier(401).verify(spec("openai"), "sk-test-1234567890", null) is VerifyResult.Rejected)
        assertTrue(verifier(403).verify(spec("groq"), "sk-test-1234567890", null) is VerifyResult.Rejected)
    }

    @Test fun `gemini and youtube report an invalid key via 400 body`() {
        val body = """{"error":{"code":400,"message":"API key not valid. Please pass a valid API key.","status":"INVALID_ARGUMENT"}}"""
        assertTrue(verifier(400, body).verify(spec("gemini"), "bad-key-123456", null) is VerifyResult.Rejected)
        assertTrue(verifier(400, "{}").verify(spec("gemini"), "bad-key-123456", null) is VerifyResult.Failed)
    }

    @Test fun `slack and telegram need ok true even on HTTP 200`() {
        assertEquals(VerifyResult.Success, verifier(200, """{"ok":true}""").verify(spec("slack"), "xoxb-12345678", null))
        val rejected = verifier(200, """{"ok":false,"error":"invalid_auth"}""").verify(spec("slack"), "xoxb-12345678", null)
        assertTrue(rejected is VerifyResult.Rejected)
        assertTrue((rejected as VerifyResult.Rejected).reason.contains("invalid_auth"))
        assertTrue(verifier(200, "<html>").verify(spec("slack"), "xoxb-12345678", null) is VerifyResult.Failed)
    }

    @Test fun `rate limits and server errors are inconclusive failures`() {
        assertTrue(verifier(429).verify(spec("openai"), "sk-test-1234567890", null) is VerifyResult.Failed)
        assertTrue(verifier(503).verify(spec("openai"), "sk-test-1234567890", null) is VerifyResult.Failed)
        assertTrue(verifier(418).verify(spec("openai"), "sk-test-1234567890", null) is VerifyResult.Failed)
    }

    @Test fun `timeouts and network errors are failures and never leak the secret`() {
        val secret = "sk-very-secret-1234567890"
        val timeout = ConnectorVerifier { throw SocketTimeoutException("timeout talking to https://x/?key=$secret") }
        val offline = ConnectorVerifier { throw IOException("Unable to resolve host for $secret") }
        for (v in listOf(timeout, offline)) {
            val r = v.verify(spec("openai"), secret, null)
            assertTrue(r is VerifyResult.Failed)
            assertFalse((r as VerifyResult.Failed).reason.contains(secret))
        }
    }

    @Test fun `oauth and unverifiable connectors are reported as not verifiable without any network call`() {
        var calls = 0
        val v = ConnectorVerifier { calls++; HttpOutcome(200, "{}") }
        assertEquals(VerifyResult.NotVerifiable, v.verify(spec("spotify"), "anything-12345", null))
        assertEquals(VerifyResult.NotVerifiable, v.verify(spec("perplexity"), "anything-12345", null))
        assertEquals(0, calls)
    }

    @Test fun `invalid format never reaches the network`() {
        var calls = 0
        val v = ConnectorVerifier { calls++; HttpOutcome(200, """{"ok":true}""") }
        assertTrue(v.verify(spec("telegram"), "bad token", null) is VerifyResult.Failed)
        assertTrue(v.verify(spec("homeassistant"), "token-token-1", "not a url") is VerifyResult.Failed)
        assertEquals(0, calls)
    }
}

class ConnectorStoreTest {
    private var now = 1_000L
    private fun store() = ConnectorStore(MemorySecretStorage()) { now }
    private val openai get() = ConnectorCatalog.byId.getValue("openai")

    @Test fun `a saved key is not connected until a real check succeeds`() {
        val s = store()
        assertEquals(ConnectorStatus.NotConfigured, s.status(openai))
        assertNull(s.save(openai, "sk-test-1234567890"))
        assertEquals(ConnectorStatus.SavedUnverified, s.status(openai))
        assertEquals(0, s.connectedCount(ConnectorCatalog.all))
        s.recordVerified("openai")
        assertEquals(ConnectorStatus.Connected(1_000L), s.status(openai))
        assertEquals(1, s.connectedCount(ConnectorCatalog.all))
    }

    @Test fun `saving a different key clears the earlier proof`() {
        val s = store()
        s.save(openai, "sk-test-1234567890"); s.recordVerified("openai")
        s.save(openai, "sk-other-0987654321")
        assertEquals(ConnectorStatus.SavedUnverified, s.status(openai))
    }

    @Test fun `failures are remembered and a later success replaces them`() {
        val s = store()
        s.save(openai, "sk-test-1234567890")
        s.recordFailure("openai", "The service rejected these credentials.")
        assertTrue(s.status(openai) is ConnectorStatus.Failed)
        s.recordVerified("openai")
        assertTrue(s.status(openai).isConnected)
    }

    @Test fun `verification cannot be recorded for a connector with no credential`() {
        val s = store()
        s.recordVerified("openai")
        assertEquals(ConnectorStatus.NotConfigured, s.status(openai))
    }

    @Test fun `unverifiable connectors can never become connected`() {
        val s = store()
        val tavily = ConnectorCatalog.byId.getValue("tavily")
        assertNull(s.save(tavily, "tvly-abcdefghijkl"))
        s.recordVerified("tavily")
        assertEquals(ConnectorStatus.SavedUnverified, s.status(tavily))
    }

    @Test fun `oauth connectors refuse keys and stay setup-required`() {
        val s = store()
        val spotify = ConnectorCatalog.byId.getValue("spotify")
        assertNotNull(s.save(spotify, "some-long-token-value"))
        assertEquals(ConnectorStatus.OAuthRequired, s.status(spotify))
    }

    @Test fun `home assistant requires a url and stores it normalized`() {
        val s = store()
        val ha = ConnectorCatalog.byId.getValue("homeassistant")
        assertNotNull(s.save(ha, "token-token-1", null))
        assertNull(s.save(ha, "token-token-1", "https://ha.local:8123/"))
        assertEquals("https://ha.local:8123", s.baseUrl("homeassistant"))
    }

    @Test fun `remove wipes everything`() {
        val s = store()
        s.save(openai, "sk-test-1234567890"); s.recordVerified("openai")
        s.remove("openai")
        assertEquals(ConnectorStatus.NotConfigured, s.status(openai))
        assertNull(s.secret("openai"))
    }

    @Test fun `flow messages never show the secret and reflect the real result`() {
        val s = store()
        s.save(openai, "sk-test-1234567890")
        val ok = ConnectorFlow.apply(s, openai, VerifyResult.Success)
        assertTrue(ok.contains("connected")); assertTrue(s.status(openai).isConnected)
        val bad = ConnectorFlow.apply(s, openai, VerifyResult.Rejected("The service rejected these credentials."))
        assertFalse(s.status(openai).isConnected)
        assertFalse(bad.contains("sk-test"))
    }
}
