package com.jarvis.assistant.automation.notes

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object JarvisNoteManager {
    private const val PREFS_NAME = "com.jarvis.assistant.notes"
    private const val KEY_NOTES = "saved_notes"

    data class NoteItem(val id: Long, val content: String, val timestamp: Long)

    @Synchronized
    fun saveNote(context: Context, content: String, isBengali: Boolean): String {
        val trimmed = content.trim()
        if (trimmed.isEmpty()) {
            return if (isBengali) "নোটের বিষয়বস্তু খালি ছিল।" else "Note content was empty."
        }

        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val rawJson = prefs.getString(KEY_NOTES, "[]") ?: "[]"
        val array = try { JSONArray(rawJson) } catch (_: Exception) { JSONArray() }

        val newNoteObj = JSONObject().apply {
            put("id", System.currentTimeMillis())
            put("content", trimmed)
            put("timestamp", System.currentTimeMillis())
        }
        array.put(newNoteObj)

        prefs.edit().putString(KEY_NOTES, array.toString()).apply()

        return if (isBengali) {
            "নোট সংরক্ষণ করা হয়েছে: $trimmed"
        } else {
            "Saved note: $trimmed"
        }
    }

    @Synchronized
    fun readNotes(context: Context, isBengali: Boolean): String {
        val notes = getAllNotes(context)
        if (notes.isEmpty()) {
            return if (isBengali) "বর্তমানে কোনো সংরক্ষিত নোট নেই।" else "You have no saved notes."
        }

        val bnDigits = "০১২৩৪৫৬৭৮৯"
        fun toBn(num: Int): String = num.toString().map { ch ->
            val idx = ch - '0'
            if (idx in 0..9) bnDigits[idx] else ch
        }.joinToString("")

        val sb = StringBuilder()
        if (isBengali) {
            sb.append("আপনার মোট ${toBn(notes.size)} টি নোট আছে:\n")
            notes.forEachIndexed { index, note ->
                sb.append("${toBn(index + 1)}. ${note.content}\n")
            }
        } else {
            sb.append("You have ${notes.size} note(s):\n")
            notes.forEachIndexed { index, note ->
                sb.append("${index + 1}. ${note.content}\n")
            }
        }
        return sb.toString().trim()
    }

    @Synchronized
    fun clearNotes(context: Context, isBengali: Boolean): String {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().remove(KEY_NOTES).apply()
        return if (isBengali) "সব নোট মুছে ফেলা হয়েছে।" else "All notes have been cleared."
    }

    private fun getAllNotes(context: Context): List<NoteItem> {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val rawJson = prefs.getString(KEY_NOTES, "[]") ?: "[]"
        val result = mutableListOf<NoteItem>()
        try {
            val array = JSONArray(rawJson)
            for (i in 0 until array.length()) {
                val obj = array.getJSONObject(i)
                result.add(
                    NoteItem(
                        id = obj.optLong("id", 0L),
                        content = obj.optString("content", ""),
                        timestamp = obj.optLong("timestamp", 0L)
                    )
                )
            }
        } catch (_: Exception) {}
        return result
    }
}
