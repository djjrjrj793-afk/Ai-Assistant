package com.jarvis.assistant.automation.app

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import java.util.Locale

object AppManagementHelper {

    fun handleAppAction(context: Context, appName: String, action: String, isBengali: Boolean): String {
        val targetPkg = findPackageForAppName(context, appName)
        if (targetPkg == null) {
            return if (isBengali) "\"$appName\" নামের কোনো ইনস্টল করা অ্যাপ পাওয়া যায়নি।" else "App \"$appName\" is not installed on this device."
        }

        return try {
            if (action == "uninstall") {
                val intent = Intent(Intent.ACTION_DELETE).apply {
                    data = Uri.parse("package:$targetPkg")
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK
                }
                context.startActivity(intent)
                if (isBengali) "\"$appName\" আনইন্সটল করার কনফার্মেশন স্ক্রিন ওপেন করা হয়েছে।" else "Opened uninstall prompt for $appName."
            } else {
                val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                    data = Uri.parse("package:$targetPkg")
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK
                }
                context.startActivity(intent)
                if (isBengali) "\"$appName\"-এর অ্যাপ ইনফো এবং সেটিংস খোলা হয়েছে।" else "Opened app info settings for $appName."
            }
        } catch (e: Exception) {
            if (isBengali) "অ্যাপ অ্যাকশন সম্পন্ন করা সম্ভব হয়নি।" else "Failed to open app management screen."
        }
    }

    fun findPackageForAppName(context: Context, appName: String): String? {
        val cleanTarget = appName.lowercase(Locale.ROOT)
            .replace(Regex("(?i)\\s*(?:অ্যাপটি|অ্যাপস|অ্যাপ|এপস|এপ|এপটি|app|application|the|please)$"), "")
            .trim()
            .ifEmpty { appName.lowercase(Locale.ROOT).trim() }

        // 1. Check using AppLauncher's extensive spoken aliases & launchable apps (dual profiles included)
        val matches = com.jarvis.assistant.util.AppLauncher.findMatchingApps(context, cleanTarget)
        if (matches.isNotEmpty()) {
            return matches.first().packageName
        }

        // 2. Query PackageManager installed applications directly (for non-launchable system apps or direct pkg names)
        val pm = context.packageManager
        val installedApps = try {
            pm.getInstalledApplications(PackageManager.GET_META_DATA)
        } catch (e: Exception) {
            emptyList<ApplicationInfo>()
        }

        // 2a. Direct label match
        for (app in installedApps) {
            val label = pm.getApplicationLabel(app).toString().lowercase(Locale.ROOT)
            if (label == cleanTarget || label.contains(cleanTarget) || cleanTarget.contains(label)) {
                return app.packageName
            }
        }

        // 2b. Package name suffix / substring match (e.g. facebook, whatsapp, youtube)
        val noSpaces = cleanTarget.replace(" ", "")
        for (app in installedApps) {
            val pkg = app.packageName.lowercase(Locale.ROOT)
            if (pkg.endsWith(".$cleanTarget") || pkg.contains(".$cleanTarget.") || (noSpaces.length >= 3 && pkg.contains(noSpaces))) {
                return app.packageName
            }
        }

        return null
    }
}
