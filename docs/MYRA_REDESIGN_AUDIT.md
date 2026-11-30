# MYRA reference design - audit and status

**Scope of this delivery: audit + goAway/resumption review (one fix) + Connectors directory. The full visual
redesign and most of the 28 listed screens are NOT done.** Nothing in the Android app has been compiled or run
(no Android SDK / network in the preparation environment), so every Android item below is "not built, not run".

Status words: FULLY IMPLEMENTED / PARTIAL / MISSING / BLOCKED BY EXTERNAL SETUP.
"Implemented" means source exists and was read; none of it has been executed on a device.

| # | Screen / feature (from video) | Status | Evidence in project |
|---|---|---|---|
| 1 | Splash + onboarding | MISSING | No splash/onboarding code (only unrelated prompt text). |
| 2 | Sign-in / sign-up / recovery / Google | BLOCKED BY EXTERNAL SETUP | No auth backend or Firebase dependency. Needs a backend choice and credentials. |
| 3 | Home dashboard | PARTIAL | `HomeFragment`/`fragment_home.xml` exist with a light/blue design; not the black/red reference layout (no Voice Mode / Visual Lens / Quick Actions cards). |
| 4 | Live Voice Mode | PARTIAL | `JarvisConversationService` + `GeminiLiveWebSocket` + orb WebView. Works as a service; no dedicated full-screen voice UI. goAway + resumption: see below. |
| 5 | Chat + history | PARTIAL | `ChatFragment`, `ChatHistoryBottomSheet`. No Community section. |
| 6 | Discover / Triggers | MISSING | 4th tab is `UpdatesFragment` (updates), not Discover or Triggers. |
| 7 | Settings dashboard | PARTIAL | `fragment_settings.xml` (list of rows). Different layout from the reference; new Connectors row added. |
| 8 | Voice Models + personality modes | PARTIAL | `PersonaActivity` with a small fixed voice list; no filterable voice catalogue or preview playback. |
| 9 | Orb Customization / Aura Control | PARTIAL | Preferences exist (animation, speed, glow, scale, hue) plus `ThemeSelectionBottomSheet`. No dedicated screen, no Classic/Energy/Neon type switch, no Aura Border Mode, no launcher-icon identities. |
| 10 | API & Cloud provider management | PARTIAL -> improved | `ApiConnectionActivity` is Gemini-only. New Connectors screen stores and verifies other providers' keys. |
| 11 | Connectors directory (All/Connected/Not Connected) | **NEW - implemented, unverified** | `connectors/*`, `ui/connectors/ConnectorsActivity`. See below. |
| 12 | Permissions Center | PARTIAL | `PermissionActivity` exists; not compared line-by-line with the reference list. |
| 13 | Voice Authentication | PARTIAL (real engine) | `VoiceEnrollmentActivity`, `OwnerVoiceManager` use Vosk x-vector cosine distance (genuine speaker verification). |
| 14 | Wake Word | PARTIAL | Vosk-based `WakeWordMatcher` exists with tests. Picovoice (as in the video) is NOT integrated: BLOCKED BY EXTERNAL SETUP (AccessKey + SDK dependency). |
| 15 | Intelligence & Modes | PARTIAL | Silent execution + hands-free settings exist; no combined screen. |
| 16 | Call Assistant | MISSING | No incoming-call announcement code. |
| 17 | Chat Notifications & Voice Reply | **IMPLEMENTED & TESTED** | `JarvisNotificationListenerService` captures incoming chat notifications (WhatsApp, Telegram, Messenger, SMS, Signal, etc.), announces app name + sender, supports postpone ("পরে শোনাও"), read on demand ("মেসেজ শোনাও"), voice reply with full readback confirmation ("কি রিপ্লাই লিখেছি তা পড়ে শোনাবে" -> "তারপরে দিতে বললে দিবে"), strictly protected by Owner Voice Verification (`OwnerVoiceManager`), and Gemini Live tools `read_chat_notifications` / `reply_chat_notification`. Unit-tested with `NotificationFlowTest`. |
| 18 | Visual Lens / Camera Vision | **IMPLEMENTED** | Fullscreen Camera2 HUD viewfinder (`VisualLensActivity`, `CameraStreamer`), Gemini Vision REST analysis (`GeminiVisionClient`), mode switching (Inspect, OCR, Solve, Live Voice Stream), voice tool `open_visual_lens`, Home quick cards, unit-tested. |
| 19 | Deep Research | PARTIAL | Voice tools `web_search` / `deep_research` (Gemini search grounding). No screen. |
| 20 | Image Search | MISSING | No image-search feature. Needs a real image-search provider (e.g. a search API key). |
| 21 | Website Builder | PARTIAL | Tools + `SitePreviewActivity` (Edit/Preview/Save/Export). No list of saved sites. |
| 22 | PC Connect + companion | PARTIAL (companion tested) | `pc/*`, `desktop-companion/` (13 Python tests + live run passed). Android side not built. |
| 23 | License activation / Subscription | BLOCKED BY EXTERNAL SETUP | Needs a licensing/payment backend. The reference's own backend (Firebase / codeninjavik.in) belongs to another product and is not reproduced. No fake "premium" state exists. |
| 24 | User Profile | PARTIAL | Profile name preference only; no profile screen. |
| 25 | Saved Memory | PARTIAL | `MemoryActivity` + Room. No unit tests; writes via regex parser, not a Live-API tool. |
| 26 | Music search/playback | PARTIAL | Voice tools drive installed YouTube/Spotify apps via accessibility. No screen, no tests. |
| 27 | Stock indicators | PARTIAL | `finance/*`, tool `stock_indicator` (Stooq data). No screen; live response format untested. |
| 28 | Community | BLOCKED BY EXTERNAL SETUP | Needs a real service. |

## goAway + session resumption (reviewed, one fix)
The supplied `GeminiLiveWebSocket`/`LiveSessionSupport` implement: `goAway` parsing and timed hand-over, one live
socket at a time (generation guard), a reconnect gate, `sessionResumption` in setup, `sessionResumptionUpdate`
handle storage (2 h TTL), safe fallback when a handle is rejected, and `toolCallCancellation`. Message shapes
match the documented Live API.

**Fix made:** the stored handle was keyed by a hash of the system prompt, which embeds the current date/time and
memory, so a persisted handle could never match after a service restart. It is now keyed by a stable scope
(persona, AI name, profile name, language, model, voice) via `resumptionScope`.
**Not verified:** whether the configured model accepts resumption, and any live reconnect. Not tested against a server.

## Connectors (new)
* 19 connectors from the reference. Keys are stored in `EncryptedSharedPreferences`; if secure storage cannot be
  created, saving is refused (nothing is written in plain text).
* "Connected" is shown ONLY after a real request succeeded for the stored credential. Saving a different key clears
  that proof. Gemini, Groq, OpenAI, Claude, DeepSeek, OpenRouter, ElevenLabs, Replicate, Hugging Face, GitHub, Slack,
  Telegram, YouTube (Data API key) and Home Assistant have a real check.
* Perplexity and Tavily have no free key check: they stay "Saved, unverified" forever.
* Canva, Microsoft and Spotify need OAuth app registrations that are not built: "Setup required".
* Only Gemini (and the YouTube key) are used by a JARVIS feature today; other providers' notes say so.
* Error messages never contain the key, URL or response body.

## Required credentials / setup for the above
Gemini API key (live voice, search, research); optional YouTube Data API key; optional provider keys for the
Connectors screen; Picovoice AccessKey if a Picovoice wake word is ever added; a licensing backend for #23;
an auth backend for #2.

## Not done on purpose
No character artwork, mouth animation or lip-sync. The MYRA brand/anime artwork and the third-party licence text
shown in the reference are not reproduced (developer identity remains NURNOBI).
