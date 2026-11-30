package com.jarvis.assistant.finance

/** Standard technical indicators over a series of closing prices (oldest first). Pure and unit-tested. */
object Indicators {
    const val MIN_PERIOD = 2
    const val MAX_PERIOD = 200

    /** Simple moving average. Entries before the first full window are null. */
    fun sma(values: List<Double>, period: Int): List<Double?> {
        require(period in MIN_PERIOD..MAX_PERIOD) { "period out of range" }
        val out = arrayOfNulls<Double>(values.size)
        var sum = 0.0
        for (i in values.indices) {
            sum += values[i]
            if (i >= period) sum -= values[i - period]
            if (i >= period - 1) out[i] = sum / period
        }
        return out.toList()
    }

    /** Exponential moving average seeded with the SMA of the first [period] values (k = 2 / (period + 1)). */
    fun ema(values: List<Double>, period: Int): List<Double?> {
        require(period in MIN_PERIOD..MAX_PERIOD) { "period out of range" }
        val out = arrayOfNulls<Double>(values.size)
        if (values.size < period) return out.toList()
        val k = 2.0 / (period + 1)
        var prev = values.take(period).sum() / period
        out[period - 1] = prev
        for (i in period until values.size) {
            prev = values[i] * k + prev * (1 - k)
            out[i] = prev
        }
        return out.toList()
    }

    /** Wilder's RSI. The first value appears at index [period]; it needs at least period + 1 prices. */
    fun rsi(values: List<Double>, period: Int = 14): List<Double?> {
        require(period in MIN_PERIOD..MAX_PERIOD) { "period out of range" }
        val out = arrayOfNulls<Double>(values.size)
        if (values.size <= period) return out.toList()
        var avgGain = 0.0
        var avgLoss = 0.0
        for (i in 1..period) {
            val change = values[i] - values[i - 1]
            if (change > 0) avgGain += change else avgLoss -= change
        }
        avgGain /= period
        avgLoss /= period
        out[period] = rsiValue(avgGain, avgLoss)
        for (i in period + 1 until values.size) {
            val change = values[i] - values[i - 1]
            val gain = if (change > 0) change else 0.0
            val loss = if (change < 0) -change else 0.0
            avgGain = (avgGain * (period - 1) + gain) / period
            avgLoss = (avgLoss * (period - 1) + loss) / period
            out[i] = rsiValue(avgGain, avgLoss)
        }
        return out.toList()
    }

    private fun rsiValue(avgGain: Double, avgLoss: Double): Double = when {
        avgLoss == 0.0 && avgGain == 0.0 -> 50.0
        avgLoss == 0.0 -> 100.0
        else -> 100.0 - 100.0 / (1.0 + avgGain / avgLoss)
    }
}
