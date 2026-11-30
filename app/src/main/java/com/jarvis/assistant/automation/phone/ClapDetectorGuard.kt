package com.jarvis.assistant.automation.phone

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.util.Log
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.sqrt

object ClapDetectorGuard {
    private const val TAG = "ClapDetectorGuard"
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    @Volatile
    var isEnabled: Boolean = false
        private set

    private var recordJob: Job? = null
    private var lastClapTimes = mutableListOf<Long>()

    @Synchronized
    fun setClapDetectionEnabled(
        context: Context,
        phoneManager: PhoneControlManager,
        enabled: Boolean,
        isBengali: Boolean
    ): String {
        if (enabled == isEnabled) {
            return if (isBengali) {
                if (enabled) "ক্ল্যাপ ফাইন্ডার ইতিমধ্যেই চালু রয়েছে।" else "ক্ল্যাপ ফাইন্ডার বন্ধ রয়েছে।"
            } else {
                if (enabled) "Clap finder is already active." else "Clap finder is already disabled."
            }
        }

        if (enabled) {
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                return if (isBengali) "ক্ল্যাপ ডিটেকশনের জন্য মাইক্রোফোন পারমিশন প্রয়োজন।" else "Microphone permission is required for clap detection."
            }
            isEnabled = true
            startListening(context, phoneManager)
            return if (isBengali) "ক্ল্যাপ টু ফাইন্ড চালু করা হয়েছে। ৩ বার হাততালি দিলে ফোন বেজে উঠবে।"
            else "Clap to find enabled. Clap 3 times to find phone."
        } else {
            isEnabled = false
            stopListening()
            return if (isBengali) "ক্ল্যাপ টু ফাইন্ড বন্ধ করা হয়েছে।" else "Clap to find disabled."
        }
    }

    private fun startListening(context: Context, phoneManager: PhoneControlManager) {
        recordJob?.cancel()
        recordJob = scope.launch {
            val sampleRate = 16000
            val bufferSize = AudioRecord.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            ).coerceAtLeast(1024)

            var recorder: AudioRecord? = null
            try {
                recorder = AudioRecord(
                    MediaRecorder.AudioSource.MIC,
                    sampleRate,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    bufferSize
                )

                if (recorder.state != AudioRecord.STATE_INITIALIZED) {
                    Log.w(TAG, "AudioRecord could not initialize.")
                    isEnabled = false
                    return@launch
                }

                recorder.startRecording()
                val buffer = ShortArray(bufferSize)

                while (isActive && isEnabled) {
                    val read = recorder.read(buffer, 0, buffer.size)
                    if (read > 0) {
                        var sum = 0.0
                        for (i in 0 until read) {
                            sum += buffer[i] * buffer[i]
                        }
                        val rms = sqrt(sum / read)

                        // Clap sound creates a sharp amplitude spike (> 12000)
                        if (rms > 12000.0) {
                            val now = System.currentTimeMillis()
                            synchronized(lastClapTimes) {
                                // Filter out multiple reads of the same single clap (within 180ms)
                                if (lastClapTimes.isEmpty() || (now - lastClapTimes.last()) > 180) {
                                    lastClapTimes.add(now)
                                    // Remove claps older than 2 seconds
                                    lastClapTimes.removeAll { now - it > 2000 }

                                    // If 3 claps detected within 2 seconds
                                    if (lastClapTimes.size >= 3) {
                                        Log.i(TAG, "3 Claps detected! Triggering phone finder.")
                                        lastClapTimes.clear()
                                        PhoneFinderManager.startFind(context, phoneManager) { announcement ->
                                            com.jarvis.assistant.background.JarvisConversationService.speakAnnouncement(announcement)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "Error in clap listening loop: ${e.message}")
            } finally {
                try {
                    recorder?.stop()
                    recorder?.release()
                } catch (_: Exception) {}
            }
        }
    }

    private fun stopListening() {
        recordJob?.cancel()
        recordJob = null
        synchronized(lastClapTimes) {
            lastClapTimes.clear()
        }
    }
}
