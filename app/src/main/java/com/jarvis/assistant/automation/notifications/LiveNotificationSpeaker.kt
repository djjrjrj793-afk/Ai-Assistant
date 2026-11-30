package com.jarvis.assistant.automation.notifications

import com.jarvis.assistant.JarvisApp
import com.jarvis.assistant.background.JarvisConversationService

object LiveNotificationSpeaker {

    @Volatile
    var isEnabled: Boolean = true

    private var lastAnnouncedKey: String = ""
    private var lastAnnouncedTimeMs: Long = 0L

    fun toggleLiveSpeaker(enabled: Boolean, isBengali: Boolean): String {
        isEnabled = enabled
        return if (isBengali) {
            if (enabled) "লাইভ মেসেজ স্বয়ংক্রিয়ভাবে পড়ে শোনানো চালু করা হয়েছে।"
            else "লাইভ মেসেজ পড়ে শোনানো বন্ধ করা হয়েছে।"
        } else {
            if (enabled) "Live incoming message announcer enabled."
            else "Live incoming message announcer disabled."
        }
    }

    fun formatAnnouncement(
        appName: String,
        sender: String,
        text: String,
        isBengali: Boolean
    ): String {
        return if (isBengali) {
            "$appName-এ $sender-এর মেসেজ: $text"
        } else {
            "New message on $appName from $sender: $text"
        }
    }

    fun onNewMessage(appName: String, sender: String, text: String, isBengali: Boolean) {
        if (!isEnabled) return
        val isAppAllowed = try {
            JarvisApp.instance.preferences.isAppAnnouncementEnabled(appName)
        } catch (_: Exception) { true }
        if (!isAppAllowed) return

        val now = System.currentTimeMillis()
        val key = "${appName.trim().lowercase()}_${sender.trim().lowercase()}_${text.trim().lowercase()}"
        synchronized(this) {
            if (key == lastAnnouncedKey && (now - lastAnnouncedTimeMs < 15000L)) {
                return // Suppress duplicate announcement within 15 seconds
            }
            lastAnnouncedKey = key
            lastAnnouncedTimeMs = now
        }

        val announcement = formatAnnouncement(appName, sender, text, isBengali)
        JarvisConversationService.speakAnnouncement(announcement)
    }

    fun resetDuplicateFilter() {
        synchronized(this) {
            lastAnnouncedKey = ""
            lastAnnouncedTimeMs = 0L
        }
    }
}
