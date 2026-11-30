package com.jarvis.assistant.automation.command

import com.jarvis.assistant.automation.phone.DomainNormalizer
import java.util.Locale

data class ParsedCommandResult(
    val command: JarvisCommand?,
    val confidence: Float,
    val matchedPattern: String = ""
)

object CommandParser {

    private const val CONFIDENCE_THRESHOLD = 0.90f

    // Words/queries that are too vague to safely act on without checking with the user first.
    // If speech recognition only picks up one of these (or something this short), it usually
    // means the mic missed the real title, not that the user actually wants to play "it".
    private val AMBIGUOUS_PLAY_WORDS = setOf(
        "something", "anything", "whatever", "that", "this", "it", "one",
        "song", "video", "music", "gana", "gane", "track",
        "kuch", "kuch bhi", "pata nahi", "i don't know", "idk", "um", "uh", "hmm", "huh"
    )

    /**
     * Returns true when a parsed YouTube play query is too vague/short to trust blindly
     * (likely a mis-heard or dropped title), meaning Jarvis should confirm with the user
     * before actually launching a video instead of guessing.
     */
    fun isAmbiguousPlayQuery(query: String): Boolean {
        val q = query.trim().lowercase(Locale.ROOT)
        if (q.isBlank()) return true
        if (q.length < 3) return true
        if (AMBIGUOUS_PLAY_WORDS.contains(q)) return true
        val words = q.split(Regex("\\s+")).filter { it.isNotBlank() }
        if (words.isEmpty()) return true
        if (words.size == 1 && words[0].length <= 3) return true
        if (words.all { AMBIGUOUS_PLAY_WORDS.contains(it) }) return true
        return false
    }

    fun parse(input: String, isAwaitingConfirmation: Boolean = false, isAwaitingDisambiguation: Boolean = false): ParsedCommandResult {
        val clean = input
            .replace(Regex("(?i)^(hey jarvis|hi jarvis|hello jarvis|ok jarvis|jarvis|service|হে\\s*জারভিস|জার্ভিস|জারভিস)[,\\s]*"), "")
            .replace(Regex("[.,!?:;\"'\\s]+$"), "")
            .trim()
            .lowercase(Locale.ROOT)

        if (clean.isBlank()) {
            return ParsedCommandResult(null, 0.0f)
        }

        // 1. Confirmations & Cancellations (Priority when awaiting confirmation)
        if (isAwaitingConfirmation) {
            if (clean.matches(Regex("^(yes|yeah|yup|send|send it|confirm|do it|sure|okay|go ahead|please send|haan|haanji|kardo|theek hai|avunu|sare|chey|aamaa|sari|ho|thik ache|thik ahe|kar da|kar do|হ্যাঁ|হ্যা|হাঁ|পাঠাও|দাও|দেও|দিয়ে দাও|দিয়ে দাও|পাঠিয়ে দাও|পাঠিয়ে দাও|পাঠিয়ে দিন|পাঠান|সেন্ড করো|সেন্ড কর|হ্যাঁ পাঠাও|হ্যাঁ পাঠিয়ে দাও|ঠিক আছে).*"))) {
                return ParsedCommandResult(JarvisCommand.ConfirmAction(true), 1.0f, "CONFIRM")
            }
            if (clean.matches(Regex("^(no|nope|cancel|don't|dont|never mind|stop|abort|nahi|mat karo|ruko|vaddu|oddu|vendaam|nako|thamba|naahi|mat kara|না|বাতিল|দিয়ো না|দিও না|পাঠিয়ো না|পাঠিও না|ক্যান্সেল).*"))) {
                return ParsedCommandResult(JarvisCommand.ConfirmAction(false), 1.0f, "CANCEL")
            }
        }

        // 2. Disambiguation choice when multiple contacts match
        if (isAwaitingDisambiguation) {
            return ParsedCommandResult(JarvisCommand.DisambiguationChoice(clean), 0.95f, "DISAMBIGUATION")
        }

        val prefix = "^(?:please\\s+|can you\\s+|could you\\s+|just\\s+)?"

        // 3. Flashlight / Torch Commands (Strict Anchoring & Natural Variations across Indian languages)
        val flashWords = "(?:flash\\s*light|flash\\s*lite|flashlight|flash|torch|batti|টর্চ|ফ্ল্যাশলাইট|ফ্ল্যাশ)"
        if (clean.matches(Regex("$prefix(?:turn\\s+on|open|enable|switch\\s+on)\\s+(?:the\\s+)?$flashWords$")) ||
            clean.matches(Regex("$prefix(?:turn|switch)\\s+(?:the\\s+)?$flashWords\\s+on$")) ||
            clean.matches(Regex("$prefix$flashWords\\s+(?:on|chalu|jalao|chalu\\s+karo|chalu\\s+kar\\s+do|on\\s+karo|on\\s+chey|on\\s+pannu|jwalao|chalu\\s+kara|jara|জ্বালাও|অন\\s*করো|চালু\\s*করো)$")) ||
            clean.matches(Regex("$prefix(?:জ্বালাও|অন\\s*করো|চালু\\s*করো)\\s+$flashWords$")) ||
            clean.matches(Regex("$prefix(?:turn\\s+torch\\s+on|turn\\s+$flashWords\\s+on)$"))
        ) {
            return ParsedCommandResult(JarvisCommand.Flash(true), 0.98f, "FLASH_ON")
        }
        if (clean.matches(Regex("$prefix(?:turn\\s+off|close|disable|switch\\s+off)\\s+(?:the\\s+)?$flashWords$")) ||
            clean.matches(Regex("$prefix(?:turn|switch)\\s+(?:the\\s+)?$flashWords\\s+off$")) ||
            clean.matches(Regex("$prefix$flashWords\\s+(?:off|band|bujhao|band\\s+karo|band\\s+kar\\s+do|off\\s+karo|off\\s+chey|off\\s+pannu|nibhao|band\\s+kara|buta|নিভিয়ে\\s*দাও|অফ\\s*করো|বন্ধ\\s*করো|নেভাও)$")) ||
            clean.matches(Regex("$prefix(?:নিভিয়ে\\s*দাও|অফ\\s*করো|বন্ধ\\s*করো|নেভাও)\\s+$flashWords$")) ||
            clean.matches(Regex("$prefix(?:turn\\s+torch\\s+off|turn\\s+$flashWords\\s+off)$"))
        ) {
            return ParsedCommandResult(JarvisCommand.Flash(false), 0.98f, "FLASH_OFF")
        }

        // 3b. YouTube Subscribe (Strict Anchoring)
        if (clean.matches(Regex("$prefix(?:subscribe|hit\\s+subscribe|click\\s+subscribe|press\\s+subscribe|subscribe\\s+to\\s+(?:this|the)\\s+channel|subscribe\\s+(?:karo|kardo|kar\\s+do))$"))) {
            return ParsedCommandResult(JarvisCommand.SubscribeChannel, 0.97f, "YOUTUBE_SUBSCRIBE")
        }

        // 3c. YouTube Fullscreen Toggle (Strict Anchoring)
        if (clean.matches(Regex("$prefix(?:make\\s+it\\s+|go\\s+)?full\\s*screen(?:\\s+mode)?$")) ||
            clean.matches(Regex("$prefix(?:make|go)\\s+full\\s*screen$")) ||
            clean.matches(Regex("$prefix(?:expand|maximi[sz]e)\\s+(?:the\\s+)?(?:video|screen|player)$")) ||
            clean.matches(Regex("^full\\s*screen\\s+(?:karo|kardo|kar\\s+do)$"))
        ) {
            return ParsedCommandResult(JarvisCommand.ToggleFullscreen, 0.97f, "YOUTUBE_FULLSCREEN")
        }

        // 4. Brightness Controls (Strict Anchoring)
        val levelWords = "(\\d{1,3}|zero|mute|min|minimum|lowest|silence|nil|off|ten|twenty|twenty five|quarter|thirty|forty|fifty|half|sixty|seventy|seventy five|eighty|ninety|hundred|full|max|maximum|highest)"
        val brightnessPattern = Regex("$prefix(?:set|make|turn|put|bring)?\\s*(?:the\\s+)?(?:screen\\s+)?brightness\\s*(?:to|at|is|=)?\\s*$levelWords\\s*%?$")
            .find(clean)
            ?: Regex("^(?:screen\\s+)?brightness\\s+(?:ko\\s+)?$levelWords\\s*(?:percent|%|karo)?$").find(clean)
            ?: Regex("$prefix(?:make|set)\\s+(?:the\\s+)?(?:screen\\s+)?brightness\\s+$levelWords$").find(clean)

        if (brightnessPattern != null) {
            val token = brightnessPattern.groupValues[1]
            val level = parseNumericLevel(token)
            if (level != null) {
                return ParsedCommandResult(JarvisCommand.Brightness(level), 0.96f, "BRIGHTNESS_SET")
            }
        }

        if (clean == "increase brightness" || clean == "brightness up" ||
            clean == "make it brighter" || clean == "make screen brighter" ||
            clean == "turn up brightness" || clean == "raise brightness" ||
            clean == "brighter" || clean == "more brightness" ||
            clean == "bright up" || clean == "screen brighter" ||
            clean == "brightness badhao" || clean == "light badhao" ||
            clean == "brightness badha do" || clean == "light badha do") {
            return ParsedCommandResult(JarvisCommand.Brightness(0, isRelative = true, delta = 20), 0.95f, "BRIGHTNESS_UP")
        }
        if (clean == "decrease brightness" || clean == "brightness down" ||
            clean == "dim brightness" || clean == "lower brightness" ||
            clean == "make it dimmer" || clean == "make screen dimmer" ||
            clean == "turn down brightness" || clean == "reduce brightness" ||
            clean == "dim the screen" || clean == "dimmer" ||
            clean == "less brightness" || clean == "screen dimmer" ||
            clean == "brightness kam" || clean == "light kam" ||
            clean == "brightness kam karo" || clean == "light kam karo") {
            return ParsedCommandResult(JarvisCommand.Brightness(0, isRelative = true, delta = -20), 0.95f, "BRIGHTNESS_DOWN")
        }
        if (clean == "maximum brightness" || clean == "full brightness" ||
            clean == "brightness maximum" || clean == "brightness full" ||
            clean == "max brightness" || clean == "brightness max" ||
            clean == "brightest") {
            return ParsedCommandResult(JarvisCommand.Brightness(100), 0.95f, "BRIGHTNESS_MAX")
        }
        if (clean == "minimum brightness" || clean == "lowest brightness" ||
            clean == "brightness minimum" || clean == "brightness lowest" ||
            clean == "min brightness" || clean == "brightness min" ||
            clean == "brightness zero" || clean == "dimmest") {
            return ParsedCommandResult(JarvisCommand.Brightness(0), 0.95f, "BRIGHTNESS_MIN")
        }

        // 5. Volume Controls (Strict Anchoring)
        val volumePattern = Regex("$prefix(?:set|make|turn|put|bring)?\\s*(?:the\\s+)?(?:media\\s+|sound\\s+)?volume\\s*(?:to|at|is|=)?\\s*$levelWords\\s*%?$")
            .find(clean)
            ?: Regex("^(?:media\\s+|sound\\s+)?volume\\s+(?:ko\\s+)?$levelWords\\s*(?:percent|%|karo)?$").find(clean)
            ?: Regex("$prefix(?:make|set)\\s+(?:the\\s+)?(?:media\\s+|sound\\s+)?volume\\s+$levelWords$").find(clean)

        if (volumePattern != null) {
            val token = volumePattern.groupValues[1]
            val level = parseNumericLevel(token)
            if (level != null) {
                return ParsedCommandResult(JarvisCommand.Volume(level), 0.96f, "VOLUME_SET")
            }
        }

        if (clean == "volume up" || clean == "increase volume" ||
            clean == "louder" || clean == "turn up volume" ||
            clean == "turn up the volume" || clean == "raise volume" ||
            clean == "raise the volume" || clean == "more volume" ||
            clean == "volume increase" || clean == "increase the volume" ||
            clean == "make it louder" || clean == "up the volume" ||
            clean == "sound up" || clean == "audio up" ||
            clean == "volume badhao" || clean == "awaz badhao" ||
            clean == "volume badha do" || clean == "awaz badha do" ||
            clean == "crank up" || clean == "pump up the volume") {
            return ParsedCommandResult(JarvisCommand.Volume(0, isRelative = true, delta = 1), 0.95f, "VOLUME_UP")
        }
        if (clean == "volume down" || clean == "decrease volume" ||
            clean == "lower volume" || clean == "softer" ||
            clean == "turn down volume" || clean == "turn down the volume" ||
            clean == "reduce volume" || clean == "reduce the volume" ||
            clean == "less volume" || clean == "volume decrease" ||
            clean == "decrease the volume" || clean == "lower the volume" ||
            clean == "make it softer" || clean == "quieter" ||
            clean == "sound down" || clean == "audio down" ||
            clean == "volume kam" || clean == "awaz kam" ||
            clean == "volume kam karo" || clean == "awaz kam karo" ||
            clean == "make it quieter" || clean == "down the volume") {
            return ParsedCommandResult(JarvisCommand.Volume(0, isRelative = true, delta = -1), 0.95f, "VOLUME_DOWN")
        }
        if (clean == "mute" || clean == "mute volume" || clean == "silence media" ||
            clean == "mute the volume" || clean == "mute it" ||
            clean == "go silent" || clean == "silent mode" ||
            clean == "sound band" || clean == "volume band" ||
            clean == "volume zero" || clean == "awaz band") {
            return ParsedCommandResult(JarvisCommand.Volume(0), 0.95f, "VOLUME_MUTE")
        }
        if (clean == "full volume" || clean == "max volume" ||
            clean == "maximum volume" || clean == "volume max" ||
            clean == "volume full" || clean == "awaz full" ||
            clean == "loudest") {
            return ParsedCommandResult(JarvisCommand.Volume(100), 0.95f, "VOLUME_MAX")
        }

        // 6. Media Playback Controls (Strict Anchoring)
        if (clean == "pause" || clean == "pause music" || clean == "pause video" || clean == "pause playback" ||
            clean == "pause the music" || clean == "pause the video" || clean == "stop playing" ||
            clean == "গান থামাও" || clean == "গান বন্ধ করো" || clean == "গান পজ করো" || clean == "পজ করো" || clean == "থামাও") {
            return ParsedCommandResult(JarvisCommand.PauseMedia, 0.98f, "MEDIA_PAUSE")
        }
        if (clean == "resume" || clean == "resume music" || clean == "resume playback" || clean == "continue playback" ||
            clean == "resume the music" || clean == "continue playing" || clean == "resume playing" ||
            clean == "play music" || clean == "play song" ||
            clean == "গান চালাও" || clean == "গান বাজাও" || clean == "গান চালু করো" || clean == "চালু করো" || clean == "প্লে করো") {
            return ParsedCommandResult(JarvisCommand.ResumeMedia, 0.98f, "MEDIA_RESUME")
        }
        if (clean == "next" || clean == "next video" || clean == "next song" || clean == "skip" ||
            clean == "skip this" || clean == "next track" || clean == "play next" ||
            clean == "পরের গান" || clean == "পরের গানে যাও" || clean == "নেক্সট গান" || clean == "স্কিপ করো") {
            return ParsedCommandResult(JarvisCommand.NextMedia, 0.98f, "MEDIA_NEXT")
        }
        if (clean == "previous" || clean == "previous video" || clean == "previous song" ||
            clean == "previous track" || clean == "play previous" ||
            clean == "আগের গান" || clean == "আগের গানে যাও" || clean == "প্রিভিয়াস গান") {
            return ParsedCommandResult(JarvisCommand.PreviousMedia, 0.98f, "MEDIA_PREVIOUS")
        }

        // 7. Memory Commands
        if (clean.startsWith("remember ") || clean.startsWith("remember that ")) {
            val fact = input.replace(Regex("(?i)^(hey jarvis|jarvis|please)?\\s*(remember that|remember)\\s*"), "").trim()
            return ParsedCommandResult(JarvisCommand.Remember(fact), 0.95f, "MEMORY_REMEMBER")
        }
        if (clean.startsWith("forget ") || clean.startsWith("forget that ") || clean.startsWith("forget my ")) {
            val target = input.replace(Regex("(?i)^(hey jarvis|jarvis|please)?\\s*(forget that|forget my|forget about|forget)\\s*"), "").trim()
            return ParsedCommandResult(JarvisCommand.Forget(target), 0.95f, "MEMORY_FORGET")
        }
        if (clean == "what do you remember about me" || clean == "what do you remember" || clean == "tell me what you remember") {
            return ParsedCommandResult(JarvisCommand.WhatDoYouRemember, 0.98f, "MEMORY_WHAT")
        }

        // Memory Recall: Birthday
        if (clean.matches(Regex("$prefix(?:when\\s+is|what\\s+is|when's|what's|tell\\s+me|do\\s+you\\s+know)\\s+(?:my\\s+)?birthday$")) ||
            clean.matches(Regex("$prefix(?:mera\\s+)?(?:birthday|janamdin)\\s+(?:kab\\s+hai|kab\\s+aata\\s+hai|kab\\s+h)$")) ||
            clean == "when is my birthday" || clean == "what is my birthday" || clean == "mera birthday kab hai") {
            return ParsedCommandResult(JarvisCommand.RecallBirthday, 0.98f, "MEMORY_RECALL_BIRTHDAY")
        }

        // Memory Recall: Favorite Song
        if (clean.matches(Regex("$prefix(?:what\\s+is|what's|tell\\s+me|do\\s+you\\s+know)\\s+(?:my\\s+)?favou?rite\\s+(?:song|music|gana|track)$")) ||
            clean.matches(Regex("$prefix(?:mera\\s+)?favou?rite\\s+(?:gana|song)\\s+(?:kaun\\s+sa\\s+hai|kya\\s+hai)$")) ||
            clean == "what is my favorite song" || clean == "what is my favourite song" || clean == "mera favorite gana kaun sa hai") {
            return ParsedCommandResult(JarvisCommand.RecallFavoriteSong, 0.98f, "MEMORY_RECALL_FAVORITE_SONG")
        }

        // Memory Recall: Routine
        if (clean.matches(Regex("$prefix(?:what\\s+is|what's|tell\\s+me|do\\s+you\\s+know)\\s+(?:my\\s+)?(?:daily\\s+)?routine$")) ||
            clean.matches(Regex("$prefix(?:mera\\s+)?(?:daily\\s+)?routine\\s+(?:kya\\s+hai|batao)$")) ||
            clean == "what is my routine" || clean == "what is my daily routine" || clean == "mera routine kya hai") {
            return ParsedCommandResult(JarvisCommand.RecallRoutine, 0.98f, "MEMORY_RECALL_ROUTINE")
        }

        // Battery status
        val batteryRegex = Regex(
            "$prefix(?:(?:check\\s+)?battery(?:\\s+status|\\s+level|\\s+percentage|\\s+percent|\\s+left)?|" +
            "(?:what(?:'s|\\s+is)\\s+(?:the\\s+|my\\s+)?)?battery(?:\\s+status|\\s+level|\\s+percentage)?|" +
            "how\\s+much\\s+battery(?:\\s+is\\s+left)?|" +
            "battery\\s+check|" +
            "ব্যাটারি\\s*(?:কত|স্ট্যাটাস|লেভেল|পার্সেন্টেজ)?|চার্জ\\s*(?:কত|আছে\\s*কত|লেভেল)?|ফোন\\s*চার্জ\\s*কত)$",
            RegexOption.IGNORE_CASE
        )
        if (clean.matches(batteryRegex)) {
            return ParsedCommandResult(JarvisCommand.BatteryStatus, 0.98f, "BATTERY_STATUS")
        }

        // Call Answer
        val answerCallRegex = Regex(
            "$prefix(?:answer(?:\\s+call)?|pick\\s+up(?:\\s+the\\s+call)?|receive(?:\\s+call)?|" +
            "রিসিভ\\s*(?:করো|কর|দিন|করুন)?|কল\\s*(?:ধরো|ধর|রিসিভ\\s*করো|রিসিভ\\s*কর|তোলো|তুলুন)|ধরো|ধর)$",
            RegexOption.IGNORE_CASE
        )
        if (clean.matches(answerCallRegex)) {
            return ParsedCommandResult(JarvisCommand.AnswerCall, 0.98f, "CALL_ANSWER")
        }

        // Call Decline with SMS
        val declineWithSmsRegex = Regex(
            "$prefix(?:decline\\s+and\\s+send\\s+sms|reject\\s+and\\s+message|cut\\s+and\\s+message|" +
            "কেটে\\s*(?:মেসেজ|এসএমএস)\\s*(?:দাও|পাঠাও)|কাটো\\s*এবং\\s*মেসেজ\\s*পাঠাও|কেটে\\s*বলো\\s*ব্যস্ত\\s*আছি|ব্যস্ত\\s*মেসেজ\\s*পাঠাও)$",
            RegexOption.IGNORE_CASE
        )
        if (clean.matches(declineWithSmsRegex)) {
            return ParsedCommandResult(JarvisCommand.DeclineCallWithSms(), 0.98f, "CALL_DECLINE_WITH_SMS")
        }

        // Call Decline
        val declineCallRegex = Regex(
            "$prefix(?:decline(?:\\s+call)?|reject(?:\\s+call)?|hang\\s+up|cut\\s+(?:the\\s+)?call|end\\s+(?:the\\s+)?call|" +
            "কেটে\\s*(?:দাও|দে|দিন|দিয়ে\\s*দাও)|কাটো|কাট|কল\\s*(?:কেটে\\s*দাও|কাটো|রিজেক্ট\\s*করো|বাতিল\\s*করো)|রিজেক্ট\\s*(?:করো|কর))$",
            RegexOption.IGNORE_CASE
        )
        if (clean.matches(declineCallRegex)) {
            return ParsedCommandResult(JarvisCommand.DeclineCall, 0.98f, "CALL_DECLINE")
        }

        // Screen Scroll
        val scrollDownRegex = Regex(
            "$prefix(?:scroll\\s+down|go\\s+down|page\\s+down|" +
            "নিচে\\s*(?:নামাও|নামিয়ে\\s*দাও|নামাওতো|যাও|করো|কর)|স্ক্রোল\\s*ডাউন)$",
            RegexOption.IGNORE_CASE
        )
        if (clean.matches(scrollDownRegex)) {
            return ParsedCommandResult(JarvisCommand.ScrollScreen("down"), 0.98f, "SCROLL_DOWN")
        }

        val scrollUpRegex = Regex(
            "$prefix(?:scroll\\s+up|go\\s+up|page\\s+up|" +
            "উপরে\\s*(?:তোলো|তুলুন|তুলে\\s*দাও|যাও|করো|কর)|স্ক্রোল\\s*আপ)$",
            RegexOption.IGNORE_CASE
        )
        if (clean.matches(scrollUpRegex)) {
            return ParsedCommandResult(JarvisCommand.ScrollScreen("up"), 0.98f, "SCROLL_UP")
        }

        // Navigation (Back & Home)
        val goBackRegex = Regex(
            "$prefix(?:go\\s+back|back(?:\\s+screen)?|" +
            "ব্যাক\\s*(?:করো|কর|যাও)|পিছনে\\s*(?:যাও|ফিরে\\s*যাও)|আগের\\s*স্ক্রিন)$",
            RegexOption.IGNORE_CASE
        )
        if (clean.matches(goBackRegex)) {
            return ParsedCommandResult(JarvisCommand.GoBack, 0.98f, "GO_BACK")
        }

        val goHomeRegex = Regex(
            "$prefix(?:go\\s+home|home(?:\\s+screen)?|" +
            "হোমে\\s*(?:যাও|ফিরে\\s*যাও)|হোম\\s*স্ক্রিন(?:ে\\s*যাও)?)$",
            RegexOption.IGNORE_CASE
        )
        if (clean.matches(goHomeRegex)) {
            return ParsedCommandResult(JarvisCommand.GoHome, 0.98f, "GO_HOME")
        }

        // Daily / Morning Briefing
        val briefingRegex = Regex(
            "$prefix(?:daily\\s+briefing|morning\\s+briefing|briefing|give\\s+me\\s+(?:the\\s+)?briefing|how\\s+is\\s+today|" +
            "আজকের\\s*ব্রিফিং(?:\\s*দাও)?|ডেইলি\\s*ব্রিফিং|আজকের\\s*দিন\\s*কেমন|ব্রিফিং\\s*দাও|সকালের\\s*ব্রিফিং)$",
            RegexOption.IGNORE_CASE
        )
        if (clean.matches(briefingRegex)) {
            return ParsedCommandResult(JarvisCommand.DailyBriefing, 0.98f, "DAILY_BRIEFING")
        }

        // Stop Alarm / Timer
        val stopAlarmRegex = Regex(
            "$prefix(?:stop\\s+alarm|turn\\s+off\\s+alarm|stop\\s+timer|turn\\s+off\\s+timer|dismiss\\s+alarm|" +
            "অ্যালার্ম\\s*(?:বন্ধ\\s*করো|থামাও)|টাইমার\\s*(?:বন্ধ\\s*করো|থামাও)|অ্যালার্ম\\s*অফ\\s*করো)$",
            RegexOption.IGNORE_CASE
        )
        if (clean.matches(stopAlarmRegex)) {
            return ParsedCommandResult(JarvisCommand.StopAlarm, 0.98f, "STOP_ALARM")
        }

        // List Reminders
        val listRemindersRegex = Regex(
            "$prefix(?:check\\s+reminders?|list\\s+reminders?|what\\s+are\\s+my\\s+reminders?|" +
            "রিমাইন্ডার\\s*(?:দেখাও|কি\\s*আছে|লিস্ট)|আমার\\s*রিমাইন্ডার(?:\\s*গুলো)?)$",
            RegexOption.IGNORE_CASE
        )
        if (clean.matches(listRemindersRegex)) {
            return ParsedCommandResult(JarvisCommand.ListReminders, 0.98f, "LIST_REMINDERS")
        }

        // Set Reminder: "[number] মিনিট পর মনে করিয়ে দিও [কাজ]" / "remind me in [number] minutes to [task]"
        val reminderBnRegex = Regex(
            "$prefix(?:([০-৯0-9]+)\\s*মিনিট\\s*পর\\s*(?:আমাকে\\s*)?(?:মনে\\s*করিয়ে\\s*দিও|রিমাইন্ডার\\s*দাও|টাইমার\\s*দাও)(?:\\s*(?:যে|to)?\\s*(.+))?)$",
            RegexOption.IGNORE_CASE
        )
        val reminderBnMatch = reminderBnRegex.find(clean)
        if (reminderBnMatch != null) {
            val mins = parseBengaliOrAsciiInt(reminderBnMatch.groupValues[1]) ?: 1
            val task = reminderBnMatch.groupValues[2].trim()
            return ParsedCommandResult(JarvisCommand.SetReminder(mins, task), 0.98f, "SET_REMINDER_BN")
        }

        val reminderBn2Regex = Regex(
            "$prefix(?:আমাকে\\s*(.+?)\\s*(?:এর\\s*কথা\\s*)?([০-৯0-9]+)\\s*মিনিট\\s*পর\\s*মনে\\s*করিয়ে\\s*দিও)$",
            RegexOption.IGNORE_CASE
        )
        val reminderBn2Match = reminderBn2Regex.find(clean)
        if (reminderBn2Match != null) {
            val task = reminderBn2Match.groupValues[1].trim()
            val mins = parseBengaliOrAsciiInt(reminderBn2Match.groupValues[2]) ?: 1
            return ParsedCommandResult(JarvisCommand.SetReminder(mins, task), 0.98f, "SET_REMINDER_BN2")
        }

        val reminderEnRegex = Regex(
            "$prefix(?:remind\\s+me\\s+in\\s+(\\d+)\\s+minutes?(?:\\s+(?:to|about)\\s+(.+))?|set\\s+a?\\s*timer\\s+for\\s+(\\d+)\\s+minutes?)$",
            RegexOption.IGNORE_CASE
        )
        val reminderEnMatch = reminderEnRegex.find(clean)
        if (reminderEnMatch != null) {
            val mins1 = reminderEnMatch.groupValues[1].toIntOrNull()
            val task1 = reminderEnMatch.groupValues[2].trim()
            val mins2 = reminderEnMatch.groupValues[3].toIntOrNull()
            val mins = mins1 ?: mins2 ?: 1
            val task = if (mins1 != null) task1 else "Timer"
            return ParsedCommandResult(JarvisCommand.SetReminder(mins, task), 0.98f, "SET_REMINDER_EN")
        }

        // Anti-theft Security
        val antiTheftOnRegex = Regex(
            "$prefix(?:turn\\s+on\\s+security|enable\\s+security|turn\\s+on\\s+anti\\s*theft|enable\\s+anti\\s*theft|" +
            "সিকিউরিটি\\s*(?:অন\\s*করো|চালু\\s*করো)|অ্যান্টি\\s*থেফট\\s*(?:অন\\s*করো|চালু\\s*করো)|নিরাপত্তা\\s*চালু\\s*করো)$",
            RegexOption.IGNORE_CASE
        )
        if (clean.matches(antiTheftOnRegex)) {
            return ParsedCommandResult(JarvisCommand.SetAntiTheft(true), 0.98f, "ANTI_THEFT_ON")
        }

        val antiTheftOffRegex = Regex(
            "$prefix(?:turn\\s+off\\s+security|disable\\s+security|turn\\s+off\\s+anti\\s*theft|disable\\s+anti\\s*theft|" +
            "সিকিউরিটি\\s*(?:অফ\\s*করো|বন্ধ\\s*করো)|অ্যান্টি\\s*থেফট\\s*(?:অফ\\s*করো|বন্ধ\\s*করো)|নিরাপত্তা\\s*বন্ধ\\s*করো)$",
            RegexOption.IGNORE_CASE
        )
        if (clean.matches(antiTheftOffRegex)) {
            return ParsedCommandResult(JarvisCommand.SetAntiTheft(false), 0.98f, "ANTI_THEFT_OFF")
        }

        val antiTheftStatusRegex = Regex(
            "$prefix(?:security\\s+status|anti\\s*theft\\s+status|" +
            "সিকিউরিটি\\s*স্ট্যাটাস|নিরাপত্তা\\s*স্ট্যাটাস)$",
            RegexOption.IGNORE_CASE
        )
        if (clean.matches(antiTheftStatusRegex)) {
            return ParsedCommandResult(JarvisCommand.AntiTheftStatus, 0.98f, "ANTI_THEFT_STATUS")
        }

        // Phone Finder ("জারভিস কোথায় তুমি?")
        val findPhoneRegex = Regex(
            "$prefix(?:(?:jarvis\\s+)?where\\s+are\\s+you|find\\s+my\\s+phone|find\\s+phone|locate\\s+phone|" +
            "(?:(?:জারভিস|জার্ভিস)\\s*)?(?:কোথায়\\s*তুমি|কোথায়\\s*আছো|তুমি\\s*কোথায়)|ফোন\\s*খুঁজে\\s*পাচ্ছি\\s*না|ফোন\\s*কোথায়)$",
            RegexOption.IGNORE_CASE
        )
        if (clean.matches(findPhoneRegex)) {
            return ParsedCommandResult(JarvisCommand.FindMyPhone, 0.98f, "FIND_MY_PHONE")
        }

        val stopFindPhoneRegex = Regex(
            "$prefix(?:found\\s+it|i\\s+found\\s+my\\s+phone|" +
            "পেয়েছি|পেয়ে\\s*গেছি|খুঁজে\\s*পেয়েছি)$",
            RegexOption.IGNORE_CASE
        )
        if (clean.matches(stopFindPhoneRegex)) {
            return ParsedCommandResult(JarvisCommand.StopFindPhone, 0.98f, "STOP_FIND_PHONE")
        }

        // Good Night Routine
        val goodNightRegex = Regex(
            "$prefix(?:good\\s*night(?:\\s+jarvis)?|sleep\\s*well|going\\s+to\\s+sleep|bedtime|" +
            "শুভ\\s*রাত্রি(?:\\s*জারভিস)?|শুভরাত্রি|ঘুমাতে\\s*যাচ্ছি|ঘুমাবো|ঘুমাব)$",
            RegexOption.IGNORE_CASE
        )
        if (clean.matches(goodNightRegex)) {
            return ParsedCommandResult(JarvisCommand.GoodNightRoutine, 0.98f, "GOOD_NIGHT_ROUTINE")
        }

        // Motion Security
        val motionOnRegex = Regex(
            "$prefix(?:turn\\s+on\\s+motion(?:\\s+security)?|enable\\s+motion(?:\\s+security)?|" +
            "মোশন\\s*(?:অন\\s*করো|চালু\\s*করো)|মোশন\\s*সিকিউরিটি\\s*(?:অন\\s*করো|চালু\\s*করো))$",
            RegexOption.IGNORE_CASE
        )
        if (clean.matches(motionOnRegex)) {
            return ParsedCommandResult(JarvisCommand.SetMotionSecurity(true), 0.98f, "MOTION_SECURITY_ON")
        }

        val motionOffRegex = Regex(
            "$prefix(?:turn\\s+off\\s+motion(?:\\s+security)?|disable\\s+motion(?:\\s+security)?|" +
            "মোশন\\s*(?:অফ\\s*করো|বন্ধ\\s*করো)|মোশন\\s*সিকিউরিটি\\s*(?:অফ\\s*করো|বন্ধ\\s*করো))$",
            RegexOption.IGNORE_CASE
        )
        if (clean.matches(motionOffRegex)) {
            return ParsedCommandResult(JarvisCommand.SetMotionSecurity(false), 0.98f, "MOTION_SECURITY_OFF")
        }

        // Scheduled Message: "[mins] মিনিট পর [contact] কে মেসেজ পাঠাও [msg]"
        val schedMsgBnRegex = Regex(
            "$prefix(?:([০-৯0-9]+)\\s*মিনিট\\s*পর\\s*(.+?)\\s*(?:কে|তে)\\s*(?:হোয়াটসঅ্যাপ\\s*)?মেসেজ\\s*পাঠাও\\s*(.+))$",
            RegexOption.IGNORE_CASE
        )
        val schedMsgBnMatch = schedMsgBnRegex.find(clean)
        if (schedMsgBnMatch != null) {
            val mins = parseBengaliOrAsciiInt(schedMsgBnMatch.groupValues[1]) ?: 1
            val contact = schedMsgBnMatch.groupValues[2].trim()
            val msg = schedMsgBnMatch.groupValues[3].trim()
            return ParsedCommandResult(JarvisCommand.ScheduledMessage(mins, contact, msg), 0.98f, "SCHEDULED_MESSAGE_BN")
        }

        val schedMsgEnRegex = Regex(
            "$prefix(?:send\\s+(?:a\\s+)?(?:whatsapp\\s+)?message\\s+to\\s+(.+?)\\s+in\\s+(\\d+)\\s+minutes?:\\s*(.+))$",
            RegexOption.IGNORE_CASE
        )
        val schedMsgEnMatch = schedMsgEnRegex.find(clean)
        if (schedMsgEnMatch != null) {
            val contact = schedMsgEnMatch.groupValues[1].trim()
            val mins = schedMsgEnMatch.groupValues[2].toIntOrNull() ?: 1
            val msg = schedMsgEnMatch.groupValues[3].trim()
            return ParsedCommandResult(JarvisCommand.ScheduledMessage(mins, contact, msg), 0.98f, "SCHEDULED_MESSAGE_EN")
        }

        // Visual Lens / Camera Reader
        val visualLensRegex = Regex(
            "$prefix(?:open\\s+visual\\s+lens|open\\s+lens|camera\\s+lens|scan\\s+with\\s+camera|look\\s+at\\s+this|what\\s+is\\s+this|" +
            "ক্যামেরা\\s*(?:দিয়ে\\s*দেখো|খোলো|চালু\\s*করো)|ভিজ্যুয়াল\\s*লেন্স(?:\\s*খোলো)?|লেন্স\\s*খোলো|এটা\\s*কি\\s*দেখো|লেখাটি\\s*পড়ো|ডকুমেন্ট\\s*স্ক্যান\\s*করো)$",
            RegexOption.IGNORE_CASE
        )
        if (clean.matches(visualLensRegex)) {
            return ParsedCommandResult(JarvisCommand.OpenVisualLens, 0.98f, "VISUAL_LENS")
        }

        // Voice Math Calculation
        val mathPrefixRegex = Regex(
            "$prefix(?:calculate|math|compute|solve|হিসাব\\s*করো|ক্যালকুলেট\\s*করো)\\s+(.+)$",
            RegexOption.IGNORE_CASE
        )
        val mathPrefixMatch = mathPrefixRegex.find(clean)
        if (mathPrefixMatch != null) {
            val expr = mathPrefixMatch.groupValues[1].trim()
            return ParsedCommandResult(JarvisCommand.CalculateMath(expr), 0.98f, "CALCULATE_MATH")
        }
        val mathExprRegex = Regex(
            "^([০-৯0-9.]+)\\s*(?:\\+|যোগ|প্লাস|\\-|বিয়োগ|মাইনাস|\\*|x|গুণ|পূরণ|into|times|\\/|ভাগ|এর|of)\\s*([০-৯0-9.]+)(?:\\s*(?:পার্সেন্ট|%|কত))?$",
            RegexOption.IGNORE_CASE
        )
        if (clean.matches(mathExprRegex)) {
            return ParsedCommandResult(JarvisCommand.CalculateMath(clean), 0.98f, "CALCULATE_MATH_DIRECT")
        }

        // Driving Mode
        val drivingOnRegex = Regex(
            "$prefix(?:turn\\s+on\\s+driving\\s+mode|enable\\s+driving\\s+mode|start\\s+driving\\s+mode|" +
            "ড্রাইভিং\\s*মোড\\s*(?:অন\\s*করো|চালু\\s*করো))$",
            RegexOption.IGNORE_CASE
        )
        if (clean.matches(drivingOnRegex)) {
            return ParsedCommandResult(JarvisCommand.SetDrivingMode(true), 0.98f, "DRIVING_MODE_ON")
        }
        val drivingOffRegex = Regex(
            "$prefix(?:turn\\s+off\\s+driving\\s+mode|disable\\s+driving\\s+mode|stop\\s+driving\\s+mode|" +
            "ড্রাইভিং\\s*মোড\\s*(?:অফ\\s*করো|বন্ধ\\s*করো))$",
            RegexOption.IGNORE_CASE
        )
        if (clean.matches(drivingOffRegex)) {
            return ParsedCommandResult(JarvisCommand.SetDrivingMode(false), 0.98f, "DRIVING_MODE_OFF")
        }

        // Open WhatsApp Chat
        val openChatRegex = Regex(
            "$prefix(?:open\\s+(?:chat\\s+with\\s+|whatsapp\\s+chat\\s+of\\s+)(.+?)(?:\\s+(?:on\\s+whatsapp|in\\s+whatsapp))?|" +
            "(.+?)(?:\\s*এর|ের|র)?\\s*(?:হোয়াটসঅ্যাপ\\s*)?চ্যাট\\s*খোলো)$",
            RegexOption.IGNORE_CASE
        )
        val openChatMatch = openChatRegex.find(clean)
        if (openChatMatch != null) {
            var contact = (openChatMatch.groupValues[1].takeIf { it.isNotBlank() } ?: openChatMatch.groupValues[2]).trim()
            contact = contact.removeSuffix("ের").removeSuffix(" এর").trim()
            if (contact.isNotBlank()) {
                return ParsedCommandResult(JarvisCommand.OpenWhatsAppChat(contact), 0.98f, "OPEN_WHATSAPP_CHAT")
            }
        }

        // WiFi Control
        val wifiOnRegex = Regex("$prefix(?:turn\\s+on\\s+wi\\s*-?\\s*fi|enable\\s+wi\\s*-?\\s*fi|ওয়াইফাই\\s*অন\\s*করো|ওয়াইফাই\\s*চালু\\s*করো)$", RegexOption.IGNORE_CASE)
        if (clean.matches(wifiOnRegex)) {
            return ParsedCommandResult(JarvisCommand.SetWifi(true), 0.98f, "WIFI_ON")
        }
        val wifiOffRegex = Regex("$prefix(?:turn\\s+off\\s+wi\\s*-?\\s*fi|disable\\s+wi\\s*-?\\s*fi|ওয়াইফাই\\s*অফ\\s*করো|ওয়াইফাই\\s*বন্ধ\\s*করো)$", RegexOption.IGNORE_CASE)
        if (clean.matches(wifiOffRegex)) {
            return ParsedCommandResult(JarvisCommand.SetWifi(false), 0.98f, "WIFI_OFF")
        }

        // Bluetooth Control
        val btOnRegex = Regex("$prefix(?:turn\\s+on\\s+bluetooth|enable\\s+bluetooth|ব্লুটুথ\\s*অন\\s*করো|ব্লুটুথ\\s*চালু\\s*করো)$", RegexOption.IGNORE_CASE)
        if (clean.matches(btOnRegex)) {
            return ParsedCommandResult(JarvisCommand.SetBluetooth(true), 0.98f, "BLUETOOTH_ON")
        }
        val btOffRegex = Regex("$prefix(?:turn\\s+off\\s+bluetooth|disable\\s+bluetooth|ব্লুটুথ\\s*অফ\\s*করো|ব্লুটুথ\\s*বন্ধ\\s*করো)$", RegexOption.IGNORE_CASE)
        if (clean.matches(btOffRegex)) {
            return ParsedCommandResult(JarvisCommand.SetBluetooth(false), 0.98f, "BLUETOOTH_OFF")
        }

        // Screenshot
        val screenshotRegex = Regex(
            "$prefix(?:take\\s+(?:a\\s+)?screenshot|capture\\s+(?:the\\s+)?screen|screen\\s*shot|" +
            "স্ক্রিনশট\\s*(?:নাও|তোলো|করো)|একটি\\s*স্ক্রিনশট\\s*(?:নাও|তোলো)|স্ক্রিন\\s*ক্যাপচার\\s*করো)$",
            RegexOption.IGNORE_CASE
        )
        if (clean.matches(screenshotRegex)) {
            return ParsedCommandResult(JarvisCommand.TakeScreenshot, 0.98f, "SCREENSHOT")
        }

        // Screen Lock
        val lockScreenRegex = Regex(
            "$prefix(?:lock\\s+(?:the\\s+)?screen|lock\\s+(?:the\\s+)?phone|turn\\s+off\\s+screen|screen\\s+off|" +
            "স্ক্রিন\\s*লক\\s*করো|ফোন\\s*লক\\s*করো|লক\\s*স্ক্রিন|স্ক্রিন\\s*বন্ধ\\s*করো)$",
            RegexOption.IGNORE_CASE
        )
        if (clean.matches(lockScreenRegex)) {
            return ParsedCommandResult(JarvisCommand.LockScreen, 0.98f, "LOCK_SCREEN")
        }

        // Quick Settings & Notification Shade
        val quickSettingsRegex = Regex(
            "$prefix(?:open\\s+quick\\s+settings|quick\\s+settings|কুইক\\s*সেটিংস(?:\\s*খোলো)?|কুইক\\s*প্যানেল(?:\\s*খোলো)?)$",
            RegexOption.IGNORE_CASE
        )
        if (clean.matches(quickSettingsRegex)) {
            return ParsedCommandResult(JarvisCommand.OpenQuickSettings, 0.98f, "QUICK_SETTINGS")
        }
        val notifShadeRegex = Regex(
            "$prefix(?:open\\s+(?:notification\\s+panel|notification\\s+shade|notifications\\s+panel)|" +
            "নোটিফিকেশন\\s*(?:প্যানেল|বার|শেড)\\s*খোলো)$",
            RegexOption.IGNORE_CASE
        )
        if (clean.matches(notifShadeRegex)) {
            return ParsedCommandResult(JarvisCommand.OpenNotificationsShade, 0.98f, "NOTIFICATION_SHADE")
        }

        // Voice Quick Notes
        val saveNoteRegex = Regex(
            "$prefix(?:take\\s+(?:a\\s+)?note|save\\s+(?:a\\s+)?note|write\\s+(?:a\\s+)?note|add\\s+(?:a\\s+)?note|" +
            "নোট\\s*(?:লেখো|সেভ\\s*করো|রাখো|করো)|একটি\\s*নোট\\s*(?:লেখো|সেভ\\s*করো)|নোটবুক)\\s+(.+)$",
            RegexOption.IGNORE_CASE
        )
        val saveNoteMatch = saveNoteRegex.find(clean)
        if (saveNoteMatch != null) {
            val note = saveNoteMatch.groupValues[1].trim()
            if (note.isNotBlank()) {
                return ParsedCommandResult(JarvisCommand.SaveNote(note), 0.98f, "SAVE_NOTE")
            }
        }
        val readNotesRegex = Regex(
            "$prefix(?:read\\s+(?:my\\s+)?notes|show\\s+(?:my\\s+)?notes|what\\s+are\\s+my\\s+notes|list\\s+notes|" +
            "(?:আমার\\s*)?নোট(?:গুলো)?\\s*(?:পড়ে\\s*শোনাও|দেখাও|কি\\s*আছে|পড়ো)|নোট\\s*কি\\s*আছে)$",
            RegexOption.IGNORE_CASE
        )
        if (clean.matches(readNotesRegex)) {
            return ParsedCommandResult(JarvisCommand.ReadNotes, 0.98f, "READ_NOTES")
        }
        val clearNotesRegex = Regex(
            "$prefix(?:clear\\s+(?:all\\s+)?notes|delete\\s+(?:all\\s+)?notes|" +
            "(?:সব\\s*)?নোট(?:গুলো)?\\s*(?:মুছে\\s*ফেলো|ডিলিট\\s*করো|ক্লিয়ার\\s*করো)|নোট\\s*ডিলিট\\s*করো)$",
            RegexOption.IGNORE_CASE
        )
        if (clean.matches(clearNotesRegex)) {
            return ParsedCommandResult(JarvisCommand.ClearNotes, 0.98f, "CLEAR_NOTES")
        }

        // Sound Profiles: Silent, Vibrate, Normal
        val silentModeRegex = Regex(
            "$prefix(?:turn\\s+on\\s+silent\\s+mode|silent\\s+mode|mute\\s+phone|phone\\s+silent|" +
            "সাইলেন্ট\\s*মোড(?:\\s*অন\\s*করো)?|ফোন\\s*সাইলেন্ট\\s*করো|সাইলেন্ট\\s*করো)$",
            RegexOption.IGNORE_CASE
        )
        if (clean.matches(silentModeRegex)) {
            return ParsedCommandResult(JarvisCommand.SetRingerMode("silent"), 0.98f, "RINGER_SILENT")
        }
        val vibrateModeRegex = Regex(
            "$prefix(?:turn\\s+on\\s+vibrate\\s+mode|vibrate\\s+mode|vibration\\s+mode|" +
            "ভাইব্রেশন\\s*মোড(?:\\s*অন\\s*করো)?|ফোন\\s*ভাইব্রেট\\s*করো|ভাইব্রেট\\s*মোড)$",
            RegexOption.IGNORE_CASE
        )
        if (clean.matches(vibrateModeRegex)) {
            return ParsedCommandResult(JarvisCommand.SetRingerMode("vibrate"), 0.98f, "RINGER_VIBRATE")
        }
        val normalModeRegex = Regex(
            "$prefix(?:turn\\s+on\\s+normal\\s+mode|normal\\s+(?:sound\\s+)?mode|ring\\s+mode|" +
            "নরমাল\\s*(?:সাউন্ড\\s*)?মোড|রিং\\s*মোড(?:\\s*অন\\s*করো)?|সাউন্ড\\s*অন\\s*করো)$",
            RegexOption.IGNORE_CASE
        )
        if (clean.matches(normalModeRegex)) {
            return ParsedCommandResult(JarvisCommand.SetRingerMode("normal"), 0.98f, "RINGER_NORMAL")
        }

        // Emergency SOS
        val sosRegex = Regex(
            "$prefix(?:emergency\\s+sos|sos\\s+help|emergency|help\\s+me\\s+jarvis|" +
            "বাঁচাও|ইমার্জেন্সি|জরুরি\\s*সাহায্য|জরুরি\\s*অবস্থা|জরুরি\\s*সহায়তা|এসওএস)$",
            RegexOption.IGNORE_CASE
        )
        if (clean.matches(sosRegex)) {
            return ParsedCommandResult(JarvisCommand.TriggerEmergencySos, 0.98f, "EMERGENCY_SOS")
        }
        val stopSosRegex = Regex(
            "$prefix(?:stop\\s+emergency|stop\\s+sos|cancel\\s+emergency|" +
            "ইমার্জেন্সি\\s*বন্ধ\\s*করো|জরুরি\\s*অ্যালার্ম\\s*বন্ধ\\s*করো|এসওএস\\s*বন্ধ\\s*করো)$",
            RegexOption.IGNORE_CASE
        )
        if (clean.matches(stopSosRegex)) {
            return ParsedCommandResult(JarvisCommand.StopEmergencySos, 0.98f, "STOP_EMERGENCY_SOS")
        }

        // Hotspot & Data
        val hotspotRegex = Regex(
            "$prefix(?:open\\s+hotspot|hotspot\\s+settings|turn\\s+on\\s+hotspot|enable\\s+hotspot|" +
            "হটস্পট\\s*(?:অন\\s*করো|খোলো|চালু\\s*করো|সেটিংস))$",
            RegexOption.IGNORE_CASE
        )
        if (clean.matches(hotspotRegex)) {
            return ParsedCommandResult(JarvisCommand.OpenHotspotSettings, 0.98f, "HOTSPOT_SETTINGS")
        }
        val dataRegex = Regex(
            "$prefix(?:open\\s+(?:cellular\\s+data|mobile\\s+data)|data\\s+settings|mobile\\s+data|" +
            "মোবাইল\\s*ডাটা\\s*(?:সেটিংস|অন\\s*করো|খোলো)|ডাটা\\s*সেটিংস)$",
            RegexOption.IGNORE_CASE
        )
        if (clean.matches(dataRegex)) {
            return ParsedCommandResult(JarvisCommand.OpenDataSettings, 0.98f, "DATA_SETTINGS")
        }

        // Device Health (Storage & RAM)
        val deviceHealthRegex = Regex(
            "$prefix(?:check\\s+(?:storage|ram|memory|device\\s+status)|device\\s+status|memory\\s+status|storage\\s+status|" +
            "স্টোরেজ\\s*(?:কত\\s*খালি\\s*আছে|স্ট্যাটাস|চেক\\s*করো)|র‍্যাম\\s*(?:কত\\s*ফ্রি|স্ট্যাটাস|চেক\\s*করো)|মেমোরি\\s*স্ট্যাটাস|ডিভাইস\\s*স্ট্যাটাস)$",
            RegexOption.IGNORE_CASE
        )
        if (clean.matches(deviceHealthRegex)) {
            return ParsedCommandResult(JarvisCommand.DeviceHealthStatus, 0.98f, "DEVICE_HEALTH")
        }

        // Islamic Prayer Times & Waqt
        val prayerRegex = Regex(
            "$prefix(?:prayer\\s+(?:times|schedule)|next\\s+prayer|when\\s+is\\s+next\\s+prayer|" +
            "নামাজের\\s*(?:সময়|সময়সূচি|ওয়াক্ত)|পরের\\s*(?:ওয়াক্ত|নামাজ)\\s*কখন|আজকের\\s*নামাজের\\s*সময়সূচি)$",
            RegexOption.IGNORE_CASE
        )
        if (clean.matches(prayerRegex)) {
            return ParsedCommandResult(JarvisCommand.CheckPrayerTimes, 0.98f, "PRAYER_TIMES")
        }

        // Stopwatch Control
        val stopwatchStartRegex = Regex("$prefix(?:start\\s+stopwatch|স্টপওয়াচ\\s*(?:চালু\\s*করো|শুরু\\s*করো))$", RegexOption.IGNORE_CASE)
        if (clean.matches(stopwatchStartRegex)) {
            return ParsedCommandResult(JarvisCommand.StopwatchAction("start"), 0.98f, "STOPWATCH_START")
        }
        val stopwatchStopRegex = Regex("$prefix(?:stop\\s+stopwatch|স্টপওয়াচ\\s*(?:বন্ধ\\s*করো|থামাও))$", RegexOption.IGNORE_CASE)
        if (clean.matches(stopwatchStopRegex)) {
            return ParsedCommandResult(JarvisCommand.StopwatchAction("stop"), 0.98f, "STOPWATCH_STOP")
        }
        val stopwatchStatusRegex = Regex("$prefix(?:check\\s+stopwatch|stopwatch\\s+time|স্টপওয়াচ\\s*(?:কত\\s*হয়েছে|স্ট্যাটাস))$", RegexOption.IGNORE_CASE)
        if (clean.matches(stopwatchStatusRegex)) {
            return ParsedCommandResult(JarvisCommand.StopwatchAction("status"), 0.98f, "STOPWATCH_STATUS")
        }
        val stopwatchResetRegex = Regex("$prefix(?:reset\\s+stopwatch|স্টপওয়াচ\\s*রিসেট\\s*করো)$", RegexOption.IGNORE_CASE)
        if (clean.matches(stopwatchResetRegex)) {
            return ParsedCommandResult(JarvisCommand.StopwatchAction("reset"), 0.98f, "STOPWATCH_RESET")
        }

        // Network Speed & Latency Check
        val netSpeedRegex = Regex(
            "$prefix(?:internet\\s+speed|network\\s+status|check\\s+internet|test\\s+connection|ping\\s+test|" +
            "ইন্টারনেট\\s*(?:স্পিড\\s*কত|চেক\\s*করো)|নেট\\s*(?:স্পিড\\s*টেস্ট|চেক\\s*করো|স্পিড\\s*কত))$",
            RegexOption.IGNORE_CASE
        )
        if (clean.matches(netSpeedRegex)) {
            return ParsedCommandResult(JarvisCommand.CheckNetworkSpeed, 0.98f, "CHECK_NETWORK_SPEED")
        }

        // Unit and Currency Converter
        val unitConvertRegex = Regex(
            ".*(?:কত\\s*(?:মিটার|কিমি|কিলোমিটার|মাইল|গ্রাম|কেজি|টাকা|ডলার|ফারেনহাইট|সেলসিয়াস|এমবি|জিবি)|" +
            "to\\s+(?:meters?|kms?|miles?|grams?|kgs?|taka|bdt|dollars?|fahrenheit|celsius|mb|gb)).*",
            RegexOption.IGNORE_CASE
        )
        if (clean.matches(unitConvertRegex)) {
            return ParsedCommandResult(JarvisCommand.ConvertUnit(clean), 0.98f, "UNIT_CONVERSION")
        }

        // System Clock Alarm (Setting an alarm)
        val setAlarmRegex = Regex(
            "$prefix(?:set\\s+(?:an?\\s+)?alarm(?:\\s+for|\\s+at)?\\s+(.+)|" +
            "(.+?)\\s*(?:টায়|টায়|টা|am|pm)?\\s*অ্যালার্ম\\s*(?:দাও|সেট\\s*করো))$",
            RegexOption.IGNORE_CASE
        )
        if (clean.matches(setAlarmRegex) && !clean.contains("বন্ধ") && !clean.contains("stop")) {
            return ParsedCommandResult(JarvisCommand.SetClockAlarm(clean), 0.98f, "SET_CLOCK_ALARM")
        }

        // Call Logs & Missed Calls
        val missedCallsRegex = Regex(
            "$prefix(?:missed\\s+calls|any\\s+missed\\s+calls|who\\s+called(?:\\s+me)?|" +
            "কে\\s+কে\\s+কল\\s+করেছিল|কোনো\\s+মিসড\\s*কল\\s+আছে|মিসড\\s*কল(?:\\s*দেখাও|\\s*বলো|\\s*চেক\\s*করো)?)$",
            RegexOption.IGNORE_CASE
        )
        if (clean.matches(missedCallsRegex)) {
            return ParsedCommandResult(JarvisCommand.CheckCallHistory(missedOnly = true), 0.98f, "MISSED_CALLS")
        }
        val callHistoryRegex = Regex(
            "$prefix(?:call\\s+history|recent\\s+calls|কল\\s*হিস্ট্রি(?:\\s*দেখাও)?|কল\\s*লগ(?:\\s*দেখাও)?)$",
            RegexOption.IGNORE_CASE
        )
        if (clean.matches(callHistoryRegex)) {
            return ParsedCommandResult(JarvisCommand.CheckCallHistory(missedOnly = false), 0.98f, "CALL_HISTORY")
        }

        // Live Weather & Forecast
        val weatherRegex = Regex(
            "$prefix(?:weather(?:\\s+forecast)?|how\\s+is\\s+the\\s+weather|is\\s+it\\s+going\\s+to\\s+rain|" +
            "আজকের\\s*আবহাওয়া(?:\\s*কেমন)?|আবহাওয়া\\s*কেমন|আজকে\\s*কি\\s*বৃষ্টি\\s*হবে|বৃষ্টির\\s*সম্ভাবনা\\s*কেমন)$",
            RegexOption.IGNORE_CASE
        )
        if (clean.matches(weatherRegex)) {
            return ParsedCommandResult(JarvisCommand.CheckLiveWeather, 0.98f, "LIVE_WEATHER")
        }

        // Location & GPS
        val locationRegex = Regex(
            "$prefix(?:where\\s+am\\s+i|current\\s+location|my\\s+location|" +
            "আমি\\s*এখন\\s*কোথায়\\s*আছি|আমার\\s*লোকেশন(?:\\s*কি)?|বর্তমান\\s*অবস্থান\\s*বলো)$",
            RegexOption.IGNORE_CASE
        )
        if (clean.matches(locationRegex)) {
            return ParsedCommandResult(JarvisCommand.CheckCurrentLocation, 0.98f, "CURRENT_LOCATION")
        }

        // App Management: Uninstall & App Info
        val uninstallVerb = "(?:আন\\s*ই[\\u0980-\\u09FF]+ল|আন\\s*ইন[\\u0980-\\u09FF]+ল|ডিলিট|মুছে\\s*ফেল(?:ো|ুন)?|রিমুভ)"
        val bnSuffix = "(?:\\s+(?:অ্যাপটি|অ্যাপস|অ্যাপ|এপস|এপ|এপটি))?"
        val bnActionEnd = "(?:করো|কর|করুন|করে\\s*দাও|করে\\s*দিন|দাও|দিন)?"

        val uninstallRegex = Regex(
            "$prefix(?:" +
                "uninstall\\s+(?:the\\s+)?([\\p{L}\\p{M}0-9\\s]+)|" +
                "$uninstallVerb\\s*$bnActionEnd\\s+(?:(?:the|the\\s+app)\\s+)?(?:(?:অ্যাপটি|অ্যাপ)\\s+)?([\\p{L}\\p{M}0-9\\s]+)|" +
                "([\\p{L}\\p{M}0-9\\s]+?)$bnSuffix\\s*$uninstallVerb\\s*$bnActionEnd" +
            ")$",
            RegexOption.IGNORE_CASE
        )
        val uninstallMatch = uninstallRegex.find(clean)
        if (uninstallMatch != null) {
            val app = (uninstallMatch.groupValues[1].takeIf { it.isNotBlank() }
                ?: uninstallMatch.groupValues[2].takeIf { it.isNotBlank() }
                ?: uninstallMatch.groupValues[3]).trim()
                .replace(Regex("(?i)(?:\\s+(?:অ্যাপটি|অ্যাপস|অ্যাপ|এপস|এপ|এপটি|app|the))$"), "")
                .trim()
            if (app.isNotBlank()) {
                return ParsedCommandResult(JarvisCommand.ManageApp(app, "uninstall"), 0.98f, "UNINSTALL_APP")
            }
        }

        val appInfoRegex = Regex(
            "$prefix(?:" +
                "app\\s+info\\s+(?:of\\s+)?([\\p{L}\\p{M}0-9\\s]+)|" +
                "([\\p{L}\\p{M}0-9\\s]+?)\\s*(?:এর|র)?\\s*অ্যাপ\\s*ইনফো\\s*(?:খোলো|খুলো|দেখাও|ওপেন\\s*করো)?" +
            ")$",
            RegexOption.IGNORE_CASE
        )
        val appInfoMatch = appInfoRegex.find(clean)
        if (appInfoMatch != null) {
            val app = (appInfoMatch.groupValues[1].takeIf { it.isNotBlank() } ?: appInfoMatch.groupValues[2]).trim()
                .replace(Regex("(?i)(?:\\s+(?:অ্যাপটি|অ্যাপস|অ্যাপ|এপস|এপ|এপটি|app|the))$"), "")
                .trim()
            if (app.isNotBlank()) {
                return ParsedCommandResult(JarvisCommand.ManageApp(app, "info"), 0.98f, "APP_INFO")
            }
        }

        // Flip to Silence Toggle
        val flipOnRegex = Regex(
            "$prefix(?:turn\\s+on\\s+flip\\s+to\\s+silence|enable\\s+flip\\s+to\\s+silence|" +
            "ফ্লিপ\\s*(?:টু\\s*)?সাইলেন্ট\\s*(?:অন\\s*করো|চালু\\s*করো))$",
            RegexOption.IGNORE_CASE
        )
        if (clean.matches(flipOnRegex)) {
            return ParsedCommandResult(JarvisCommand.SetFlipToSilence(true), 0.98f, "FLIP_SILENCE_ON")
        }
        val flipOffRegex = Regex(
            "$prefix(?:turn\\s+off\\s+flip\\s+to\\s+silence|disable\\s+flip\\s+to\\s+silence|" +
            "ফ্লিপ\\s*(?:টু\\s*)?সাইলেন্ট\\s*(?:অফ\\s*করো|বন্ধ\\s*করো))$",
            RegexOption.IGNORE_CASE
        )
        if (clean.matches(flipOffRegex)) {
            return ParsedCommandResult(JarvisCommand.SetFlipToSilence(false), 0.98f, "FLIP_SILENCE_OFF")
        }

        // Voice Contact Calling & Number Lookup
        val lookupNumberRegex = Regex(
            "$prefix(?:what\\s+is|find|show)?\\s*(?:the\\s+)?(?:phone\\s+)?number\\s+of\\s+(.+)|" +
            "(.+?)\\s*(?:এর|র)?\\s*(?:ফোন\\s*)?নাম্বার\\s*(?:কত|কি|বলো|দেখাও)$",
            RegexOption.IGNORE_CASE
        )
        val lookupMatch = lookupNumberRegex.find(clean)
        if (lookupMatch != null && !clean.contains("ক্যালকুলেট") && !clean.contains("হিসাব")) {
            val contact = (lookupMatch.groupValues[1].takeIf { it.isNotBlank() } ?: lookupMatch.groupValues[2]).trim()
            if (contact.isNotBlank()) {
                return ParsedCommandResult(JarvisCommand.LookupContactNumber(contact), 0.98f, "LOOKUP_CONTACT_NUMBER")
            }
        }

        val callContactRegex = Regex(
            "$prefix(?:call|phone|dial)\\s+([a-zA-Z0-9+\\s]+)|" +
            "(.+?)\\s*(?:কে|কে\\s*ফোন|কে\\s*কল)?\\s*(?:কল\\s*(?:করো|দাও|লাগাও)|ফোন\\s*(?:করো|দাও|লাগাও))$",
            RegexOption.IGNORE_CASE
        )
        val callMatch = callContactRegex.find(clean)
        if (callMatch != null && !clean.contains("answer") && !clean.contains("রিসিভ") && !clean.contains("কাটো") && !clean.contains("কেটে")) {
            val contact = (callMatch.groupValues[1].takeIf { it.isNotBlank() } ?: callMatch.groupValues[2]).trim()
            if (contact.isNotBlank() && !listOf("call", "phone", "dial", "it", "me").contains(contact.lowercase())) {
                return ParsedCommandResult(JarvisCommand.VoiceCallContact(contact), 0.98f, "VOICE_CALL_CONTACT")
            }
        }

        // Voice Clipboard Reader
        val readClipboardRegex = Regex(
            "$prefix(?:read\\s+(?:my\\s+)?clipboard|what\\s+is\\s+in\\s+clipboard|show\\s+clipboard|" +
            "ক্লিপবোর্ডে\\s*(?:কি\\s*কপি\\s*করা\\s*আছে|কি\\s*আছে)|ক্লিপবোর্ড\\s*(?:পড়ে\\s*শোনাও|দেখাও|রিড\\s*করো))$",
            RegexOption.IGNORE_CASE
        )
        if (clean.matches(readClipboardRegex)) {
            return ParsedCommandResult(JarvisCommand.ReadClipboard, 0.98f, "READ_CLIPBOARD")
        }

        // Focus & Study Mode
        val focusStatusRegex = Regex(
            "$prefix(?:focus\\s+(?:mode\\s+)?status|check\\s+focus\\s+mode|" +
            "ফোকাস\\s*(?:মোড\\s*)?(?:কত\\s*সময়\\s*বাকি|স্ট্যাটাস)|স্টাডি\\s*মোড\\s*স্ট্যাটাস)$",
            RegexOption.IGNORE_CASE
        )
        if (clean.matches(focusStatusRegex)) {
            return ParsedCommandResult(JarvisCommand.FocusModeStatus, 0.98f, "FOCUS_MODE_STATUS")
        }

        val focusOffRegex = Regex(
            "$prefix(?:turn\\s+off\\s+focus\\s+mode|disable\\s+focus\\s+mode|stop\\s+focus\\s+mode|exit\\s+focus\\s+mode|" +
            "turn\\s+off\\s+study\\s+mode|stop\\s+study\\s+mode|" +
            "ফোকাস\\s*মোড\\s*(?:অফ\\s*করো|বন্ধ\\s*করো)|স্টাডি\\s*মোড\\s*(?:অফ\\s*করো|বন্ধ\\s*করো))$",
            RegexOption.IGNORE_CASE
        )
        if (clean.matches(focusOffRegex)) {
            return ParsedCommandResult(JarvisCommand.SetFocusMode(false), 0.98f, "FOCUS_MODE_OFF")
        }

        val focusOnRegex = Regex(
            "$prefix(?:(?:start|turn\\s+on|enable)\\s+(?:focus|study)\\s+mode(?:\\s+for\\s+(\\d+)\\s*(?:mins?|minutes?))?|" +
            "(?:([০-৯0-9]+)\\s*মিনিটের\\s*জন্য\\s*)?(?:ফোকাস|স্টাডি)\\s*মোড\\s*(?:অন\\s*করো|চালু\\s*করো))$",
            RegexOption.IGNORE_CASE
        )
        val focusOnMatch = focusOnRegex.find(clean)
        if (focusOnMatch != null) {
            val minToken = (focusOnMatch.groupValues[1].takeIf { it.isNotBlank() } ?: focusOnMatch.groupValues[2]).trim()
            val minutes = if (minToken.isNotBlank()) parseBengaliOrAsciiInt(minToken) ?: 25 else 25
            return ParsedCommandResult(JarvisCommand.SetFocusMode(true, minutes), 0.98f, "FOCUS_MODE_ON")
        }

        // Auto-Rotate Control
        val autoRotateOnRegex = Regex(
            "$prefix(?:turn\\s+on\\s+auto\\s*rotate|enable\\s+auto\\s*rotate|auto\\s*rotate\\s+on|" +
            "অটো\\s*রোটেশন\\s*(?:অন\\s*করো|চালু\\s*করো)|স্ক্রিন\\s*রোটেশন\\s*(?:অন\\s*করো|চালু\\s*করো))$",
            RegexOption.IGNORE_CASE
        )
        if (clean.matches(autoRotateOnRegex)) {
            return ParsedCommandResult(JarvisCommand.SetAutoRotate(true), 0.98f, "AUTO_ROTATE_ON")
        }
        val autoRotateOffRegex = Regex(
            "$prefix(?:turn\\s+off\\s+auto\\s*rotate|disable\\s+auto\\s*rotate|auto\\s*rotate\\s+off|" +
            "অটো\\s*রোটেশন\\s*(?:অফ\\s*করো|বন্ধ\\s*করো)|স্ক্রিন\\s*রোটেশন\\s*(?:অফ\\s*করো|বন্ধ\\s*করো))$",
            RegexOption.IGNORE_CASE
        )
        if (clean.matches(autoRotateOffRegex)) {
            return ParsedCommandResult(JarvisCommand.SetAutoRotate(false), 0.98f, "AUTO_ROTATE_OFF")
        }

        // Screen Timeout Control
        val screenTimeoutRegex = Regex(
            "$prefix(?:(?:set\\s+)?screen\\s+timeout\\s+(?:to\\s+)?([০-৯0-9]+)\\s*(?:mins?|minutes?|secs?|seconds?)|" +
            "স্ক্রিন\\s*(?:টাইমআউট|স্লিপ)\\s*([০-৯0-9]+)\\s*(?:মিনিট|সেকেন্ড)\\s*(?:করো|সেট\\s*করো)?)$",
            RegexOption.IGNORE_CASE
        )
        val timeoutMatch = screenTimeoutRegex.find(clean)
        if (timeoutMatch != null) {
            val numStr = (timeoutMatch.groupValues[1].takeIf { it.isNotBlank() } ?: timeoutMatch.groupValues[2]).trim()
            val num = parseBengaliOrAsciiInt(numStr) ?: 30
            val seconds = if (clean.contains("মিনিট") || clean.contains("min")) num * 60 else num
            return ParsedCommandResult(JarvisCommand.SetScreenTimeout(seconds), 0.98f, "SCREEN_TIMEOUT")
        }

        // Battery Saver
        val batterySaverRegex = Regex(
            "$prefix(?:battery\\s+saver|power\\s+saving(?:\\s+mode)?|" +
            "ব্যাটারি\\s*সেভার(?:\\s*মোড)?(?:\\s*অন\\s*করো|\\s*খোলো)?|পাওয়ার\\s*সেভিং(?:\\s*মোড)?(?:\\s*খোলো)?)$",
            RegexOption.IGNORE_CASE
        )
        if (clean.matches(batterySaverRegex)) {
            return ParsedCommandResult(JarvisCommand.OpenBatterySaver, 0.98f, "BATTERY_SAVER")
        }

        // Airplane Mode
        val airplaneModeRegex = Regex(
            "$prefix(?:airplane\\s+mode|flight\\s+mode|" +
            "ফ্লাইট\\s*মোড(?:\\s*খোলো|\\s*সেটিংস)?|অ্যারোপ্লেন\\s*মোড(?:\\s*খোলো|\\s*সেটিংস)?)$",
            RegexOption.IGNORE_CASE
        )
        if (clean.matches(airplaneModeRegex)) {
            return ParsedCommandResult(JarvisCommand.OpenAirplaneMode, 0.98f, "AIRPLANE_MODE")
        }

        // Live Notification Announcer Toggle
        val liveNotifOnRegex = Regex(
            "$prefix(?:turn\\s+on\\s+live\\s+notifications?|enable\\s+live\\s+notifications?|live\\s+notifications?\\s+on|" +
            "মেসেজ\\s*(?:ঘোষণা|অটো\\s*রিড)\\s*(?:অন\\s*করো|চালু\\s*করো)|অটো\\s*নোটিফিকেশন\\s*(?:অন\\s*করো|চালু\\s*করো))$",
            RegexOption.IGNORE_CASE
        )
        if (clean.matches(liveNotifOnRegex)) {
            return ParsedCommandResult(JarvisCommand.SetLiveNotificationSpeaker(true), 0.98f, "LIVE_NOTIFICATION_ON")
        }
        val liveNotifOffRegex = Regex(
            "$prefix(?:turn\\s+off\\s+live\\s+notifications?|disable\\s+live\\s+notifications?|live\\s+notifications?\\s+off|" +
            "মেসেজ\\s*(?:ঘোষণা|অটো\\s*রিড)\\s*(?:অফ\\s*করো|বন্ধ\\s*করো)|অটো\\s*নোটিফিকেশন\\s*(?:অফ\\s*করো|বন্ধ\\s*করো))$",
            RegexOption.IGNORE_CASE
        )
        if (clean.matches(liveNotifOffRegex)) {
            return ParsedCommandResult(JarvisCommand.SetLiveNotificationSpeaker(false), 0.98f, "LIVE_NOTIFICATION_OFF")
        }

        // Clap to Find Phone
        val clapOnRegex = Regex(
            "$prefix(?:turn\\s+on\\s+clap\\s+(?:to\\s+)?find|enable\\s+clap\\s+(?:to\\s+)?find|clap\\s+finder\\s+on|" +
            "ক্ল্যাপ\\s*(?:টু\\s*)?ফাইন্ড(?:\\s*অন\\s*করো|\\s*চালু\\s*করো)?|ক্ল্যাপ\\s*(?:ডিটেকশন|ফাইন্ডার)\\s*(?:অন\\s*করো|চালু\\s*করো))$",
            RegexOption.IGNORE_CASE
        )
        if (clean.matches(clapOnRegex)) {
            return ParsedCommandResult(JarvisCommand.SetClapToFind(true), 0.98f, "CLAP_FINDER_ON")
        }
        val clapOffRegex = Regex(
            "$prefix(?:turn\\s+off\\s+clap\\s+(?:to\\s+)?find|disable\\s+clap\\s+(?:to\\s+)?find|clap\\s+finder\\s+off|" +
            "ক্ল্যাপ\\s*(?:টু\\s*)?ফাইন্ড\\s*(?:অফ\\s*করো|বন্ধ\\s*করো)|ক্ল্যাপ\\s*(?:ডিটেকশন|ফাইন্ডার)\\s*(?:অফ\\s*করো|বন্ধ\\s*করো))$",
            RegexOption.IGNORE_CASE
        )
        if (clean.matches(clapOffRegex)) {
            return ParsedCommandResult(JarvisCommand.SetClapToFind(false), 0.98f, "CLAP_FINDER_OFF")
        }

        // Countdown Timer
        val timerRegex = Regex(
            "$prefix(?:set\\s+(?:a\\s+)?timer(?:\\s+for)?\\s+(.+)|start\\s+(?:a\\s+)?timer(?:\\s+for)?\\s+(.+)|" +
            "(.+?)\\s*টাইমার\\s*(?:দাও|সেট\\s*করো|চালু\\s*করো))$",
            RegexOption.IGNORE_CASE
        )
        if (clean.matches(timerRegex) && (clean.contains("মিনিট") || clean.contains("সেকেন্ড") || clean.contains("ঘণ্টা") || clean.contains("min") || clean.contains("sec") || clean.contains("hour"))) {
            return ParsedCommandResult(JarvisCommand.StartCountdownTimer(clean), 0.98f, "COUNTDOWN_TIMER")
        }

        // Live Voice Translator
        val translateRegex = Regex(
            ".*(?:অনুবাদ\\s*করো|translate\\s+to|translate\\s+into).*",
            RegexOption.IGNORE_CASE
        )
        if (clean.matches(translateRegex)) {
            return ParsedCommandResult(JarvisCommand.TranslateVoice(clean), 0.98f, "VOICE_TRANSLATOR")
        }

        // Girlfriend Mode Toggle
        val gfOnRegex = Regex(
            "$prefix(?:turn\\s+on\\s+(?:gf|girlfriend)\\s+mode|enable\\s+(?:gf|girlfriend)\\s+mode|(?:gf|girlfriend)\\s+mode\\s+on|" +
            "(?:জিএফ|জি\\s*এফ|gf|গার্লফ্রেন্ড|পারি)\\s*মোড\\s*(?:অন\\s*করো|চালু\\s*করো))$",
            RegexOption.IGNORE_CASE
        )
        if (clean.matches(gfOnRegex)) {
            return ParsedCommandResult(JarvisCommand.SetGirlfriendMode(true), 0.98f, "GIRLFRIEND_MODE_ON")
        }

        val gfOffRegex = Regex(
            "$prefix(?:turn\\s+off\\s+(?:gf|girlfriend)\\s+mode|disable\\s+(?:gf|girlfriend)\\s+mode|(?:gf|girlfriend)\\s+mode\\s+off|" +
            "(?:জিএফ|জি\\s*এফ|gf|গার্লফ্রেন্ড|পারি)\\s*মোড\\s*(?:অফ\\s*করো|বন্ধ\\s*করো)|জার্ভিস\\s*মোড\\s*(?:অন\\s*করো|চালু\\s*করো))$",
            RegexOption.IGNORE_CASE
        )
        if (clean.matches(gfOffRegex)) {
            return ParsedCommandResult(JarvisCommand.SetGirlfriendMode(false), 0.98f, "GIRLFRIEND_MODE_OFF")
        }

        // Touch Guard & God Mode
        val touchGuardOnRegex = Regex(
            "$prefix(?:turn\\s+on\\s+touch\\s+guard|enable\\s+touch\\s+guard|touch\\s+guard\\s+on|" +
            "টাচ\\s*গার্ড\\s*(?:অন\\s*করো|চালু\\s*করো)|টাচ\\s*গার্ড\\s*লাগান?ো)$",
            RegexOption.IGNORE_CASE
        )
        if (clean.matches(touchGuardOnRegex)) {
            return ParsedCommandResult(JarvisCommand.SetTouchGuard(enabled = true, isGodMode = false), 0.98f, "TOUCH_GUARD_ON")
        }

        val godModeOnRegex = Regex(
            "$prefix(?:turn\\s+on\\s+god\\s+mode|enable\\s+god\\s+mode|god\\s+mode\\s+on|god\\s+mode\\s+chalu\\s+karo|" +
            "গড\\s*মোড\\s*(?:অন\\s*করো|চালু\\s*করো)|গড\\s*মোড\\s*লাগান?ো)$",
            RegexOption.IGNORE_CASE
        )
        if (clean.matches(godModeOnRegex)) {
            return ParsedCommandResult(JarvisCommand.SetTouchGuard(enabled = true, isGodMode = true), 0.98f, "GOD_MODE_ON")
        }

        val touchGuardOffRegex = Regex(
            "$prefix(?:turn\\s+off\\s+touch\\s+guard|disable\\s+touch\\s+guard|touch\\s+guard\\s+off|touch\\s+guard\\s+band\\s+karo|" +
            "টাচ\\s*গার্ড\\s*(?:অফ\\s*করো|বন্ধ\\s*করো))$",
            RegexOption.IGNORE_CASE
        )
        if (clean.matches(touchGuardOffRegex)) {
            return ParsedCommandResult(JarvisCommand.SetTouchGuard(enabled = false, isGodMode = false), 0.98f, "TOUCH_GUARD_OFF")
        }

        val godModeOffRegex = Regex(
            "$prefix(?:turn\\s+off\\s+god\\s+mode|disable\\s+god\\s+mode|god\\s+mode\\s+off|god\\s+mode\\s+band\\s+karo|" +
            "গড\\s*মোড\\s*(?:অফ\\s*করো|বন্ধ\\s*করো))$",
            RegexOption.IGNORE_CASE
        )
        if (clean.matches(godModeOffRegex)) {
            return ParsedCommandResult(JarvisCommand.SetTouchGuard(enabled = false, isGodMode = true), 0.98f, "GOD_MODE_OFF")
        }

        // Termux Command Runner
        val termuxCmdRegex = Regex(
            "$prefix(?:run\\s+(?:command\\s+)?in\\s+termux\\s+(.+)|execute\\s+in\\s+termux\\s+(.+)|termux\\s+(?:run\\s+)?(.+)|" +
            "টার্মাক্সে\\s*(.+?)\\s*চালাও|টার্মাক্স\\s*কমান্ড\\s*(.+))$",
            RegexOption.IGNORE_CASE
        )
        val termuxCmdMatch = termuxCmdRegex.find(clean)
        if (termuxCmdMatch != null) {
            val cmd = (1..5).map { termuxCmdMatch.groupValues[it] }.firstOrNull { it.isNotBlank() }?.trim()
            if (!cmd.isNullOrBlank() && !cmd.equals("status", ignoreCase = true) && !cmd.equals("স্ট্যাটাস", ignoreCase = true)) {
                return ParsedCommandResult(JarvisCommand.RunTermuxCommand(cmd), 0.98f, "TERMUX_RUN")
            }
        }

        val termuxStatusRegex = Regex(
            "$prefix(?:termux\\s+status|check\\s+termux|টার্মাক্স\\s*স্ট্যাটাস|টার্মাক্স\\s*অবস্থা)$",
            RegexOption.IGNORE_CASE
        )
        if (clean.matches(termuxStatusRegex)) {
            return ParsedCommandResult(JarvisCommand.TermuxStatus, 0.98f, "TERMUX_STATUS")
        }

        // Screen Awareness: Read Screen Content
        val readScreenRegex = Regex(
            "$prefix(?:read\\s+(?:my\\s+)?screen(?:\\s+content)?|what(?:'s|\\s+is)\\s+on\\s+(?:my\\s+)?screen|" +
            "স্ক্রিন\\s*(?:পড়ো|পড়ে\\s*শোনাও)|স্ক্রিনের\\s*(?:লেখা|টেক্সট)\\s*পড়ো|স্ক্রিনে\\s*(?:কী|কি)\\s*আছে)$",
            RegexOption.IGNORE_CASE
        )
        if (clean.matches(readScreenRegex)) {
            return ParsedCommandResult(JarvisCommand.ReadScreenContent, 0.98f, "READ_SCREEN")
        }

        // IoT / Smart Home / PC Control
        val pcOnRegex = Regex(
            "$prefix(?:turn\\s+on\\s+(?:the\\s+)?(?:pc|computer)|power\\s+on\\s+(?:the\\s+)?(?:pc|computer)|boot\\s+(?:the\\s+)?(?:pc|computer)|wake\\s+on\\s+lan|pc\\s+on|" +
            "পিসি\\s*(?:অন\\s*করো|চালু\\s*করো|অন)|কম্পিউটার\\s*(?:অন\\s*করো|চালু\\s*করো|অন))$",
            RegexOption.IGNORE_CASE
        )
        if (clean.matches(pcOnRegex)) {
            return ParsedCommandResult(JarvisCommand.IoTControl("pc_on", "pc"), 0.98f, "IOT_PC_ON")
        }

        val pcOffRegex = Regex(
            "$prefix(?:turn\\s+off\\s+(?:the\\s+)?(?:pc|computer)|power\\s+off\\s+(?:the\\s+)?(?:pc|computer)|shutdown\\s+(?:the\\s+)?(?:pc|computer)|pc\\s+off|" +
            "পিসি\\s*(?:অফ\\s*করো|বন্ধ\\s*করো|অফ)|কম্পিউটার\\s*(?:অফ\\s*করো|বন্ধ\\s*করো|অফ))$",
            RegexOption.IGNORE_CASE
        )
        if (clean.matches(pcOffRegex)) {
            return ParsedCommandResult(JarvisCommand.IoTControl("pc_off", "pc"), 0.98f, "IOT_PC_OFF")
        }

        val smartLightOffRegex = Regex(
            "$prefix(?:turn\\s+off\\s+(?:the\\s+)?(?:smart\\s+light|lab\\s+light|room\\s+light|light)|(?:smart\\s+light|lab\\s+light|room\\s+light)\\s+off|light\\s+off|" +
            "লাইট\\s*অফ|লাইট\\s*(?:বন্ধ\\s*করো|অফ\\s*করো|নিভিয়ে\\s*দাও)|বাতি\\s*(?:বন্ধ\\s*করো|নিভিয়ে\\s*দাও|নেভাও)|ল্যাবের\\s*লাইট\\s*(?:বন্ধ\\s*করো|অফ\\s*করো|নিভাও)|স্মার্ট\\s*লাইট\\s*(?:বন্ধ\\s*করো|অফ\\s*করো))$",
            RegexOption.IGNORE_CASE
        )
        if (clean.matches(smartLightOffRegex)) {
            return ParsedCommandResult(JarvisCommand.IoTControl("light_off", "light"), 0.98f, "IOT_LIGHT_OFF")
        }

        val smartLightOnRegex = Regex(
            "$prefix(?:turn\\s+on\\s+(?:the\\s+)?(?:smart\\s+light|lab\\s+light|room\\s+light|light)|(?:smart\\s+light|lab\\s+light|room\\s+light)\\s+on|light\\s+on|" +
            "লাইট\\s*অন|লাইট\\s*(?:চালু\\s*করো|অন\\s*করো|জ্বালাও)|বাতি\\s*(?:চালু\\s*করো|জ্বালাও)|ল্যাবের\\s*লাইট\\s*(?:চালু\\s*করো|অন\\s*করো|জ্বালাও)|স্মার্ট\\s*লাইট\\s*(?:চালু\\s*করো|অন\\s*করো))$",
            RegexOption.IGNORE_CASE
        )
        if (clean.matches(smartLightOnRegex)) {
            return ParsedCommandResult(JarvisCommand.IoTControl("light_on", "light"), 0.98f, "IOT_LIGHT_ON")
        }

        // Live Wallpaper
        val wallpaperRegex = Regex(
            "$prefix(?:set\\s+(?:live\\s+)?wallpaper|apply\\s+(?:live\\s+)?wallpaper|change\\s+wallpaper|" +
            "(?:লাইভ\\s*)?ওয়ালপেপার\\s*(?:সেট\\s*করো|লাগাও|বদল\\s*করো)|জার্ভিস\\s*ওয়ালপেপার\\s*(?:দাও|লাগাও))$",
            RegexOption.IGNORE_CASE
        )
        if (clean.matches(wallpaperRegex)) {
            return ParsedCommandResult(JarvisCommand.SetLiveWallpaper, 0.98f, "SET_LIVE_WALLPAPER")
        }

        // App Macros (ChatGPT / Gemini / Recents)
        val chatGptMacroRegex = Regex(
            "$prefix(?:(?:in\\s+)?chatgpt\\s+(?:generate|make|create)\\s+(?:image|picture)\\s+(?:of\\s+)?(.+)|" +
            "(?:চ্যাটজিপিটি|chatgpt)(?:-?তে|\\s*দিয়ে)?\\s*(.+?)\\s*(?:এর\\s*)?ছবি\\s*(?:বানাও|তৈরি\\s*করো))$",
            RegexOption.IGNORE_CASE
        )
        val chatGptMatch = chatGptMacroRegex.find(clean)
        if (chatGptMatch != null) {
            val p = (chatGptMatch.groupValues[1].takeIf { it.isNotBlank() } ?: chatGptMatch.groupValues[2]).trim()
            if (p.isNotBlank()) {
                return ParsedCommandResult(JarvisCommand.RunAppMacro("chatgpt_image", p), 0.98f, "MACRO_CHATGPT_IMAGE")
            }
        }

        val geminiMacroRegex = Regex(
            "$prefix(?:(?:in\\s+)?gemini\\s+(?:generate|make|create)\\s+(?:image|picture)\\s+(?:of\\s+)?(.+)|" +
            "(?:জেমিনি|gemini)(?:-?তে|\\s*দিয়ে)?\\s*(.+?)\\s*(?:এর\\s*)?ছবি\\s*(?:বানাও|তৈরি\\s*করো))$",
            RegexOption.IGNORE_CASE
        )
        val geminiMatch = geminiMacroRegex.find(clean)
        if (geminiMatch != null) {
            val p = (geminiMatch.groupValues[1].takeIf { it.isNotBlank() } ?: geminiMatch.groupValues[2]).trim()
            if (p.isNotBlank()) {
                return ParsedCommandResult(JarvisCommand.RunAppMacro("gemini_image", p), 0.98f, "MACRO_GEMINI_IMAGE")
            }
        }

        val generalImageRegex = Regex(
            "$prefix(?:(?:generate|create|make)\\s+(?:an?\\s+)?(?:image|picture|photo)\\s+(?:of\\s+)?(.+)|" +
            "(?:একটি\\s*)?(.+?)\\s*(?:এর\\s*)?ছবি\\s*(?:বানাও|তৈরি\\s*করো))$",
            RegexOption.IGNORE_CASE
        )
        val generalMatch = generalImageRegex.find(clean)
        if (generalMatch != null) {
            val p = (generalMatch.groupValues[1].takeIf { it.isNotBlank() } ?: generalMatch.groupValues[2]).trim()
            if (p.isNotBlank() && !p.equals("না", ignoreCase = true)) {
                return ParsedCommandResult(JarvisCommand.RunAppMacro("gemini_image", p), 0.98f, "MACRO_GEMINI_IMAGE")
            }
        }

        val clearRecentsRegex = Regex(
            "$prefix(?:clear\\s+(?:all\\s+)?(?:recent\\s+)?apps|close\\s+all\\s+apps|" +
            "ক্লিয়ার\\s*(?:সব\\s*)?রিসেন্ট\\s*অ্যাপস?|(?:সব\\s*)?রিসেন্ট\\s*অ্যাপস?\\s*(?:ক্লিয়ার\\s*করো|মুছে\\s*দাও|বন্ধ\\s*করো)|সব\\s*অ্যাপ\\s*বন্ধ\\s*করো)$",
            RegexOption.IGNORE_CASE
        )
        if (clean.matches(clearRecentsRegex)) {
            return ParsedCommandResult(JarvisCommand.RunAppMacro("clear_recents"), 0.98f, "MACRO_CLEAR_RECENTS")
        }

        val intruderPhotoRegex = Regex(
            "$prefix(?:take\\s+(?:a\\s+)?secret\\s+photo|secret\\s+camera\\s+capture|" +
            "গোপনে\\s*ছবি\\s*(?:তোলো|নাও)|সিক্রেট\\s*ফটো\\s*তোলো)$",
            RegexOption.IGNORE_CASE
        )
        if (clean.matches(intruderPhotoRegex)) {
            return ParsedCommandResult(JarvisCommand.SecretIntruderPhoto, 0.98f, "SECRET_PHOTO")
        }

        // 7b. Notification Postpone / Read Later
        val postponeRegex = Regex(
            "$prefix(?:read\\s+later|listen\\s+later|tell\\s+me\\s+later|not\\s+now|remind\\s+me\\s+later|save\\s+for\\s+later|postpone|read\\s+it\\s+later|check\\s+later|" +
            "পরে\\s*শুনাও|পরে\\s*শোনাও|পরে\\s*বল|পরে\\s*বলো|এখন\\s*না|পরে\\s*শুনব|পরে\\s*শুনবো|পরে\\s*শুনিও|এখন\\s*শুনব\\s*না|পরে\\s*পড়ো|পরে\\s*পড়|" +
            "baad\\s+me\\s+sunao|baad\\s+mein\\s+sunao|baad\\s+me\\s+padho|baad\\s+mein\\s+padho|baad\\s+me|baad\\s+mein|abhi\\s+nahi)$",
            RegexOption.IGNORE_CASE
        )
        if (clean.matches(postponeRegex)) {
            return ParsedCommandResult(JarvisCommand.PostponeNotification, 0.98f, "NOTIFICATION_POSTPONE")
        }

        // 7c. Read Notifications / Messages
        val readNotifRegex = Regex(
            "$prefix(?:read\\s+(?:my\\s+|the\\s+)?(?:messages?|notifications?|chats?)|" +
            "what\\s+are\\s+my\\s+messages|check\\s+(?:my\\s+)?(?:messages?|notifications?)|" +
            "any\\s+new\\s+messages?|do\\s+i\\s+have\\s+(?:any\\s+)?messages?|" +
            "(?:মেসেজ|মেসেজটা|মেসেজটি|বার্তা|নোটিফিকেশন)?\\s*(?:পড়ে|পরে|পড়|পর)?\\s*(?:শোনাও|শুনাও|পড়ো|পড়|বল|বলো|দেখাও)|" +
            "(?:পড়ে|পরে|পড়|পর)\\s*(?:শোনাও|শুনাও|পড়ো|পড়|বল|বলো)|" +
            "(?:হ্যাঁ|হ্যা|হাঁ)?\\s*(?:পড়ে|পরে)?\\s*(?:শোনাও|শুনাও|পড়ো|পড়)|" +
            "নতুন\\s*(?:কি\\s*)?মেসেজ\\s*(?:আছে|এসেছে|শোনাও|শুনাও)?|" +
            "মেসেজগুলো\\s*শোনাও|নোটিফিকেশন\\s*শোনাও|" +
            "(?:কি|কী)\\s*(?:মেসেজ|লিখেছে|পাঠিয়েছে)|" +
            "messages?\\s+sunao|messages?\\s+padho|kya\\s+message\\s+aaya\\s+hai|naya\\s+message\\s+sunao)$",
            RegexOption.IGNORE_CASE
        )
        if (clean.matches(readNotifRegex)) {
            val appFilter = when {
                clean.contains("whatsapp") || clean.contains("হোয়াটসঅ্যাপ") -> "WhatsApp"
                clean.contains("telegram") || clean.contains("টেলিগ্রাম") -> "Telegram"
                clean.contains("messenger") || clean.contains("মেসেঞ্জার") -> "Messenger"
                clean.contains("sms") -> "SMS"
                else -> null
            }
            return ParsedCommandResult(JarvisCommand.ReadNotifications(unreadOnly = true, appFilter = appFilter), 0.98f, "NOTIFICATION_READ")
        }

        // 7d. Reply to Notification / Message
        val cleanInput = input
            .replace(Regex("(?i)^(hey jarvis|hi jarvis|hello jarvis|ok jarvis|jarvis|service)[,\\s]*"), "")
            .trim()

        // A. Bengali reply with target: "রহিমকে রিপ্লাই দাও আমি আসছি" / "রহিমকে মেসেজ পাঠাও ভালো আছি" / "রহিমকে উত্তর দাও ঠিক আছে"
        val bnReplyWithTargetRegex = Regex(
            "^(.+?)(?:[-–—]?\\s*কে)\\s+(?:হোয়াটসঅ্যাপে|মেসেঞ্জারে|টেলিগ্রামে|মেসেজে)?\\s*(?:মেসেজ|বার্তা|রিপ্লাই|উত্তর)?\\s*(?:দাও|পাঠাও|পাঠিয়ে\\s*দাও|পাঠিয়ে\\s*দিন|পাঠান|করো|কর|দিন|দিয়ে\\s*দাও|বলো|বল|সেন্ড\\s*করো|সেন্ড\\s*কর)\\s+(?:যে|বলে)?\\s*(.+)$",
            RegexOption.IGNORE_CASE
        )
        val bnReplyWithTargetMatch = bnReplyWithTargetRegex.find(cleanInput)
        if (bnReplyWithTargetMatch != null) {
            val target = bnReplyWithTargetMatch.groupValues[1].trim()
            val replyText = bnReplyWithTargetMatch.groupValues[2].trim()
            if (replyText.isNotBlank()) {
                return ParsedCommandResult(JarvisCommand.ReplyToNotification(target, replyText), 0.98f, "NOTIFICATION_REPLY")
            }
        }

        // B. Bengali reply direct (to latest): "মেসেজ পাঠাও আমি আসছি" / "রিপ্লাই দাও ভালো আছি" / "উত্তর দাও আসছি"
        val bnReplyDirectRegex = Regex(
            "^(?:(?:রিপ্লাই|উত্তর|মেসেজ|বার্তা)\\s*(?:দাও|পাঠাও|পাঠিয়ে\\s*দাও|পাঠিয়ে\\s*দিন|পাঠান|করো|কর|দিন|দিয়ে\\s*দাও|বলো|বল|সেন্ড\\s*(?:করো|কর))|(?:রিপ্লাই|উত্তর)\\s+(?:দাও|দিন|করো|কর)|(?:মেসেজ|বার্তা|রিপ্লাই|উত্তর)\\s+)\\s+(?:যে|বলে)?\\s*(.+)$",
            RegexOption.IGNORE_CASE
        )
        val bnReplyDirectMatch = bnReplyDirectRegex.find(cleanInput)
        if (bnReplyDirectMatch != null) {
            val replyText = bnReplyDirectMatch.groupValues[1].trim()
            if (replyText.isNotBlank()) {
                return ParsedCommandResult(JarvisCommand.ReplyToNotification(target = null, replyText = replyText), 0.98f, "NOTIFICATION_REPLY")
            }
        }

        // C. English/Hinglish reply with target: "reply to John: I'm on my way" / "Rahul ko reply do main theek hoon"
        val enReplyWithTargetRegex = Regex(
            "$prefix(?:reply\\s+to\\s+|send\\s+reply\\s+to\\s+)([a-zA-Z0-9\\s]+?)\\s*(?::|that|saying|with)?\\s+(.+)$",
            RegexOption.IGNORE_CASE
        )
        val hinglishReplyWithTargetRegex = Regex(
            "^([a-zA-Z0-9]+)\\s+ko\\s+reply\\s+(?:do|bhejo)\\s*(?:that|:)?\\s*(.+)$",
            RegexOption.IGNORE_CASE
        )
        val targetReplyMatch = enReplyWithTargetRegex.find(cleanInput) ?: hinglishReplyWithTargetRegex.find(cleanInput)
        if (targetReplyMatch != null) {
            val target = targetReplyMatch.groupValues[1].trim()
            val replyText = targetReplyMatch.groupValues[2].trim()
            val nonTargets = listOf("me", "him", "her", "them", "someone", "anyone", "that", "this")
            if (target.isNotBlank() && replyText.isNotBlank() && !nonTargets.contains(target.lowercase(Locale.ROOT))) {
                return ParsedCommandResult(JarvisCommand.ReplyToNotification(target, replyText), 0.98f, "NOTIFICATION_REPLY")
            }
        }

        // D. English/Hinglish reply direct (to latest): "reply I will call you later" / "reply: I will be there"
        val enReplyDirectRegex = Regex(
            "$prefix(?:reply|send\\s+reply|reply\\s+do|reply\\s+bhejo)\\s*(?::|that|saying|with)?\\s+(.+)$",
            RegexOption.IGNORE_CASE
        )
        val directReplyMatch = enReplyDirectRegex.find(cleanInput)
        if (directReplyMatch != null) {
            val replyText = directReplyMatch.groupValues[1].trim()
            if (replyText.isNotBlank() && !replyText.startsWith("to ", ignoreCase = true)) {
                return ParsedCommandResult(JarvisCommand.ReplyToNotification(target = null, replyText = replyText), 0.98f, "NOTIFICATION_REPLY")
            }
        }

        // 8. Calling & Messaging (Strict Intent Filtering)

        // 0. WhatsApp Delete Message ("delete for everyone" must be checked before the
        //    generic "delete message" pattern so intent isn't lost)
        val deleteEveryoneRegex = Regex(
            "${prefix}delete\\s+(?:the\\s+)?(?:last\\s+|my\\s+|that\\s+)?(?:whatsapp\\s+)?message" +
                "(?:\\s+(?:on|from|in)\\s+whatsapp)?\\s*(?:from|for)\\s+everyone" +
                "(?:\\s+(?:to|for|from)\\s+([a-zA-Z0-9\\s]+))?$",
            RegexOption.IGNORE_CASE
        )
        val deleteEveryoneMatch = deleteEveryoneRegex.find(clean)
        if (deleteEveryoneMatch != null) {
            val contact = deleteEveryoneMatch.groupValues.getOrNull(1)?.trim()?.takeIf { it.isNotBlank() }
            return ParsedCommandResult(JarvisCommand.WhatsAppDeleteMessage(contact, forEveryone = true), 0.96f, "WHATSAPP_DELETE_EVERYONE")
        }

        val deleteForMeRegex = Regex(
            "${prefix}delete\\s+(?:the\\s+)?(?:last\\s+|my\\s+|that\\s+)?(?:whatsapp\\s+)?message" +
                "(?:\\s+(?:on|from|in)\\s+whatsapp)?" +
                "(?:\\s+(?:to|for)\\s+([a-zA-Z0-9\\s]+))?$",
            RegexOption.IGNORE_CASE
        )
        val deleteForMeMatch = deleteForMeRegex.find(clean)
        if (deleteForMeMatch != null) {
            val contact = deleteForMeMatch.groupValues.getOrNull(1)?.trim()?.takeIf { it.isNotBlank() }
            return ParsedCommandResult(JarvisCommand.WhatsAppDeleteMessage(contact, forEveryone = false), 0.94f, "WHATSAPP_DELETE_FOR_ME")
        }

        // A. WhatsApp Video Call
        val waVideoRegex = Regex("$prefix(?:whatsapp\\s+video\\s+call\\s+(?:to\\s+)?|video\\s+call\\s+(?:to\\s+)?([a-zA-Z0-9\\s]+?)\\s+on\\s+whatsapp|video\\s+call\\s+(?:to\\s+)?)([a-zA-Z0-9\\s]+?)$", RegexOption.IGNORE_CASE)
        val waVideoHinglish = Regex("^([a-zA-Z0-9]+)\\s+ko\\s+(?:whatsapp\\s+)?video\\s+call\\s*(?:karo|lagao|kardo)$", RegexOption.IGNORE_CASE)
        val waVideoMatch = waVideoRegex.find(clean) ?: waVideoHinglish.find(clean)
        if (waVideoMatch != null && (clean.contains("video") || clean.contains("whatsapp"))) {
            val contact = (waVideoMatch.groupValues.getOrNull(2)?.takeIf { it.isNotBlank() } ?: waVideoMatch.groupValues[1])
                .replace(Regex("(?i)\\s+(on\\s+whatsapp|using\\s+whatsapp|karo|lagao|kardo)$"), "")
                .trim()
            if (contact.isNotBlank() && !listOf("me", "him", "her", "them", "someone", "anyone").contains(contact)) {
                return ParsedCommandResult(JarvisCommand.WhatsAppCall(contact, video = true), 0.96f, "WHATSAPP_VIDEO_CALL")
            }
        }

        // B. WhatsApp Voice Call
        val waVoiceRegex = Regex("$prefix(?:whatsapp\\s+call(?:\\s+to)?|make\\s+a\\s+whatsapp\\s+call\\s+to|call\\s+([a-zA-Z0-9\\s]+?)\\s+on\\s+whatsapp)\\s*([a-zA-Z0-9\\s]*)$", RegexOption.IGNORE_CASE)
        val waVoiceHinglish = Regex("^([a-zA-Z0-9]+)\\s+ko\\s+whatsapp\\s+call\\s*(?:karo|lagao|kardo)$", RegexOption.IGNORE_CASE)
        val waVoiceMatch = waVoiceRegex.find(clean) ?: waVoiceHinglish.find(clean)
        if (waVoiceMatch != null && clean.contains("whatsapp") && !clean.contains("message") && !clean.contains("msg")) {
            val c1 = waVoiceMatch.groupValues.getOrNull(2)?.trim() ?: ""
            val c2 = waVoiceMatch.groupValues.getOrNull(1)?.trim() ?: ""
            val rawContact = if (c1.isNotBlank()) c1 else c2
            val contact = rawContact.replace(Regex("(?i)\\s+(on\\s+whatsapp|using\\s+whatsapp|karo|lagao)$"), "").trim()
            if (contact.isNotBlank() && !listOf("me", "him", "her", "them", "someone").contains(contact)) {
                return ParsedCommandResult(JarvisCommand.WhatsAppCall(contact, video = false), 0.96f, "WHATSAPP_VOICE_CALL")
            }
        }

        // C. WhatsApp Messages (Anchored with clear recipient and message)
        val waComprehensiveRegex = Regex("$prefix(?:send\\s+(?:a\\s+)?(?:whatsapp\\s+)?message\\s+(?:to\\s+)?|send\\s+(?:a\\s+)?whatsapp\\s+(?:to\\s+)?|message\\s+(?:to\\s+)?|whatsapp\\s+(?:to\\s+)?)\\s*([a-zA-Z0-9]+)\\s+(?:that|saying|:)?\\s*(.+)$", RegexOption.IGNORE_CASE)
        val waComprehensiveHinglish = Regex("^([a-zA-Z0-9]+)\\s+ko\\s+(?:whatsapp\\s+)?(?:message|msg)?\\s*(?:bhejo|karo|bhej do)\\s*(?:saying|that|:)?\\s*(.+)$", RegexOption.IGNORE_CASE)
        val waSendMatch = waComprehensiveRegex.find(input) ?: waComprehensiveHinglish.find(input)
        if (waSendMatch != null) {
            val contact = waSendMatch.groupValues[1]
                .replace(Regex("(?i)\\s+(on\\s+whatsapp|via\\s+whatsapp|using\\s+whatsapp)$"), "")
                .trim()
            val message = waSendMatch.groupValues[2].trim()
            val nonContacts = listOf("me", "someone", "anyone", "him", "her", "that", "to", "the", "for")
            if (contact.isNotBlank() && message.isNotBlank() && !nonContacts.contains(contact.lowercase(Locale.ROOT))) {
                return ParsedCommandResult(JarvisCommand.WhatsAppMessage(contact, message), 0.96f, "WHATSAPP_MESSAGE")
            }
        }

        // D. Cellular Phone Call (SIM / Dialer)
        // Must start with call verb (e.g. "call mom", "dial 9876543210", "make a phone call to dad")
        val phoneCallRegex = Regex("$prefix(?:make\\s+(?:a\\s+)?(?:phone\\s+)?call\\s+to|phone\\s+call\\s+to|dial|call(?:\\s+to)?)\\s+([a-zA-Z0-9+\\s]+)$", RegexOption.IGNORE_CASE)
        val phoneCallHinglish = Regex("^([a-zA-Z0-9+\\s]+?)\\s+ko\\s+(?:phone\\s+|call\\s+)?(?:call\\s+karo|call\\s+lagao|phone\\s+karo|phone\\s+lagao)$", RegexOption.IGNORE_CASE)
        val phoneCallMatch = phoneCallRegex.find(clean) ?: phoneCallHinglish.find(clean)
        if (phoneCallMatch != null && !clean.contains("whatsapp") && !clean.contains("video")) {
            val target = phoneCallMatch.groupValues[1].trim()
                .replace(Regex("(?i)^(him|her|them|someone|anyone|later|back)$"), "")
                .trim()
            val nonTargetWords = listOf("it", "that", "this", "day", "off", "back", "later", "yesterday", "tomorrow", "jarvis")
            if (target.isNotBlank() && target.length >= 2 && !nonTargetWords.contains(target.lowercase(Locale.ROOT))) {
                return ParsedCommandResult(JarvisCommand.PhoneCall(target), 0.96f, "PHONE_CALL")
            }
        }

        // 9. YouTube Video Play & Search (Strict Intent Anchoring)
        // Compound command: "open youtube and play [song]" / "open youtube and search [query]"
        val openAndPlayMatch = Regex("$prefix(?:open\\s+youtube\\s+(?:and|&)?\\s*(?:play|search)\\s+)(.+)$", RegexOption.IGNORE_CASE).find(clean)
        if (openAndPlayMatch != null) {
            val query = openAndPlayMatch.groupValues[1].trim()
            if (query.isNotBlank()) {
                return ParsedCommandResult(JarvisCommand.PlayYouTube(query), 0.96f, "YOUTUBE_OPEN_AND_PLAY")
            }
        }

        // Explicit "play on youtube [query]" or "play in youtube [query]"
        val playOnYtMatch = Regex("$prefix(?:play\\s+(?:on|in|from)\\s+youtube\\s+)(.+)$", RegexOption.IGNORE_CASE).find(clean)
        if (playOnYtMatch != null) {
            val q = playOnYtMatch.groupValues[1]
                .replace(Regex("(?i)\\s+(song|video|gana)$"), "")
                .trim()
            if (q.isNotBlank()) {
                return ParsedCommandResult(JarvisCommand.PlayYouTube(q), 0.97f, "YOUTUBE_PLAY_ON")
            }
        }

        // Hinglish Suffix Play: "<query> (song|gana|video)? (play karo|chalao|laga do|chala do|play kardo|bajao)"
        val ytSuffixRegex = Regex("^(.+?)\\s+(?:song|gana|video|track)?\\s*(?:play\\s+karo|play\\s+kardo|chalao|laga\\s+do|chala\\s+do|bajao|baja\\s+do)$", RegexOption.IGNORE_CASE)
        val ytSuffixMatch = ytSuffixRegex.find(clean)
        if (ytSuffixMatch != null && !clean.startsWith("open ") && !clean.startsWith("launch ")) {
            var raw = ytSuffixMatch.groupValues[1].trim()
            raw = raw.replace(Regex("(?i)^(hey jarvis|jarvis|please|in|on|at|pe|par)\\s+"), "")
                .replace(Regex("(?i)^(youtube\\s+(?:pe|par|in|on)?)\\s*"), "")
                .replace(Regex("(?i)\\s+(ke\\s+gane|ka\\s+gana|song|video|gana)$"), "")
                .trim()
            if (raw.isNotBlank() && raw.length > 1 && !listOf("cricket", "match", "game", "football").contains(raw.lowercase(Locale.ROOT))) {
                return ParsedCommandResult(JarvisCommand.PlayYouTube(raw), 0.96f, "YOUTUBE_PLAY_HINGLISH_SUFFIX")
            }
        }

        // Favorite Song Shortcut ("play my favorite song", "mera favorite gana chalao")
        if (clean.matches(Regex("$prefix(?:play\\s+(?:my\\s+)?(?:favou?rite\\s+song|favou?rite|song)|(?:mera\\s+)?favou?rite\\s+(?:gana|song)\\s+(?:play\\s+karo|chalao|bajao|laga\\s+do))$")) ||
            clean == "play something i like" || clean == "play my song") {
            return ParsedCommandResult(JarvisCommand.PlayYouTube("my favorite song"), 0.98f, "YOUTUBE_PLAY_FAVORITE")
        }

        // Standard Play: "Play Believer", "Play Shape of You on YouTube", "youtube pe Believer chalao"
        val ytPlayRegex = Regex("$prefix(?:play|chalao|laga\\s+do|bajao)\\s+(?:a\\s+|the\\s+)?(?:song\\s+|video\\s+)?(.+)$", RegexOption.IGNORE_CASE)
        val ytPlayMatch = ytPlayRegex.find(clean)
        val isCasualSpeech = clean.contains("game") || clean.contains("match") || clean.contains("store") ||
                clean.contains("cricket") || clean.contains("football") || clean.contains("with") ||
                clean.contains("talking") || clean.contains("friend") || clean.contains("cousin") ||
                clean.startsWith("open ") || clean.startsWith("launch ")

        if (ytPlayMatch != null && !isCasualSpeech) {
            var rawQuery = ytPlayMatch.groupValues[1].trim()
                .replace(Regex("[.,!?:;\"'\\s]+$"), "")
            rawQuery = rawQuery
                .replace(Regex("(?i)^(in|on|at)\\s+youtube\\s+"), "")
                .replace(Regex("(?i)\\s+(on|in|pe|par|from|or|and)\\s+youtube$"), "")
                .replace(Regex("(?i)\\s+(song|video|gana|track|again)$"), "")
                .replace(Regex("[.,!?:;\"'\\s]+$"), "")
                .trim()
            if (rawQuery.isNotBlank() && rawQuery.length > 1 && rawQuery != "youtube" && rawQuery != "song" && rawQuery != "music") {
                return ParsedCommandResult(JarvisCommand.PlayYouTube(rawQuery), 0.95f, "YOUTUBE_PLAY")
            }
        }

        // YouTube Search: "search on youtube [query]" or "search [query] on youtube" or "search [query] video"
        val ytSearchPattern1 = Regex("$prefix(?:search\\s+on\\s+youtube|search\\s+in\\s+youtube|search\\s+youtube\\s+for|youtube\\s+pe\\s+search\\s+karo)\\s+(.+)$", RegexOption.IGNORE_CASE).find(clean)
        val ytSearchPattern2 = Regex("$prefix(?:search\\s+for|search)\\s+(.+?)\\s+(?:on|in)\\s+youtube$", RegexOption.IGNORE_CASE).find(clean)
        val ytSearchPattern3 = Regex("^(.+?)\\s+(?:youtube\\s+pe\\s+search\\s+karo|youtube\\s+search\\s+karo)$", RegexOption.IGNORE_CASE).find(clean)
        val ytSearchMatch = ytSearchPattern1 ?: ytSearchPattern2 ?: ytSearchPattern3
        if (ytSearchMatch != null) {
            val query = ytSearchMatch.groupValues[1].trim()
                .replace(Regex("(?i)\\s+(on\\s+youtube|in\\s+youtube|pe|par|search\\s+karo)$"), "")
                .trim()
            if (query.isNotBlank()) {
                return ParsedCommandResult(JarvisCommand.SearchYouTube(query), 0.96f, "YOUTUBE_SEARCH")
            }
        }

        // 10. Multi-Website and Web URL Navigation
        val cleanForDomain = clean
            .replace(Regex("\\s+dot\\s+"), ".")
            .replace(Regex("\\bdot\\s+(com|org|net|in|io|co|ai|edu|gov|app|dev|me)\\b"), ".$1")
            .replace("twenty first", "21st")
            .replace("twenty-first", "21st")

        val hasExplicitOpenVerb = cleanForDomain.startsWith("open ") ||
                cleanForDomain.startsWith("launch ") ||
                cleanForDomain.startsWith("go to ") ||
                cleanForDomain.startsWith("browse ") ||
                cleanForDomain.contains("website") ||
                cleanForDomain.contains("tab") ||
                cleanForDomain.contains("in chrome") ||
                cleanForDomain.contains("in browser")

        // Check for opening multiple websites: "open vercel.com and github.com", "open vercel, github and twitter"
        val multiUrls = DomainNormalizer.extractMultipleUrls(cleanForDomain)
        if (hasExplicitOpenVerb && multiUrls.size > 1) {
            val hasWebIntent = multiUrls.any { url ->
                cleanForDomain.contains(".com") || cleanForDomain.contains(".dev") ||
                cleanForDomain.contains(".org") || cleanForDomain.contains(".net") ||
                cleanForDomain.contains(".in") || cleanForDomain.contains(".io") ||
                cleanForDomain.contains("wersel") || cleanForDomain.contains("vercel") ||
                cleanForDomain.contains("github") || cleanForDomain.contains("chatgpt") ||
                cleanForDomain.contains("21st")
            }
            if (hasWebIntent) {
                return ParsedCommandResult(JarvisCommand.OpenWebUrls(multiUrls), 0.98f, "OPEN_MULTIPLE_URLS")
            }
        }

        // Single Domain / Web URL check (e.g. "open vercel.com", "open wersel.com", "open 21st.dev", "twenty first dot dev")
        val domainRegex = Regex(".*\\b([a-zA-Z0-9-]+\\.(?:com|org|net|in|io|co|ai|edu|gov|app|dev|me)(?:/[^\\s]*)?)\\b.*", RegexOption.IGNORE_CASE)
        val domainMatch = domainRegex.find(cleanForDomain)
        if (domainMatch != null && hasExplicitOpenVerb && !clean.contains("message") && !clean.contains("whatsapp")) {
            val rawDomain = domainMatch.groupValues[1].trim()
            val normalizedUrl = DomainNormalizer.normalizeToUrl(rawDomain)
            return ParsedCommandResult(JarvisCommand.OpenWebUrls(listOf(normalizedUrl)), 0.98f, "WEB_URL")
        }

        // Phonetic Domain / Spoken tech websites: "open wersel", "open varsel", "open vercel", "open 21st dev", "open website vercel", "open flipkart website"
        if (cleanForDomain.startsWith("open ") || cleanForDomain.startsWith("launch ") || cleanForDomain.startsWith("go to ") || cleanForDomain.startsWith("browse ")) {
            val target = cleanForDomain.replace(Regex("(?i)^(open|launch|go to|browse)\\s+(the\\s+)?"), "")
                .replace(Regex("(?i)^(the\\s+)?(website|site|web)\\s+"), "")
                .replace(Regex("(?i)\\s+(website|site|web|in browser|in chrome)$"), "")
                .trim()
            val isCommonNativeApp = setOf(
                "youtube", "yt", "facebook", "fb", "instagram", "insta", "whatsapp",
                "telegram", "twitter", "x", "maps", "drive", "gmail", "tiktok", "camera", "settings"
            ).contains(target.lowercase(Locale.ROOT))
            val isExplicitWeb = cleanForDomain.contains("website") || cleanForDomain.contains("site") ||
                    cleanForDomain.contains("in browser") || cleanForDomain.contains("in chrome") ||
                    (!isCommonNativeApp && DomainNormalizer.isKnownWebAlias(target))
            if (isExplicitWeb && target.isNotBlank()) {
                val normalizedUrl = DomainNormalizer.normalizeToUrl(target)
                return ParsedCommandResult(JarvisCommand.OpenWebUrls(listOf(normalizedUrl)), 0.97f, "WEB_KNOWN_ALIAS")
            }
        }

        // Web Search (Google in browser) - Must explicitly have search or google intent
        val searchWebRegex = Regex("$prefix(?:search\\s+on\\s+google|search\\s+the\\s+web\\s+for|search\\s+google\\s+for|search\\s+for|search|google)\\s+(.+?)(?:\\s+(?:on\\s+google|on\\s+the\\s+web|online|in\\s+browser))?$", RegexOption.IGNORE_CASE)
        val searchHinglish = Regex("^(.+?)\\s+(?:search\\s+karo|search\\s+kardo|google\\s+karo|google\\s+pe\\s+search\\s+karo)$", RegexOption.IGNORE_CASE)
        val searchWebMatch = searchWebRegex.find(clean) ?: searchHinglish.find(clean)
        if (searchWebMatch != null && !clean.contains("youtube")) {
            val query = searchWebMatch.groupValues[1]
                .replace(Regex("(?i)\\s*(on google|on the web|on the internet|online|on browser|pe search karo|search karo|please)$"), "")
                .trim()
            // Ignore casual speech like "search me", "search here"
            if (query.isNotBlank() && query.length > 1 && !listOf("me", "here", "it", "this", "that").contains(query.lowercase(Locale.ROOT))) {
                return ParsedCommandResult(JarvisCommand.SearchWeb(query), 0.95f, "WEB_SEARCH")
            }
        }

        // 10b. Go To Background / Standby
        if (clean.matches(Regex("$prefix(?:go\\s+to\\s+background|go\\s+background|go\\s+in\\s+background|go\\s+in\\s+the\\s+background|minimize|go\\s+to\\s+home\\s+screen|go\\s+home|background\\s+me\\s+jao|background\\s+mein\\s+jao|background\\s+ki\\s+vellu|background\\s+po|background\\s+ch\\s+jao|background\\s+la\\s+ja|background\\s+e\\s+jao|send\\s+to\\s+background|go\\s+to\\s+sleep|sleep\\s+jarvis|enter\\s+standby|standby\\s+mode|so\\s+jao|paduko|sleep)$", RegexOption.IGNORE_CASE))) {
            return ParsedCommandResult(JarvisCommand.GoToBackground, 1.0f, "GO_TO_BACKGROUND")
        }

        // 11. Open Apps (Supports English and Bengali prefix & suffix forms)
        val openVerbPrefix = "(?:open|launch|খোল(?:ো|ুন)?|ওপেন\\s*(?:করো|কর|করুন)?|অপেন\\s*(?:করো|কর|করুন)?|চালু\\s*(?:করো|কর|করুন)?)"
        val openVerbSuffix = "(?:খোল(?:ো|ুন)?|ওপেন\\s*(?:করো|কর|করুন)?|অপেন\\s*(?:করো|কর|করুন)?|চালু\\s*(?:করো|কর|করুন)?)"
        val appNoise = "(?:\\s+(?:অ্যাপটি|অ্যাপস|অ্যাপ|এপস|এপ|এপটি|the|app|application))?"

        val openAppRegex = Regex(
            "$prefix(?:" +
                "$openVerbPrefix\\s+(?:(?:the|the\\s+app)\\s+)?(?:(?:অ্যাপটি|অ্যাপ)\\s+)?([\\p{L}\\p{M}0-9\\s]+)|" +
                "([\\p{L}\\p{M}0-9\\s]+?)$appNoise\\s*$openVerbSuffix" +
            ")$",
            RegexOption.IGNORE_CASE
        )
        val openMatch = openAppRegex.find(clean)
        if (openMatch != null) {
            var app = (openMatch.groupValues[1].takeIf { it.isNotBlank() } ?: openMatch.groupValues[2]).trim()
            app = app.replace(Regex("(?i)(?:\\s+(?:অ্যাপটি|অ্যাপস|অ্যাপ|এপস|এপ|এপটি|app|application|please|for me|now))$"), "").trim()
            val nonAppWords = listOf("door", "window", "gate", "bottle", "box", "bag", "something", "anything", "background", "tab", "website", "site", "দরজা", "জানালা", "বক্স")
            val isCommonNativeApp = setOf(
                "youtube", "yt", "facebook", "fb", "instagram", "insta", "whatsapp",
                "telegram", "twitter", "x", "maps", "drive", "gmail", "tiktok", "camera", "settings"
            ).contains(app.lowercase(Locale.ROOT))
            val isWebDomain = !isCommonNativeApp && (app.contains(".com") || app.contains(".dev") || app.contains(".org") ||
                    app.contains(".net") || app.contains(".io") || DomainNormalizer.isKnownWebAlias(app))
            if (app.isNotBlank() && !nonAppWords.contains(app.lowercase(Locale.ROOT)) && !isWebDomain) {
                return ParsedCommandResult(JarvisCommand.OpenApp(app), 0.95f, "OPEN_APP")
            }
        }

        return ParsedCommandResult(null, 0.0f)
    }

    private fun parseNumericLevel(token: String): Int? {
        val clean = token.lowercase(Locale.ROOT).trim()
        clean.toIntOrNull()?.let { return it.coerceIn(0, 100) }
        return when (clean) {
            "zero", "mute", "min", "minimum", "lowest", "silence", "nil", "off" -> 0
            "ten" -> 10
            "twenty" -> 20
            "twenty five", "quarter" -> 25
            "thirty" -> 30
            "forty" -> 40
            "fifty", "half" -> 50
            "sixty" -> 60
            "seventy" -> 70
            "seventy five" -> 75
            "eighty" -> 80
            "ninety" -> 90
            "hundred", "full", "max", "maximum", "highest" -> 100
            else -> null
        }
    }

    fun parseBengaliOrAsciiInt(str: String): Int? {
        val bnDigits = "০১২৩৪৫৬৭৮৯"
        val converted = str.map { ch ->
            val idx = bnDigits.indexOf(ch)
            if (idx != -1) ('0' + idx) else ch
        }.joinToString("")
        return converted.trim().toIntOrNull()
    }
}
