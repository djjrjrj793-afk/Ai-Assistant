package com.jarvis.assistant.automation.network

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.InetSocketAddress
import java.net.Socket

object NetworkInspectorManager {

    suspend fun checkNetworkAndSpeed(context: Context, isBengali: Boolean): String = withContext(Dispatchers.IO) {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        if (cm == null) {
            return@withContext if (isBengali) "কানেক্টিভিটি সার্ভিস পাওয়া যায়নি।" else "Connectivity service unavailable."
        }

        var isConnected = false
        var connectionType = if (isBengali) "অজানা" else "Unknown"

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            val activeNet = cm.activeNetwork
            val caps = cm.getNetworkCapabilities(activeNet)
            if (caps != null && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) {
                isConnected = true
                connectionType = when {
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> if (isBengali) "ওয়াইফাই" else "Wi-Fi"
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> if (isBengali) "মোবাইল ডাটা" else "Mobile Data"
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> if (isBengali) "ইথারনেট" else "Ethernet"
                    else -> if (isBengali) "ইন্টারনেট" else "Internet"
                }
            }
        } else {
            @Suppress("DEPRECATION")
            val netInfo = cm.activeNetworkInfo
            if (netInfo != null && netInfo.isConnected) {
                isConnected = true
                connectionType = if (netInfo.type == ConnectivityManager.TYPE_WIFI) {
                    if (isBengali) "ওয়াইফাই" else "Wi-Fi"
                } else {
                    if (isBengali) "মোবাইল ডাটা" else "Mobile Data"
                }
            }
        }

        if (!isConnected) {
            return@withContext if (isBengali) {
                "বর্তমানে কোনো ইন্টারনেট সংযোগ সক্রিয় নেই। দয়া করে ওয়াইফাই বা মোবাইল ডাটা চালু করুন।"
            } else {
                "No active internet connection. Please turn on Wi-Fi or mobile data."
            }
        }

        // Measure live ping latency
        val pingMs = measurePing()

        val bnDigits = "০১২৩৪৫৬৭৮৯"
        fun bn(n: Long) = n.toString().map { if (it in '0'..'9') bnDigits[it - '0'] else it }.joinToString("")

        return@withContext if (isBengali) {
            if (pingMs > 0) {
                val speedQuality = when {
                    pingMs < 40 -> "অসাধারণ ও সুপারফাস্ট"
                    pingMs < 90 -> "স্থিতিশীল ও ভালো"
                    else -> "কিছুটা ধীরগতির"
                }
                "আপনার $connectionType ইন্টারনেট সক্রিয় রয়েছে। পিং রেট ${bn(pingMs)} মিলিসেকেন্ড এবং নেটওয়ার্ক সংযোগ $speedQuality।"
            } else {
                "আপনার $connectionType সংযোগ সক্রিয় আছে, কিন্তু পিং টেস্টে সাড়া মেলেনি।"
            }
        } else {
            if (pingMs > 0) {
                "Your $connectionType is active. Latency is ${pingMs}ms and connection is stable."
            } else {
                "Your $connectionType is connected, but ping response timed out."
            }
        }
    }

    private fun measurePing(): Long {
        val targets = listOf(
            InetSocketAddress("1.1.1.1", 53),
            InetSocketAddress("8.8.8.8", 53)
        )
        for (target in targets) {
            try {
                val startTime = System.currentTimeMillis()
                Socket().use { socket ->
                    socket.connect(target, 1200)
                }
                return System.currentTimeMillis() - startTime
            } catch (_: Exception) {}
        }
        return -1L
    }
}
