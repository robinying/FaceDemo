package com.robin.facedemo.data.repository

import com.robin.facedemo.data.local.db.HistoryDao
import com.robin.facedemo.data.local.db.RecognitionHistoryEntity
import com.robin.facedemo.domain.model.HistoryType
import com.robin.facedemo.domain.model.RecognitionHistoryItem
import com.robin.facedemo.domain.repository.HistoryRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

class HistoryRepositoryImpl(
    private val historyDao: HistoryDao
) : HistoryRepository {

    override fun observeHistory(filter: HistoryType?): Flow<List<RecognitionHistoryItem>> {
        val source = if (filter == null) {
            historyDao.observeAll()
        } else {
            historyDao.observeByType(filter.code)
        }
        return source.map { rows -> rows.map { it.toDomain() } }
    }

    override fun observeTodayCheckInCount(startOfDayMs: Long): Flow<Int> =
        historyDao.observeDistinctCheckInCountSince(startOfDayMs)

    override suspend fun getAllSnapshot(): List<RecognitionHistoryItem> = withContext(Dispatchers.IO) {
        historyDao.getAllSnapshot().map { it.toDomain() }
    }

    override suspend fun record(item: RecognitionHistoryItem): Long = withContext(Dispatchers.IO) {
        historyDao.insert(item.toEntity())
    }

    override suspend fun deleteById(id: Long) = withContext(Dispatchers.IO) {
        historyDao.deleteById(id)
    }

    override suspend fun clearAll() = withContext(Dispatchers.IO) {
        historyDao.deleteAll()
    }

    private fun RecognitionHistoryEntity.toDomain(): RecognitionHistoryItem =
        RecognitionHistoryItem(
            id = id,
            type = HistoryType.fromCode(type),
            personId = personId,
            personName = personName,
            similarity = similarity,
            distance = distance,
            threshold = threshold,
            summary = summary,
            createdAt = createdAt
        )

    private fun RecognitionHistoryItem.toEntity(): RecognitionHistoryEntity =
        RecognitionHistoryEntity(
            id = id,
            type = type.code,
            personId = personId,
            personName = personName,
            similarity = similarity,
            distance = distance,
            threshold = threshold,
            summary = summary,
            createdAt = createdAt
        )
}
