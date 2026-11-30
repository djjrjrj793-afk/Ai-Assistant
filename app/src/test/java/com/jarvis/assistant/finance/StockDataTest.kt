package com.jarvis.assistant.finance

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class StockDataTest {
    @Test fun `symbols are normalized and anything suspicious is rejected`() {
        assertEquals("aapl.us", StockSymbols.normalize(" AAPL "))
        assertEquals("vod.uk", StockSymbols.normalize("VOD.UK"))
        assertEquals("brk-b.us", StockSymbols.normalize("BRK-B"))
        for (bad in listOf("", "AAPL&i=m", "../x", "A B", "https://evil", "TOOLONGSYMBOL123", "AA;PL")) assertNull(bad, StockSymbols.normalize(bad))
    }

    @Test fun `stooq csv is parsed, sorted and junk rows skipped`() {
        val csv = """
            Date,Open,High,Low,Close,Volume
            2024-01-03,10,11,9,10.5,100
            2024-01-02,10,11,9,10.0,100
            not-a-date,1,1,1,1,1
            2024-01-04,10,11,9,abc,100
            2024-01-05,10,11,9,-3,100
        """.trimIndent()
        val c = StooqCsv.parse(csv)!!
        assertEquals(listOf("2024-01-02", "2024-01-03"), c.map { it.date })
        assertEquals(10.5, c.last().close, 0.0)
    }

    @Test fun `responses that are not price data return null`() {
        assertNull(StooqCsv.parse("No data"))
        assertNull(StooqCsv.parse(""))
        assertNull(StooqCsv.parse("Date,Open\n2024-01-02,1"))
        assertNotNull(StooqCsv.parse("Date,Close\n2024-01-02,1.5"))
    }

    @Test fun `only the most recent rows are kept`() {
        val rows = (1..30).joinToString("\n") { "2024-01-%02d,%d".format(it, it) }
        val c = StooqCsv.parse("Date,Close\n$rows", maxRows = 5)!!
        assertEquals(5, c.size)
        assertEquals("2024-01-30", c.last().date)
    }
}
