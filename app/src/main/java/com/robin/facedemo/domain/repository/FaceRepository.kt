package com.robin.facedemo.domain.repository

import android.graphics.Bitmap
import com.robin.facedemo.domain.model.Face
import com.robin.facedemo.engine.FaceEngine

interface FaceRepository {
    suspend fun getAllFaces(): List<Face>
    suspend fun addFace(bitmap: Bitmap, name: String, embedding: FloatArray? = null): Face
    suspend fun getFaceName(label: Int): String?
    suspend fun getNewLabel(): Int
    suspend fun deleteFaces(faces: List<Face>)
    suspend fun ensureEmbeddingsMigrated(engine: FaceEngine): Int
}
