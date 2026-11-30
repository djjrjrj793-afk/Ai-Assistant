package com.jarvis.assistant.automation.security

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.media.AudioManager
import android.util.Log
import com.jarvis.assistant.automation.call.CallAssistantManager

object FlipToSilenceGuard : SensorEventListener {
    private const val TAG = "FlipToSilenceGuard"

    @Volatile
    var isEnabled: Boolean = true
        private set

    private var sensorManager: SensorManager? = null
    private var accelerometer: Sensor? = null
    private var appContext: Context? = null

    @Synchronized
    fun start(context: Context) {
        if (sensorManager != null) return
        appContext = context.applicationContext
        sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        accelerometer = sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)

        accelerometer?.let {
            sensorManager?.registerListener(this, it, SensorManager.SENSOR_DELAY_NORMAL)
            Log.i(TAG, "FlipToSilenceGuard registered accelerometer.")
        }
    }

    @Synchronized
    fun setFlipSilenceEnabled(enabled: Boolean, isBengali: Boolean): String {
        isEnabled = enabled
        return if (isBengali) {
            if (enabled) "ফ্লিপ টু সাইলেন্ট সক্রিয় করা হয়েছে।" else "ফ্লিপ টু সাইলেন্ট বন্ধ করা হয়েছে।"
        } else {
            if (enabled) "Flip-to-silence enabled." else "Flip-to-silence disabled."
        }
    }

    override fun onSensorChanged(event: SensorEvent?) {
        if (!isEnabled || event == null || event.sensor.type != Sensor.TYPE_ACCELEROMETER) return

        val z = event.values[2]
        // z < -8.0f means phone is face-down
        if (z < -8.0f && CallAssistantManager.isRinging) {
            try {
                val ctx = appContext ?: return
                val audioManager = ctx.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
                audioManager?.let {
                    it.ringerMode = AudioManager.RINGER_MODE_SILENT
                    Log.i(TAG, "Phone flipped face-down during call: silenced ringtone.")
                }
            } catch (e: Exception) {
                Log.w(TAG, "Failed to silence phone on flip: ${e.message}")
            }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
}
