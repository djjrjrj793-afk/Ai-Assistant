package com.jarvis.assistant.vision

import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit

enum class LensFocusMode(val title: String, val systemInstruction: String) {
    GENERAL(
        "General Inspection",
        "You are JARVIS Visual Lens. Analyze this image thoroughly. Describe what you see, identify key objects or subjects, explain context, and provide useful insights. Be concise, precise, and conversational."
    ),
    OCR_DOCUMENT(
        "Text & Document",
        "You are JARVIS Visual Lens OCR. Extract all readable text from this image faithfully, preserving logical formatting, paragraphs, headers, or bullet points. If it's a document, receipt, or sign, summarize its primary purpose after the extracted text."
    ),
    OBJECT_INSPECT(
        "Object Identification",
        "You are JARVIS Visual Lens. Identify the specific object, item, device, model, brand, or component in focus. Mention key characteristics, materials, manufacturer details (if identifiable), and practical usage."
    ),
    EXPLAIN_SOLVE(
        "Solve & Explain",
        "You are JARVIS Visual Lens Assistant. Analyze the problem, math equation, code, diagram, error message, or question displayed in the image. Provide a clear, step-by-step breakdown and the direct answer or solution."
    )
}

sealed class VisionResult {
    data class Success(
        val text: String,
        val promptUsed: String,
        val focusMode: LensFocusMode,
        val durationMs: Long
    ) : VisionResult()

    data class Error(
        val message: String,
        val httpCode: Int? = null,
        val isAuthError: Boolean = false
    ) : VisionResult()
}

/**
 * Client for analyzing camera snapshots with Google Gemini Vision API.
 * Uses the REST v1beta generateContent endpoint with inline Base64 JPEG data.
 */
class GeminiVisionClient(
    private val apiKeyProvider: () -> String,
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()
) {
    companion object {
        const val DEFAULT_MODEL = "gemini-2.5-flash"
        const val ENDPOINT_TEMPLATE =
            "https://generativelanguage.googleapis.com/v1beta/models/%s:generateContent"
    }

    suspend fun analyzeImage(
        jpegBytes: ByteArray,
        userPrompt: String? = null,
        focusMode: LensFocusMode = LensFocusMode.GENERAL,
        model: String = DEFAULT_MODEL
    ): VisionResult = withContext(Dispatchers.IO) {
        val apiKey = apiKeyProvider().trim()
        if (apiKey.isEmpty()) {
            return@withContext VisionResult.Error(
                message = "Gemini API key is not configured. Please add your key in Settings > API Connection.",
                isAuthError = true
            )
        }

        if (jpegBytes.isEmpty()) {
            return@withContext VisionResult.Error("No image captured for visual analysis.")
        }

        val startTime = System.currentTimeMillis()
        val base64Data = try {
            Base64.encodeToString(jpegBytes, Base64.NO_WRAP)
        } catch (_: Throwable) {
            java.util.Base64.getEncoder().encodeToString(jpegBytes)
        }

        val fullPrompt = buildString {
            append(focusMode.systemInstruction)
            if (!userPrompt.isNullOrBlank()) {
                append("\n\nUser Question / Focus Request: ")
                append(userPrompt.trim())
            }
        }

        val requestPayload = JSONObject().apply {
            val contents = JSONArray().apply {
                val contentObj = JSONObject().apply {
                    val parts = JSONArray().apply {
                        put(JSONObject().apply {
                            put("text", fullPrompt)
                        })
                        put(JSONObject().apply {
                            val inlineData = JSONObject().apply {
                                put("mime_type", "image/jpeg")
                                put("data", base64Data)
                            }
                            put("inline_data", inlineData)
                        })
                    }
                    put("parts", parts)
                }
                put(contentObj)
            }
            put("contents", contents)

            val generationConfig = JSONObject().apply {
                put("temperature", 0.3)
                put("maxOutputTokens", 2048)
            }
            put("generationConfig", generationConfig)
        }

        val url = String.format(ENDPOINT_TEMPLATE, model) + "?key=" + apiKey
        val mediaType = "application/json; charset=utf-8".toMediaType()
        val requestBody = requestPayload.toString().toRequestBody(mediaType)

        val request = Request.Builder()
            .url(url)
            .post(requestBody)
            .header("Content-Type", "application/json")
            .header("User-Agent", "JARVIS-Android-VisualLens")
            .build()

        try {
            client.newCall(request).execute().use { response ->
                val responseBody = response.body?.string().orEmpty()
                val code = response.code
                val duration = System.currentTimeMillis() - startTime

                if (!response.isSuccessful) {
                    return@withContext classifyHttpError(code, responseBody)
                }

                val answerText = extractCandidateText(responseBody)
                if (answerText.isNullOrBlank()) {
                    return@withContext VisionResult.Error(
                        "Gemini answered without descriptive text. Image may be blocked or unparseable."
                    )
                }

                VisionResult.Success(
                    text = answerText.trim(),
                    promptUsed = userPrompt ?: focusMode.title,
                    focusMode = focusMode,
                    durationMs = duration
                )
            }
        } catch (e: Exception) {
            VisionResult.Error(classifyException(e))
        }
    }

    private fun extractCandidateText(jsonString: String): String? {
        return try {
            val root = JSONObject(jsonString)
            val candidates = root.optJSONArray("candidates") ?: return null
            if (candidates.length() == 0) return null
            val first = candidates.getJSONObject(0)
            val content = first.optJSONObject("content") ?: return null
            val parts = content.optJSONArray("parts") ?: return null
            val sb = StringBuilder()
            for (i in 0 until parts.length()) {
                val part = parts.getJSONObject(i)
                val text = part.optString("text", "")
                if (text.isNotEmpty()) sb.append(text)
            }
            sb.toString().ifBlank { null }
        } catch (_: Exception) {
            null
        }
    }

    private fun classifyHttpError(code: Int, body: String): VisionResult.Error {
        val isInvalidKey = body.contains("API key not valid", ignoreCase = true) ||
                body.contains("API_KEY_INVALID", ignoreCase = true) ||
                code == 400 && body.contains("INVALID_ARGUMENT", ignoreCase = true)

        return when {
            isInvalidKey || code == 401 || code == 403 -> VisionResult.Error(
                message = "The Gemini API key was rejected or lacks multimodal vision access.",
                httpCode = code,
                isAuthError = true
            )
            code == 429 -> VisionResult.Error(
                message = "Visual analysis quota exceeded. Please wait a few moments and try again.",
                httpCode = code
            )
            code in 500..599 -> VisionResult.Error(
                message = "Google Gemini server encountered an error (HTTP $code). Please try again.",
                httpCode = code
            )
            else -> VisionResult.Error(
                message = "Visual inspection request failed (HTTP $code).",
                httpCode = code
            )
        }
    }

    private fun classifyException(e: Exception): String = when (e) {
        is SocketTimeoutException, is InterruptedIOException ->
            "Visual inspection request timed out. Please check your network speed."
        is UnknownHostException, is ConnectException ->
            "No internet connection. Unable to reach Gemini Vision servers."
        is IOException ->
            "Network error communicating with Gemini Vision: ${e.localizedMessage ?: "Connection interrupted"}"
        else ->
            "Failed to complete image inspection: ${e.localizedMessage ?: e.javaClass.simpleName}"
    }
}
