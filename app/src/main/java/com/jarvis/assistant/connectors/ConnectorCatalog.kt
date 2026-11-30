package com.jarvis.assistant.connectors

import java.net.URI
import java.net.URLEncoder

enum class ConnectorCategory(val label: String) {
    AI_MODELS("AI & Models"), CREATIVE("Creative"), MEDIA("Media"), AUTOMATION("Automation"), PRODUCTIVITY("Productivity")
}

enum class AuthKind {
    /** A single API key / token. */
    SECRET,

    /** A token plus the service's own base URL (self-hosted services). */
    SECRET_AND_URL,

    /** Needs an OAuth app registration and sign-in flow that this app does not implement. */
    OAUTH_REQUIRED
}

/** A single HTTP check that proves a credential works. Never logged: URLs/headers may contain secrets. */
data class VerifyRequest(
    val method: String,
    val url: String,
    val headers: Map<String, String> = emptyMap(),
    val body: String? = null,
    /** Slack/Telegram answer HTTP 200 with `"ok": false` for bad credentials. */
    val requireOkField: Boolean = false
)

data class ConnectorSpec(
    val id: String,
    val name: String,
    val description: String,
    val category: ConnectorCategory,
    val auth: AuthKind,
    val secretLabel: String = "API key",
    /** Which JARVIS feature actually uses this connector today; null means none does yet. */
    val usedBy: String? = null,
    val note: String? = null,
    /** Null means there is no cheap, side-effect-free way to verify the credential. */
    val requestBuilder: ((secret: String, baseUrl: String?) -> VerifyRequest?)? = null
) {
    val canVerify: Boolean get() = auth != AuthKind.OAUTH_REQUIRED && requestBuilder != null
}

object ConnectorInput {
    const val MIN_SECRET = 8
    const val MAX_SECRET = 512

    /** Returns an error message, or null if the credential is acceptable. */
    fun validateSecret(secret: String): String? {
        val s = secret
        if (s.length < MIN_SECRET) return "That looks too short to be a valid key."
        if (s.length > MAX_SECRET) return "That is too long to be a valid key."
        if (s.any { it.isWhitespace() || it.isISOControl() }) return "Keys cannot contain spaces or line breaks."
        return null
    }

    /** Normalizes a self-hosted base URL (http/https, no credentials, no query), or null if unusable. */
    fun normalizeBaseUrl(raw: String): String? {
        val text = raw.trim().trimEnd('/')
        if (text.isEmpty() || text.length > 300 || text.any { it.isWhitespace() }) return null
        val uri = try { URI(text) } catch (_: Exception) { return null }
        val scheme = uri.scheme?.lowercase() ?: return null
        if (scheme != "http" && scheme != "https") return null
        if (uri.host.isNullOrBlank() || uri.userInfo != null || uri.query != null || uri.fragment != null) return null
        return text
    }

    fun mask(secret: String?): String =
        if (secret.isNullOrEmpty()) "" else "\u2022\u2022\u2022\u2022" + secret.takeLast(4.coerceAtMost(secret.length / 3))
}

object ConnectorCatalog {
    private fun bearer(url: String, method: String = "GET", extra: Map<String, String> = emptyMap()) =
        { secret: String, _: String? -> VerifyRequest(method, url, mapOf("Authorization" to "Bearer $secret") + extra) }

    private val TELEGRAM_TOKEN = Regex("^\\d{5,}:[A-Za-z0-9_-]{30,}$")

    val all: List<ConnectorSpec> = listOf(
        // ---- AI & Models ----
        ConnectorSpec(
            "gemini", "Gemini", "Google's Gemini - powers live voice, web search and research",
            ConnectorCategory.AI_MODELS, AuthKind.SECRET, "Gemini API key",
            usedBy = "Live voice, web search, deep research, stock tools",
            requestBuilder = { key, _ ->
                VerifyRequest("GET", "https://generativelanguage.googleapis.com/v1beta/models?pageSize=1", mapOf("x-goog-api-key" to key))
            }
        ),
        ConnectorSpec("groq", "Groq", "Ultra fast AI inference", ConnectorCategory.AI_MODELS, AuthKind.SECRET,
            note = "Key verified only; no JARVIS feature routes requests to Groq yet.",
            requestBuilder = bearer("https://api.groq.com/openai/v1/models")),
        ConnectorSpec("openai", "OpenAI", "GPT models and functions", ConnectorCategory.AI_MODELS, AuthKind.SECRET,
            note = "Key verified only; no JARVIS feature routes requests to OpenAI yet.",
            requestBuilder = bearer("https://api.openai.com/v1/models")),
        ConnectorSpec("claude", "Claude", "Anthropic's Claude models", ConnectorCategory.AI_MODELS, AuthKind.SECRET,
            note = "Key verified only; no JARVIS feature routes requests to Claude yet.",
            requestBuilder = { key, _ ->
                VerifyRequest("GET", "https://api.anthropic.com/v1/models?limit=1", mapOf("x-api-key" to key, "anthropic-version" to "2023-06-01"))
            }),
        ConnectorSpec("perplexity", "Perplexity", "Real-time web-aware answers", ConnectorCategory.AI_MODELS, AuthKind.SECRET,
            note = "Saved only. Perplexity has no free key-check call, so JARVIS cannot verify it without spending credits."),
        ConnectorSpec("tavily", "Tavily", "Deep web research", ConnectorCategory.AI_MODELS, AuthKind.SECRET,
            note = "Saved only. Not verified, and JARVIS research currently uses Gemini search grounding instead."),
        ConnectorSpec("deepseek", "DeepSeek", "Cost-efficient reasoning models", ConnectorCategory.AI_MODELS, AuthKind.SECRET,
            note = "Key verified only; no JARVIS feature routes requests to DeepSeek yet.",
            requestBuilder = bearer("https://api.deepseek.com/models")),
        ConnectorSpec("openrouter", "OpenRouter", "One key for many models", ConnectorCategory.AI_MODELS, AuthKind.SECRET,
            note = "Key verified only; no JARVIS feature routes requests to OpenRouter yet.",
            requestBuilder = bearer("https://openrouter.ai/api/v1/auth/key")),

        // ---- Creative ----
        ConnectorSpec("elevenlabs", "ElevenLabs", "AI voice generation", ConnectorCategory.CREATIVE, AuthKind.SECRET,
            note = "Key verified only; JARVIS speech still uses Gemini voices.",
            requestBuilder = { key, _ -> VerifyRequest("GET", "https://api.elevenlabs.io/v1/user", mapOf("xi-api-key" to key)) }),
        ConnectorSpec("replicate", "Replicate", "Run open-source models", ConnectorCategory.CREATIVE, AuthKind.SECRET,
            note = "Key verified only; no JARVIS feature uses Replicate yet.",
            requestBuilder = bearer("https://api.replicate.com/v1/account")),
        ConnectorSpec("huggingface", "Hugging Face", "Open models and datasets", ConnectorCategory.CREATIVE, AuthKind.SECRET,
            note = "Key verified only; no JARVIS feature uses Hugging Face yet.",
            requestBuilder = bearer("https://huggingface.co/api/whoami-v2")),
        ConnectorSpec("canva", "Canva", "Design and presentations", ConnectorCategory.CREATIVE, AuthKind.OAUTH_REQUIRED,
            note = "Needs a Canva Connect app registration and an OAuth sign-in flow, which is not built."),

        // ---- Productivity ----
        ConnectorSpec("slack", "Slack", "Team messaging", ConnectorCategory.PRODUCTIVITY, AuthKind.SECRET, "Bot token (xoxb-...)",
            note = "Token verified only; JARVIS does not post to Slack yet.",
            requestBuilder = { token, _ ->
                VerifyRequest("POST", "https://slack.com/api/auth.test",
                    mapOf("Authorization" to "Bearer $token", "Content-Type" to "application/x-www-form-urlencoded"), "", requireOkField = true)
            }),
        ConnectorSpec("microsoft", "Microsoft", "Outlook, OneDrive and Teams", ConnectorCategory.PRODUCTIVITY, AuthKind.OAUTH_REQUIRED,
            note = "Needs an Azure app registration and Microsoft sign-in (OAuth), which is not built."),
        ConnectorSpec("github", "GitHub", "Repositories and issues", ConnectorCategory.PRODUCTIVITY, AuthKind.SECRET, "Personal access token",
            note = "Token verified only; JARVIS does not call GitHub yet.",
            requestBuilder = bearer("https://api.github.com/user", extra = mapOf("Accept" to "application/vnd.github+json", "User-Agent" to "JARVIS-Android"))),

        // ---- Media ----
        ConnectorSpec("youtube", "YouTube", "Search videos (Data API key)", ConnectorCategory.MEDIA, AuthKind.SECRET, "YouTube Data API key",
            usedBy = "Video search when an API key is set",
            requestBuilder = { key, _ ->
                VerifyRequest("GET", "https://www.googleapis.com/youtube/v3/videos?part=id&id=dQw4w9WgXcQ&key=" + URLEncoder.encode(key, "UTF-8"))
            }),
        ConnectorSpec("spotify", "Spotify", "Music search and playback", ConnectorCategory.MEDIA, AuthKind.OAUTH_REQUIRED,
            note = "Needs a Spotify developer app and OAuth sign-in, which is not built. Music playback uses the installed Spotify/YouTube apps instead."),

        // ---- Automation ----
        ConnectorSpec("telegram", "Telegram", "Bot messaging", ConnectorCategory.AUTOMATION, AuthKind.SECRET, "Bot token (123456:ABC...)",
            note = "Token verified only; JARVIS does not send Telegram messages yet.",
            requestBuilder = { token, _ ->
                if (!TELEGRAM_TOKEN.matches(token)) null
                else VerifyRequest("GET", "https://api.telegram.org/bot$token/getMe", requireOkField = true)
            }),
        ConnectorSpec("homeassistant", "Home Assistant", "Smart home control", ConnectorCategory.AUTOMATION, AuthKind.SECRET_AND_URL, "Long-lived access token",
            note = "Token verified only; JARVIS does not control devices through Home Assistant yet. Plain http works only if Android allows cleartext to that host.",
            requestBuilder = { token, baseUrl ->
                val base = baseUrl?.let { ConnectorInput.normalizeBaseUrl(it) }
                if (base == null) null else VerifyRequest("GET", "$base/api/", mapOf("Authorization" to "Bearer $token"))
            })
    )

    val byId: Map<String, ConnectorSpec> = all.associateBy { it.id }

    init {
        require(byId.size == all.size) { "Duplicate connector ids" }
    }
}
