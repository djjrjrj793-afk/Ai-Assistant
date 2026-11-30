package com.jarvis.assistant.automation.hardware

import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings

object DisplayHardwareController {

    fun setAutoRotate(context: Context, enabled: Boolean, isBengali: Boolean): String {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.System.canWrite(context)) {
                val intent = Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK
                }
                context.startActivity(intent)
                return if (isBengali) {
                    "অটো-রোটেশন পরিবর্তনের জন্য সিস্টেম সেটিংস মডিফাই পারমিশন দিন।"
                } else {
                    "Please grant permission to modify system settings for auto-rotate."
                }
            }

            Settings.System.putInt(
                context.contentResolver,
                Settings.System.ACCELEROMETER_ROTATION,
                if (enabled) 1 else 0
            )

            if (isBengali) {
                if (enabled) "অটো-রোটেশন চালু করা হয়েছে।" else "অটো-রোটেশন বন্ধ করা হয়েছে।"
            } else {
                if (enabled) "Auto-rotate turned on." else "Auto-rotate turned off."
            }
        } catch (e: Exception) {
            val intent = Intent(Settings.ACTION_DISPLAY_SETTINGS).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK
            }
            try { context.startActivity(intent) } catch (_: Exception) {}
            if (isBengali) "ডিসপ্লে সেটিংস ওপেন করা হয়েছে।" else "Opened display settings."
        }
    }

    fun setScreenTimeout(context: Context, seconds: Int, isBengali: Boolean): String {
        val timeoutMs = (if (seconds > 0) seconds else 30) * 1000

        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.System.canWrite(context)) {
                val intent = Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK
                }
                context.startActivity(intent)
                return if (isBengali) {
                    "স্ক্রিন টাইমআউট পরিবর্তনের জন্য সিস্টেম পারমিশন দিন।"
                } else {
                    "Please grant write settings permission to change screen timeout."
                }
            }

            Settings.System.putInt(
                context.contentResolver,
                Settings.System.SCREEN_OFF_TIMEOUT,
                timeoutMs
            )

            val bnDigits = "০১২৩৪৫৬৭৮৯"
            fun bn(n: Int) = n.toString().map { if (it in '0'..'9') bnDigits[it - '0'] else it }.joinToString("")

            if (isBengali) {
                if (seconds >= 60) {
                    "${bn(seconds / 60)} মিনিটের জন্য স্ক্রিন টাইমআউট সেট করা হয়েছে।"
                } else {
                    "${bn(seconds)} সেকেন্ডের জন্য স্ক্রিন টাইমআউট সেট করা হয়েছে।"
                }
            } else {
                if (seconds >= 60) {
                    "Screen timeout set to ${seconds / 60} minute(s)."
                } else {
                    "Screen timeout set to $seconds seconds."
                }
            }
        } catch (e: Exception) {
            val intent = Intent(Settings.ACTION_DISPLAY_SETTINGS).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK
            }
            try { context.startActivity(intent) } catch (_: Exception) {}
            if (isBengali) "ডিসপ্লে সেটিংস খোলা হয়েছে।" else "Opened display settings."
        }
    }

    fun openBatterySaver(context: Context, isBengali: Boolean): String {
        return try {
            val intent = Intent(Settings.ACTION_BATTERY_SAVER_SETTINGS).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK
            }
            context.startActivity(intent)
            if (isBengali) "ব্যাটারি সেভার সেটিংস খোলা হয়েছে।" else "Opened battery saver settings."
        } catch (e: Exception) {
            val fallback = Intent(Intent.ACTION_POWER_USAGE_SUMMARY).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK
            }
            try { context.startActivity(fallback) } catch (_: Exception) {}
            if (isBengali) "পাওয়ার সেটিংস খোলা হয়েছে।" else "Opened power settings."
        }
    }

    fun openAirplaneMode(context: Context, isBengali: Boolean): String {
        return try {
            val intent = Intent(Settings.ACTION_AIRPLANE_MODE_SETTINGS).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK
            }
            context.startActivity(intent)
            if (isBengali) "অ্যারোপ্লেন / ফ্লাইট মোড সেটিংস খোলা হয়েছে।" else "Opened airplane mode settings."
        } catch (e: Exception) {
            if (isBengali) "ফ্লাইট মোড সেটিংস ওপেন করা যায়নি।" else "Failed to open airplane mode settings."
        }
    }
}
