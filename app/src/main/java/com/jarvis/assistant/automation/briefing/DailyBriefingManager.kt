package com.jarvis.assistant.automation.briefing

import android.content.Context
import com.jarvis.assistant.automation.battery.BatteryMonitor
import com.jarvis.assistant.automation.notifications.NotificationMessageStore
import java.util.Calendar

object DailyBriefingManager {

    fun generateBriefing(context: Context): String {
        val calendar = Calendar.getInstance()
        val hour = calendar.get(Calendar.HOUR_OF_DAY)
        val greeting = when (hour) {
            in 5..11 -> "শুভ সকাল নূরনবী।"
            in 12..15 -> "শুভ দুপুর নূরনবী।"
            in 16..18 -> "শুভ বিকেল নূরনবী।"
            in 19..22 -> "শুভ সন্ধ্যা নূরনবী।"
            else -> "শুভ রাত্রি নূরনবী।"
        }

        val dayNames = arrayOf("রবিবার", "সোমবার", "মঙ্গলবার", "বুধবার", "বৃহস্পতিবার", "শুক্রবার", "শনিবার")
        val dayOfWeek = dayNames[calendar.get(Calendar.DAY_OF_WEEK) - 1]

        val monthNames = arrayOf(
            "জানুয়ারি", "ফেব্রুয়ারি", "মার্চ", "এপ্রিল", "মে", "জুন",
            "জুলাই", "আগস্ট", "সেপ্টেম্বর", "অক্টোবর", "নভেম্বর", "ডিসেম্বর"
        )
        val month = monthNames[calendar.get(Calendar.MONTH)]
        val date = toBengaliDigits(calendar.get(Calendar.DAY_OF_MONTH))
        val year = toBengaliDigits(calendar.get(Calendar.YEAR))

        val minute = toBengaliDigits(calendar.get(Calendar.MINUTE))
        val rawHour12 = calendar.get(Calendar.HOUR).let { if (it == 0) 12 else it }
        val hour12Bn = toBengaliDigits(rawHour12)
        val amPm = if (calendar.get(Calendar.AM_PM) == Calendar.AM) {
            "সকাল"
        } else if (hour in 12..15) {
            "দুপুর"
        } else if (hour in 16..18) {
            "বিকেল"
        } else {
            "রাত"
        }

        val batteryLevel = BatteryMonitor.currentLevel
        val isCharging = BatteryMonitor.isCharging
        val batteryStr = if (batteryLevel >= 0) {
            if (isCharging) {
                "ফোনে ব্যাটারি চার্জ ${toBengaliDigits(batteryLevel)}% এবং চার্জিং হচ্ছে"
            } else {
                "ফোনে ব্যাটারি চার্জ ${toBengaliDigits(batteryLevel)}%"
            }
        } else {
            "ফোনে ব্যাটারি স্বাভাবিক আছে"
        }

        val unreadCount = NotificationMessageStore.getAllRecentMessages().size
        val notifStr = if (unreadCount > 0) {
            "${toBengaliDigits(unreadCount)}টি না-পড়া মেসেজ রয়েছে"
        } else {
            "কোনো না-পড়া মেসেজ নেই"
        }

        return "$greeting আজ $dayOfWeek, $date $month $year। সময় $amPm ${hour12Bn}টা বেজে $minute মিনিট। বর্তমানে $batteryStr এবং $notifStr। আজকের দিনটি আপনার শুভ হোক।"
    }

    private fun toBengaliDigits(num: Int): String {
        val bnDigits = charArrayOf('০', '১', '২', '৩', '৪', '৫', '৬', '৭', '৮', '৯')
        return num.toString().map { if (it in '0'..'9') bnDigits[it - '0'] else it }.joinToString("")
    }
}
