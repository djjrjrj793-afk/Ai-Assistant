package com.jarvis.assistant.network

import android.content.SharedPreferences

/** [ResumptionStorage] backed by app-private SharedPreferences so a handle survives a service/process restart. */
class PrefsResumptionStorage(private val prefs: SharedPreferences) : ResumptionStorage {
    override fun get(key: String): String? = prefs.getString(key, null)
    override fun put(key: String, value: String?) {
        prefs.edit().apply { if (value == null) remove(key) else putString(key, value) }.apply()
    }
}
