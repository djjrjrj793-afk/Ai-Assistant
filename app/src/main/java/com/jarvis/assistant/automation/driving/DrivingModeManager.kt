package com.jarvis.assistant.automation.driving

import android.content.Context
import android.media.AudioManager
import android.telephony.SmsManager
import android.util.Log
import com.jarvis.assistant.automation.call.CallAssistantManager

object DrivingModeManager {
    private const val TAG = "DrivingModeManager"

    @Volatile
    var isDrivingMode: Boolean = false
        private set

    fun enable(context: Context): String {
        isDrivingMode = true
        try {
            val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            if (audioManager != null) {
                val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, maxVol, 0)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed setting driving audio: ${e.message}")
        }
        return "ড্রাইভিং মোড চালু করা হয়েছে। নিরাপদে ড্রাইভ করুন। কল এবং মেসেজ স্বয়ংক্রিয়ভাবে হ্যান্ডস-ফ্রি লাউডস্পিকারে বলে দেওয়া হবে।"
    }

    fun disable(): String {
        isDrivingMode = false
        return "ড্রাইভিং মোড বন্ধ করা হয়েছে।"
    }

    /**
     * Auto-rejects and sends a polite automated driving SMS to the caller.
     */
    fun autoRejectWithDrivingSms(context: Context, phoneNumber: String?, callerName: String): String {
        if (!isDrivingMode) return ""
        try {
            CallAssistantManager.declineCall(context)
            if (!phoneNumber.isNullOrBlank()) {
                val smsText = "আমি এখন গাড়ি চালাচ্ছি। একটু পরে কল ব্যাক করছি। — নূরনবী"
                val smsManager = SmsManager.getDefault()
                smsManager.sendTextMessage(phoneNumber, null, smsText, null, null)
                Log.i(TAG, "Sent driving auto-SMS to $phoneNumber")
                return "$callerName-এর কল কেটে দিয়ে ড্রাইভিং এসএমএস পাঠানো হয়েছে।"
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed auto-rejecting or sending driving SMS: ${e.message}")
        }
        return "$callerName-এর কল কেটে দেওয়া হয়েছে।"
    }
}
