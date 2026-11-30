package com.jarvis.assistant.automation.macro

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import com.jarvis.assistant.automation.accessibility.JarvisAccessibilityService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

object AppMacroManager {
    private const val TAG = "AppMacroManager"
    private val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())

    /**
     * Macro 1: Generates an image in ChatGPT by automating input and sending prompt.
     */
    fun runChatGPTImageMacro(context: Context, prompt: String): String {
        val cleanPrompt = prompt.trim()
        val pkg = "com.openai.chatgpt"
        val launchIntent = context.packageManager.getLaunchIntentForPackage(pkg)

        if (launchIntent != null) {
            launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(launchIntent)

            scope.launch {
                delay(3500)
                val fullText = "Create an image: $cleanPrompt"
                val service = JarvisAccessibilityService.instance
                service?.typeText(fullText)
            }
            return "ChatGPT ওপেন করে ছবি তৈরির কমান্ড দেওয়া হচ্ছে: $cleanPrompt"
        } else {
            // Fallback to web ChatGPT
            val webIntent = Intent(Intent.ACTION_VIEW, Uri.parse("https://chatgpt.com/")).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(webIntent)
            return "ChatGPT অ্যাপ ইনস্টল নেই, ব্রাউজারে চ্যাটজিপিটি ওপেন করা হয়েছে।"
        }
    }

    /**
     * Macro 2: Generates an image in Gemini.
     */
    fun runGeminiImageMacro(context: Context, prompt: String): String {
        val cleanPrompt = prompt.trim()
        val pkg = "com.google.android.apps.bard"
        val launchIntent = context.packageManager.getLaunchIntentForPackage(pkg)

        if (launchIntent != null) {
            launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(launchIntent)

            scope.launch {
                delay(3500)
                val fullText = "Create an image: $cleanPrompt"
                val service = JarvisAccessibilityService.instance
                service?.typeText(fullText)
            }
            return "Gemini-তে ছবি তৈরির রিকোয়েস্ট পাঠানো হচ্ছে: $cleanPrompt"
        } else {
            val webIntent = Intent(Intent.ACTION_VIEW, Uri.parse("https://gemini.google.com/")).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(webIntent)
            return "ব্রাউজারে জেমিনি ওপেন করা হয়েছে।"
        }
    }

    /**
     * Macro 3: Clears recent background apps.
     */
    fun runClearRecentAppsMacro(context: Context): String {
        val service = JarvisAccessibilityService.instance
        return if (service != null) {
            service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_RECENTS)
            scope.launch {
                delay(1200)
                service.clickNodeWithText("Clear all") || service.clickNodeWithText("Close all") || service.clickNodeWithText("সব মুছুন")
            }
            "রিসেন্ট অ্যাপস ভিউ ওপেন করে অ্যাপ ক্লিয়ার করা হচ্ছে।"
        } else {
            "অ্যাক্সেসিবিলিটি পারমিশন ছাড়া ব্যাকগ্রাউন্ড অ্যাপস ক্লিয়ার করা যাবে না।"
        }
    }
}
