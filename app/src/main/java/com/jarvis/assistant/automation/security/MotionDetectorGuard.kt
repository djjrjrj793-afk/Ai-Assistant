package com.jarvis.assistant.automation.security

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.sqrt

object MotionDetectorGuard : SensorEventListener {
    private const val TAG = "MotionDetectorGuard"
    private val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())

    @Volatile
    var isArmed: Boolean = false
        private set

    @Volatile
    private var isCalibrated: Boolean = false

    private var sensorManager: SensorManager? = null
    private var accelerometer: Sensor? = null
    private var onAlertCallback: ((String) -> Unit)? = null
    private var appContext: Context? = null

    @Synchronized
    fun arm(context: Context, onAlert: (String) -> Unit): String {
        appContext = context.applicationContext
        onAlertCallback = onAlert
        isArmed = true
        isCalibrated = false

        try {
            sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
            accelerometer = sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)

            if (accelerometer == null) {
                isArmed = false
                return "দুঃখিত, ফোনে অ্যাক্সিলেরোমিটার সেন্সর পাওয়া যায়নি।"
            }

            sensorManager?.registerListener(this, accelerometer, SensorManager.SENSOR_DELAY_NORMAL)
            Log.i(TAG, "MotionDetectorGuard registered, waiting 4s for placement calibration")

            scope.launch {
                delay(4000)
                if (isArmed) {
                    isCalibrated = true
                    Log.i(TAG, "MotionDetectorGuard calibrated and fully armed")
                }
            }

            return "মোশন সিকিউরিটি সক্রিয় করা হয়েছে। ফোনটি স্থির রাখুন, ৪ সেকেন্ড পর সুরক্ষা চালু হবে।"
        } catch (e: Exception) {
            Log.e(TAG, "Failed arming motion detector: ${e.message}")
            isArmed = false
            return "মোশন সিকিউরিটি চালু করা যায়নি।"
        }
    }

    @Synchronized
    fun disarm(context: Context): String {
        isArmed = false
        isCalibrated = false
        try {
            sensorManager?.unregisterListener(this)
            sensorManager = null
            accelerometer = null
        } catch (e: Exception) {
            Log.e(TAG, "Error unregistering motion sensor: ${e.message}")
        }

        AntiTheftGuard.stopAlarm(context)
        Log.i(TAG, "MotionDetectorGuard disarmed")
        return "মোশন সিকিউরিটি বন্ধ করা হয়েছে।"
    }

    override fun onSensorChanged(event: SensorEvent?) {
        if (!isArmed || !isCalibrated || event == null) return
        if (event.sensor.type == Sensor.TYPE_ACCELEROMETER) {
            val x = event.values[0]
            val y = event.values[1]
            val z = event.values[2]

            val totalAccel = sqrt((x * x + y * y + z * z).toDouble())
            val delta = abs(totalAccel - 9.81)

            // If delta acceleration exceeds threshold (movement or pickup)
            if (delta > 2.8) {
                Log.w(TAG, "Motion detected! delta=$delta -> Triggering theft alarm")
                isArmed = false
                isCalibrated = false
                try {
                    sensorManager?.unregisterListener(this)
                } catch (_: Exception) {}

                appContext?.let { ctx ->
                    AntiTheftGuard.triggerAlarm(ctx)
                    onAlertCallback?.invoke("সতর্কতা! অনুমতি ছাড়া ফোন সরানো হয়েছে! সিকিউরিটি অ্যালার্ম বাজছে! বন্ধ করতে বলুন সিকিউরিটি অফ করো।")
                }
            }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
}
