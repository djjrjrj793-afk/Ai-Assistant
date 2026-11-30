package com.jarvis.assistant.automation.termux

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.util.Log
import java.io.BufferedReader
import java.io.InputStreamReader

object TermuxBridgeManager {
    private const val TAG = "TermuxBridge"
    private const val TERMUX_PACKAGE = "com.termux"
    private const val RUN_COMMAND_SERVICE = "com.termux.app.RunCommandService"
    private const val ACTION_RUN_COMMAND = "com.termux.RUN_COMMAND"

    fun isTermuxInstalled(context: Context): Boolean {
        return try {
            context.packageManager.getPackageInfo(TERMUX_PACKAGE, 0)
            true
        } catch (_: PackageManager.NameNotFoundException) {
            false
        }
    }

    /**
     * Executes a Termux command using the standard RUN_COMMAND intent service.
     */
    fun executeTermuxCommand(context: Context, termuxCommand: String) {
        val cleanCmd = termuxCommand.trim()
        if (cleanCmd.isBlank()) return

        Log.i(TAG, "executeTermuxCommand: $cleanCmd")
        try {
            val intent = Intent(ACTION_RUN_COMMAND).apply {
                setClassName(TERMUX_PACKAGE, RUN_COMMAND_SERVICE)
                putExtra("com.termux.RUN_COMMAND_PATH", "/data/data/com.termux/files/usr/bin/bash")
                putExtra("com.termux.RUN_COMMAND_ARGUMENTS", arrayOf("-c", cleanCmd))
                putExtra("com.termux.RUN_COMMAND_BACKGROUND", true)
                putExtra("com.termux.RUN_COMMAND_RUN_BACKGROUND", true)
            }
            context.startService(intent)
        } catch (e: Exception) {
            Log.w(TAG, "Termux service intent failed: ${e.message}, falling back to execute()", e)
            execute(context, cleanCmd)
        }
    }

    /**
     * Executes IoT commands (PC Wake-on-LAN, Smart light on/off) via Termux.
     */
    fun executeIoTCommand(context: Context, command: String, onSpeak: ((String) -> Unit)? = null): String {
        val lowerCommand = command.lowercase(java.util.Locale.getDefault())
        val prefs = com.jarvis.assistant.data.preferences.AppPreferences(context)
        val mac = prefs.pcMacAddress.ifBlank { "00:1A:2B:3C:4D:5E" }
        val ip = prefs.smartLightIp.ifBlank { "192.168.0.100" }

        return when {
            lowerCommand.contains("পিসি অন") || lowerCommand.contains("pc on") || lowerCommand.contains("কম্পিউটার অন") -> {
                executeTermuxCommand(context, "wakeonlan $mac")
                val msg = "পিসি অন করা হচ্ছে স্যার।"
                onSpeak?.invoke(msg)
                msg
            }
            lowerCommand.contains("লাইট অফ") || lowerCommand.contains("light off") || lowerCommand.contains("বাতি নিভাও") || lowerCommand.contains("লাইট বন্ধ") -> {
                executeTermuxCommand(context, "curl -s -X POST http://$ip/turn_off")
                val msg = "ল্যাবের লাইট বন্ধ করা হয়েছে।"
                onSpeak?.invoke(msg)
                msg
            }
            lowerCommand.contains("লাইট অন") || lowerCommand.contains("light on") || lowerCommand.contains("বাতি জ্বালাও") || lowerCommand.contains("লাইট জ্বালাও") -> {
                executeTermuxCommand(context, "curl -s -X POST http://$ip/turn_on")
                val msg = "লাইট চালু করা হয়েছে।"
                onSpeak?.invoke(msg)
                msg
            }
            else -> {
                execute(context, command)
            }
        }
    }

    /**
     * Executes a command via Termux service intent or local runtime fallback.
     */
    fun execute(context: Context, command: String): String {
        val cleanCmd = command.trim()
        if (cleanCmd.isBlank()) return "কোনো কমান্ড দেওয়া হয়নি।"

        Log.i(TAG, "Executing Termux command: $cleanCmd")

        // 1. Try Termux RunCommandService intent
        if (isTermuxInstalled(context)) {
            try {
                val intent = Intent(ACTION_RUN_COMMAND).apply {
                    setClassName(TERMUX_PACKAGE, RUN_COMMAND_SERVICE)
                    putExtra("com.termux.RUN_COMMAND_PATH", "/data/data/com.termux/files/usr/bin/bash")
                    putExtra("com.termux.RUN_COMMAND_ARGUMENTS", arrayOf("-c", cleanCmd))
                    putExtra("com.termux.RUN_COMMAND_RUN_BACKGROUND", true)
                }
                context.startService(intent)
                return "টার্মাক্সে কমান্ড পাঠানো হয়েছে: $cleanCmd"
            } catch (e: Exception) {
                Log.w(TAG, "Termux service intent failed: ${e.message}, falling back to local runtime")
            }
        }

        // 2. Fallback: Execute via local process runtime
        return try {
            val process = Runtime.getRuntime().exec(arrayOf("sh", "-c", cleanCmd))
            val reader = BufferedReader(InputStreamReader(process.inputStream))
            val output = StringBuilder()
            var line: String?
            var lineCount = 0
            while (reader.readLine().also { line = it } != null && lineCount < 10) {
                output.append(line).append("\n")
                lineCount++
            }
            process.waitFor()
            val resultText = output.toString().trim()
            if (resultText.isNotBlank()) {
                "কমান্ড সম্পন্ন হয়েছে। আউটপুট: $resultText"
            } else {
                "টার্মাক্স কমান্ড সফলভাবে সম্পন্ন হয়েছে।"
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed local command execution: ${e.message}")
            "টার্মাক্স কমান্ড চালানো যায়নি: ${e.localizedMessage ?: "সমস্যা হয়েছে"}"
        }
    }

    fun getStatus(context: Context): String {
        val installed = isTermuxInstalled(context)
        return if (installed) {
            "টার্মাক্স ফোনে ইনস্টল করা আছে এবং সম্পূর্ণ প্রস্তুত।"
        } else {
            "টার্মাক্স অ্যাপটি ফোনে পাওয়া যায়নি। অনুগ্রহ করে টার্মাক্স ইনস্টল করুন।"
        }
    }
}
