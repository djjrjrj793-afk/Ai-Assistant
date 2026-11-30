package com.jarvis.assistant.finance

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

data class Candle(val date: String, val close: Double)

sealed class StockResult {
    data class Success(val symbol: String, val candles: List<Candle>) : StockResult()
    data class Failure(val message: String) : StockResult()
}

object StockSymbols {
    private val PATTERN = Regex("^[A-Za-z0-9^][A-Za-z0-9.\\-]{0,11}$")

    /**
     * Normalizes a ticker for Stooq (lower-case, `.us` suffix assumed when none is given). Returns null for
     * anything that is not a plain ticker, so model output can never smuggle extra URL parts.
     */
    fun normalize(raw: String): String? {
        val s = raw.trim()
        if (!PATTERN.matches(s)) return null
        val lower = s.lowercase()
        return if (lower.contains('.')) lower else "$lower.us"
    }
}

object StooqCsv {
    /** Parses Stooq's daily CSV (`Date,Open,High,Low,Close,Volume`). Returns null if it is not price data. */
    fun parse(csv: String, maxRows: Int = 600): List<Candle>? {
        val lines = csv.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
        if (lines.size < 2) return null
        val header = lines[0].split(',').map { it.trim().lowercase() }
        val dateIdx = header.indexOf("date")
        val closeIdx = header.indexOf("close")
        if (dateIdx < 0 || closeIdx < 0) return null
        val candles = ArrayList<Candle>()
        for (line in lines.drop(1)) {
            val cells = line.split(',')
            if (cells.size <= maxOf(dateIdx, closeIdx)) continue
            val close = cells[closeIdx].trim().toDoubleOrNull() ?: continue
            val date = cells[dateIdx].trim()
            if (!Regex("^\\d{4}-\\d{2}-\\d{2}$").matches(date) || !close.isFinite() || close <= 0.0) continue
            candles.add(Candle(date, close))
        }
        if (candles.isEmpty()) return null
        return candles.sortedBy { it.date }.takeLast(maxRows)
    }
}

/** Fetches daily closes from Stooq's public CSV endpoint (no API key). Data may be delayed. */
class StockClient(
    private val http: OkHttpClient = OkHttpClient.Builder().callTimeout(15, TimeUnit.SECONDS).build(),
    private val baseUrl: String = "https://stooq.com/q/d/l/"
) {
    suspend fun fetchDaily(rawSymbol: String): StockResult = withContext(Dispatchers.IO) {
        val symbol = StockSymbols.normalize(rawSymbol)
            ?: return@withContext StockResult.Failure("That is not a valid ticker symbol.")
        val url = baseUrl.toHttpUrl().newBuilder()
            .addQueryParameter("s", symbol).addQueryParameter("i", "d").build()
        try {
            http.newCall(Request.Builder().url(url).build()).execute().use { response ->
                if (!response.isSuccessful) return@withContext StockResult.Failure("The price service returned HTTP ${response.code}.")
                val text = response.body?.string().orEmpty()
                val candles = StooqCsv.parse(text)
                    ?: return@withContext StockResult.Failure("No price data was returned for $symbol. Check the ticker (US tickers need no suffix).")
                StockResult.Success(symbol, candles)
            }
        } catch (_: java.net.SocketTimeoutException) {
            StockResult.Failure("The price service timed out, so no data was retrieved.")
        } catch (_: java.io.IOException) {
            StockResult.Failure("Could not reach the price service. Check the internet connection.")
        } catch (e: Exception) {
            StockResult.Failure("Price lookup failed (${e.javaClass.simpleName}).")
        }
    }
}
