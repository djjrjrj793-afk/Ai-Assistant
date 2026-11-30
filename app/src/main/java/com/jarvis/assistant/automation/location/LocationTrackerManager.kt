package com.jarvis.assistant.automation.location

import android.content.Context
import android.content.pm.PackageManager
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import androidx.core.content.ContextCompat
import java.util.Locale

object LocationTrackerManager {

    fun getCurrentLocationReport(context: Context, isBengali: Boolean): String {
        val hasFine = ContextCompat.checkSelfPermission(context, android.Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val hasCoarse = ContextCompat.checkSelfPermission(context, android.Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

        if (!hasFine && !hasCoarse) {
            return if (isBengali) "আপনার অবস্থান জানার জন্য লোকেশন পারমিশন প্রয়োজন।" else "Location permission is required to detect your location."
        }

        val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
        if (lm == null) {
            return if (isBengali) "লোকেশন সার্ভিস পাওয়া যায়নি।" else "Location service unavailable."
        }

        var bestLocation: Location? = null
        try {
            if (lm.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
                bestLocation = lm.getLastKnownLocation(LocationManager.GPS_PROVIDER)
            }
            if (bestLocation == null && lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) {
                bestLocation = lm.getLastKnownLocation(LocationManager.NETWORK_PROVIDER)
            }
            if (bestLocation == null && lm.isProviderEnabled(LocationManager.PASSIVE_PROVIDER)) {
                bestLocation = lm.getLastKnownLocation(LocationManager.PASSIVE_PROVIDER)
            }
        } catch (_: Exception) {}

        if (bestLocation == null) {
            return if (isBengali) "বর্তমান জিপিএস লোকেশন পাওয়া যায়নি। ফোনের জিপিএস অন আছে কিনা দেখুন।" else "Could not retrieve GPS location. Please ensure Location is enabled."
        }

        val lat = bestLocation.latitude
        val lon = bestLocation.longitude

        var addressLine: String? = null
        try {
            val geocoder = Geocoder(context, if (isBengali) Locale("bn", "BD") else Locale.ENGLISH)
            val addresses = geocoder.getFromLocation(lat, lon, 1)
            if (!addresses.isNullOrEmpty()) {
                val addr = addresses[0]
                val subLocality = addr.subLocality ?: addr.featureName
                val locality = addr.locality ?: addr.subAdminArea
                val country = addr.countryName
                val parts = listOfNotNull(subLocality, locality, country).filter { it.isNotBlank() }
                if (parts.isNotEmpty()) {
                    addressLine = parts.joinToString(", ")
                }
            }
        } catch (_: Exception) {}

        val bnDigits = "০১২৩৪৫৬৭৮৯"
        fun bn(n: Double): String {
            val formatted = String.format(Locale.US, "%.2f", n)
            return formatted.map { if (it in '0'..'9') bnDigits[it - '0'] else it }.joinToString("")
        }

        return if (isBengali) {
            if (!addressLine.isNullOrBlank()) {
                "আপনি বর্তমানে $addressLine এলাকায় আছেন। জিপিএস কোঅর্ডিনেট: ${bn(lat)}, ${bn(lon)}।"
            } else {
                "আপনার বর্তমান জিপিএস কোঅর্ডিনেট: ${bn(lat)}, ${bn(lon)}।"
            }
        } else {
            if (!addressLine.isNullOrBlank()) {
                String.format(Locale.US, "You are currently near %s. Coordinates: %.2f, %.2f.", addressLine, lat, lon)
            } else {
                String.format(Locale.US, "Current coordinates: %.2f, %.2f.", lat, lon)
            }
        }
    }
}
