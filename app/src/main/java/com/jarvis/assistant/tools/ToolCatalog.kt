package com.jarvis.assistant.tools

import com.jarvis.assistant.social.FacebookShare
import org.json.JSONArray
import org.json.JSONObject

/**
 * The fixed allowlist of registry tools. Nothing a user, a web page or the model says can add a tool,
 * widen a schema or skip a confirmation: all of that is decided here, at build time.
 */
object ToolCatalog {
    const val WEB_SEARCH = "web_search"
    const val DEEP_RESEARCH = "deep_research"
    const val BUILD_WEBSITE = "build_website"
    const val UPDATE_WEBSITE = "update_website"
    const val SHARE_ON_FACEBOOK = "share_on_facebook"
    const val STAGE_FACEBOOK_TEXT = "stage_facebook_text"
    const val PREPARE_WHATSAPP = "prepare_whatsapp_message"
    const val OPEN_SYSTEM_SCREEN = "open_system_screen"
    const val OPEN_MAPS = "open_maps"
    const val OPEN_DIALER = "open_dialer"
    const val COMPOSE_SMS = "compose_sms"
    const val STOCK_INDICATOR = "stock_indicator"
    const val PC_STATUS = "pc_status"
    const val PC_OPEN_APP = "pc_open_app"
    const val PC_NOTIFY = "pc_notify"
    const val OPEN_VISUAL_LENS = "open_visual_lens"
    const val READ_CHAT_NOTIFICATIONS = "read_chat_notifications"
    const val REPLY_CHAT_NOTIFICATION = "reply_chat_notification"

    const val MAX_SITE_HTML_CHARS = 60_000

    val specs: List<ToolSpec> = listOf(
        // ---- Web search & research -------------------------------------------------------------
        ToolSpec(
            WEB_SEARCH,
            "Searches the live web (Google Search grounding) and returns an answer with numbered sources. " +
                "Use for current facts, news, prices and anything you are not sure of. Cite sources by [n]. " +
                "If the result says grounded=false or the search failed, say so; never invent sources.",
            listOf(ToolParam("query", ParamType.STRING, "A focused search query.", maxLength = 300)),
            timeoutMs = 20_000L
        ),
        ToolSpec(
            DEEP_RESEARCH,
            "Researches a topic with 2-4 separate focused searches and returns findings plus one shared, " +
                "numbered source list. Write a detailed summary with [n] citations, compare the findings, and " +
                "explicitly point out where sources disagree. Never add facts or sources that are not in the result.",
            listOf(
                ToolParam("topic", ParamType.STRING, "The overall research topic.", maxLength = 200),
                ToolParam(
                    "queries", ParamType.STRING_ARRAY,
                    "2 to 4 distinct, focused sub-questions that together cover the topic (include one that looks for opposing views).",
                    maxLength = 200, minItems = 2, maxItems = 4
                )
            ),
            timeoutMs = 45_000L
        ),

        // ---- Website builder -------------------------------------------------------------------
        ToolSpec(
            BUILD_WEBSITE,
            "Builds a single-page website / landing page from the complete HTML (with inline CSS and optional " +
                "inline JavaScript) you write, and opens it in a secure offline preview where the user can " +
                "edit the source, save and export it. No external files, images, scripts or network access " +
                "(use inline SVG/CSS). Returns a slug you can pass to update_website.",
            listOf(
                ToolParam("title", ParamType.STRING, "Short page title.", maxLength = 80),
                ToolParam("html", ParamType.STRING, "Complete HTML document with inline <style> and optional inline <script>.", maxLength = MAX_SITE_HTML_CHARS)
            )
        ),
        ToolSpec(
            UPDATE_WEBSITE,
            "Replaces the HTML of a website previously created with build_website (regenerate / edit) and reopens the preview.",
            listOf(
                ToolParam("slug", ParamType.STRING, "The slug returned by build_website.", maxLength = 90),
                ToolParam("html", ParamType.STRING, "The complete new HTML document.", maxLength = MAX_SITE_HTML_CHARS)
            )
        ),

        // ---- Facebook & WhatsApp ---------------------------------------------------------------
        ToolSpec(
            SHARE_ON_FACEBOOK,
            "Opens Facebook's official share dialog for a public https link. The user must review and tap " +
                "Post themselves; this tool never posts. Never tell the user it has been posted.",
            listOf(ToolParam("link", ParamType.STRING, "A public http(s) link to share.", maxLength = 1500)),
            precheck = { a -> if (FacebookShare.validateLink(a.optString("link")) == null) "That is not a valid public http(s) link." else null }
        ),
        ToolSpec(
            STAGE_FACEBOOK_TEXT,
            "For a Facebook post, Story text or caption you have already written: copies it to the clipboard and " +
                "opens Facebook so the user can paste, review and publish it themselves. Facebook does not allow " +
                "apps to pre-fill or publish posts, so nothing is posted. Never claim it was posted.",
            listOf(
                ToolParam("kind", ParamType.STRING, "post, story or caption.", maxLength = 10, allowedValues = listOf("post", "story", "caption")),
                ToolParam("text", ParamType.STRING, "The finished text to stage.", maxLength = 2000)
            )
        ),
        ToolSpec(
            PREPARE_WHATSAPP,
            "Opens WhatsApp with a drafted message ready. With a phone number it uses WhatsApp's official " +
                "click-to-chat link; without one it opens WhatsApp's contact picker. The user reviews and taps " +
                "Send; this tool never sends. Never claim the message was sent.",
            listOf(
                ToolParam("message", ParamType.STRING, "The drafted message.", maxLength = WhatsAppPlan.MAX_TEXT),
                ToolParam("number", ParamType.STRING, "Optional international phone number.", required = false, maxLength = 20)
            ),
            precheck = { a ->
                when {
                    !WhatsAppPlan.validText(a.optString("message")) -> "The message is empty or too long."
                    a.has("number") && WhatsAppPlan.chatLink(a.optString("number"), a.optString("message")) == null -> "That phone number is not valid."
                    else -> null
                }
            }
        ),

        // ---- Phone automation ------------------------------------------------------------------
        ToolSpec(
            OPEN_SYSTEM_SCREEN,
            "Opens a system Settings screen: ${SettingsScreens.actions.keys.joinToString()}. Opens the screen only; it does not change settings.",
            listOf(ToolParam("screen", ParamType.STRING, "Which settings screen.", maxLength = 20, allowedValues = SettingsScreens.actions.keys.toList()))
        ),
        ToolSpec(
            OPEN_MAPS,
            "Opens a maps app searching for a place or address.",
            listOf(ToolParam("query", ParamType.STRING, "Place or address to search for.", maxLength = MapsPlan.MAX_QUERY)),
            precheck = { a -> if (MapsPlan.geoUri(a.optString("query")) == null) "That is not a valid place or address." else null }
        ),
        ToolSpec(
            OPEN_DIALER,
            "Opens the phone dialer with a number filled in. It does NOT place the call; the user presses call.",
            listOf(ToolParam("number", ParamType.STRING, "Phone number (digits, optional leading +).", maxLength = 24)),
            precheck = { a -> if (PhoneNumbers.normalize(a.optString("number")) == null) "That is not a valid phone number." else null }
        ),
        ToolSpec(
            COMPOSE_SMS,
            "Prepares an SMS in the user's messaging app after the user approves it in a confirmation dialog. " +
                "The user must still press Send; delivery cannot be verified, so never say it was sent.",
            listOf(
                ToolParam("number", ParamType.STRING, "Recipient phone number.", maxLength = 24),
                ToolParam("message", ParamType.STRING, "SMS text.", maxLength = SmsPlan.MAX_MESSAGE)
            ),
            confirmation = ConfirmationPolicy.Required("Prepare this SMS?") { a ->
                "To: ${PhoneNumbers.normalize(a.optString("number")) ?: a.optString("number")}\n\n${a.optString("message")}"
            },
            precheck = { a ->
                when {
                    PhoneNumbers.normalize(a.optString("number")) == null -> "That is not a valid phone number."
                    !SmsPlan.validMessage(a.optString("message")) -> "The SMS text is empty or too long."
                    else -> null
                }
            }
        ),

        // ---- Stock indicators ------------------------------------------------------------------
        ToolSpec(
            STOCK_INDICATOR,
            "Computes a technical indicator (sma, ema or rsi) from real daily closing prices (Stooq public data, " +
                "possibly delayed). Report the value, the date it is for and the data source. Describe what the " +
                "indicator shows; this is information, NOT financial advice, and never predict prices.",
            listOf(
                ToolParam("symbol", ParamType.STRING, "Ticker, e.g. AAPL (US assumed) or VOD.UK.", maxLength = 12),
                ToolParam("indicator", ParamType.STRING, "sma, ema or rsi.", maxLength = 4, allowedValues = listOf("sma", "ema", "rsi")),
                ToolParam("period", ParamType.STRING, "Window length 2-200 (default 14 for rsi, 20 for sma/ema).", required = false, maxLength = 3)
            ),
            precheck = { a ->
                val p = a.optString("period", "")
                when {
                    com.jarvis.assistant.finance.StockSymbols.normalize(a.optString("symbol")) == null -> "That is not a valid ticker symbol."
                    p.isNotEmpty() && (p.toIntOrNull() ?: -1) !in com.jarvis.assistant.finance.Indicators.MIN_PERIOD..com.jarvis.assistant.finance.Indicators.MAX_PERIOD ->
                        "Period must be a whole number from 2 to 200."
                    else -> null
                }
            },
            timeoutMs = 20_000L
        ),

        // ---- PC control (requires a paired desktop companion) ----------------------------------
        ToolSpec(
            PC_STATUS,
            "Checks the paired desktop companion and returns basic PC status (name, OS, load, disk). " +
                "Only works after the user has paired a PC in JARVIS settings.",
            emptyList(),
            timeoutMs = 12_000L
        ),
        ToolSpec(
            PC_OPEN_APP,
            "Opens an application on the paired PC. Only apps the PC owner pre-approved in the companion " +
                "config can be opened. Needs the user's confirmation.",
            listOf(ToolParam("app_id", ParamType.STRING, "Approved app id, e.g. browser, notepad.", maxLength = 40)),
            confirmation = ConfirmationPolicy.Required("Open an app on your PC?") { a ->
                "Open \"${a.optString("app_id")}\" on your paired PC."
            },
            timeoutMs = 15_000L
        ),
        ToolSpec(
            PC_NOTIFY,
            "Shows a desktop notification on the paired PC.",
            listOf(
                ToolParam("title", ParamType.STRING, "Notification title.", maxLength = 60),
                ToolParam("message", ParamType.STRING, "Notification text.", maxLength = 200)
            ),
            timeoutMs = 12_000L
        ),

        // ---- Visual Lens ------------------------------------------------------------------------
        ToolSpec(
            OPEN_VISUAL_LENS,
            "Opens the Visual Lens camera viewfinder to analyze real-world objects, documents, math equations, diagrams, or scenes with Gemini Vision.",
            listOf(
                ToolParam("mode", ParamType.STRING, "Optional focus mode: 'inspect', 'ocr', 'solve', or 'live'.", required = false, allowedValues = listOf("inspect", "ocr", "solve", "live"))
            )
        ),

        // ---- Chat Notifications & Replies ------------------------------------------------------
        ToolSpec(
            READ_CHAT_NOTIFICATIONS,
            "Reads recent incoming notifications/messages from messaging apps (WhatsApp, Telegram, Messenger, SMS, etc.). Restricted to the verified owner voice.",
            listOf(
                ToolParam("unread_only", ParamType.STRING, "Whether to read unread messages only ('true' or 'false').", required = false, allowedValues = listOf("true", "false")),
                ToolParam("app", ParamType.STRING, "Optional app name filter like 'WhatsApp', 'Telegram', 'SMS'.", required = false, maxLength = 30)
            )
        ),
        ToolSpec(
            REPLY_CHAT_NOTIFICATION,
            "Stages a direct reply to a recent notification/message and asks the user for explicit voice confirmation before sending. Restricted to the verified owner voice.",
            listOf(
                ToolParam("message", ParamType.STRING, "The text message to reply with.", maxLength = 500),
                ToolParam("sender", ParamType.STRING, "Optional sender or app name to reply to.", required = false, maxLength = 60)
            )
        )
    )

    /** Gemini function declarations for [specs]. */
    fun declarations(): List<JSONObject> = specs.map { spec ->
        JSONObject().apply {
            put("name", spec.id)
            put("description", spec.description)
            put("parameters", JSONObject().apply {
                put("type", "OBJECT")
                put("properties", JSONObject().apply {
                    spec.params.forEach { p ->
                        put(p.name, JSONObject().apply {
                            when (p.type) {
                                ParamType.STRING -> {
                                    put("type", "STRING")
                                    if (p.allowedValues.isNotEmpty()) put("enum", JSONArray(p.allowedValues))
                                }
                                ParamType.STRING_ARRAY -> {
                                    put("type", "ARRAY")
                                    put("items", JSONObject().put("type", "STRING"))
                                }
                            }
                            put("description", p.description)
                        })
                    }
                })
                val required = spec.params.filter { it.required }.map { it.name }
                if (required.isNotEmpty()) put("required", JSONArray(required))
            })
        }
    }
}
