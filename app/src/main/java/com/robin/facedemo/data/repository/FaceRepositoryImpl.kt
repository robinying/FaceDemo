package com.robin.facedemo.data.repository

import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import com.robin.facedemo.data.local.FaceStorage
import com.robin.facedemo.domain.model.Face
import com.robin.facedemo.domain.repository.FaceRepository
import com.robin.facedemo.engine.FaceEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

class FaceRepositoryImpl(
    private val context: Context,
    private val storage: FaceStorage = FaceStorage(context)
) : FaceRepository {

    override suspend fun getAllFaces(): List<Face> = withContext(Dispatchers.IO) {
        val files = storage.listFaceImageFiles()
        files.mapNotNull { file ->
            val label = storage.parseLabelFromFileName(file) ?: return@mapNotNull null
            val name = storage.findNameByLabel(label) ?: "Unknown"
            val embedding = storage.loadEmbedding(file)
            Face(
                id = file.absolutePath,
                name = name,
                imagePath = file.absolutePath,
                label = label,
                embedding = embedding
            )
        }.sortedWith(compareBy<Face> { it.label }.thenByDescending { File(it.imagePath).lastModified() })
    }

    override suspend fun addFace(bitmap: Bitmap, name: String, embedding: FloatArray?): Face =
        withContext(Dispatchers.IO) {
            val label = storage.allocateLabelForName(name)
            val file = storage.saveFaceBitmap(bitmap, label)
            if (embedding != null) {
                storage.saveEmbedding(file, embedding)
            }
            Face(
                id = file.absolutePath,
                name = name.trim(),
                imagePath = file.absolutePath,
                label = label,
                embedding = embedding
            )
        }

    override suspend fun getFaceName(label: Int): String? = withContext(Dispatchers.IO) {
        storage.findNameByLabel(label)
    }

    override suspend fun getNewLabel(): Int = withContext(Dispatchers.IO) {
        storage.getNewLabel()
    }

    override suspend fun deleteFaces(faces: List<Face>) = withContext(Dispatchers.IO) {
        val paths = faces.map { it.imagePath }
        storage.deleteByImagePaths(paths)
    }

    override suspend fun ensureEmbeddingsMigrated(engine: FaceEngine): Int = withContext(Dispatchers.IO) {
        var migrated = 0
        val files = storage.listFaceImageFiles()
        for (file in files) {
            if (storage.loadEmbedding(file) != null) continue
            try {
                val res = engine.extractFromFile(file, returnAlignedBitmap = false)
                storage.saveEmbedding(file, res.encoding)
                migrated++
            } catch (e: Exception) {
                Log.w("FaceRepositoryImpl", "Skipping legacy face migration for ${file.name}: ${e.message}")
            }
        }
        migrated
    }
}
