package com.jarvis.assistant.tools

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import androidx.core.content.ContextCompat
import com.jarvis.assistant.data.preferences.AppPreferences
import com.jarvis.assistant.pc.PcCrypto
import com.jarvis.assistant.pc.PcLinkClient
import com.jarvis.assistant.pc.PcResponse
import com.jarvis.assistant.search.SearchResultJson
import com.jarvis.assistant.search.WebSearchClient
import com.jarvis.assistant.social.FacebookShare
import com.jarvis.assistant.ui.web.SitePreviewActivity
import com.jarvis.assistant.web.SiteStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** Wires the allowlisted [ToolCatalog] specs to their handlers. Every launch uses a supported Android intent. */
object DefaultTools {

    fun create(
        context: Context,
        preferences: AppPreferences,
        confirmer: Confirmer,
        onEvent: (ToolEvent) -> Unit
    ): ToolRegistry {
        val app = context.applicationContext
        val search = WebSearchClient({ preferences.apiKey })
        val sites = SiteStore(SitePreviewActivity.siteRoot(app))
        val stocks = com.jarvis.assistant.finance.StockClient()

        // Gives each lambda an explicit suspend type so `to` can infer it.
        fun handler(block: suspend (JSONObject, ToolContext) -> JSONObject): ToolHandler = block

        fun launch(intent: Intent): Boolean = try {
            app.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); true
        } catch (_: ActivityNotFoundException) { false } catch (_: SecurityException) { false }

        fun installed(pkg: String) = try { app.packageManager.getPackageInfo(pkg, 0); true } catch (_: PackageManager.NameNotFoundException) { false }

        fun fail(status: String, message: String) = JSONObject().put("success", false).put("status", status).put("message", message)

        fun openSite(slug: String): Boolean = launch(
            Intent(app, SitePreviewActivity::class.java).putExtra(SitePreviewActivity.EXTRA_SLUG, slug)
        )

        fun pcRequest(action: String, args: JSONObject): PcResponse? {
            if (!preferences.isPcPaired()) return null
            val secret = PcCrypto.parseSecret(preferences.pcSecret) ?: return null
            return PcLinkClient(preferences.pcHost, preferences.pcPort, PcCrypto.deriveKey(secret)).request(action, args)
        }

        fun pcJson(r: PcResponse?, verifiedOnOk: Boolean): JSONObject = when {
            r == null -> fail("NOT_PAIRED", "No PC is paired. Open JARVIS Settings > PC Control to pair one.")
            !r.ok -> fail(r.status, r.message)
            else -> JSONObject().put("success", true).put("message", r.message).put("verified", verifiedOnOk).put("pc", r.data)
        }

        val handlers: Map<String, ToolHandler> = mapOf(
            // ---- search ----
            ToolCatalog.WEB_SEARCH to handler { args, ctx ->
                ctx.progress("Searching the web…")
                SearchResultJson.single(search.search(args.getString("query")))
            },
            ToolCatalog.DEEP_RESEARCH to handler { args, ctx ->
                ctx.progress("Researching with several searches…")
                val arr = args.getJSONArray("queries")
                search.deepResearch(args.getString("topic"), List(arr.length()) { arr.getString(it) })
            },

            // ---- website builder ----
            ToolCatalog.BUILD_WEBSITE to handler { args, ctx ->
                ctx.progress("Saving the website…")
                val saved = sites.save(args.getString("title"), args.getString("html"))
                val opened = openSite(saved.slug)
                JSONObject().put("success", true).put("slug", saved.slug).put("preview_opened", opened).put("message",
                    if (opened) "Website saved and opened in a secure offline preview. The user can edit, save and export it there."
                    else "Website saved, but the preview could not be opened automatically.")
            },
            ToolCatalog.UPDATE_WEBSITE to handler { args, ctx ->
                ctx.progress("Updating the website…")
                val saved = sites.update(args.getString("slug"), args.getString("html"))
                if (saved == null) fail(ToolStatus.FAILED, "No website with that slug exists. Use build_website first.")
                else JSONObject().put("success", true).put("slug", saved.slug).put("preview_opened", openSite(saved.slug))
                    .put("message", "Website updated.")
            },

            // ---- Facebook / WhatsApp ----
            ToolCatalog.SHARE_ON_FACEBOOK to handler { args, _ ->
                val url = FacebookShare.shareDialogUrl(args.getString("link"))!!
                val opened = launch(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                JSONObject().put("success", opened).put("posted", false).put("message",
                    if (opened) "Opened Facebook's share dialog. The user must review it and tap Post; nothing has been posted."
                    else "Could not open the Facebook share dialog.")
            },
            ToolCatalog.STAGE_FACEBOOK_TEXT to handler { args, _ ->
                val clip = app.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                val copied = try { clip.setPrimaryClip(ClipData.newPlainText("JARVIS ${args.getString("kind")}", args.getString("text"))); true }
                catch (_: Exception) { false }
                if (!copied) return@handler fail(ToolStatus.FAILED, "Could not copy the text to the clipboard.")
                val fbIntent = app.packageManager.getLaunchIntentForPackage("com.facebook.katana")
                val opened = launch(fbIntent ?: Intent(Intent.ACTION_VIEW, Uri.parse("https://www.facebook.com")))
                JSONObject().put("success", true).put("posted", false).put("clipboard_set", true).put("facebook_app_opened", opened && fbIntent != null)
                    .put("message", (if (opened) "Copied the ${args.getString("kind")} text and opened Facebook. " else "Copied the text, but could not open Facebook. ") +
                        "The user must paste, review and publish it themselves; nothing has been posted.")
            },
            ToolCatalog.PREPARE_WHATSAPP to handler { args, _ ->
                val pkg = listOf("com.whatsapp", "com.whatsapp.w4b").firstOrNull { installed(it) }
                    ?: return@handler fail("APP_NOT_INSTALLED", "WhatsApp is not installed on this phone.")
                val message = args.getString("message")
                val intent = if (args.has("number")) {
                    Intent(Intent.ACTION_VIEW, Uri.parse(WhatsAppPlan.chatLink(args.getString("number"), message)!!)).setPackage(pkg)
                } else {
                    Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, message).setPackage(pkg)
                }
                val opened = launch(intent)
                JSONObject().put("success", opened).put("sent", false).put("message",
                    if (opened) "Opened WhatsApp with the message ready. It has NOT been sent; the user must review it and press Send."
                    else "Could not open WhatsApp.")
            },

            // ---- phone automation ----
            ToolCatalog.OPEN_SYSTEM_SCREEN to handler { args, _ ->
                val screen = args.getString("screen")
                val opened = launch(Intent(SettingsScreens.actions.getValue(screen)))
                if (opened) JSONObject().put("success", true).put("message", "Opened the $screen settings screen.")
                else fail(ToolStatus.FAILED, "This phone has no '$screen' settings screen.")
            },
            ToolCatalog.OPEN_MAPS to handler { args, _ ->
                val q = args.getString("query")
                val opened = launch(Intent(Intent.ACTION_VIEW, Uri.parse(MapsPlan.geoUri(q)!!))) ||
                    launch(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/maps/search/?api=1&query=" + Uri.encode(q))))
                if (opened) JSONObject().put("success", true).put("message", "Opened maps for \"$q\".")
                else fail("APP_NOT_INSTALLED", "No maps app or browser is available to open that.")
            },
            ToolCatalog.OPEN_DIALER to handler { args, _ ->
                val number = PhoneNumbers.normalize(args.getString("number"))!!
                val opened = launch(Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", number, null)))
                JSONObject().put("success", opened).put("call_placed", false).put("message",
                    if (opened) "Opened the dialer with $number. The call has NOT been placed; the user must press call."
                    else "No dialer app is available.")
            },
            ToolCatalog.COMPOSE_SMS to handler { args, _ ->
                val number = PhoneNumbers.normalize(args.getString("number"))!!
                val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:$number")).putExtra("sms_body", args.getString("message"))
                val opened = launch(intent)
                JSONObject().put("success", opened).put("sent", false).put("message",
                    if (opened) "Opened the messaging app with the SMS ready. It has NOT been sent; the user must press Send."
                    else "No messaging app is available to compose an SMS.")
            },

            // ---- stock indicators ----
            ToolCatalog.STOCK_INDICATOR to handler { args, ctx ->
                ctx.progress("Fetching price data…")
                val indicator = args.getString("indicator")
                val period = args.optString("period", "").toIntOrNull() ?: if (indicator == "rsi") 14 else 20
                when (val data = stocks.fetchDaily(args.getString("symbol"))) {
                    is com.jarvis.assistant.finance.StockResult.Failure -> fail(ToolStatus.FAILED, data.message)
                    is com.jarvis.assistant.finance.StockResult.Success -> {
                        val closes = data.candles.map { it.close }
                        val series = when (indicator) {
                            "sma" -> com.jarvis.assistant.finance.Indicators.sma(closes, period)
                            "ema" -> com.jarvis.assistant.finance.Indicators.ema(closes, period)
                            else -> com.jarvis.assistant.finance.Indicators.rsi(closes, period)
                        }
                        val last = series.lastOrNull()
                        if (last == null) fail(ToolStatus.FAILED, "Not enough price history for a $period-day $indicator (have ${closes.size} days).")
                        else JSONObject().apply {
                            put("success", true)
                            put("symbol", data.symbol)
                            put("indicator", indicator)
                            put("period", period)
                            put("value", Math.round(last * 100.0) / 100.0)
                            put("as_of", data.candles.last().date)
                            put("last_close", data.candles.last().close)
                            put("data_points", closes.size)
                            put("source", "Stooq daily closes (public data, may be delayed)")
                            put("message", "Computed from real daily closes. Not financial advice.")
                        }
                    }
                }
            },

            // ---- PC control ----
            ToolCatalog.PC_STATUS to handler { _, ctx ->
                ctx.progress("Contacting your PC…")
                pcJson(withContext(Dispatchers.IO) { pcRequest("status", JSONObject()) }, verifiedOnOk = true)
            },
            ToolCatalog.PC_OPEN_APP to handler { args, ctx ->
                ctx.progress("Asking your PC to open the app…")
                pcJson(withContext(Dispatchers.IO) { pcRequest("open_app", JSONObject().put("app_id", args.getString("app_id"))) }, verifiedOnOk = false)
            },
            ToolCatalog.PC_NOTIFY to handler { args, ctx ->
                ctx.progress("Sending a notification to your PC…")
                pcJson(withContext(Dispatchers.IO) {
                    pcRequest("notify", JSONObject().put("title", args.getString("title")).put("message", args.getString("message")))
                }, verifiedOnOk = true)
            },

            // ---- Visual Lens ----
            ToolCatalog.OPEN_VISUAL_LENS to handler { args, ctx ->
                ctx.progress("Opening Visual Lens…")
                val mode = args.optString("mode", "")
                val intent = Intent(app, com.jarvis.assistant.ui.lens.VisualLensActivity::class.java).apply {
                    if (mode.isNotEmpty()) putExtra("initial_mode", mode)
                }
                val opened = launch(intent)
                JSONObject().put("success", opened).put("message",
                    if (opened) "Opened Visual Lens viewfinder. Point the camera at any scene, document, or object to inspect."
                    else "Could not open Visual Lens.")
            },

            // ---- Chat Notifications & Replies ----
            ToolCatalog.READ_CHAT_NOTIFICATIONS to handler { args, ctx ->
                ctx.progress("Checking incoming messages…")
                val isOwnerVerified = com.jarvis.assistant.background.JarvisConversationService.isOwnerVoiceVerifiedForCurrentTurn()
                if (preferences.isOwnerVoiceEnabled && preferences.hasOwnerVoiceProfile() && !isOwnerVerified) {
                    return@handler fail("OWNER_VOICE_REQUIRED", "Access denied: Reading notifications requires the verified owner's voice.")
                }
                val unreadOnly = args.optString("unread_only", "true") != "false"
                val appFilter = args.optString("app", "").takeIf { it.isNotBlank() }
                val isBengali = preferences.language.equals("Bengali", ignoreCase = true)
                val summary = com.jarvis.assistant.automation.notifications.NotificationMessageStore.readNotifications(
                    unreadOnly = unreadOnly,
                    appFilter = appFilter,
                    isBengali = isBengali
                )
                JSONObject().put("success", true).put("messages_read", summary)
            },
            ToolCatalog.REPLY_CHAT_NOTIFICATION to handler { args, ctx ->
                ctx.progress("Staging reply…")
                val isOwnerVerified = com.jarvis.assistant.background.JarvisConversationService.isOwnerVoiceVerifiedForCurrentTurn()
                if (preferences.isOwnerVoiceEnabled && preferences.hasOwnerVoiceProfile() && !isOwnerVerified) {
                    return@handler fail("OWNER_VOICE_REQUIRED", "Access denied: Replying to notifications requires the verified owner's voice.")
                }
                val message = args.getString("message")
                val sender = args.optString("sender", "").takeIf { it.isNotBlank() }
                val isBengali = preferences.language.equals("Bengali", ignoreCase = true)
                val draftQuestion = com.jarvis.assistant.automation.notifications.NotificationMessageStore.stageReply(
                    target = sender,
                    replyText = message,
                    isBengali = isBengali
                )
                JSONObject().put("success", true).put("confirmation_required", true).put("message", draftQuestion)
            }
        )

        return ToolRegistry(
            specs = ToolCatalog.specs,
            handlers = handlers,
            confirmer = confirmer,
            hasPermission = { ContextCompat.checkSelfPermission(app, it) == PackageManager.PERMISSION_GRANTED },
            onEvent = onEvent
        )
    }
}
