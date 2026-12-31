package com.robin.facedemo.data.local.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface HistoryDao {

    @Query("SELECT * FROM recognition_history ORDER BY created_at DESC, id DESC LIMIT 500")
    fun observeAll(): Flow<List<RecognitionHistoryEntity>>

    @Query("SELECT * FROM recognition_history WHERE type = :type ORDER BY created_at DESC, id DESC LIMIT 500")
    fun observeByType(type: String): Flow<List<RecognitionHistoryEntity>>

    @Query(
        """
        SELECT COUNT(DISTINCT person_id)
        FROM recognition_history
        WHERE type = 'CHECK_IN' AND person_id IS NOT NULL AND created_at >= :sinceMs
        """
    )
    fun observeDistinctCheckInCountSince(sinceMs: Long): Flow<Int>

    @Query("SELECT * FROM recognition_history ORDER BY created_at DESC, id DESC")
    suspend fun getAllSnapshot(): List<RecognitionHistoryEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: RecognitionHistoryEntity): Long

    @Query("DELETE FROM recognition_history WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM recognition_history")
    suspend fun deleteAll()
}
