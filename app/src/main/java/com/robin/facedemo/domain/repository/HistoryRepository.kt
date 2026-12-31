package com.robin.facedemo.domain.repository

import com.robin.facedemo.domain.model.HistoryType
import com.robin.facedemo.domain.model.RecognitionHistoryItem
import kotlinx.coroutines.flow.Flow

interface HistoryRepository {
    fun observeHistory(filter: HistoryType? = null): Flow<List<RecognitionHistoryItem>>
    fun observeTodayCheckInCount(startOfDayMs: Long): Flow<Int>
    suspend fun getAllSnapshot(): List<RecognitionHistoryItem>
    suspend fun record(item: RecognitionHistoryItem): Long
    suspend fun deleteById(id: Long)
    suspend fun clearAll()
}
