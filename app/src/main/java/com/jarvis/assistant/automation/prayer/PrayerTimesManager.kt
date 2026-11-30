package com.jarvis.assistant.automation.prayer

import java.util.Calendar
import java.util.Locale
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.tan

object PrayerTimesManager {

    data class PrayerSchedule(
        val fajrMin: Int,
        val sunriseMin: Int,
        val dhuhrMin: Int,
        val asrMin: Int,
        val maghribMin: Int,
        val ishaMin: Int
    )

    fun calculatePrayerTimes(calendar: Calendar = Calendar.getInstance()): PrayerSchedule {
        val dayOfYear = calendar.get(Calendar.DAY_OF_YEAR)
        val lat = 23.8103 // Dhaka latitude
        val lon = 90.4125 // Dhaka longitude
        val timezone = 6.0 // GMT+6

        // Solar calculations
        val b = 2.0 * Math.PI * (dayOfYear - 81) / 365.0
        val eot = 9.87 * sin(2.0 * b) - 7.53 * cos(b) - 1.5 * sin(b) // equation of time in minutes
        val declination = Math.toRadians(23.45 * sin(Math.toRadians((360.0 / 365.0) * (dayOfYear - 81))))

        val latRad = Math.toRadians(lat)
        val timeCorrection = 4.0 * (lon - (timezone * 15.0)) + eot // minutes offset from noon
        val solarNoonMin = (12.0 * 60.0 - timeCorrection).toInt()

        fun hourAngle(angleDeg: Double): Double {
            val angleRad = Math.toRadians(angleDeg)
            val cosH = (sin(angleRad) - sin(latRad) * sin(declination)) / (cos(latRad) * cos(declination))
            val clamped = cosH.coerceIn(-1.0, 1.0)
            return Math.toDegrees(acos(clamped)) * 4.0 // in minutes
        }

        // Sunrise & Sunset: sun center at -0.833 deg
        val halfDayMin = hourAngle(-0.833)
        val sunriseMin = (solarNoonMin - halfDayMin).toInt()
        val maghribMin = (solarNoonMin + halfDayMin).toInt()

        // Fajr & Isha: sun at -18 deg
        val fajrAngleMin = hourAngle(-18.0)
        val fajrMin = (solarNoonMin - fajrAngleMin).toInt()
        val ishaMin = (solarNoonMin + fajrAngleMin).toInt()

        // Asr (Hanafi shadow = 2 + tan(abs(lat - dec)))
        val asrAltRad = atan(1.0 / (2.0 + tan(abs(latRad - declination))))
        val cosAsrH = (sin(asrAltRad) - sin(latRad) * sin(declination)) / (cos(latRad) * cos(declination))
        val asrAngleMin = Math.toDegrees(acos(cosAsrH.coerceIn(-1.0, 1.0))) * 4.0
        val asrMin = (solarNoonMin + asrAngleMin).toInt()

        return PrayerSchedule(
            fajrMin = fajrMin,
            sunriseMin = sunriseMin,
            dhuhrMin = solarNoonMin + 2, // 2 mins after solar noon
            asrMin = asrMin,
            maghribMin = maghribMin,
            ishaMin = ishaMin
        )
    }

    fun getPrayerReport(isBengali: Boolean): String {
        val now = Calendar.getInstance()
        val currentMin = now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE)
        val schedule = calculatePrayerTimes(now)

        fun to12h(min: Int): String {
            val h24 = (min / 60) % 24
            val m = min % 60
            val h12 = if (h24 == 0) 12 else if (h24 > 12) h24 - 12 else h24
            val mStr = if (m < 10) "0$m" else "$m"
            if (!isBengali) {
                val ampm = if (h24 >= 12) "PM" else "AM"
                return "$h12:$mStr $ampm"
            }
            val bnDigits = "০১২৩৪৫৬৭৮৯"
            fun bn(s: String) = s.map { if (it in '0'..'9') bnDigits[it - '0'] else it }.joinToString("")
            return "${bn(h12.toString())}:${bn(mStr)}"
        }

        fun diffStr(mins: Int): String {
            val h = mins / 60
            val m = mins % 60
            val bnDigits = "০১২৩৪৫৬৭৮৯"
            fun bn(n: Int) = n.toString().map { if (it in '0'..'9') bnDigits[it - '0'] else it }.joinToString("")
            return if (isBengali) {
                if (h > 0) "${bn(h)} ঘণ্টা ${bn(m)} মিনিট" else "${bn(m)} মিনিট"
            } else {
                if (h > 0) "$h hr $m min" else "$m mins"
            }
        }

        // Determine current and next waqt
        val currentWaqt: String
        val nextWaqt: String
        val nextTimeStr: String
        val remainingMin: Int

        when {
            currentMin < schedule.fajrMin -> {
                currentWaqt = if (isBengali) "তাহাজ্জুদ" else "Tahajjud"
                nextWaqt = if (isBengali) "ফজর" else "Fajr"
                nextTimeStr = to12h(schedule.fajrMin)
                remainingMin = schedule.fajrMin - currentMin
            }
            currentMin in schedule.fajrMin until schedule.sunriseMin -> {
                currentWaqt = if (isBengali) "ফজর" else "Fajr"
                nextWaqt = if (isBengali) "সূর্যোদয়" else "Sunrise"
                nextTimeStr = to12h(schedule.sunriseMin)
                remainingMin = schedule.sunriseMin - currentMin
            }
            currentMin in schedule.sunriseMin until schedule.dhuhrMin -> {
                currentWaqt = if (isBengali) "ইশরাক/চাশত" else "Duha/Ishraq"
                nextWaqt = if (isBengali) "যোহর" else "Dhuhr"
                nextTimeStr = to12h(schedule.dhuhrMin)
                remainingMin = schedule.dhuhrMin - currentMin
            }
            currentMin in schedule.dhuhrMin until schedule.asrMin -> {
                currentWaqt = if (isBengali) "যোহর" else "Dhuhr"
                nextWaqt = if (isBengali) "আসর" else "Asr"
                nextTimeStr = to12h(schedule.asrMin)
                remainingMin = schedule.asrMin - currentMin
            }
            currentMin in schedule.asrMin until schedule.maghribMin -> {
                currentWaqt = if (isBengali) "আসর" else "Asr"
                nextWaqt = if (isBengali) "মাগরিব" else "Maghrib"
                nextTimeStr = to12h(schedule.maghribMin)
                remainingMin = schedule.maghribMin - currentMin
            }
            currentMin in schedule.maghribMin until schedule.ishaMin -> {
                currentWaqt = if (isBengali) "মাগরিব" else "Maghrib"
                nextWaqt = if (isBengali) "এশা" else "Isha"
                nextTimeStr = to12h(schedule.ishaMin)
                remainingMin = schedule.ishaMin - currentMin
            }
            else -> {
                currentWaqt = if (isBengali) "এশা" else "Isha"
                nextWaqt = if (isBengali) "ফজর" else "Fajr"
                nextTimeStr = to12h(schedule.fajrMin)
                remainingMin = (24 * 60 - currentMin) + schedule.fajrMin
            }
        }

        return if (isBengali) {
            "বর্তমানে $currentWaqt-এর ওয়াক্ত চলছে। পরবর্তী $nextWaqt-এর ওয়াক্ত শুরু হবে $nextTimeStr মিনিটে (আর ${diffStr(remainingMin)} বাকি)। আজকের সময়সূচি: ফজর ${to12h(schedule.fajrMin)}, যোহর ${to12h(schedule.dhuhrMin)}, আসর ${to12h(schedule.asrMin)}, মাগরিব ${to12h(schedule.maghribMin)}, এশা ${to12h(schedule.ishaMin)}।"
        } else {
            "Current waqt is $currentWaqt. Next prayer $nextWaqt begins at $nextTimeStr (${diffStr(remainingMin)} remaining). Today: Fajr ${to12h(schedule.fajrMin)}, Dhuhr ${to12h(schedule.dhuhrMin)}, Asr ${to12h(schedule.asrMin)}, Maghrib ${to12h(schedule.maghribMin)}, Isha ${to12h(schedule.ishaMin)}."
        }
    }
}
