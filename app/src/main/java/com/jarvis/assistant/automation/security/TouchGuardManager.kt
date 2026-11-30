package com.jarvis.assistant.automation.security

import android.content.Context
import android.hardware.camera2.CameraManager
import android.util.Log
import com.jarvis.assistant.JarvisApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

object TouchGuardManager {
    private const val TAG = "TouchGuardManager"
    private val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())

    @Volatile
    var isArmed: Boolean = false
        private set

    @Volatile
    var isGodMode: Boolean = false
        private set

    private var onAlertCallback: ((String) -> Unit)? = null

    fun arm(context: Context, godMode: Boolean, onAlert: (String) -> Unit): String {
        isArmed = true
        isGodMode = godMode
        onAlertCallback = onAlert

        // 1. Arm motion detector
        MotionDetectorGuard.arm(context) { alert ->
            onIntruderTriggered(context, "ফোন স্পর্শ বা নড়াচড়া করা হয়েছে!")
        }

        // 2. Arm charger disconnect anti-theft
        AntiTheftGuard.arm { alert ->
            onIntruderTriggered(context, "অনুমতি ছাড়া চার্জার খুলে ফেলা হয়েছে!")
        }

        val modeName = if (godMode) "গড মোড টাচ গার্ড" else "টাচ গার্ড"
        Log.i(TAG, "$modeName armed successfully")
        return "$modeName চালু করা হয়েছে। ফোন স্পর্শ করলে বা চার্জার খুললে সাইরেন বাজবে এবং গোপনে ছবি তোলা হবে।"
    }

    fun disarm(context: Context): String {
        isArmed = false
        isGodMode = false
        MotionDetectorGuard.disarm(context)
        AntiTheftGuard.disarm(context)
        AntiTheftGuard.stopAlarm(context)
        Log.i(TAG, "TouchGuard disarmed")
        return "টাচ গার্ড ও সিকিউরিটি অ্যালার্ম বন্ধ করা হয়েছে।"
    }

    fun onIntruderTriggered(context: Context, reason: String) {
        if (!isArmed) return
        Log.w(TAG, "TouchGuard triggered! Reason: $reason")

        // 1. Trigger loud siren
        AntiTheftGuard.triggerAlarm(context)

        // 2. Secretly capture front camera photo of intruder
        IntruderCaptureManager.captureSecretPhoto(context) { file ->
            if (file != null) {
                Log.i(TAG, "Intruder photo saved: ${file.name}")
            }
        }

        // 3. Strobe flashlight alert
        scope.launch {
            try {
                val app = context.applicationContext as? JarvisApp ?: JarvisApp.instance
                val cameraManager = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager
                val backCamId = cameraManager?.cameraIdList?.firstOrNull()
                if (cameraManager != null && backCamId != null) {
                    repeat(6) {
                        try {
                            cameraManager.setTorchMode(backCamId, true)
                            delay(250)
                            cameraManager.setTorchMode(backCamId, false)
                            delay(250)
                        } catch (_: Exception) {}
                    }
                }
            } catch (_: Exception) {}
        }

        // 4. Voice announcement
        val alertMessage = "সাবধান! $reason সিকিউরিটি অ্যালার্ম সক্রিয় করা হয়েছে।"
        onAlertCallback?.invoke(alertMessage)
    }
}
