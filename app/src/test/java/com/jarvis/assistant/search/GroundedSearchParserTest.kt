package com.jarvis.assistant.search

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GroundedSearchParserTest {

    private fun response(text: String, chunks: String, supports: String) = """
        {"candidates":[{"content":{"parts":[{"text":${org.json.JSONObject.quote(text)}}]},
        "groundingMetadata":{"groundingChunks":[$chunks],"groundingSupports":[$supports]}}]}
    """.trimIndent()

    @Test fun `citations come only from grounding metadata and are numbered`() {
        val text = "Paris is the capital of France."
        val body = response(
            text,
            """{"web":{"uri":"https://example.org/a","title":"example.org"}},{"web":{"uri":"https://example.com/b","title":"example.com"}}""",
            """{"segment":{"endIndex":${text.toByteArray().size}},"groundingChunkIndices":[0,1]}"""
        )
        val answer = GroundedSearchParser.parse("capital", body)!!
        assertEquals("Paris is the capital of France.[1][2]", answer.text)
        assertEquals(listOf("https://example.org/a", "https://example.com/b"), answer.sources.map { it.url })
        assertTrue(answer.grounded)
    }

    @Test fun `byte offsets are honoured for multibyte text`() {
        val text = "café est bon. Fin."
        val firstSentenceBytes = "café est bon.".toByteArray(Charsets.UTF_8).size // é is 2 bytes
        val body = response(
            text,
            """{"web":{"uri":"https://example.org/a","title":"t"}}""",
            """{"segment":{"endIndex":$firstSentenceBytes},"groundingChunkIndices":[0]}"""
        )
        assertEquals("café est bon.[1] Fin.", GroundedSearchParser.parse("q", body)!!.text)
    }

    @Test fun `answer without grounding is flagged unverified and lists no sources`() {
        val body = """{"candidates":[{"content":{"parts":[{"text":"Some answer"}]}}]}"""
        val answer = GroundedSearchParser.parse("q", body)!!
        assertFalse(answer.grounded)
        assertTrue(answer.sources.isEmpty())
        assertEquals("Some answer", answer.text)
    }

    @Test fun `non http sources are ignored`() {
        val body = response("x", """{"web":{"uri":"javascript:alert(1)","title":"bad"}}""", """{"segment":{"endIndex":1},"groundingChunkIndices":[0]}""")
        val answer = GroundedSearchParser.parse("q", body)!!
        assertTrue(answer.sources.isEmpty())
        assertEquals("x", answer.text)
    }

    @Test fun `shared registry de-duplicates sources across searches`() {
        val registry = SourceRegistry()
        val chunk = """{"web":{"uri":"https://example.org/a","title":"example.org"}}"""
        val support = """{"segment":{"endIndex":1},"groundingChunkIndices":[0]}"""
        val a = GroundedSearchParser.parse("q1", response("A", chunk, support), registry)!!
        val b = GroundedSearchParser.parse("q2", response("B", chunk, support), registry)!!
        assertEquals("A[1]", a.text)
        assertEquals("B[1]", b.text)
        assertEquals(1, registry.all().size)
    }

    @Test fun `garbage and empty responses return null`() {
        assertNull(GroundedSearchParser.parse("q", "not json"))
        assertNull(GroundedSearchParser.parse("q", """{"candidates":[]}"""))
        assertNull(GroundedSearchParser.parse("q", """{"candidates":[{"content":{"parts":[{"text":"  "}]}}]}"""))
        assertNotNull(GroundedSearchParser.parse("q", """{"candidates":[{"content":{"parts":[{"text":"ok"}]}}]}"""))
    }

    @Test fun `result json says unverified when there are no sources`() {
        val failure = SearchResultJson.single(SearchOutcome.Failure("nope"))
        assertFalse(failure.getBoolean("success"))
        val unverified = SearchResultJson.single(SearchOutcome.Success(SearchAnswer("q", "t", emptyList(), false)))
        assertFalse(unverified.getBoolean("grounded"))
        assertTrue(unverified.getString("note").contains("unverified"))
    }

    @Test fun `failure messages are honest and specific`() {
        assertTrue(SearchErrors.forHttp(429).contains("quota"))
        assertTrue(SearchErrors.forHttp(403).contains("key"))
        assertTrue(SearchErrors.forHttp(503).contains("temporary"))
        assertTrue(SearchErrors.forException(java.net.SocketTimeoutException()).contains("timed out"))
        assertTrue(SearchErrors.forException(java.net.UnknownHostException()).contains("No internet"))
        assertTrue(SearchErrors.forException(IllegalStateException()).contains("no results were retrieved"))
    }

    @Test fun `deep research json reports partial failures and shared sources`() {
        val ok = SearchOutcome.Success(SearchAnswer("a", "Finding A[1]", listOf(SearchSource(1, "t", "https://example.org/a")), true))
        val bad = SearchOutcome.Failure("timed out")
        val json = SearchResultJson.deep("topic", listOf("a" to ok, "b" to bad), ok.answer.sources)
        assertTrue(json.getBoolean("success"))
        assertEquals(1, json.getInt("failed_queries"))
        assertEquals(1, json.getJSONArray("sources").length())
        assertTrue(json.getJSONArray("findings").getJSONObject(1).has("error"))
        assertFalse(SearchResultJson.deep("t", listOf("b" to bad), emptyList()).getBoolean("success"))
    }
}
