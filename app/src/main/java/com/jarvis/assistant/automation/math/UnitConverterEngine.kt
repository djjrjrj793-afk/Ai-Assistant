package com.jarvis.assistant.automation.math

import java.util.Locale

object UnitConverterEngine {

    fun convert(input: String, isBengali: Boolean): String {
        val bnDigits = "০১২৩৪৫৬৭৮৯"
        val convertedInput = input.map { ch ->
            val idx = bnDigits.indexOf(ch)
            if (idx != -1) ('0' + idx) else ch
        }.joinToString("").lowercase(Locale.ROOT).trim()

        val numRegex = Regex("([0-9]+(?:\\.[0-9]+)?)")
        val numMatch = numRegex.find(convertedInput)
        val value = numMatch?.groupValues?.get(1)?.toDoubleOrNull() ?: 1.0

        fun toBnStr(num: Double): String {
            val formatted = if (num % 1.0 == 0.0) {
                num.toLong().toString()
            } else {
                String.format(Locale.US, "%.2f", num).trimEnd('0').trimEnd('.')
            }
            return formatted.map { ch ->
                val idx = ch - '0'
                if (idx in 0..9) bnDigits[idx] else ch
            }.joinToString("")
        }

        fun toEnStr(num: Double): String {
            return if (num % 1.0 == 0.0) {
                num.toLong().toString()
            } else {
                String.format(Locale.US, "%.2f", num).trimEnd('0').trimEnd('.')
            }
        }

        // Distance: km <-> meter
        if ((convertedInput.contains("কিলোমিটার") || convertedInput.contains("কিমি") || convertedInput.contains("km")) &&
            (convertedInput.contains("মিটার") || convertedInput.contains("meter"))) {
            return if (convertedInput.contains("কত মিটার") || convertedInput.contains("to meter") || convertedInput.contains("in meter")) {
                val res = value * 1000.0
                if (isBengali) "${toBnStr(value)} কিলোমিটার সমান ${toBnStr(res)} মিটার।"
                else "$value km = ${toEnStr(res)} meters."
            } else {
                val res = value / 1000.0
                if (isBengali) "${toBnStr(value)} মিটার সমান ${toBnStr(res)} কিলোমিটার।"
                else "$value meters = ${toEnStr(res)} km."
            }
        }

        // Distance: km <-> mile
        if ((convertedInput.contains("কিলোমিটার") || convertedInput.contains("কিমি") || convertedInput.contains("km")) &&
            (convertedInput.contains("মাইল") || convertedInput.contains("mile"))) {
            return if (convertedInput.contains("কত মাইল") || convertedInput.contains("to mile")) {
                val res = value / 1.60934
                if (isBengali) "${toBnStr(value)} কিলোমিটার সমান ${toBnStr(res)} মাইল।"
                else "$value km = ${toEnStr(res)} miles."
            } else {
                val res = value * 1.60934
                if (isBengali) "${toBnStr(value)} মাইল সমান ${toBnStr(res)} কিলোমিটার।"
                else "$value miles = ${toEnStr(res)} km."
            }
        }

        // Weight: kg <-> gram
        if ((convertedInput.contains("কেজি") || convertedInput.contains("কিলোগ্রাম") || convertedInput.contains("kg")) &&
            (convertedInput.contains("গ্রাম") || convertedInput.contains("gram"))) {
            return if (convertedInput.contains("কত গ্রাম") || convertedInput.contains("to gram") || convertedInput.contains("in gram")) {
                val res = value * 1000.0
                if (isBengali) "${toBnStr(value)} কেজি সমান ${toBnStr(res)} গ্রাম।"
                else "$value kg = ${toEnStr(res)} grams."
            } else {
                val res = value / 1000.0
                if (isBengali) "${toBnStr(value)} গ্রাম সমান ${toBnStr(res)} কেজি।"
                else "$value grams = ${toEnStr(res)} kg."
            }
        }

        // Currency: USD <-> BDT
        if ((convertedInput.contains("ডলার") || convertedInput.contains("dollar")) &&
            (convertedInput.contains("টাকা") || convertedInput.contains("bdt") || convertedInput.contains("taka"))) {
            val rate = 122.0 // standard benchmark rate
            return if (convertedInput.contains("কত টাকা") || convertedInput.contains("to taka") || convertedInput.contains("to bdt")) {
                val res = value * rate
                if (isBengali) "${toBnStr(value)} ডলার সমান আনুমানিক ${toBnStr(res)} টাকা।"
                else "$value USD = approx ${toEnStr(res)} BDT."
            } else {
                val res = value / rate
                if (isBengali) "${toBnStr(value)} টাকা সমান আনুমানিক ${toBnStr(res)} ডলার।"
                else "$value BDT = approx ${toEnStr(res)} USD."
            }
        }

        // Temperature: Celsius <-> Fahrenheit
        if ((convertedInput.contains("সেলসিয়াস") || convertedInput.contains("celsius")) &&
            (convertedInput.contains("ফারেনহাইট") || convertedInput.contains("fahrenheit"))) {
            return if (convertedInput.contains("কত ফারেনহাইট") || convertedInput.contains("to fahrenheit")) {
                val res = (value * 9.0 / 5.0) + 32.0
                if (isBengali) "${toBnStr(value)} ডিগ্রি সেলসিয়াস সমান ${toBnStr(res)} ডিগ্রি ফারেনহাইট।"
                else "$value °C = ${toEnStr(res)} °F."
            } else {
                val res = (value - 32.0) * 5.0 / 9.0
                if (isBengali) "${toBnStr(value)} ডিগ্রি ফারেনহাইট সমান ${toBnStr(res)} ডিগ্রি সেলসিয়াস।"
                else "$value °F = ${toEnStr(res)} °C."
            }
        }

        // Storage: GB <-> MB
        if ((convertedInput.contains("জিবি") || convertedInput.contains("gb")) &&
            (convertedInput.contains("এমবি") || convertedInput.contains("mb"))) {
            return if (convertedInput.contains("কত এমবি") || convertedInput.contains("to mb")) {
                val res = value * 1024.0
                if (isBengali) "${toBnStr(value)} জিবি সমান ${toBnStr(res)} এমবি।"
                else "$value GB = ${toEnStr(res)} MB."
            } else {
                val res = value / 1024.0
                if (isBengali) "${toBnStr(value)} এমবি সমান ${toBnStr(res)} জিবি।"
                else "$value MB = ${toEnStr(res)} GB."
            }
        }

        return if (isBengali) "রূপান্তর করার এককটি শনাক্ত করা যায়নি।" else "Unsupported conversion units."
    }
}
