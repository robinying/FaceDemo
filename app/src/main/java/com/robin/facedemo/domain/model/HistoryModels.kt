package com.robin.facedemo.domain.model

enum class HistoryType(val code: String, val label: String) {
    CHECK_IN("CHECK_IN", "签到打卡"),
    CAMERA_MATCH("CAMERA_MATCH", "实时识别"),
    PAIR("PAIR", "1对1比对"),
    BATCH("BATCH", "1对多批量"),
    GROUP("GROUP", "合照标注");

    companion object {
        fun fromCode(code: String): HistoryType =
            entries.firstOrNull { it.code == code } ?: CAMERA_MATCH
    }
}

data class RecognitionHistoryItem(
    val id: Long = 0L,
    val type: HistoryType,
    val personId: Long? = null,
    val personName: String? = null,
    val similarity: Float? = null,
    val distance: Float? = null,
    val threshold: Float,
    val summary: String,
    val createdAt: Long = System.currentTimeMillis()
)
