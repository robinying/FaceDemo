package com.robin.facedemo.domain.repository

import android.graphics.Bitmap
import com.robin.facedemo.domain.model.Face
import com.robin.facedemo.engine.FaceEngine
import kotlinx.coroutines.flow.Flow

interface FaceRepository {
    val facesFlow: Flow<List<Face>>
    suspend fun getAllFaces(): List<Face>
    suspend fun addFace(
        bitmap: Bitmap,
        name: String,
        embedding: FloatArray? = null,
        qualityScore: Float? = null
    ): Face
    suspend fun renamePerson(personId: Long, newName: String)
    suspend fun setPersonCoverSample(personId: Long, sampleId: Long)
    suspend fun deletePerson(personId: Long)
    suspend fun deleteFaces(faces: List<Face>)
    suspend fun ensureEmbeddingsMigrated(engine: FaceEngine): Int
}
