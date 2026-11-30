package com.jarvis.assistant.automation.reminder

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
import java.util.concurrent.ConcurrentHashMap

data class ActiveReminder(
    val id: String,
    val taskDescription: String,
    val triggerTimeMillis: Long,
    val job: Job
)

object ReminderManager {
    private const val TAG = "ReminderManager"
    private val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
    private val activeReminders = ConcurrentHashMap<String, ActiveReminder>()

    @Volatile
    private var activeRingtone: Ringtone? = null

    fun setReminder(
        context: Context,
        minutes: Int,
        taskDescription: String,
        onTrigger: (String) -> Unit
    ): String {
        val safeMinutes = minutes.coerceAtLeast(1)
        val delayMillis = safeMinutes * 60 * 1000L
        val triggerTime = System.currentTimeMillis() + delayMillis
        val id = "rem_${System.currentTimeMillis()}"

        val desc = if (taskDescription.isNotBlank()) taskDescription.trim() else "আপনার কাজের"

        val job = scope.launch {
            delay(delayMillis)
            activeReminders.remove(id)
            Log.i(TAG, "Reminder triggered: $desc")
            playReminderTone(context)
            onTrigger("নূরনবী, আপনার $desc-এর সময় হয়েছে!")
        }

        activeReminders[id] = ActiveReminder(id, desc, triggerTime, job)
        val minsBn = toBengaliDigits(safeMinutes)
        return "$minsBn মিনিট পর আপনাকে '$desc'-এর কথা মনে করিয়ে দেওয়া হবে।"
    }

    fun listReminders(): String {
        if (activeReminders.isEmpty()) {
            return "বর্তমানে কোনো সক্রিয় রিমাইন্ডার নেই।"
        }
        val sb = StringBuilder("বর্তমানে ${toBengaliDigits(activeReminders.size)}টি সক্রিয় রিমাইন্ডার রয়েছে:\n")
        val now = System.currentTimeMillis()
        activeReminders.values.forEachIndexed { idx, item ->
            val remainingMins = ((item.triggerTimeMillis - now) / 60000L).coerceAtLeast(1).toInt()
            sb.append("${toBengaliDigits(idx + 1)}. ${item.taskDescription} (${toBengaliDigits(remainingMins)} মিনিট পর)\n")
        }
        return sb.toString().trim()
    }

    @Synchronized
    fun stopAlarm(): Boolean {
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
            Log.e(TAG, "Failed stopping reminder ringtone: ${e.message}")
        }
        return stopped
    }

    @Synchronized
    private fun playReminderTone(context: Context) {
        try {
            val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            audioManager?.setStreamVolume(
                AudioManager.STREAM_NOTIFICATION,
                audioManager.getStreamMaxVolume(AudioManager.STREAM_NOTIFICATION),
                0
            )

            val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)

            stopAlarm()
            val ringtone = RingtoneManager.getRingtone(context, uri)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                ringtone.audioAttributes = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
            }
            ringtone.play()
            activeRingtone = ringtone

            scope.launch {
                delay(8000)
                stopAlarm()
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error playing reminder tone: ${e.message}")
        }
    }

    private fun toBengaliDigits(num: Int): String {
        val bnDigits = charArrayOf('০', '১', '২', '৩', '৪', '৫', '৬', '৭', '৮', '৯')
        return num.toString().map { if (it in '0'..'9') bnDigits[it - '0'] else it }.joinToString("")
    }
}
