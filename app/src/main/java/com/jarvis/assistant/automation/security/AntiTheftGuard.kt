package com.jarvis.assistant.automation.security

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.Ringtone
import android.media.RingtoneManager
import android.os.Build
import android.util.Log

object AntiTheftGuard {
    private const val TAG = "AntiTheftGuard"

    @Volatile
    var isArmed: Boolean = false
        private set

    @Volatile
    private var activeRingtone: Ringtone? = null
    private var onAlertCallback: ((String) -> Unit)? = null

    fun arm(onAlert: (String) -> Unit): String {
        isArmed = true
        onAlertCallback = onAlert
        Log.i(TAG, "Anti-theft security armed")
        return "অ্যান্টি-থেফট সিকিউরিটি অন করা হয়েছে। চার্জার খোলা হলে তীব্র অ্যালার্ম বাজবে।"
    }

    fun disarm(context: Context): String {
        isArmed = false
        stopAlarm(context)
        Log.i(TAG, "Anti-theft security disarmed")
        return "অ্যান্টি-থেফট সিকিউরিটি বন্ধ করা হয়েছে।"
    }

    fun onChargerUnplugged(context: Context) {
        if (!isArmed) return
        Log.w(TAG, "Theft alarm triggered! Charger unplugged while armed.")
        triggerAlarm(context)
        onAlertCallback?.invoke("সতর্কতা! অনুমতি ছাড়া চার্জার খোলা হয়েছে! সিকিউরিটি অ্যালার্ম বাজছে! বন্ধ করতে বলুন সিকিউরিটি অফ করো।")
    }

    @Synchronized
    fun triggerAlarm(context: Context) {
        try {
            val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            audioManager?.setStreamVolume(
                AudioManager.STREAM_ALARM,
                audioManager.getStreamMaxVolume(AudioManager.STREAM_ALARM),
                0
            )

            val alarmUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)

            stopAlarm(context)
            val ringtone = RingtoneManager.getRingtone(context, alarmUri)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                ringtone.audioAttributes = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
            }
            ringtone.play()
            activeRingtone = ringtone
        } catch (e: Exception) {
            Log.e(TAG, "Failed triggering theft alarm: ${e.message}")
        }
    }

    @Synchronized
    fun stopAlarm(context: Context): Boolean {
        var stopped = false
        try {
            activeRingtone?.let {
                if (it.isPlaying) {
                    it.stop()
                    stopped = true
                }
            }
            activeRingtone = null
        } catch (e: Exception) {
            Log.e(TAG, "Failed stopping alarm: ${e.message}")
        }
        return stopped
    }
}
