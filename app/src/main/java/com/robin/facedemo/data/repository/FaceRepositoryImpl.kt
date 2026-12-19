package com.robin.facedemo.data.repository

import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import com.robin.facedemo.data.local.FaceStorage
import com.robin.facedemo.domain.model.Face
import com.robin.facedemo.domain.repository.FaceRepository
import com.robin.facedemo.engine.FaceEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

class FaceRepositoryImpl(
    private val context: Context,
    private val storage: FaceStorage = FaceStorage(context)
) : FaceRepository {

    private val writeMutex = Mutex()
    private val _facesFlow = MutableStateFlow<List<Face>>(emptyList())
    override val facesFlow: StateFlow<List<Face>> = _facesFlow.asStateFlow()

    @Volatile
    private var loadedOnce = false

    override suspend fun refresh(): List<Face> = withContext(Dispatchers.IO) {
        writeMutex.withLock {
            loadFromDiskLocked()
        }
    }

    override suspend fun getAllFaces(): List<Face> = withContext(Dispatchers.IO) {
        if (loadedOnce) {
            return@withContext _facesFlow.value
        }
        writeMutex.withLock {
            if (loadedOnce) _facesFlow.value else loadFromDiskLocked()
        }
    }

    override suspend fun addFace(bitmap: Bitmap, name: String, embedding: FloatArray?): Face =
        withContext(Dispatchers.IO) {
            writeMutex.withLock {
                val label = storage.allocateLabelForName(name)
                val file = storage.saveFaceBitmap(bitmap, label)
                if (embedding != null) {
                    storage.saveEmbedding(file, embedding)
                }
                val created = Face(
                    id = file.absolutePath,
                    name = name.trim(),
                    imagePath = file.absolutePath,
                    label = label,
                    embedding = embedding
                )
                if (loadedOnce) {
                    val updated = (_facesFlow.value + created)
                        .sortedWith(compareBy<Face> { it.label }.thenByDescending { File(it.imagePath).lastModified() })
                    _facesFlow.value = updated
                } else {
                    loadFromDiskLocked()
                }
                created
            }
        }

    override suspend fun getFaceName(label: Int): String? = withContext(Dispatchers.IO) {
        storage.findNameByLabel(label)
    }

    override suspend fun getNewLabel(): Int = withContext(Dispatchers.IO) {
        storage.getNewLabel()
    }

    override suspend fun deleteFaces(faces: List<Face>) = withContext(Dispatchers.IO) {
        if (faces.isEmpty()) return@withContext
        writeMutex.withLock {
            val paths = faces.map { it.imagePath }
            storage.deleteByImagePaths(paths)
            val removedIds = faces.map { it.id }.toSet()
            if (loadedOnce) {
                _facesFlow.value = _facesFlow.value.filterNot { it.id in removedIds }
            }
        }
    }

    override suspend fun ensureEmbeddingsMigrated(engine: FaceEngine): Int = withContext(Dispatchers.IO) {
        var migrated = 0
        val files = writeMutex.withLock { storage.listFaceImageFiles() }
        for (file in files) {
            if (storage.loadEmbedding(file) != null) continue
            try {
                val res = engine.extractFromFile(file, returnAlignedBitmap = false)
                writeMutex.withLock {
                    storage.saveEmbedding(file, res.encoding)
                }
                migrated++
            } catch (e: Exception) {
                Log.w("FaceRepositoryImpl", "Skipping legacy face migration for ${file.name}: ${e.message}")
            }
        }
        if (migrated > 0 || !loadedOnce) {
            writeMutex.withLock { loadFromDiskLocked() }
        }
        migrated
    }

    private fun loadFromDiskLocked(): List<Face> {
        val files = storage.listFaceImageFiles()
        val list = files.mapNotNull { file ->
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
        _facesFlow.value = list
        loadedOnce = true
        return list
    }
}
