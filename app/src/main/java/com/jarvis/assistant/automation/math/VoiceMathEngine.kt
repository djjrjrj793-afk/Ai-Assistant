package com.jarvis.assistant.automation.math

import com.jarvis.assistant.automation.command.CommandParser
import java.text.DecimalFormat

object VoiceMathEngine {

    fun calculate(expression: String, isBengali: Boolean): String? {
        val clean = expression.lowercase().trim()

        // 1. Percentage: "[n1] এর [n2] পার্সেন্ট" or "[n1] percent of [n2]"
        val pctPattern1 = Regex("([০-৯0-9.]+)\\s*(?:এর|of)\\s*([০-৯0-9.]+)\\s*(?:পার্সেন্ট|শতাংশ|%|percent)", RegexOption.IGNORE_CASE)
        val matchPct1 = pctPattern1.find(clean)
        if (matchPct1 != null) {
            val base = parseNumber(matchPct1.groupValues[1]) ?: return null
            val pct = parseNumber(matchPct1.groupValues[2]) ?: return null
            val res = (base * pct) / 100.0
            return formatResult(res, isBengali)
        }

        val pctPattern2 = Regex("([০-৯0-9.]+)\\s*(?:পার্সেন্ট|শতাংশ|%|percent)\\s*(?:of|এর)\\s*([০-৯0-9.]+)", RegexOption.IGNORE_CASE)
        val matchPct2 = pctPattern2.find(clean)
        if (matchPct2 != null) {
            val pct = parseNumber(matchPct2.groupValues[1]) ?: return null
            val base = parseNumber(matchPct2.groupValues[2]) ?: return null
            val res = (base * pct) / 100.0
            return formatResult(res, isBengali)
        }

        // 2. Addition
        val addPattern = Regex("([০-৯0-9.]+)\\s*(?:\\+|যোগ|প্লাস|plus)\\s*([০-৯0-9.]+)", RegexOption.IGNORE_CASE)
        val matchAdd = addPattern.find(clean)
        if (matchAdd != null) {
            val n1 = parseNumber(matchAdd.groupValues[1]) ?: return null
            val n2 = parseNumber(matchAdd.groupValues[2]) ?: return null
            return formatResult(n1 + n2, isBengali)
        }

        // 3. Subtraction
        val subPattern = Regex("([০-৯0-9.]+)\\s*(?:\\-|বিয়োগ|মাইনাস|minus)\\s*([০-৯0-9.]+)", RegexOption.IGNORE_CASE)
        val matchSub = subPattern.find(clean)
        if (matchSub != null) {
            val n1 = parseNumber(matchSub.groupValues[1]) ?: return null
            val n2 = parseNumber(matchSub.groupValues[2]) ?: return null
            return formatResult(n1 - n2, isBengali)
        }

        // 4. Multiplication
        val mulPattern = Regex("([০-৯0-9.]+)\\s*(?:\\*|x|গুণ|পূরণ|ইনটু|into|times|multiplied\\s+by)\\s*([০-৯0-9.]+)", RegexOption.IGNORE_CASE)
        val matchMul = mulPattern.find(clean)
        if (matchMul != null) {
            val n1 = parseNumber(matchMul.groupValues[1]) ?: return null
            val n2 = parseNumber(matchMul.groupValues[2]) ?: return null
            return formatResult(n1 * n2, isBengali)
        }

        // 5. Division
        val divPattern = Regex("([০-৯0-9.]+)\\s*(?:\\/|ভাগ|ডিভাইডেড|divided\\s+by)\\s*([০-৯0-9.]+)", RegexOption.IGNORE_CASE)
        val matchDiv = divPattern.find(clean)
        if (matchDiv != null) {
            val n1 = parseNumber(matchDiv.groupValues[1]) ?: return null
            val n2 = parseNumber(matchDiv.groupValues[2]) ?: return null
            if (n2 == 0.0) {
                return if (isBengali) "শূন্য দিয়ে ভাগ করা সম্ভব নয়।" else "Cannot divide by zero."
            }
            return formatResult(n1 / n2, isBengali)
        }

        return null
    }

    private fun parseNumber(token: String): Double? {
        val bnDigits = "০১২৩৪৫৬৭৮৯"
        val converted = token.map { ch ->
            val idx = bnDigits.indexOf(ch)
            if (idx != -1) ('0' + idx) else ch
        }.joinToString("")
        return converted.trim().toDoubleOrNull()
    }

    private fun formatResult(num: Double, isBengali: Boolean): String {
        val df = DecimalFormat("#.##")
        val formattedStr = df.format(num)
        return if (isBengali) {
            val bnStr = toBengaliDigits(formattedStr)
            "হিসাবের ফলাফল হলো $bnStr।"
        } else {
            "The calculation result is $formattedStr."
        }
    }

    private fun toBengaliDigits(numStr: String): String {
        val bnDigits = charArrayOf('০', '১', '২', '৩', '৪', '৫', '৬', '৭', '৮', '৯')
        return numStr.map { if (it in '0'..'9') bnDigits[it - '0'] else it }.joinToString("")
    }
}
