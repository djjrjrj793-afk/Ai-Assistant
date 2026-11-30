package com.jarvis.assistant.util

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.LauncherApps
import android.content.pm.PackageManager
import android.os.Process
import android.os.UserHandle
import android.os.UserManager

/**
 * Lets JARVIS open any app installed on the device by spoken name,
 * e.g. "open YouTube", "open camera", "launch WhatsApp".
 *
 * Supports Dual Apps / Cloned Apps / Multi-user profiles (e.g. Samsung Dual Messenger,
 * Xiaomi Dual Apps, OnePlus Parallel Apps, Android Work Profile) by querying LauncherApps
 * across all active UserHandles.
 */
object AppLauncher {

    data class InstalledApp(
        val label: String,
        val packageName: String,
        val userHandle: UserHandle? = null,
        val componentName: ComponentName? = null,
        val isDualOrWorkProfile: Boolean = false
    )

    sealed class OpenAppResult {
        data class Success(val app: InstalledApp) : OpenAppResult()
        data class MultipleFound(val appName: String, val matches: List<InstalledApp>) : OpenAppResult()
        data class NotFound(val appName: String) : OpenAppResult()
        object Failure : OpenAppResult()
    }

    /**
     * Returns every user-launchable app across all user profiles (main user + dual app profiles).
     */
    fun getLaunchableApps(context: Context): List<InstalledApp> {
        val apps = mutableListOf<InstalledApp>()
        val pm = context.packageManager

        // 1. Query LauncherApps across all user profiles (handles Dual Apps / Cloned Apps / Work Profile)
        val launcherApps = context.getSystemService(Context.LAUNCHER_APPS_SERVICE) as? LauncherApps
        val userManager = context.getSystemService(Context.USER_SERVICE) as? UserManager

        if (launcherApps != null && userManager != null) {
            try {
                val profiles: List<UserHandle> = userManager.userProfiles ?: listOf(Process.myUserHandle())
                val myUser = Process.myUserHandle()
                for (profile in profiles) {
                    val isDualOrWork = profile != myUser
                    val activityList = launcherApps.getActivityList(null, profile)
                    for (item in activityList) {
                        val pkg = item.applicationInfo.packageName
                        val label = item.label.toString()
                        apps.add(
                            InstalledApp(
                                label = label,
                                packageName = pkg,
                                userHandle = profile,
                                componentName = item.componentName,
                                isDualOrWorkProfile = isDualOrWork
                            )
                        )
                    }
                }
            } catch (e: Exception) {
                android.util.Log.e("AppLauncher", "LauncherApps query failed", e)
            }
        }

        // 2. Fallback / supplement with PackageManager for current user if LauncherApps returned nothing
        if (apps.isEmpty()) {
            val intent = Intent(Intent.ACTION_MAIN, null).apply {
                addCategory(Intent.CATEGORY_LAUNCHER)
            }
            val resolveInfos = try {
                pm.queryIntentActivities(intent, PackageManager.MATCH_ALL)
            } catch (e: Exception) {
                android.util.Log.e("AppLauncher", "queryIntentActivities failed", e)
                emptyList()
            }
            for (ri in resolveInfos) {
                val pkg = ri.activityInfo?.packageName ?: continue
                if (!ri.activityInfo.enabled) continue
                if (pm.getLaunchIntentForPackage(pkg) == null) continue
                val label = ri.loadLabel(pm).toString()
                val component = ComponentName(pkg, ri.activityInfo.name)
                apps.add(
                    InstalledApp(
                        label = label,
                        packageName = pkg,
                        userHandle = null,
                        componentName = component,
                        isDualOrWorkProfile = false
                    )
                )
            }
        }

        // De-duplicate by combination of package name and user profile
        return apps
            .distinctBy { Pair(it.packageName, it.userHandle) }
            .sortedWith(compareBy({ it.label.lowercase() }, { it.isDualOrWorkProfile }))
    }

    private val SPOKEN_ALIASES: Map<String, List<String>> = mapOf(
        // Bengali & English Popular App Aliases
        "ফেসবুক" to listOf("facebook", "fb", "katana"),
        "ফেইসবুক" to listOf("facebook", "fb", "katana"),
        "fb" to listOf("facebook", "katana"),
        "facebook" to listOf("facebook", "katana"),

        "ইউটিউব" to listOf("youtube", "yt"),
        "ইউটুব" to listOf("youtube", "yt"),
        "yt" to listOf("youtube"),
        "youtube" to listOf("youtube"),

        "হোয়াটসঅ্যাপ" to listOf("whatsapp"),
        "হোয়াটস্যাপ" to listOf("whatsapp"),
        "ওয়াটসঅ্যাপ" to listOf("whatsapp"),
        "হোয়াটসএপ" to listOf("whatsapp"),
        "হোয়াটসএ্যাপ" to listOf("whatsapp"),
        "whats app" to listOf("whatsapp"),
        "whatsapp" to listOf("whatsapp"),

        "মেসেঞ্জার" to listOf("messenger", "orca"),
        "ম্যাসেঞ্জার" to listOf("messenger", "orca"),
        "messenger" to listOf("messenger", "orca"),

        "ইনস্টাগ্রাম" to listOf("instagram", "insta"),
        "ইন্সটাগ্রাম" to listOf("instagram", "insta"),
        "ইন্সটা" to listOf("instagram", "insta"),
        "ইনস্টা" to listOf("instagram", "insta"),
        "insta" to listOf("instagram"),
        "instagram" to listOf("instagram"),

        "টেলিগ্রাম" to listOf("telegram"),
        "টেলগ্রাম" to listOf("telegram"),
        "telegram" to listOf("telegram"),

        "টিকটক" to listOf("tiktok", "musical"),
        "টিক টক" to listOf("tiktok", "musical"),
        "tiktok" to listOf("tiktok", "musical"),

        "ইমো" to listOf("imo"),
        "imo" to listOf("imo"),

        "ক্যামেরা" to listOf("camera"),
        "camera" to listOf("camera"),

        "গ্যালারি" to listOf("gallery", "photos"),
        "গ্যালারী" to listOf("gallery", "photos"),
        "ছবি" to listOf("gallery", "photos"),
        "gallery" to listOf("gallery", "photos"),
        "photos" to listOf("photos", "gallery", "google photos"),
        "google photos" to listOf("photos", "google photos"),
        "google photo" to listOf("photos", "google photos"),
        "photo" to listOf("photos", "google photos"),

        "ক্রোম" to listOf("chrome", "browser"),
        "গুগল ক্রোম" to listOf("chrome", "browser"),
        "ব্রাউজার" to listOf("chrome", "browser"),
        "chrome" to listOf("chrome"),

        "ক্যালকুলেটর" to listOf("calculator"),
        "calculator" to listOf("calculator"),

        "ঘড়ি" to listOf("clock", "alarm", "deskclock"),
        "ক্লক" to listOf("clock", "alarm", "deskclock"),
        "এলার্ম" to listOf("clock", "alarm", "deskclock"),
        "clock" to listOf("clock", "alarm", "deskclock"),

        "সেটিংস" to listOf("settings"),
        "সেটিং" to listOf("settings"),
        "settings" to listOf("settings"),

        "কন্টাক্ট" to listOf("contacts"),
        "কন্টাক্টস" to listOf("contacts"),
        "যোগাযোগ" to listOf("contacts"),
        "contacts" to listOf("contacts"),

        "ফোন" to listOf("phone", "dialer", "telecom"),
        "ডায়ালার" to listOf("phone", "dialer", "telecom"),
        "কল" to listOf("phone", "dialer", "telecom"),
        "phone" to listOf("phone", "dialer", "telecom"),

        "মেসেজ" to listOf("messages", "messaging", "mms"),
        "মেসেজেস" to listOf("messages", "messaging", "mms"),
        "বার্তা" to listOf("messages", "messaging", "mms"),
        "messages" to listOf("messages", "messaging"),

        "ফাইল" to listOf("files", "file manager", "filemanager", "documentsui"),
        "ফাইলস" to listOf("files", "file manager", "filemanager", "documentsui"),
        "ফাইল ম্যানেজার" to listOf("files", "file manager", "filemanager", "documentsui"),
        "files" to listOf("files", "file manager"),

        "প্লে স্টোর" to listOf("play store", "playstore", "vending"),
        "প্লেস্টোর" to listOf("play store", "playstore", "vending"),
        "প্লে স্টোর অ্যাপ" to listOf("play store", "playstore", "vending"),
        "play store" to listOf("play store", "vending"),
        "playstore" to listOf("play store", "vending"),

        "ড্রাইভ" to listOf("drive", "google drive"),
        "গুগল ড্রাইভ" to listOf("drive", "google drive"),
        "drive" to listOf("drive"),

        "ম্যাপ" to listOf("maps", "google maps"),
        "ম্যাপস" to listOf("maps", "google maps"),
        "maps" to listOf("maps"),

        "জিমেইল" to listOf("gmail", "mail"),
        "ইমেইল" to listOf("gmail", "mail"),
        "gmail" to listOf("gmail"),

        "টার্মাক্স" to listOf("termux"),
        "টার্মিনাল" to listOf("termux"),
        "termux" to listOf("termux"),

        "নোট" to listOf("notes", "keep", "memo"),
        "নোটস" to listOf("notes", "keep", "memo"),
        "notes" to listOf("notes", "keep"),

        "রেকর্ডার" to listOf("recorder", "soundrecorder", "voice recorder"),
        "ভয়েস রেকর্ডার" to listOf("recorder", "soundrecorder", "voice recorder"),

        "বিকাশ" to listOf("bkash"),
        "bkash" to listOf("bkash"),
        "নগদ" to listOf("nagad"),
        "nagad" to listOf("nagad"),
        "রকেট" to listOf("rocket"),
        "rocket" to listOf("rocket"),

        "চ্যাটজিপিটি" to listOf("chatgpt", "chat gpt"),
        "চ্যাট জিপিটি" to listOf("chatgpt", "chat gpt"),
        "chatgpt" to listOf("chatgpt", "chat gpt"),
        "chat gpt" to listOf("chatgpt", "chat gpt"),

        "জেমিনি" to listOf("gemini", "google gemini"),
        "google gemini" to listOf("gemini", "google gemini"),
        "gemini" to listOf("gemini", "google gemini"),
        "bard" to listOf("gemini", "google gemini"),

        "ফ্রি ফায়ার" to listOf("free fire max", "free fire", "dts.freefireth", "dts.freefiremax"),
        "ফ্রিফায়ার" to listOf("free fire max", "free fire", "dts.freefireth", "dts.freefiremax"),
        "free fire" to listOf("free fire max", "free fire", "dts.freefireth", "dts.freefiremax"),
        "ff" to listOf("free fire max", "free fire", "dts.freefireth", "dts.freefiremax"),

        "পাবজি" to listOf("bgmi", "pubg mobile", "pubg", "pubg.krmobile", "pubg.imobile"),
        "বিজিএমআই" to listOf("bgmi", "pubg mobile", "pubg", "pubg.imobile"),
        "pubg" to listOf("bgmi", "pubg mobile", "pubg"),
        "pubg mobile" to listOf("bgmi", "pubg mobile", "pubg"),

        "শেয়ারইট" to listOf("shareit"),
        "ট্রুকলার" to listOf("truecaller"),
        "দারাজ" to listOf("daraz")
    )

    /**
     * Finds matching launchable apps for a spoken query.
     */
    fun findMatchingApps(context: Context, spokenName: String): List<InstalledApp> {
        val rawQuery = spokenName.trim().lowercase()
        if (rawQuery.isEmpty()) return emptyList()

        // Strip ordinal / index keywords like "1", "2", "first", "second", "1st", "2nd", "dual", "clone"
        // and Bengali / English app noise suffixes like "অ্যাপ", "অ্যাপস", "অ্যাপটি", "এপ", "app", "application"
        val cleanQuery = rawQuery
            .replace(Regex("\\b(1|2|first|second|1st|2nd|dual|clone)\\b"), "")
            .replace(Regex("(?i)\\s*(?:অ্যাপটি|অ্যাপস|অ্যাপ|এপস|এপ|এপটি|app|application|the|please)$"), "")
            .trim()
            .ifEmpty { rawQuery }

        val apps = getLaunchableApps(context)

        val candidateAliases = SPOKEN_ALIASES[cleanQuery] ?: SPOKEN_ALIASES[rawQuery]
        candidateAliases?.let { candidates ->
            for (candidate in candidates) {
                val hit = apps.filter { it.label.lowercase() == candidate }
                if (hit.isNotEmpty()) return hit
            }
            for (candidate in candidates) {
                val hit = apps.filter { it.label.lowercase().contains(candidate) }
                if (hit.isNotEmpty()) return hit
            }
            for (candidate in candidates) {
                val hit = apps.filter { it.packageName.lowercase().contains(candidate) }
                if (hit.isNotEmpty()) return hit
            }
        }

        // Matching strategy
        val exactMatches = apps.filter { it.label.lowercase() == cleanQuery }
        if (exactMatches.isNotEmpty()) return exactMatches

        val startsWithMatches = apps.filter { it.label.lowercase().startsWith(cleanQuery) }
        if (startsWithMatches.isNotEmpty()) return startsWithMatches

        val containsMatches = apps.filter { it.label.lowercase().contains(cleanQuery) }
        if (containsMatches.isNotEmpty()) return containsMatches

        val pkgMatches = apps.filter { it.packageName.lowercase().contains(cleanQuery.replace(" ", "")) }
        if (pkgMatches.isNotEmpty()) return pkgMatches

        // Try rawQuery if cleanQuery didn't match
        if (cleanQuery != rawQuery) {
            val rawExact = apps.filter { it.label.lowercase() == rawQuery }
            if (rawExact.isNotEmpty()) return rawExact

            val rawContains = apps.filter { it.label.lowercase().contains(rawQuery) }
            if (rawContains.isNotEmpty()) return rawContains
        }

        return emptyList()
    }

    /**
     * Checks if dual app / app cloning is enabled specifically for [packageName] on this device.
     */
    fun isDualAppEnabled(context: Context, packageName: String): Boolean {
        if (packageName.isBlank()) return false
        val pkgLower = packageName.lowercase()

        try {
            val cr = context.contentResolver
            val settingKeys = listOf(
                "double_app_start_list",
                "clone_app_list",
                "app_clone_list",
                "multi_app_installed_list",
                "dual_app_official_list",
                "clone_apps"
            )
            for (key in settingKeys) {
                val v1 = android.provider.Settings.Secure.getString(cr, key)
                if (!v1.isNullOrEmpty() && v1.lowercase().contains(pkgLower)) return true

                val v2 = android.provider.Settings.System.getString(cr, key)
                if (!v2.isNullOrEmpty() && v2.lowercase().contains(pkgLower)) return true

                val v3 = android.provider.Settings.Global.getString(cr, key)
                if (!v3.isNullOrEmpty() && v3.lowercase().contains(pkgLower)) return true
            }
        } catch (e: Exception) {
            // ignore
        }

        return false
    }

    /**
     * Attempts to open an app based on [spokenName] and optional [appNumber] (1 or 2).
     */
    fun openAppResult(context: Context, spokenName: String, appNumber: Int? = null): OpenAppResult {
        val matches = findMatchingApps(context, spokenName)
        if (matches.isEmpty()) return OpenAppResult.NotFound(spokenName)

        var targetIndex: Int? = appNumber?.let { it - 1 }
        if (targetIndex == null) {
            val rawLower = spokenName.lowercase()
            if (rawLower.contains(Regex("\\b(2|2nd|second|dual)\\b"))) {
                targetIndex = 1
            } else if (rawLower.contains(Regex("\\b(1|1st|first)\\b"))) {
                targetIndex = 0
            }
        }

        val isDual = matches.size >= 2 || isDualAppEnabled(context, matches[0].packageName)

        if (!isDual) {
            val success = launchInstalledApp(context, matches[0], 1)
            return if (success) OpenAppResult.Success(matches[0]) else OpenAppResult.Failure
        }

        if (targetIndex != null && targetIndex in matches.indices) {
            val targetNum = targetIndex + 1
            val selectedApp = matches[targetIndex]
            val success = launchInstalledApp(context, selectedApp, targetNum)
            return if (success) OpenAppResult.Success(selectedApp) else OpenAppResult.Failure
        }

        if (targetIndex != null && matches.size == 1) {
            val targetNum = targetIndex + 1
            val success = launchInstalledApp(context, matches[0], targetNum)
            return if (success) OpenAppResult.Success(matches[0]) else OpenAppResult.Failure
        }

        val displayMatches = if (matches.size >= 2) matches else listOf(
            matches[0],
            matches[0].copy(label = "${matches[0].label} 2", isDualOrWorkProfile = true)
        )
        return OpenAppResult.MultipleFound(spokenName, displayMatches)
    }

    fun openApp(context: Context, spokenName: String): InstalledApp? {
        return when (val res = openAppResult(context, spokenName, null)) {
            is OpenAppResult.Success -> res.app
            is OpenAppResult.MultipleFound -> {
                if (launchInstalledApp(context, res.matches[0], 1)) res.matches[0] else null
            }
            else -> null
        }
    }

    fun launchApp(context: Context, appName: String, appNumber: Int? = null): Boolean {
        return when (openAppResult(context, appName, appNumber)) {
            is OpenAppResult.Success -> true
            is OpenAppResult.MultipleFound -> true
            else -> false
        }
    }

    fun launchInstalledApp(context: Context, app: InstalledApp, appNumber: Int = 1): Boolean {
        return try {
            val launcherApps = context.getSystemService(Context.LAUNCHER_APPS_SERVICE) as? LauncherApps
            val userManager = context.getSystemService(Context.USER_SERVICE) as? UserManager
            val profiles = try { userManager?.userProfiles ?: emptyList() } catch (e: Exception) { emptyList() }
            val secondaryProfile = profiles.firstOrNull { it != Process.myUserHandle() }

            if (appNumber == 2 && launcherApps != null && secondaryProfile != null && app.componentName != null) {
                launcherApps.startMainActivity(app.componentName, secondaryProfile, null, null)
                return true
            }

            val launchIntent = context.packageManager.getLaunchIntentForPackage(app.packageName)
                ?: return false

            launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)

            if (appNumber == 2) {
                launchIntent.putExtra("multi_user_id", 999)
                launchIntent.putExtra("userId", 999)
                launchIntent.putExtra("clone_id", 1)
                launchIntent.putExtra("is_clone_app", true)
                launchIntent.putExtra("is_clone", true)
                launchIntent.putExtra("clone_app", true)
                launchIntent.putExtra("vivo_clone_id", 1)
                launchIntent.putExtra("android.intent.extra.USER_HANDLE", 95)
            } else {
                launchIntent.putExtra("multi_user_id", 0)
                launchIntent.putExtra("userId", 0)
                launchIntent.putExtra("clone_id", 0)
                launchIntent.putExtra("is_clone_app", false)
                launchIntent.putExtra("is_clone", false)
                launchIntent.putExtra("clone_app", false)
                launchIntent.putExtra("vivo_clone_id", 0)
                launchIntent.putExtra("android.intent.extra.USER_HANDLE", 0)
            }

            val launched = ActivityLauncherHelper.startActivitySafely(context, launchIntent)
            if (launched) {
                return true
            }
            if (launcherApps != null && app.userHandle != null && app.componentName != null) {
                val targetUser = if (appNumber == 2 && secondaryProfile != null) secondaryProfile else app.userHandle
                try {
                    launcherApps.startMainActivity(app.componentName, targetUser, null, null)
                    true
                } catch (e: Exception) {
                    false
                }
            } else {
                false
            }
        } catch (e: Exception) {
            android.util.Log.e("AppLauncher", "Failed to launch ${app.packageName} (${app.userHandle})", e)
            false
        }
    }

    fun isAppInstalled(context: Context, spokenName: String): Boolean {
        return findMatchingApps(context, spokenName).isNotEmpty()
    }
}
