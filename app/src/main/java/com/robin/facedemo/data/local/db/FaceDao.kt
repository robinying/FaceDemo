package com.robin.facedemo.data.local.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface FaceDao {

    @Query(
        """
        SELECT s.id AS sample_id,
               p.id AS person_id,
               p.name AS person_name,
               s.image_path AS image_path,
               s.embedding AS embedding,
               s.created_at AS created_at
        FROM face_samples s
        INNER JOIN persons p ON s.person_id = p.id
        ORDER BY p.name COLLATE NOCASE ASC, s.created_at DESC
        """
    )
    fun observeAllSamples(): Flow<List<FaceSampleWithPerson>>

    @Query(
        """
        SELECT s.id AS sample_id,
               p.id AS person_id,
               p.name AS person_name,
               s.image_path AS image_path,
               s.embedding AS embedding,
               s.created_at AS created_at
        FROM face_samples s
        INNER JOIN persons p ON s.person_id = p.id
        ORDER BY p.name COLLATE NOCASE ASC, s.created_at DESC
        """
    )
    suspend fun getAllSamples(): List<FaceSampleWithPerson>

    @Query("SELECT * FROM face_samples WHERE embedding IS NULL")
    suspend fun getSamplesWithoutEmbedding(): List<FaceSampleEntity>

    @Query("SELECT * FROM persons WHERE name = :name LIMIT 1")
    suspend fun findPersonByName(name: String): PersonEntity?

    @Query("SELECT * FROM persons WHERE id = :id LIMIT 1")
    suspend fun findPersonById(id: Long): PersonEntity?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertPerson(person: PersonEntity): Long

    @Query("UPDATE persons SET name = :newName WHERE id = :personId")
    suspend fun renamePerson(personId: Long, newName: String)

    @Query("UPDATE face_samples SET person_id = :targetPersonId WHERE person_id = :sourcePersonId")
    suspend fun reassignSamples(sourcePersonId: Long, targetPersonId: Long)

    @Query("DELETE FROM persons WHERE id = :personId")
    suspend fun deletePersonById(personId: Long)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertSample(sample: FaceSampleEntity): Long

    @Query("UPDATE face_samples SET embedding = :embedding WHERE id = :sampleId")
    suspend fun updateSampleEmbedding(sampleId: Long, embedding: ByteArray)

    @Query("DELETE FROM face_samples WHERE id IN (:sampleIds)")
    suspend fun deleteSamplesByIds(sampleIds: List<Long>)

    @Query("DELETE FROM persons WHERE id NOT IN (SELECT DISTINCT person_id FROM face_samples)")
    suspend fun deleteOrphanPersons()

    @Query("SELECT COUNT(*) FROM face_samples")
    suspend fun countSamples(): Int
}
