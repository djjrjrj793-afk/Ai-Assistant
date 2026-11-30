package com.jarvis.assistant.connectors

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.IOException
import java.io.InterruptedIOException
import java.util.concurrent.TimeUnit

data class HttpOutcome(val code: Int, val body: String)

fun interface HttpExecutor {
    @Throws(IOException::class)
    fun execute(request: VerifyRequest): HttpOutcome
}

sealed class VerifyResult {
    object Success : VerifyResult()
    /** The service answered and refused the credential. */
    data class Rejected(val reason: String) : VerifyResult()
    /** Could not decide (network, timeout, rate limit, server error). The credential may still be fine. */
    data class Failed(val reason: String) : VerifyResult()
    object NotVerifiable : VerifyResult()
}

class ConnectorVerifier(private val http: HttpExecutor) {

    /** Runs the connector's real check. Error text never contains the secret, URL or response body. */
    fun verify(spec: ConnectorSpec, secret: String, baseUrl: String?): VerifyResult {
        if (spec.auth == AuthKind.OAUTH_REQUIRED) return VerifyResult.NotVerifiable
        val builder = spec.requestBuilder ?: return VerifyResult.NotVerifiable
        val request = builder(secret, baseUrl) ?: return VerifyResult.Failed("That credential or URL is not in a valid format.")
        val outcome = try {
            http.execute(request)
        } catch (_: InterruptedIOException) {
            return VerifyResult.Failed("The service did not answer in time.")
        } catch (_: IOException) {
            return VerifyResult.Failed("Could not reach the service. Check the internet connection.")
        } catch (_: Exception) {
            return VerifyResult.Failed("The check could not be completed.")
        }
        return classify(request, outcome)
    }

    internal fun classify(request: VerifyRequest, outcome: HttpOutcome): VerifyResult {
        val code = outcome.code
        if (code in 200..299) {
            if (!request.requireOkField) return VerifyResult.Success
            val json = try { JSONObject(outcome.body) } catch (_: Exception) { return VerifyResult.Failed("The service sent an unexpected reply.") }
            if (json.optBoolean("ok", false)) return VerifyResult.Success
            val err = json.optString("error", "").filter { it.isLetterOrDigit() || it == '_' }.take(40)
            return VerifyResult.Rejected(if (err.isEmpty()) "The service rejected these credentials." else "The service rejected these credentials ($err).")
        }
        val keyInvalid = outcome.body.contains("API key not valid", ignoreCase = true) || outcome.body.contains("API_KEY_INVALID", ignoreCase = true)
        return when {
            code == 401 || code == 403 || keyInvalid -> VerifyResult.Rejected("The service rejected these credentials.")
            code == 429 -> VerifyResult.Failed("The service is rate limiting requests. Try again later.")
            code in 500..599 -> VerifyResult.Failed("The service had an error (HTTP $code). Try again later.")
            else -> VerifyResult.Failed("Unexpected reply (HTTP $code).")
        }
    }
}

/** Real network executor. Redirects are not followed so credentials can never be forwarded elsewhere. */
class OkHttpExecutor(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .callTimeout(15, TimeUnit.SECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
        .build()
) : HttpExecutor {
    override fun execute(request: VerifyRequest): HttpOutcome {
        val url = request.url.toHttpUrlOrNull() ?: throw IOException("bad url")
        val builder = Request.Builder().url(url)
        request.headers.forEach { (k, v) -> builder.header(k, v) }
        if (request.method == "POST") builder.post((request.body ?: "").toRequestBody(null)) else builder.get()
        return client.newCall(builder.build()).execute().use { response ->
            HttpOutcome(response.code, response.peekBody(65_536).string())
        }
    }
}
