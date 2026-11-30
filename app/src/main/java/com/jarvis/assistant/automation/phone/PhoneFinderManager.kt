package com.jarvis.assistant.automation.phone

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.Ringtone
import android.media.RingtoneManager
import android.os.Build
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

object PhoneFinderManager {
    private const val TAG = "PhoneFinderManager"
    private val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())

    @Volatile
    var isFinding: Boolean = false
        private set

    @Volatile
    private var activeRingtone: Ringtone? = null
    private var autoStopJob: Job? = null

    @Synchronized
    fun startFind(
        context: Context,
        phoneManager: PhoneControlManager,
        onFoundAnnouncement: (String) -> Unit
    ): String {
        isFinding = true
        autoStopJob?.cancel()

        // Turn on flashlight
        try {
            phoneManager.setFlashlight(true)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to turn on flashlight: ${e.message}")
        }

        // Maximize alarm volume and play siren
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
            Log.e(TAG, "Failed playing finder ringtone: ${e.message}")
        }

        onFoundAnnouncement("নূরনবী, আমি এখানে আছি!")

        // Auto-stop after 15 seconds
        autoStopJob = scope.launch {
            delay(15000)
            stopFind(context, phoneManager)
        }

        return "নূরনবী, আমি এখানে আছি! ফ্ল্যাশলাইট এবং অ্যালার্ম বাজানো হচ্ছে।"
    }

    @Synchronized
    fun stopFind(context: Context, phoneManager: PhoneControlManager): String {
        isFinding = false
        autoStopJob?.cancel()
        autoStopJob = null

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

        return "ফোন ফাইন্ডার অ্যালার্ম বন্ধ করা হয়েছে।"
    }
}
