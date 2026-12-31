package com.robin.facedemo.domain.service

import com.robin.facedemo.domain.model.RecognitionHistoryItem
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * 纯 Kotlin UTF-8 BOM CSV 格式化器（兼容 Excel 中文无乱码，遵循 RFC 4180 转义规范）。
 */
object HistoryCsvFormatter {

    const val UTF8_BOM = "\uFEFF"
    const val HEADER = "时间,类型,人员,相似度(%),余弦距离,阈值,摘要"

    fun format(
        items: List<RecognitionHistoryItem>,
        timeZone: TimeZone = TimeZone.getDefault()
    ): String {
        val formatter = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).apply {
            this.timeZone = timeZone
        }
        val sb = StringBuilder(256 + items.size * 80)
        sb.append(UTF8_BOM)
        sb.append(HEADER).append("\r\n")

        for (item in items) {
            val timeStr = formatter.format(Date(item.createdAt))
            val simStr = item.similarity?.let { String.format(Locale.US, "%.1f", it) }.orEmpty()
            val distStr = item.distance?.let { String.format(Locale.US, "%.4f", it) }.orEmpty()
            val thresholdStr = String.format(Locale.US, "%.2f", item.threshold)

            sb.append(escapeCsv(timeStr)).append(',')
            sb.append(escapeCsv(item.type.label)).append(',')
            sb.append(escapeCsv(item.personName.orEmpty())).append(',')
            sb.append(escapeCsv(simStr)).append(',')
            sb.append(escapeCsv(distStr)).append(',')
            sb.append(escapeCsv(thresholdStr)).append(',')
            sb.append(escapeCsv(item.summary)).append("\r\n")
        }
        return sb.toString()
    }

    internal fun escapeCsv(field: String): String {
        val needsQuotes = field.any { it == ',' || it == '"' || it == '\n' || it == '\r' }
        if (!needsQuotes) return field
        return "\"" + field.replace("\"", "\"\"") + "\""
    }
}
