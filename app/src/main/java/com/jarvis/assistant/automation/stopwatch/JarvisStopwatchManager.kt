package com.jarvis.assistant.automation.stopwatch

object JarvisStopwatchManager {
    @Volatile
    private var isRunning: Boolean = false
    @Volatile
    private var startTimeMillis: Long = 0L
    @Volatile
    private var accumulatedMillis: Long = 0L

    @Synchronized
    fun start(isBengali: Boolean): String {
        if (isRunning) {
            val elapsed = System.currentTimeMillis() - startTimeMillis + accumulatedMillis
            return if (isBengali) {
                "স্টপওয়াচ ইতিমধ্যেই চালু রয়েছে। চলমান সময়: ${formatTime(elapsed, true)}।"
            } else {
                "Stopwatch is already running. Elapsed: ${formatTime(elapsed, false)}."
            }
        }
        startTimeMillis = System.currentTimeMillis()
        isRunning = true
        return if (isBengali) "স্টপওয়াচ চালু করা হয়েছে।" else "Stopwatch started."
    }

    @Synchronized
    fun stop(isBengali: Boolean): String {
        if (!isRunning) {
            return if (isBengali) {
                if (accumulatedMillis > 0L) {
                    "স্টপওয়াচ আগেই থামানো রয়েছে। রেকর্ড করা সময়: ${formatTime(accumulatedMillis, true)}।"
                } else {
                    "স্টপওয়াচ চালু ছিল না।"
                }
            } else {
                "Stopwatch is not running."
            }
        }
        val elapsed = System.currentTimeMillis() - startTimeMillis + accumulatedMillis
        accumulatedMillis = elapsed
        isRunning = false
        return if (isBengali) {
            "স্টপওয়াচ থামানো হয়েছে। মোট সময়: ${formatTime(elapsed, true)}।"
        } else {
            "Stopwatch stopped. Total time: ${formatTime(elapsed, false)}."
        }
    }

    @Synchronized
    fun checkStatus(isBengali: Boolean): String {
        val elapsed = if (isRunning) {
            System.currentTimeMillis() - startTimeMillis + accumulatedMillis
        } else {
            accumulatedMillis
        }
        val statusText = if (isRunning) {
            if (isBengali) "চলমান" else "running"
        } else {
            if (isBengali) "বন্ধ" else "stopped"
        }
        return if (isBengali) {
            "স্টপওয়াচ স্ট্যাটাস: $statusText, সময়: ${formatTime(elapsed, true)}।"
        } else {
            "Stopwatch is $statusText, time: ${formatTime(elapsed, false)}."
        }
    }

    @Synchronized
    fun reset(isBengali: Boolean): String {
        isRunning = false
        startTimeMillis = 0L
        accumulatedMillis = 0L
        return if (isBengali) "স্টপওয়াচ শূন্যে রিসেট করা হয়েছে।" else "Stopwatch reset to zero."
    }

    private fun formatTime(millis: Long, isBengali: Boolean): String {
        val totalSec = millis / 1000
        val min = totalSec / 60
        val sec = totalSec % 60
        val tenths = (millis % 1000) / 100

        val bnDigits = "০১২৩৪৫৬৭৮৯"
        fun bn(n: Long) = n.toString().map { if (it in '0'..'9') bnDigits[it - '0'] else it }.joinToString("")

        return if (isBengali) {
            if (min > 0) "${bn(min)} মিনিট ${bn(sec)}.${bn(tenths)} সেকেন্ড"
            else "${bn(sec)}.${bn(tenths)} সেকেন্ড"
        } else {
            if (min > 0) "$min min $sec.${tenths}s"
            else "$sec.${tenths}s"
        }
    }
}
