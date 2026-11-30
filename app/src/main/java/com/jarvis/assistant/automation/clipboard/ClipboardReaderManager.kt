package com.jarvis.assistant.automation.clipboard

import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context

object ClipboardReaderManager {

    fun readClipboard(context: Context, isBengali: Boolean): String {
        return try {
            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            if (clipboard == null || !clipboard.hasPrimaryClip()) {
                return if (isBengali) "ক্লিপবোর্ডে কোনো লেখা কপি করা নেই।" else "Clipboard is empty."
            }

            val clip = clipboard.primaryClip
            if (clip != null && clip.itemCount > 0) {
                val item = clip.getItemAt(0)
                val text = item.text?.toString()?.trim()
                if (!text.isNullOrBlank()) {
                    if (isBengali) {
                        "ক্লিপবোর্ডে কপি করা রয়েছে: $text"
                    } else {
                        "Clipboard contains: $text"
                    }
                } else {
                    if (isBengali) "ক্লিপবোর্ডে কোনো টেক্সট বা লেখা নেই।" else "No text found in clipboard."
                }
            } else {
                if (isBengali) "ক্লিপবোর্ডে কোনো লেখা কপি করা নেই।" else "Clipboard is empty."
            }
        } catch (e: Exception) {
            if (isBengali) "ক্লিপবোর্ড পড়া সম্ভব হয়নি।" else "Unable to read clipboard."
        }
    }
}
