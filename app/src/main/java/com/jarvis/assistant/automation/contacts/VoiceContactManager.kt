package com.jarvis.assistant.automation.contacts

import android.content.Context
import com.jarvis.assistant.util.ContactCaller

object VoiceContactManager {

    fun callContact(context: Context, rawTarget: String, isBengali: Boolean): String {
        val cleanName = cleanBengaliContactName(rawTarget)
        if (cleanName.isBlank()) {
            return if (isBengali) "কার সাথে কথা বলতে চান নাম বলুন।" else "Please specify who you want to call."
        }

        val result = ContactCaller.callContact(context, cleanName)
        return when (result) {
            is ContactCaller.CallResult.Success -> {
                if (isBengali) "${result.contact.name}-কে কল করা হচ্ছে..." else "Calling ${result.contact.name}..."
            }
            is ContactCaller.CallResult.NoMatch -> {
                if (isBengali) "\"$cleanName\" নামের কোনো কন্ট্যাক্ট খুঁজে পাওয়া যায়নি।" else "No contact found for \"$cleanName\"."
            }
            is ContactCaller.CallResult.MultipleMatches -> {
                if (isBengali) "\"$cleanName\" নামে একাধিক কন্ট্যাক্ট পাওয়া গেছে।" else "Multiple contacts found for \"$cleanName\"."
            }
            is ContactCaller.CallResult.MissingContactsPermission -> {
                if (isBengali) "কন্ট্যাক্ট খোঁজার জন্য কন্ট্যাক্ট পারমিশন প্রয়োজন।" else "Contacts permission is required to look up contacts."
            }
            is ContactCaller.CallResult.MissingCallPermission -> {
                if (isBengali) "কল দেওয়ার জন্য ফোন কল পারমিশন প্রয়োজন।" else "Phone call permission is required to place calls."
            }
            is ContactCaller.CallResult.CallFailed -> {
                if (isBengali) "কল সম্পন্ন করা যায়নি।" else "Failed to place call."
            }
        }
    }

    fun lookupNumber(context: Context, rawTarget: String, isBengali: Boolean): String {
        val cleanName = cleanBengaliContactName(rawTarget)
        if (cleanName.isBlank()) {
            return if (isBengali) "কার নাম্বার জানতে চান নাম বলুন।" else "Please specify whose number you want."
        }

        val matches = ContactCaller.findMatches(context, cleanName)
        if (matches.isEmpty()) {
            return if (isBengali) "\"$cleanName\" নামের কোনো কন্ট্যাক্ট খুঁজে পাওয়া যায়নি।" else "No contact found for \"$cleanName\"."
        }

        val match = matches.first()
        val bnDigits = "০১২৩৪৫৬৭৮৯"
        fun bn(s: String) = s.map { if (it in '0'..'9') bnDigits[it - '0'] else it }.joinToString("")

        return if (isBengali) {
            "${match.name}-এর ফোন নাম্বার হলো: ${bn(match.number)}।"
        } else {
            "${match.name}'s phone number is: ${match.number}."
        }
    }

    private fun cleanBengaliContactName(raw: String): String {
        var clean = raw.trim()
        clean = clean.replace(Regex("(?i)^(call|phone|dial|to)\\s+"), "")
        clean = clean.replace(Regex("(?i)\\s+(please|now)$"), "")
        clean = clean.removeSuffix("কে").removeSuffix(" কে")
            .removeSuffix("ের").removeSuffix(" এর")
            .removeSuffix("র")
            .trim()
        return clean
    }
}
