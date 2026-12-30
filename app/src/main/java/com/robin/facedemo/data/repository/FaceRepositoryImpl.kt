package com.robin.facedemo.data.repository

import android.graphics.Bitmap
import android.util.Log
import com.robin.facedemo.data.local.FaceStorage
import com.robin.facedemo.data.local.db.EmbeddingCodec
import com.robin.facedemo.data.local.db.FaceDao
import com.robin.facedemo.data.local.db.FaceSampleEntity
import com.robin.facedemo.data.local.db.FaceSampleWithPerson
import com.robin.facedemo.data.local.db.PersonEntity
import com.robin.facedemo.domain.model.Face
import com.robin.facedemo.domain.repository.FaceRepository
import com.robin.facedemo.engine.FaceEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

class FaceRepositoryImpl(
    private val faceDao: FaceDao,
    private val storage: FaceStorage
) : FaceRepository {

    companion object {
        private const val TAG = "FaceRepositoryImpl"
    }

    private val migrationMutex = Mutex()

    @Volatile
    private var legacyImported = false

    override val facesFlow: Flow<List<Face>> =
        faceDao.observeAllSamples().map { rows -> rows.map { it.toDomain() } }

    override suspend fun getAllFaces(): List<Face> = withContext(Dispatchers.IO) {
        importLegacyFilesIfNeeded()
        faceDao.getAllSamples().map { it.toDomain() }
    }

    override suspend fun addFace(
        bitmap: Bitmap,
        name: String,
        embedding: FloatArray?,
        qualityScore: Float?
    ): Face =
        withContext(Dispatchers.IO) {
            val trimmed = name.trim()
            require(trimmed.isNotEmpty()) { "姓名不能为空" }

            val personId = getOrCreatePersonId(trimmed)
            val file = storage.saveFaceBitmap(bitmap, personId.toInt())
            val encodedEmb = embedding?.let { EmbeddingCodec.encode(it) }
            val now = System.currentTimeMillis()
            val sampleId = faceDao.insertSample(
                FaceSampleEntity(
                    personId = personId,
                    imagePath = file.absolutePath,
                    embedding = encodedEmb,
                    createdAt = now,
                    qualityScore = qualityScore
                )
            )

            Face(
                id = sampleId.toString(),
                name = trimmed,
                imagePath = file.absolutePath,
                label = personId.toInt(),
                embedding = embedding,
                personId = personId,
                sampleId = sampleId,
                createdAt = now,
                qualityScore = qualityScore,
                isCover = false
            )
        }

    override suspend fun renamePerson(personId: Long, newName: String) = withContext(Dispatchers.IO) {
        val trimmed = newName.trim()
        if (trimmed.isEmpty()) return@withContext

        val existingTarget = faceDao.findPersonByName(trimmed)
        if (existingTarget != null && existingTarget.id != personId) {
            val sourceCoverId = faceDao.findPersonById(personId)?.coverSampleId
            faceDao.reassignSamples(sourcePersonId = personId, targetPersonId = existingTarget.id)
            if (existingTarget.coverSampleId == null && sourceCoverId != null) {
                faceDao.updatePersonCoverSample(existingTarget.id, sourceCoverId)
            }
            faceDao.deletePersonById(personId)
        } else {
            faceDao.renamePerson(personId, trimmed)
        }
    }

    override suspend fun setPersonCoverSample(personId: Long, sampleId: Long) = withContext(Dispatchers.IO) {
        faceDao.updatePersonCoverSample(personId, sampleId)
    }

    override suspend fun deletePerson(personId: Long) = withContext(Dispatchers.IO) {
        val samples = faceDao.getSamplesByPersonId(personId)
        faceDao.deletePersonById(personId)
        if (samples.isNotEmpty()) {
            storage.deleteByImagePaths(samples.map { it.imagePath })
        }
    }

    override suspend fun deleteFaces(faces: List<Face>) = withContext(Dispatchers.IO) {
        if (faces.isEmpty()) return@withContext
        val sampleIds = faces.mapNotNull { it.sampleId.takeIf { id -> id > 0L } }
        if (sampleIds.isNotEmpty()) {
            faceDao.clearCoverIfDeleted(sampleIds)
            faceDao.deleteSamplesByIds(sampleIds)
            faceDao.deleteOrphanPersons()
        }
        storage.deleteByImagePaths(faces.map { it.imagePath })
    }

    override suspend fun ensureEmbeddingsMigrated(engine: FaceEngine): Int = withContext(Dispatchers.IO) {
        importLegacyFilesIfNeeded()
        var migrated = 0
        val missing = faceDao.getSamplesWithoutEmbedding()
        for (sample in missing) {
            val file = File(sample.imagePath)
            if (!file.exists()) continue
            try {
                val res = engine.extractFromFile(file, returnAlignedBitmap = false)
                faceDao.updateSampleEmbedding(sample.id, EmbeddingCodec.encode(res.encoding))
                migrated++
            } catch (e: Exception) {
                Log.w(TAG, "Skipping embedding backfill for ${file.name}: ${e.message}")
            }
        }
        migrated
    }

    private suspend fun getOrCreatePersonId(name: String): Long {
        val existing = faceDao.findPersonByName(name)
        if (existing != null) return existing.id
        val insertedId = faceDao.insertPerson(PersonEntity(name = name))
        return if (insertedId > 0L) {
            insertedId
        } else {
            faceDao.findPersonByName(name)?.id
                ?: throw IllegalStateException("Failed to create person: $name")
        }
    }

    /**
     * 首次启动时将旧版 files/faces/index.csv + *.png + *.vec 无缝导入 Room 数据库（幂等）。
     */
    private suspend fun importLegacyFilesIfNeeded() {
        if (legacyImported) return
        migrationMutex.withLock {
            if (legacyImported) return
            val existingCount = faceDao.countSamples()
            val files = storage.listFaceImageFiles()
            if (existingCount == 0 && files.isNotEmpty()) {
                var imported = 0
                for (file in files) {
                    val label = storage.parseLabelFromFileName(file) ?: continue
                    val name = storage.findNameByLabel(label)?.trim().takeUnless { it.isNullOrEmpty() }
                        ?: "未命名#$label"
                    val personId = getOrCreatePersonId(name)
                    val vec = storage.loadEmbedding(file)?.let { EmbeddingCodec.encode(it) }
                    val inserted = faceDao.insertSample(
                        FaceSampleEntity(
                            personId = personId,
                            imagePath = file.absolutePath,
                            embedding = vec,
                            createdAt = file.lastModified().takeIf { it > 0L } ?: System.currentTimeMillis()
                        )
                    )
                    if (inserted > 0L) imported++
                }
                if (imported > 0) {
                    Log.i(TAG, "Migrated $imported legacy face samples into Room database")
                }
            }
            legacyImported = true
        }
    }

    private fun FaceSampleWithPerson.toDomain(): Face = Face(
        id = sampleId.toString(),
        name = personName,
        imagePath = imagePath,
        label = personId.toInt(),
        embedding = EmbeddingCodec.decode(embedding),
        personId = personId,
        sampleId = sampleId,
        createdAt = createdAt,
        qualityScore = qualityScore,
        isCover = coverSampleId != null && coverSampleId == sampleId
    )
}
