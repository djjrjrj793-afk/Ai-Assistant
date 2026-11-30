package com.jarvis.assistant.search

import org.json.JSONArray
import org.json.JSONObject

/** One genuine web source returned by the search provider's grounding metadata. */
data class SearchSource(val number: Int, val title: String, val url: String)

/** Assigns stable, de-duplicated source numbers so several searches can share one citation list. */
class SourceRegistry {
    private val byUrl = LinkedHashMap<String, SearchSource>()

    @Synchronized
    fun numberFor(url: String, title: String): Int {
        val existing = byUrl[url]
        if (existing != null) return existing.number
        val source = SearchSource(byUrl.size + 1, title.ifBlank { url }, url)
        byUrl[url] = source
        return source.number
    }

    @Synchronized
    fun all(): List<SearchSource> = byUrl.values.toList()
}

/** Answer text with inline [n] markers that correspond to [sources] (only sources actually used). */
data class SearchAnswer(
    val query: String,
    val text: String,
    val sources: List<SearchSource>,
    val grounded: Boolean
)

/**
 * Parses a Gemini `generateContent` response that used the built-in `google_search` tool.
 * Citations are taken only from the provider's `groundingMetadata`; nothing is invented.
 */
object GroundedSearchParser {

    fun parse(query: String, body: String, registry: SourceRegistry = SourceRegistry()): SearchAnswer? {
        val root = try { JSONObject(body) } catch (_: Exception) { return null }
        val candidate = root.optJSONArray("candidates")?.optJSONObject(0) ?: return null

        val parts = candidate.optJSONObject("content")?.optJSONArray("parts") ?: return null
        val text = buildString {
            for (i in 0 until parts.length()) {
                parts.optJSONObject(i)?.optString("text", "")?.let { append(it) }
            }
        }.trim()
        if (text.isEmpty()) return null

        val metadata = candidate.optJSONObject("groundingMetadata")
        val chunks = metadata?.optJSONArray("groundingChunks") ?: JSONArray()

        // chunk index -> global source number (web chunks with a real URL only)
        val chunkToNumber = HashMap<Int, Int>()
        for (i in 0 until chunks.length()) {
            val web = chunks.optJSONObject(i)?.optJSONObject("web") ?: continue
            val url = web.optString("uri", "").trim()
            if (!isHttpUrl(url)) continue
            chunkToNumber[i] = registry.numberFor(url, web.optString("title", "").trim())
        }

        val used = LinkedHashSet<Int>()
        val markerAt = java.util.TreeMap<Int, MutableSet<Int>>() // UTF-8 byte offset -> source numbers
        val supports = metadata?.optJSONArray("groundingSupports")
        if (supports != null) {
            for (i in 0 until supports.length()) {
                val support = supports.optJSONObject(i) ?: continue
                val end = support.optJSONObject("segment")?.optInt("endIndex", -1) ?: -1
                val indices = support.optJSONArray("groundingChunkIndices") ?: continue
                if (end < 0) continue
                for (k in 0 until indices.length()) {
                    val number = chunkToNumber[indices.optInt(k, -1)] ?: continue
                    markerAt.getOrPut(end) { java.util.TreeSet() }.add(number)
                    used.add(number)
                }
            }
        }

        val annotated = insertMarkers(text, markerAt)
        val all = registry.all()
        // If the provider returned sources but no per-claim supports, still list them (unmarked).
        val listedNumbers = if (used.isNotEmpty()) used else chunkToNumber.values.toSet()
        val sources = all.filter { it.number in listedNumbers }.sortedBy { it.number }

        return SearchAnswer(query, annotated, sources, grounded = sources.isNotEmpty())
    }

    /** `endIndex` values from the API are UTF-8 byte offsets into the response text. */
    internal fun insertMarkers(text: String, markers: Map<Int, Set<Int>>): String {
        if (markers.isEmpty()) return text
        val bytes = text.toByteArray(Charsets.UTF_8)
        val out = java.io.ByteArrayOutputStream()
        var cursor = 0
        for ((offset, numbers) in java.util.TreeMap(markers)) {
            val at = offset.coerceIn(cursor, bytes.size)
            out.write(bytes, cursor, at - cursor)
            out.write(numbers.sorted().joinToString("") { "[$it]" }.toByteArray(Charsets.UTF_8))
            cursor = at
        }
        out.write(bytes, cursor, bytes.size - cursor)
        return out.toString(Charsets.UTF_8.name())
    }

    private fun isHttpUrl(url: String): Boolean =
        url.startsWith("https://") || url.startsWith("http://")
}
