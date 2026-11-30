package com.jarvis.assistant.automation.alarm

import android.content.Context
import android.content.Intent
import android.provider.AlarmClock
import java.util.Locale

object VoiceCountdownTimer {

    fun startTimer(context: Context, rawExpression: String, isBengali: Boolean): String {
        val bnDigits = "০১২৩৪৫৬৭৮৯"
        val converted = rawExpression.map { ch ->
            val idx = bnDigits.indexOf(ch)
            if (idx != -1) ('0' + idx) else ch
        }.joinToString("").lowercase(Locale.ROOT)

        val numRegex = Regex("([0-9]+)")
        val match = numRegex.find(converted)
        val value = match?.groupValues?.get(1)?.toIntOrNull() ?: 5

        val totalSeconds = if (converted.contains("সেকেন্ড") || converted.contains("sec")) {
            value
        } else if (converted.contains("ঘণ্টা") || converted.contains("ঘন্টা") || converted.contains("hour")) {
            value * 3600
        } else {
            value * 60 // default to minutes
        }

        return try {
            val intent = Intent(AlarmClock.ACTION_SET_TIMER).apply {
                putExtra(AlarmClock.EXTRA_LENGTH, totalSeconds)
                putExtra(AlarmClock.EXTRA_MESSAGE, "JARVIS Timer")
                putExtra(AlarmClock.EXTRA_SKIP_UI, true)
                flags = Intent.FLAG_ACTIVITY_NEW_TASK
            }
            context.startActivity(intent)

            fun bn(n: Int) = n.toString().map { if (it in '0'..'9') bnDigits[it - '0'] else it }.joinToString("")

            if (isBengali) {
                if (totalSeconds < 60) {
                    "${bn(totalSeconds)} সেকেন্ডের টাইমার চালু করা হয়েছে।"
                } else if (totalSeconds % 3600 == 0) {
                    "${bn(totalSeconds / 3600)} ঘণ্টার টাইমার চালু করা হয়েছে।"
                } else {
                    "${bn(totalSeconds / 60)} মিনিটের টাইমার চালু করা হয়েছে।"
                }
            } else {
                if (totalSeconds < 60) {
                    "Timer set for $totalSeconds seconds."
                } else {
                    "Timer set for ${totalSeconds / 60} minute(s)."
                }
            }
        } catch (e: Exception) {
            if (isBengali) "ক্লক অ্যাপে টাইমার শুরু করা সম্ভব হয়নি।" else "Failed to start countdown timer."
        }
    }
}
