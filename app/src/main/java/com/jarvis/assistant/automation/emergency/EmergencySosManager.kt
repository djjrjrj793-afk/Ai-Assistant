package com.jarvis.assistant.automation.emergency

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.Ringtone
import android.media.RingtoneManager
import android.os.Build
import android.util.Log
import com.jarvis.assistant.automation.phone.PhoneControlManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

object EmergencySosManager {
    private const val TAG = "EmergencySosManager"
    private val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())

    @Volatile
    var isSosActive: Boolean = false
        private set

    @Volatile
    private var activeRingtone: Ringtone? = null
    private var strobeJob: Job? = null

    @Synchronized
    fun startSos(
        context: Context,
        phoneManager: PhoneControlManager,
        onAnnouncement: (String) -> Unit
    ): String {
        isSosActive = true
        strobeJob?.cancel()

        // 1. Maximize Alarm stream volume and play siren
        try {
            val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            audioManager?.setStreamVolume(
                AudioManager.STREAM_ALARM,
                audioManager.getStreamMaxVolume(AudioManager.STREAM_ALARM),
                0
            )

            val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)

            activeRingtone?.stop()
            val ringtone = RingtoneManager.getRingtone(context, uri)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                ringtone.audioAttributes = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
            }
            ringtone.play()
            activeRingtone = ringtone
        } catch (e: Exception) {
            Log.e(TAG, "Failed playing emergency siren: ${e.message}")
        }

        // 2. High-speed Strobe Flashlight (flashes every 250ms)
        strobeJob = scope.launch {
            var torchState = true
            while (isActive && isSosActive) {
                try {
                    phoneManager.setFlashlight(torchState)
                    torchState = !torchState
                } catch (_: Exception) {}
                delay(250)
            }
            try {
                phoneManager.setFlashlight(false)
            } catch (_: Exception) {}
        }

        val alertText = "জরুরি সতর্কতা! এসওএস অ্যালার্ট সক্রিয় করা হয়েছে!"
        onAnnouncement(alertText)

        return "জরুরি এসওএস অ্যালার্ট চালু করা হয়েছে! সর্বোচ্চ ভলিউমে সাইরেন এবং ফ্ল্যাশলাইট স্ট্রোব বাজছে।"
    }

    @Synchronized
    fun stopSos(context: Context, phoneManager: PhoneControlManager): String {
        isSosActive = false
        strobeJob?.cancel()
        strobeJob = null

        try {
            phoneManager.setFlashlight(false)
        } catch (_: Exception) {}

        try {
            activeRingtone?.let {
                if (it.isPlaying) {
                    it.stop()
                }
            }
            activeRingtone = null
        } catch (_: Exception) {}

        return "জরুরি এসওএস অ্যালার্ট বন্ধ করা হয়েছে।"
    }
}
