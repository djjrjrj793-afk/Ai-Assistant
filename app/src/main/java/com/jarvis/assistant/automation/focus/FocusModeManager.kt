package com.jarvis.assistant.automation.focus

import android.content.Context
import android.media.AudioManager
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

object FocusModeManager {
    private const val TAG = "FocusModeManager"
    private val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())

    @Volatile
    var isFocusActive: Boolean = false
        private set

    @Volatile
    private var startTimeMillis: Long = 0L
    @Volatile
    private var targetMinutes: Int = 25
    private var focusJob: Job? = null
    private var originalRingerMode: Int = AudioManager.RINGER_MODE_NORMAL

    @Synchronized
    fun startFocus(
        context: Context,
        minutes: Int,
        onComplete: (String) -> Unit,
        isBengali: Boolean
    ): String {
        val duration = if (minutes > 0) minutes else 25
        targetMinutes = duration
        startTimeMillis = System.currentTimeMillis()
        isFocusActive = true
        focusJob?.cancel()

        // Silence the phone for deep study/work
        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        audioManager?.let {
            originalRingerMode = it.ringerMode
            try {
                it.ringerMode = AudioManager.RINGER_MODE_SILENT
            } catch (e: Exception) {
                Log.w(TAG, "Could not set silent mode (DND permission needed): ${e.message}")
            }
        }

        focusJob = scope.launch {
            delay(duration * 60_000L)
            isFocusActive = false
            // Restore original ringer mode
            try {
                audioManager?.ringerMode = originalRingerMode
            } catch (_: Exception) {}

            val bnDigits = "০১২৩৪৫৬৭৮৯"
            fun bn(n: Int) = n.toString().map { if (it in '0'..'9') bnDigits[it - '0'] else it }.joinToString("")
            val alert = if (isBengali) {
                "নূরনবী, আপনার ${bn(duration)} মিনিটের ফোকাস সেশন সফলভাবে সম্পন্ন হয়েছে। এখন একটু বিশ্রাম নিতে পারেন।"
            } else {
                "Your $duration-minute focus session is complete. You can take a break now."
            }
            onComplete(alert)
        }

        val bnDigits = "০১২৩৪৫৬৭৮৯"
        fun bn(n: Int) = n.toString().map { if (it in '0'..'9') bnDigits[it - '0'] else it }.joinToString("")

        return if (isBengali) {
            "${bn(duration)} মিনিটের জন্য ফোকাস ও স্টাডি মোড চালু করা হয়েছে। ফোন সাইলেন্ট মোডে থাকবে।"
        } else {
            "Focus and study mode activated for $duration minutes. Phone is set to silent."
        }
    }

    @Synchronized
    fun stopFocus(context: Context, isBengali: Boolean): String {
        if (!isFocusActive) {
            return if (isBengali) "ফোকাস মোড চালু ছিল না।" else "Focus mode is not active."
        }
        isFocusActive = false
        focusJob?.cancel()
        focusJob = null

        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        try {
            audioManager?.ringerMode = AudioManager.RINGER_MODE_NORMAL
        } catch (_: Exception) {}

        return if (isBengali) {
            "ফোকাস মোড বন্ধ করা হয়েছে এবং সাউন্ড স্বাভাবিক করা হয়েছে।"
        } else {
            "Focus mode disabled and sound restored to normal."
        }
    }

    @Synchronized
    fun checkStatus(isBengali: Boolean): String {
        if (!isFocusActive) {
            return if (isBengali) "বর্তমানে ফোকাস মোড বন্ধ রয়েছে।" else "Focus mode is currently inactive."
        }
        val elapsedMins = ((System.currentTimeMillis() - startTimeMillis) / 60_000L).toInt()
        val remaining = (targetMinutes - elapsedMins).coerceAtLeast(1)

        val bnDigits = "০১২৩৪৫৬৭৮৯"
        fun bn(n: Int) = n.toString().map { if (it in '0'..'9') bnDigits[it - '0'] else it }.joinToString("")

        return if (isBengali) {
            "ফোকাস মোড সক্রিয় রয়েছে। আর ${bn(remaining)} মিনিট বাকি আছে।"
        } else {
            "Focus mode is active. $remaining minute(s) remaining."
        }
    }
}
