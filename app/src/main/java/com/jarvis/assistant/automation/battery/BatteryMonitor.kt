package com.jarvis.assistant.automation.battery

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.util.Log

object BatteryMonitor {
    private const val TAG = "BatteryMonitor"

    @Volatile var currentLevel: Int = -1
        private set
    @Volatile var isCharging: Boolean = false
        private set

    private var alertedFull: Boolean = false
    private var alertedLow: Boolean = false
    private var isReceiverRegistered: Boolean = false

    private var onAlertCallback: ((String) -> Unit)? = null

    private val batteryReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent == null) return
            when (intent.action) {
                Intent.ACTION_POWER_CONNECTED -> {
                    isCharging = true
                    Log.i(TAG, "Charger connected")
                    onAlertCallback?.invoke("চার্জার কানেক্ট করা হয়েছে। চার্জিং শুরু হচ্ছে।")
                }
                Intent.ACTION_POWER_DISCONNECTED -> {
                    isCharging = false
                    alertedFull = false
                    Log.i(TAG, "Charger disconnected")
                    if (com.jarvis.assistant.automation.security.AntiTheftGuard.isArmed) {
                        context?.let { com.jarvis.assistant.automation.security.AntiTheftGuard.onChargerUnplugged(it) }
                    } else {
                        onAlertCallback?.invoke("চার্জার ডিসকানেক্ট করা হয়েছে।")
                    }
                }
                Intent.ACTION_BATTERY_CHANGED -> {
                    val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
                    val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
                    val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
                    val charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
                            status == BatteryManager.BATTERY_STATUS_FULL

                    if (level >= 0 && scale > 0) {
                        currentLevel = (level * 100) / scale
                        isCharging = charging

                        // 100% Full Charge Alert
                        if (currentLevel >= 100 && isCharging) {
                            if (!alertedFull) {
                                alertedFull = true
                                Log.i(TAG, "Battery full alert triggered")
                                onAlertCallback?.invoke("ব্যাটারি সম্পূর্ণ ১০০% চার্জ হয়ে গেছে। চার্জার খুলে ফেলুন।")
                            }
                        } else if (currentLevel < 95) {
                            alertedFull = false
                        }

                        // 15% Low Battery Alert
                        if (currentLevel in 1..15 && !isCharging) {
                            if (!alertedLow) {
                                alertedLow = true
                                Log.i(TAG, "Battery low alert triggered")
                                onAlertCallback?.invoke("ব্যাটারি চার্জ $currentLevel%-এ নেমে এসেছে। ফোনটি দ্রুত চার্জে লাগান।")
                            }
                        } else if (currentLevel > 20) {
                            alertedLow = false
                        }
                    }
                }
            }
        }
    }

    @Synchronized
    fun start(context: Context, onAlert: (String) -> Unit) {
        if (isReceiverRegistered) return
        onAlertCallback = onAlert
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_BATTERY_CHANGED)
            addAction(Intent.ACTION_POWER_CONNECTED)
            addAction(Intent.ACTION_POWER_DISCONNECTED)
        }
        try {
            context.registerReceiver(batteryReceiver, filter)
            isReceiverRegistered = true
            Log.i(TAG, "BatteryMonitor started")
        } catch (e: Exception) {
            Log.e(TAG, "Failed registering battery receiver: ${e.message}")
        }
    }

    @Synchronized
    fun stop(context: Context) {
        if (!isReceiverRegistered) return
        try {
            context.unregisterReceiver(batteryReceiver)
            isReceiverRegistered = false
            onAlertCallback = null
            Log.i(TAG, "BatteryMonitor stopped")
        } catch (e: Exception) {
            Log.e(TAG, "Failed unregistering battery receiver: ${e.message}")
        }
    }

    fun getStatusString(isBengali: Boolean): String {
        val lvl = if (currentLevel >= 0) "$currentLevel%" else "অজানা"
        return if (isBengali) {
            if (isCharging) {
                "বর্তমানে ব্যাটারি চার্জ $lvl এবং ফোন চার্জিং হচ্ছে।"
            } else {
                "বর্তমানে ব্যাটারি চার্জ $lvl।"
            }
        } else {
            val lvlEn = if (currentLevel >= 0) "$currentLevel%" else "unknown"
            if (isCharging) "Battery is at $lvlEn and currently charging." else "Battery is at $lvlEn."
        }
    }
}
