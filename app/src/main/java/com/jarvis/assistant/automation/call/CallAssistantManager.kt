package com.jarvis.assistant.automation.call

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.provider.ContactsContract
import android.telecom.TelecomManager
import android.telephony.TelephonyManager
import android.util.Log
import com.jarvis.assistant.automation.accessibility.JarvisAccessibilityService

object CallAssistantManager {
    private const val TAG = "CallAssistant"

    @Volatile var isRinging: Boolean = false
        private set
    @Volatile var currentCaller: String = ""
        private set
    @Volatile var currentCallerNumber: String = ""
        private set

    private var onIncomingCallCallback: ((String) -> Unit)? = null
    private var isReceiverRegistered: Boolean = false

    private val callReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent == null || context == null) return
            val stateStr = intent.getStringExtra(TelephonyManager.EXTRA_STATE) ?: return
            Log.d(TAG, "Telephony state changed: $stateStr")

            when (stateStr) {
                TelephonyManager.EXTRA_STATE_RINGING -> {
                    isRinging = true
                    @Suppress("DEPRECATION")
                    val rawNumber = intent.getStringExtra(TelephonyManager.EXTRA_INCOMING_NUMBER).orEmpty()
                    currentCallerNumber = rawNumber
                    val callerName = if (rawNumber.isNotBlank()) {
                        resolveContactName(context, rawNumber) ?: rawNumber
                    } else {
                        "অজানা নাম্বার"
                    }
                    currentCaller = callerName
                    Log.i(TAG, "Incoming call ringing from: $callerName (num=$rawNumber)")
                    onIncomingCallCallback?.invoke(callerName)
                }
                TelephonyManager.EXTRA_STATE_OFFHOOK -> {
                    isRinging = false
                }
                TelephonyManager.EXTRA_STATE_IDLE -> {
                    isRinging = false
                    currentCaller = ""
                    currentCallerNumber = ""
                }
            }
        }
    }

    @Synchronized
    fun start(context: Context, onIncomingCall: (String) -> Unit) {
        if (isReceiverRegistered) return
        onIncomingCallCallback = onIncomingCall
        val filter = IntentFilter(TelephonyManager.ACTION_PHONE_STATE_CHANGED)
        try {
            context.registerReceiver(callReceiver, filter)
            isReceiverRegistered = true
            Log.i(TAG, "CallAssistantManager started")
        } catch (e: Exception) {
            Log.e(TAG, "Failed registering call receiver: ${e.message}")
        }
    }

    @Synchronized
    fun stop(context: Context) {
        if (!isReceiverRegistered) return
        try {
            context.unregisterReceiver(callReceiver)
            isReceiverRegistered = false
            onIncomingCallCallback = null
            isRinging = false
            currentCaller = ""
            Log.i(TAG, "CallAssistantManager stopped")
        } catch (e: Exception) {
            Log.e(TAG, "Failed unregistering call receiver: ${e.message}")
        }
    }

    fun answerCall(context: Context): Pair<Boolean, String> {
        var answered = false
        try {
            val telecom = context.getSystemService(Context.TELECOM_SERVICE) as? TelecomManager
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && telecom != null) {
                @Suppress("DEPRECATION")
                telecom.acceptRingingCall()
                answered = true
            }
        } catch (e: Exception) {
            Log.w(TAG, "Telecom acceptRingingCall failed: ${e.message}. Trying accessibility fallback.")
        }

        if (!answered) {
            // Accessibility fallback: click answer/accept buttons
            val acc = JarvisAccessibilityService.instance
            if (acc != null) {
                val keywords = listOf("answer", "accept", "রিসিভ", "ধরুন", "কল রিসিভ", "swipe up to answer")
                for (kw in keywords) {
                    val nodes = acc.rootInActiveWindow?.findAccessibilityNodeInfosByText(kw)
                    val target = nodes?.firstOrNull { it.isClickable } ?: nodes?.firstOrNull()?.parent
                    if (target?.isClickable == true) {
                        answered = target.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK)
                        if (answered) break
                    }
                }
            }
        }

        // Enable Speakerphone
        try {
            val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            if (audioManager != null) {
                audioManager.mode = AudioManager.MODE_IN_CALL
                audioManager.isSpeakerphoneOn = true
            }
        } catch (_: Exception) {}

        isRinging = false
        return if (answered) {
            true to "কল রিসিভ করা হয়েছে এবং লাউডস্পিকার অন করা হয়েছে।"
        } else {
            false to "কল রিসিভ করা যায়নি।"
        }
    }

    fun declineCall(context: Context): Pair<Boolean, String> {
        var declined = false
        try {
            val telecom = context.getSystemService(Context.TELECOM_SERVICE) as? TelecomManager
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && telecom != null) {
                @Suppress("DEPRECATION")
                declined = telecom.endCall()
            }
        } catch (e: Exception) {
            Log.w(TAG, "Telecom endCall failed: ${e.message}. Trying accessibility fallback.")
        }

        if (!declined) {
            val acc = JarvisAccessibilityService.instance
            if (acc != null) {
                val keywords = listOf("decline", "reject", "dismiss", "কাটুন", "বাতিল", "swipe down to reject")
                for (kw in keywords) {
                    val nodes = acc.rootInActiveWindow?.findAccessibilityNodeInfosByText(kw)
                    val target = nodes?.firstOrNull { it.isClickable } ?: nodes?.firstOrNull()?.parent
                    if (target?.isClickable == true) {
                        declined = target.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK)
                        if (declined) break
                    }
                }
            }
        }

        isRinging = false
        currentCaller = ""
        return if (declined) {
            true to "কল কেটে দেওয়া হয়েছে।"
        } else {
            false to "কল কাটা যায়নি।"
        }
    }

    fun declineAndSendSms(context: Context, customMessage: String? = null): Pair<Boolean, String> {
        val number = currentCallerNumber
        val declineRes = declineCall(context)
        val msg = customMessage?.takeIf { it.isNotBlank() } ?: "আমি এখন একটু ব্যস্ত আছি, পরে কথা বলছি।"

        return if (number.isNotBlank()) {
            try {
                @Suppress("DEPRECATION")
                val smsManager = android.telephony.SmsManager.getDefault()
                smsManager.sendTextMessage(number, null, msg, null, null)
                Log.i(TAG, "Sent decline SMS to $number: $msg")
                true to "কল কেটে দেওয়া হয়েছে এবং মেসেজ পাঠিয়ে দেওয়া হয়েছে।"
            } catch (e: Exception) {
                Log.e(TAG, "Failed sending decline SMS: ${e.message}")
                true to "কল কাটা হয়েছে, তবে এসএমএস পাঠানো যায়নি।"
            }
        } else {
            declineRes
        }
    }

    private fun resolveContactName(context: Context, phoneNumber: String): String? {
        return try {
            val uri = Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(phoneNumber))
            val projection = arrayOf(ContactsContract.PhoneLookup.DISPLAY_NAME)
            context.contentResolver.query(uri, projection, null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIdx = cursor.getColumnIndex(ContactsContract.PhoneLookup.DISPLAY_NAME)
                    if (nameIdx >= 0) cursor.getString(nameIdx) else null
                } else null
            }
        } catch (_: Exception) {
            null
        }
    }
}
