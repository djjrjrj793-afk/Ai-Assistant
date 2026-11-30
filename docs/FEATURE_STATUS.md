# Feature status (truthful checklist)

**Nothing in the Android app has been compiled or run.** The environment used to prepare this ZIP had no
Android SDK and no network, so `./gradlew :app:assembleDebug :app:testDebugUnitTest` has NOT been run.
The only code that was actually executed is the Python desktop companion (13 tests + a live end-to-end run).
Statuses below mean: *implemented* = source exists and was read; *unverified* = not compiled/run on a device.

| Feature | Entry points | Status | UI -> real handler | Notes |
|---|---|---|---|---|
| Persistent memory | `data/memory/*` (Room), `MemoryManager`, `ui/memory/MemoryActivity` (Home + Settings buttons), system-prompt injection in `JarvisConversationService` | Implemented, unverified | Yes | Writes happen via the regex `CommandParser` (remember/forget) and automatic learning, not a Live-API tool. No unit tests. |
| SMA/EMA/RSI stock tool | `finance/Indicators.kt`, `finance/StockData.kt`, tool `stock_indicator` | **New**, unverified | Voice tool only | Keyless Stooq CSV (may be delayed; response format not tested live). Math tests use values from an independent Python implementation. Not financial advice. |
| Music search/playback | `automation/youtube/*`, tools `search_and_play_youtube`, `search_youtube`, `media_playback_control`, `VisualTaskOrchestrator.runSpotifySmartSearch` | Existing, unverified | Voice tools | Relies on accessibility automation of other apps; YouTube API key optional. No tests. |
| Duet voice | none | **Missing** | none | Never specified; no code exists. Needs a definition before building. |
| Live voice lifecycle | `network/GeminiLiveWebSocket.kt`, `ReconnectPolicy`, `JarvisConversationService` | Partial, unverified | Mic/orb taps | Server `goAway` parsing, drain-then-handover before the deadline, `sessionResumption` in setup, handle storage/reuse with fresh-session fallback, single-socket/single-reconnect guards. Pure logic is unit-tested; the socket class itself (OkHttp/Log) is not, and nothing here has been verified against the live API or on a device. Whether the configured models accept `sessionResumption` is unconfirmed; the client falls back if the server rejects it. |
| Phone automation | `tools/ToolCatalog`, `IntentPlans`, `DefaultTools` (settings, maps, dialer, SMS compose) plus existing `PhoneControlManager` tools | Implemented, unverified | Voice tools; SMS needs `ActionConfirmActivity` | Confirmation dialog can be blocked from the background; action is then NOT performed. |
| Social sharing | tools `share_on_facebook`, `stage_facebook_text`, `prepare_whatsapp_message` | Implemented, unverified | Voice tools | Never posts/sends; user finishes in the app. |
| Web research | `search/*`, tools `web_search`, `deep_research` | Implemented, unverified | Voice tools | Needs a Gemini API key; citations only from grounding metadata. |
| Website builder | `web/SiteBuilder.kt`, `ui/web/SitePreviewActivity`, tools `build_website`, `update_website` | Implemented, unverified | Preview has Edit/Save/Export buttons | No in-app list of saved sites; reopen is via the tool only. |
| Custom tool registry | `tools/ToolRegistry.kt`, `ToolCatalog.kt` | Implemented, unverified | n/a | Allowlist, schemas, confirmation, timeouts, de-dup, cancellation. |
| PC control | `pc/*`, `ui` row in Settings, `desktop-companion/` | Implemented; **companion tested** | Settings > PC Control | Android side unverified. LAN port, no QR/PC-side approval, no forward secrecy. |
| Visual Lens / Camera Vision | `vision/GeminiVisionClient.kt`, `vision/CameraStreamer.kt`, `ui/lens/VisualLensActivity`, tool `open_visual_lens` | **New**, implemented | Home buttons + Voice tool | Fullscreen Camera2 HUD viewfinder, Gemini Multimodal REST API, mode switching (Inspect, OCR, Solve, Live Audio Lens), unit-tested. |
| Incoming Chat Notifications & Voice Reply | `automation/notifications/*`, `NotificationMessageStore`, `JarvisNotificationListenerService`, `CommandParser`, `JarvisConversationService`, tools `read_chat_notifications`, `reply_chat_notification` | **New**, implemented & unit-tested | Voice & System Notifications | Identifies sender and app name; supports postpone/read later ("পরে শোনাও"); drafts voice reply and reads back to user before sending ("কি রিপ্লাই লিখেছি তা পড়ে শোনাবে" -> "তারপরে দিতে বললে দিবে"); strictly protected by Owner Voice Verification (`OwnerVoiceManager`). |

