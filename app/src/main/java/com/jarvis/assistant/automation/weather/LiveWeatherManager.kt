package com.jarvis.assistant.automation.weather

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

object LiveWeatherManager {

    suspend fun getWeatherReport(isBengali: Boolean): String = withContext(Dispatchers.IO) {
        val apiUrl = "https://api.open-meteo.com/v1/forecast?latitude=23.8103&longitude=90.4125&current=temperature_2m,relative_humidity_2m,weather_code,wind_speed_10m&hourly=precipitation_probability&forecast_days=1&timezone=Asia%2FDhaka"

        try {
            val url = URL(apiUrl)
            val connection = url.openConnection() as HttpURLConnection
            connection.connectTimeout = 3000
            connection.readTimeout = 3000
            connection.requestMethod = "GET"

            if (connection.responseCode == HttpURLConnection.HTTP_OK) {
                val reader = BufferedReader(InputStreamReader(connection.inputStream))
                val response = reader.readText()
                reader.close()

                val root = JSONObject(response)
                val current = root.getJSONObject("current")
                val temp = current.getDouble("temperature_2m")
                val humidity = current.getInt("relative_humidity_2m")
                val weatherCode = current.getInt("weather_code")
                val windSpeed = current.getDouble("wind_speed_10m")

                var rainProb = 0
                if (root.has("hourly")) {
                    val hourly = root.getJSONObject("hourly")
                    if (hourly.has("precipitation_probability")) {
                        val probs = hourly.getJSONArray("precipitation_probability")
                        var maxProb = 0
                        for (i in 0 until probs.length()) {
                            val p = probs.getInt(i)
                            if (p > maxProb) maxProb = p
                        }
                        rainProb = maxProb
                    }
                }

                val conditionBn = when (weatherCode) {
                    0 -> "আকাশ পুরোপুরি পরিষ্কার"
                    1, 2, 3 -> "আকাশ আংশিক মেঘলা"
                    45, 48 -> "কুয়াশাচ্ছন্ন পরিবেশ"
                    51, 53, 55 -> "হালকা গুঁড়ি গুঁড়ি বৃষ্টি"
                    61, 63, 65 -> "বৃষ্টির সম্ভাবনা রয়েছে"
                    80, 81, 82 -> "বিক্ষিপ্ত বৃষ্টির ধারা"
                    95, 96, 99 -> "বজ্রসহ বৃষ্টি"
                    else -> "স্বাভাবিক আবহাওয়া"
                }

                val conditionEn = when (weatherCode) {
                    0 -> "Clear sky"
                    1, 2, 3 -> "Partly cloudy"
                    45, 48 -> "Foggy"
                    51, 53, 55 -> "Light drizzle"
                    61, 63, 65 -> "Rainy conditions"
                    80, 81, 82 -> "Rain showers"
                    95, 96, 99 -> "Thunderstorm"
                    else -> "Normal weather"
                }

                val bnDigits = "০১২৩৪৫৬৭৮৯"
                fun bn(n: Number): String {
                    val formatted = if (n is Double) String.format(Locale.US, "%.0f", n) else n.toString()
                    return formatted.map { if (it in '0'..'9') bnDigits[it - '0'] else it }.joinToString("")
                }

                return@withContext if (isBengali) {
                    "বর্তমানে ঢাকার তাপমাত্রা ${bn(temp)} ডিগ্রি সেলসিয়াস, আর্দ্রতা ${bn(humidity)}% এবং $conditionBn। আজকের সর্বোচ্চ বৃষ্টির সম্ভাবনা ${bn(rainProb)}%।"
                } else {
                    String.format(
                        Locale.US,
                        "Current temperature is %.0f°C with %d%% humidity, %s. Rain probability is %d%%.",
                        temp, humidity, conditionEn, rainProb
                    )
                }
            }
        } catch (_: Exception) {}

        // Fallback response if offline
        return@withContext if (isBengali) {
            "বর্তমানে লাইভ আবহাওয়া সার্ভারের সাথে যোগাযোগ করা যায়নি। ইন্টারনেট সংযোগ সক্রিয় আছে কিনা যাচাই করুন।"
        } else {
            "Unable to fetch live weather forecast right now. Please check your internet connection."
        }
    }
}
