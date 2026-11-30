package com.jarvis.assistant.search

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

sealed class SearchOutcome {
    data class Success(val answer: SearchAnswer) : SearchOutcome()
    data class Failure(val message: String) : SearchOutcome()
}

/**
 * Real web search through the Gemini API's built-in Google Search grounding, using the API key the
 * user already configured. The key is sent in a header (never in the URL / logs).
 */
class WebSearchClient(
    private val apiKeyProvider: () -> String,
    private val http: OkHttpClient = OkHttpClient.Builder()
        .callTimeout(15, TimeUnit.SECONDS)
        .build(),
    private val endpoint: String = DEFAULT_ENDPOINT
) {

    suspend fun search(query: String, registry: SourceRegistry = SourceRegistry()): SearchOutcome =
        withContext(Dispatchers.IO) {
            val key = apiKeyProvider()
            if (key.isBlank()) return@withContext SearchOutcome.Failure("No Gemini API key is configured, so web search is unavailable.")
            val body = JSONObject().apply {
                put("contents", JSONArray().put(JSONObject().put("parts", JSONArray().put(JSONObject().put("text", query)))))
                put("tools", JSONArray().put(JSONObject().put("google_search", JSONObject())))
            }
            val request = Request.Builder()
                .url(endpoint)
                .header("x-goog-api-key", key)
                .post(body.toString().toRequestBody("application/json".toMediaType()))
                .build()
            try {
                http.newCall(request).execute().use { response ->
                    val text = response.body?.string().orEmpty()
                    if (!response.isSuccessful) {
                        return@withContext SearchOutcome.Failure(SearchErrors.forHttp(response.code))
                    }
                    val answer = GroundedSearchParser.parse(query, text, registry)
                        ?: return@withContext SearchOutcome.Failure("Search returned no usable answer.")
                    SearchOutcome.Success(answer)
                }
            } catch (e: Exception) {
                SearchOutcome.Failure(SearchErrors.forException(e))
            }
        }

    /**
     * Runs several focused searches in parallel (bounded) and merges them into one result that
     * shares a single, de-duplicated citation list.
     */
    suspend fun deepResearch(topic: String, queries: List<String>): JSONObject = coroutineScope {
        val registry = SourceRegistry()
        val bounded = queries.map { it.trim() }.filter { it.isNotEmpty() }.distinct().take(MAX_QUERIES)
        val outcomes = bounded.map { q -> async { q to search(q, registry) } }.awaitAll()
        SearchResultJson.deep(topic, outcomes, registry.all())
    }

    companion object {
        const val DEFAULT_ENDPOINT =
            "https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent"
        const val MAX_QUERIES = 4
    }
}

/** Honest, user-facing reasons for search failures (never pretends results exist). */
object SearchErrors {
    fun forHttp(code: Int): String = when (code) {
        400 -> "The search request was rejected (HTTP 400). Search grounding may not be available for this model or key."
        401, 403 -> "The Gemini API key was rejected or is not allowed to use Google Search grounding (HTTP $code)."
        429 -> "The search quota was exceeded (HTTP 429). Try again later."
        in 500..599 -> "The search service had a temporary problem (HTTP $code). Try again shortly."
        else -> "The search provider returned HTTP $code."
    }

    fun forException(e: Exception): String = when (e) {
        is java.net.SocketTimeoutException, is java.io.InterruptedIOException ->
            "The search timed out. The network may be slow or offline, so no results were retrieved."
        is java.net.UnknownHostException, is java.net.ConnectException ->
            "No internet connection to the search service, so no results were retrieved."
        is javax.net.ssl.SSLException -> "A secure connection to the search service could not be established."
        else -> "The search failed (${e.javaClass.simpleName}), so no results were retrieved."
    }
}

object SearchResultJson {
    fun single(outcome: SearchOutcome): JSONObject = when (outcome) {
        is SearchOutcome.Failure -> JSONObject().put("success", false).put("message", outcome.message)
        is SearchOutcome.Success -> JSONObject().apply {
            put("success", true)
            put("answer", outcome.answer.text)
            put("sources", sourcesJson(outcome.answer.sources))
            put("grounded", outcome.answer.grounded)
            put("note", note(outcome.answer.grounded))
        }
    }

    fun deep(topic: String, outcomes: List<Pair<String, SearchOutcome>>, sources: List<SearchSource>): JSONObject {
        val findings = JSONArray()
        var anyGrounded = false
        var failures = 0
        for ((query, outcome) in outcomes) {
            when (outcome) {
                is SearchOutcome.Success -> {
                    anyGrounded = anyGrounded || outcome.answer.grounded
                    findings.put(JSONObject().put("query", query).put("finding", outcome.answer.text))
                }
                is SearchOutcome.Failure -> {
                    failures++
                    findings.put(JSONObject().put("query", query).put("error", outcome.message))
                }
            }
        }
        return JSONObject().apply {
            put("success", failures < outcomes.size)
            put("topic", topic)
            put("findings", findings)
            put("sources", sourcesJson(sources))
            put("grounded", anyGrounded)
            put("note", note(anyGrounded))
            if (failures > 0) put("failed_queries", failures)
        }
    }

    private fun sourcesJson(sources: List<SearchSource>) = JSONArray().also { arr ->
        sources.forEach { arr.put(JSONObject().put("n", it.number).put("title", it.title).put("url", it.url)) }
    }

    private fun note(grounded: Boolean) =
        if (grounded) "Cite sources by their [n] numbers. Only claim what the findings state. If sources disagree, say so explicitly."
        else "No web sources were returned. Tell the user this answer is unverified."
}
