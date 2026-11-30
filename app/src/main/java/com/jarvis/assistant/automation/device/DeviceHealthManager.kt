package com.jarvis.assistant.automation.device

import android.app.ActivityManager
import android.content.Context
import android.os.Environment
import android.os.StatFs
import java.util.Locale

object DeviceHealthManager {

    fun getMemoryAndStorageReport(context: Context, isBengali: Boolean): String {
        return try {
            // Storage calculation
            val dataDir = Environment.getDataDirectory()
            val statFs = StatFs(dataDir.path)
            val blockSize = statFs.blockSizeLong
            val totalBlocks = statFs.blockCountLong
            val availableBlocks = statFs.availableBlocksLong

            val totalStorageGb = (totalBlocks * blockSize) / (1024.0 * 1024.0 * 1024.0)
            val freeStorageGb = (availableBlocks * blockSize) / (1024.0 * 1024.0 * 1024.0)

            // RAM calculation
            val actManager = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            val memInfo = ActivityManager.MemoryInfo()
            actManager?.getMemoryInfo(memInfo)

            val totalRamGb = memInfo.totalMem / (1024.0 * 1024.0 * 1024.0)
            val availRamGb = memInfo.availMem / (1024.0 * 1024.0 * 1024.0)

            val bnDigits = "০১২৩৪৫৬৭৮৯"
            fun toBn(d: Double): String {
                val formatted = String.format(Locale.US, "%.1f", d)
                return formatted.map { ch ->
                    val idx = ch - '0'
                    if (idx in 0..9) bnDigits[idx] else ch
                }.joinToString("")
            }

            if (isBengali) {
                "আপনার ফোনে মোট ${toBn(totalStorageGb)} জিবি স্টোরেজের মধ্যে ${toBn(freeStorageGb)} জিবি খালি আছে। এবং ${toBn(totalRamGb)} জিবি র‍্যামের মধ্যে ${toBn(availRamGb)} জিবি ফ্রি রয়েছে।"
            } else {
                String.format(
                    Locale.US,
                    "Device has %.1f GB free out of %.1f GB storage, and %.1f GB available out of %.1f GB RAM.",
                    freeStorageGb, totalStorageGb, availRamGb, totalRamGb
                )
            }
        } catch (e: Exception) {
            if (isBengali) "ডিভাইস মেমোরি তথ্য চেক করা সম্ভব হয়নি।" else "Unable to retrieve device memory status."
        }
    }
}
