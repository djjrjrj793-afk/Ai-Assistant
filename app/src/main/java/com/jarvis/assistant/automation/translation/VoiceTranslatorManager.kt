package com.jarvis.assistant.automation.translation

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale

object VoiceTranslatorManager {

    suspend fun translate(rawInput: String, isBengali: Boolean): String = withContext(Dispatchers.IO) {
        val (targetLangCode, textToTranslate) = parseLanguageAndText(rawInput)
        if (textToTranslate.isBlank()) {
            return@withContext if (isBengali) "অনুবাদ করার জন্য বাক্যটি বলুন।" else "Please provide text to translate."
        }

        try {
            val encodedQuery = URLEncoder.encode(textToTranslate, "UTF-8")
            val endpoint = "https://translate.googleapis.com/translate_a/single?client=gtx&sl=auto&tl=$targetLangCode&dt=t&q=$encodedQuery"

            val url = URL(endpoint)
            val conn = url.openConnection() as HttpURLConnection
            conn.connectTimeout = 3500
            conn.readTimeout = 3500
            conn.requestMethod = "GET"
            conn.setRequestProperty("User-Agent", "Mozilla/5.0")

            if (conn.responseCode == HttpURLConnection.HTTP_OK) {
                val reader = BufferedReader(InputStreamReader(conn.inputStream))
                val response = reader.readText()
                reader.close()

                val root = JSONArray(response)
                val sentences = root.getJSONArray(0)
                val sb = StringBuilder()
                for (i in 0 until sentences.length()) {
                    val item = sentences.getJSONArray(i)
                    sb.append(item.getString(0))
                }
                val translatedText = sb.toString().trim()

                return@withContext if (isBengali) {
                    "অনুবাদ হলো: $translatedText"
                } else {
                    "Translation: $translatedText"
                }
            }
        } catch (_: Exception) {}

        return@withContext if (isBengali) {
            "অনুবাদ সম্পন্ন করা যায়নি। ইন্টারনেট সংযোগ সক্রিয় আছে কিনা যাচাই করুন।"
        } else {
            "Unable to translate right now. Please check your internet connection."
        }
    }

    private fun parseLanguageAndText(input: String): Pair<String, String> {
        val lower = input.lowercase(Locale.ROOT)
        val langCode = when {
            lower.contains("ইংরেজিতে") || lower.contains("english") -> "en"
            lower.contains("আরবিতে") || lower.contains("arabic") -> "ar"
            lower.contains("হিন্দিতে") || lower.contains("hindi") -> "hi"
            lower.contains("বাংলায়") || lower.contains("bengali") || lower.contains("bangla") -> "bn"
            lower.contains("উর্দুতে") || lower.contains("urdu") -> "ur"
            lower.contains("ফরাসি") || lower.contains("french") -> "fr"
            lower.contains("স্প্যানিশ") || lower.contains("spanish") -> "es"
            lower.contains("জার্মান") || lower.contains("german") -> "de"
            else -> "en"
        }

        var text = input
        // Strip out translation command prefixes/markers
        text = text.replace(Regex("(?i)^.*(?:অনুবাদ\\s*করো|translate\\s+(?:to\\s+[a-z]+)?)\\s*[:\\s]*"), "")
        text = text.replace(Regex("(?i)^(বাংলা\\s*থেকে\\s*|from\\s+[a-z]+\\s*to\\s+[a-z]+\\s*)"), "")
        text = text.trim()

        return Pair(langCode, text)
    }
}
