package com.robin.facedemo.domain.service

import com.robin.facedemo.domain.model.HistoryType
import com.robin.facedemo.domain.model.RecognitionHistoryItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.TimeZone

class HistoryCsvFormatterTest {

    @Test
    fun `formats UTF-8 BOM header and escapes commas, quotes, and newlines per RFC 4180`() {
        val items = listOf(
            RecognitionHistoryItem(
                id = 1L,
                type = HistoryType.CHECK_IN,
                personId = 10L,
                personName = "张三, \"VIP\"",
                similarity = 96.4f,
                distance = 0.1425f,
                threshold = 0.65f,
                summary = "签到成功\n正门入口",
                createdAt = 1700000000000L
            )
        )

        val csv = HistoryCsvFormatter.format(items, timeZone = TimeZone.getTimeZone("UTC"))
        assertTrue(csv.startsWith(HistoryCsvFormatter.UTF8_BOM))
        assertTrue(csv.contains(HistoryCsvFormatter.HEADER))
        assertTrue(csv.contains("\"张三, \"\"VIP\"\"\""))
        assertTrue(csv.contains("\"签到成功\n正门入口\""))
        assertTrue(csv.contains("96.4,0.1425,0.65"))
    }

    @Test
    fun `escapeCsv leaves plain text untouched`() {
        assertEquals("Alice", HistoryCsvFormatter.escapeCsv("Alice"))
    }
}
