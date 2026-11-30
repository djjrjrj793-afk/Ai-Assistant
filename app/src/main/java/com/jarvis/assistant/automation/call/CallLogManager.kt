package com.jarvis.assistant.automation.call

import android.content.Context
import android.content.pm.PackageManager
import android.provider.CallLog
import androidx.core.content.ContextCompat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object CallLogManager {

    data class CallLogEntry(
        val name: String?,
        val number: String,
        val type: Int,
        val timestamp: Long
    )

    fun getRecentCallsReport(context: Context, missedOnly: Boolean, isBengali: Boolean): String {
        if (ContextCompat.checkSelfPermission(context, android.Manifest.permission.READ_CALL_LOG) != PackageManager.PERMISSION_GRANTED) {
            return if (isBengali) "কল হিস্ট্রি চেক করার জন্য কল লগ পারমিশন প্রয়োজন।" else "Call log permission is required to check call history."
        }

        val entries = mutableListOf<CallLogEntry>()
        val projection = arrayOf(
            CallLog.Calls.CACHED_NAME,
            CallLog.Calls.NUMBER,
            CallLog.Calls.TYPE,
            CallLog.Calls.DATE
        )

        val selection = if (missedOnly) "${CallLog.Calls.TYPE} = ${CallLog.Calls.MISSED_TYPE}" else null
        val sortOrder = "${CallLog.Calls.DATE} DESC LIMIT 5"

        try {
            val cursor = context.contentResolver.query(
                CallLog.Calls.CONTENT_URI,
                projection,
                selection,
                null,
                sortOrder
            )

            cursor?.use {
                val nameIdx = it.getColumnIndex(CallLog.Calls.CACHED_NAME)
                val numIdx = it.getColumnIndex(CallLog.Calls.NUMBER)
                val typeIdx = it.getColumnIndex(CallLog.Calls.TYPE)
                val dateIdx = it.getColumnIndex(CallLog.Calls.DATE)

                while (it.moveToNext()) {
                    val name = if (nameIdx != -1) it.getString(nameIdx) else null
                    val number = if (numIdx != -1) it.getString(numIdx) ?: "Unknown" else "Unknown"
                    val type = if (typeIdx != -1) it.getInt(typeIdx) else CallLog.Calls.INCOMING_TYPE
                    val date = if (dateIdx != -1) it.getLong(dateIdx) else 0L

                    entries.add(CallLogEntry(name, number, type, date))
                }
            }
        } catch (e: Exception) {
            return if (isBengali) "কল লগ লোড করতে সমস্যা হয়েছে।" else "Error reading call logs."
        }

        if (entries.isEmpty()) {
            return if (missedOnly) {
                if (isBengali) "আপনার কোনো মিসড কল নেই।" else "You have no missed calls."
            } else {
                if (isBengali) "কোনো সাম্প্রতিক কল পাওয়া যায়নি।" else "No recent calls found."
            }
        }

        val bnDigits = "০১২৩৪৫৬৭৮৯"
        fun bn(n: Int): String = n.toString().map { if (it in '0'..'9') bnDigits[it - '0'] else it }.joinToString("")

        val now = System.currentTimeMillis()
        val sb = StringBuilder()

        if (isBengali) {
            val title = if (missedOnly) "আপনার মোট ${bn(entries.size)}টি মিসড কল রয়েছে:\n" else "সাম্প্রতিক কল হিস্ট্রি:\n"
            sb.append(title)
            entries.forEachIndexed { i, entry ->
                val caller = entry.name ?: entry.number
                val diffMin = ((now - entry.timestamp) / 60000).toInt()
                val timeStr = when {
                    diffMin < 2 -> "এইমাত্র"
                    diffMin < 60 -> "${bn(diffMin)} মিনিট আগে"
                    diffMin < 1440 -> "${bn(diffMin / 60)} ঘণ্টা আগে"
                    else -> SimpleDateFormat("d MMM, h:mm a", Locale.US).format(Date(entry.timestamp))
                }
                val typeStr = when (entry.type) {
                    CallLog.Calls.MISSED_TYPE -> "মিসড কল"
                    CallLog.Calls.OUTGOING_TYPE -> "আউটগোয়িং কল"
                    else -> "ইনকামিং কল"
                }
                sb.append("${bn(i + 1)}. $caller ($typeStr, $timeStr)\n")
            }
        } else {
            val title = if (missedOnly) "You have ${entries.size} missed call(s):\n" else "Recent call history:\n"
            sb.append(title)
            entries.forEachIndexed { i, entry ->
                val caller = entry.name ?: entry.number
                val diffMin = ((now - entry.timestamp) / 60000).toInt()
                val timeStr = when {
                    diffMin < 2 -> "just now"
                    diffMin < 60 -> "$diffMin mins ago"
                    diffMin < 1440 -> "${diffMin / 60} hrs ago"
                    else -> SimpleDateFormat("d MMM, h:mm a", Locale.US).format(Date(entry.timestamp))
                }
                val typeStr = when (entry.type) {
                    CallLog.Calls.MISSED_TYPE -> "Missed"
                    CallLog.Calls.OUTGOING_TYPE -> "Outgoing"
                    else -> "Incoming"
                }
                sb.append("${i + 1}. $caller ($typeStr, $timeStr)\n")
            }
        }

        return sb.toString().trim()
    }
}
