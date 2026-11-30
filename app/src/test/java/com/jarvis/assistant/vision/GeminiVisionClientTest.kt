package com.jarvis.assistant.vision

import kotlinx.coroutines.runBlocking
import okhttp3.Call
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class GeminiVisionClientTest {

    private fun mockClient(code: Int, body: String): OkHttpClient {
        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val request = chain.request()
                Response.Builder()
                    .request(request)
                    .protocol(Protocol.HTTP_1_1)
                    .code(code)
                    .message(if (code == 200) "OK" else "Error")
                    .body(body.toResponseBody("application/json".toMediaType()))
                    .build()
            }
            .build()
        return client
    }

    @Test
    fun `empty api key reports auth error immediately without network call`() = runBlocking {
        val client = GeminiVisionClient(apiKeyProvider = { "" })
        val result = client.analyzeImage("fake-jpeg".toByteArray())
        assertTrue(result is VisionResult.Error)
        val error = result as VisionResult.Error
        assertTrue(error.isAuthError)
        assertTrue(error.message.contains("not configured"))
    }

    @Test
    fun `empty image bytes reports validation error`() = runBlocking {
        val client = GeminiVisionClient(apiKeyProvider = { "valid-key" })
        val result = client.analyzeImage(ByteArray(0))
        assertTrue(result is VisionResult.Error)
        val error = result as VisionResult.Error
        assertTrue(error.message.contains("No image captured"))
    }

    @Test
    fun `successful response extracts answer text accurately`() = runBlocking {
        val fakeResponse = """
            {
              "candidates": [
                {
                  "content": {
                    "parts": [
                      { "text": "This is a Sony DSLR camera with a 50mm lens." }
                    ]
                  }
                }
              ]
            }
        """.trimIndent()

        val mockHttp = mockClient(200, fakeResponse)
        val client = GeminiVisionClient(apiKeyProvider = { "test-api-key" }, client = mockHttp)

        val result = client.analyzeImage(
            jpegBytes = "test-bytes".toByteArray(),
            userPrompt = "What is this object?",
            focusMode = LensFocusMode.OBJECT_INSPECT
        )

        assertTrue(result is VisionResult.Success)
        val success = result as VisionResult.Success
        assertEquals("This is a Sony DSLR camera with a 50mm lens.", success.text)
        assertEquals("What is this object?", success.promptUsed)
        assertEquals(LensFocusMode.OBJECT_INSPECT, success.focusMode)
        assertTrue(success.durationMs >= 0)
    }

    @Test
    fun `invalid api key response is classified as auth error`() = runBlocking {
        val errorResponse = """
            {
              "error": {
                "code": 400,
                "message": "API key not valid. Please pass a valid API key.",
                "status": "INVALID_ARGUMENT"
              }
            }
        """.trimIndent()

        val mockHttp = mockClient(400, errorResponse)
        val client = GeminiVisionClient(apiKeyProvider = { "bad-key" }, client = mockHttp)

        val result = client.analyzeImage("test-bytes".toByteArray())
        assertTrue(result is VisionResult.Error)
        val error = result as VisionResult.Error
        assertTrue(error.isAuthError)
    }

    @Test
    fun `rate limit 429 response is classified appropriately`() = runBlocking {
        val mockHttp = mockClient(429, "{\"error\": \"RESOURCE_EXHAUSTED\"}")
        val client = GeminiVisionClient(apiKeyProvider = { "valid-key" }, client = mockHttp)

        val result = client.analyzeImage("test-bytes".toByteArray())
        assertTrue(result is VisionResult.Error)
        val error = result as VisionResult.Error
        assertEquals(429, error.httpCode)
        assertTrue(error.message.contains("quota exceeded", ignoreCase = true))
    }

    @Test
    fun `network io exception is caught and formatted cleanly`() = runBlocking {
        val failingClient = OkHttpClient.Builder()
            .addInterceptor { throw IOException("Connection reset by peer") }
            .build()
        val client = GeminiVisionClient(apiKeyProvider = { "valid-key" }, client = failingClient)

        val result = client.analyzeImage("test-bytes".toByteArray())
        assertTrue(result is VisionResult.Error)
        val error = result as VisionResult.Error
        assertTrue(error.message.contains("Network error", ignoreCase = true))
    }
}
