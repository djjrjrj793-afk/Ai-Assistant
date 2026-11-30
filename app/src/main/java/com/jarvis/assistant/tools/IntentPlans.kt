package com.jarvis.assistant.tools

import java.net.URLEncoder

/**
 * Pure, unit-testable validation/URI building for tools that hand off to other Android apps through
 * supported intents. Everything here treats its input (model output, web text) as untrusted.
 */
object SettingsScreens {
    /** Allowlisted system Settings screens -> platform intent action strings (android.provider.Settings.ACTION_*). */
    val actions: Map<String, String> = linkedMapOf(
        "wifi" to "android.settings.WIFI_SETTINGS",
        "bluetooth" to "android.settings.BLUETOOTH_SETTINGS",
        "display" to "android.settings.DISPLAY_SETTINGS",
        "sound" to "android.settings.SOUND_SETTINGS",
        "battery" to "android.settings.BATTERY_SAVER_SETTINGS",
        "apps" to "android.settings.APPLICATION_SETTINGS",
        "location" to "android.settings.LOCATION_SOURCE_SETTINGS",
        "airplane" to "android.settings.AIRPLANE_MODE_SETTINGS",
        "date" to "android.settings.DATE_SETTINGS",
        "language" to "android.settings.LOCALE_SETTINGS",
        "accessibility" to "android.settings.ACCESSIBILITY_SETTINGS",
        "nfc" to "android.settings.NFC_SETTINGS",
        "settings" to "android.settings.SETTINGS"
    )
}

object PhoneNumbers {
    /**
     * Returns a dial-safe number (optional leading +, 3-15 digits) or null. Rejects '*' and '#', which
     * can form USSD/MMI codes, and anything else that is not a plain phone number.
     */
    fun normalize(raw: String): String? {
        val stripped = raw.trim().replace(Regex("[\\s().-]"), "")
        val plus = stripped.startsWith("+")
        val digits = if (plus) stripped.drop(1) else stripped
        if (digits.length !in 3..15 || !digits.all { it in '0'..'9' }) return null
        return (if (plus) "+" else "") + digits
    }
}

object MapsPlan {
    const val MAX_QUERY = 200
    fun geoUri(query: String): String? {
        val q = query.trim()
        if (q.isEmpty() || q.length > MAX_QUERY || q.any { it.code < 0x20 }) return null
        return "geo:0,0?q=" + URLEncoder.encode(q, "UTF-8").replace("+", "%20")
    }
}

object SmsPlan {
    const val MAX_MESSAGE = 1000
    fun smsUri(number: String): String? = PhoneNumbers.normalize(number)?.let { "smsto:$it" }
    fun validMessage(message: String): Boolean = message.isNotBlank() && message.length <= MAX_MESSAGE
}

object WhatsAppPlan {
    const val MAX_TEXT = 1500

    /** Official click-to-chat link (https://wa.me/<number>?text=...), or null for a bad number/text. */
    fun chatLink(number: String, text: String): String? {
        val digits = number.trim().removePrefix("+").replace(Regex("[\\s().-]"), "")
        if (digits.length !in 6..15 || !digits.all { it in '0'..'9' }) return null
        if (text.isBlank() || text.length > MAX_TEXT) return null
        return "https://wa.me/$digits?text=" + URLEncoder.encode(text, "UTF-8").replace("+", "%20")
    }

    fun validText(text: String) = text.isNotBlank() && text.length <= MAX_TEXT
}
