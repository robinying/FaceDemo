package com.robin.facedemo.data.local.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "recognition_history",
    indices = [
        Index(value = ["created_at"]),
        Index(value = ["type"])
    ]
)
data class RecognitionHistoryEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val type: String,
    @ColumnInfo(name = "person_id")
    val personId: Long? = null,
    @ColumnInfo(name = "person_name")
    val personName: String? = null,
    val similarity: Float? = null,
    val distance: Float? = null,
    val threshold: Float,
    val summary: String,
    @ColumnInfo(name = "created_at")
    val createdAt: Long = System.currentTimeMillis()
)
