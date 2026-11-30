package com.jarvis.assistant.automation.alarm

import android.content.Context
import android.content.Intent
import android.provider.AlarmClock
import java.util.Locale

object SystemAlarmManager {

    fun setClockAlarm(context: Context, rawExpression: String, isBengali: Boolean): String {
        val bnDigits = "০১২৩৪৫৬৭৮৯"
        val converted = rawExpression.map { ch ->
            val idx = bnDigits.indexOf(ch)
            if (idx != -1) ('0' + idx) else ch
        }.joinToString("").lowercase(Locale.ROOT)

        var hour = 7
        var minute = 0
        var isPm = false

        if (converted.contains("রাত") || converted.contains("সন্ধ্যা") || converted.contains("বিকাল") || converted.contains("pm")) {
            isPm = true
        }

        // Try matching "H:M" or "H টা M" or just "H টা"
        val timeRegex = Regex("(\\d{1,2})\\s*(?::|\\.|টা)?\\s*(\\d{1,2})?")
        val match = timeRegex.find(converted)
        if (match != null) {
            val h = match.groupValues[1].toIntOrNull() ?: 7
            val m = match.groupValues[2].takeIf { it.isNotBlank() }?.toIntOrNull() ?: 0
            hour = h
            minute = m
        }

        // 12-hour to 24-hour conversion
        if (isPm && hour < 12) {
            hour += 12
        } else if (!isPm && (converted.contains("সকাল") || converted.contains("ভোর") || converted.contains("am")) && hour == 12) {
            hour = 0
        }

        return try {
            val intent = Intent(AlarmClock.ACTION_SET_ALARM).apply {
                putExtra(AlarmClock.EXTRA_HOUR, hour)
                putExtra(AlarmClock.EXTRA_MINUTES, minute)
                putExtra(AlarmClock.EXTRA_SKIP_UI, true)
                putExtra(AlarmClock.EXTRA_MESSAGE, "JARVIS Alarm")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)

            fun bn(n: Int): String {
                val s = if (n < 10) "0$n" else "$n"
                return s.map { if (it in '0'..'9') bnDigits[it - '0'] else it }.joinToString("")
            }

            val displayHour = if (hour == 0) 12 else if (hour > 12) hour - 12 else hour
            val periodBn = if (hour in 4..11) "সকাল" else if (hour in 12..15) "দুপুর" else if (hour in 16..17) "বিকাল" else if (hour in 18..19) "সন্ধ্যা" else "রাত"
            val periodEn = if (hour >= 12) "PM" else "AM"

            if (isBengali) {
                "$periodBn ${bn(displayHour)}টা ${bn(minute)} মিনিটে অ্যালার্ম সেট করা হয়েছে।"
            } else {
                String.format(Locale.US, "Alarm set for %d:%02d %s.", displayHour, minute, periodEn)
            }
        } catch (e: Exception) {
            if (isBengali) "ক্লক অ্যাপে অ্যালার্ম সেট করা যায়নি।" else "Failed to set system alarm."
        }
    }
}
