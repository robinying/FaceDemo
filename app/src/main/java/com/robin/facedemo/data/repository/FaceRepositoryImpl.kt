package com.robin.facedemo.data.repository

import android.content.Context
import android.graphics.Bitmap
import com.robin.facedemo.data.local.FaceStorage
import com.robin.facedemo.domain.model.Face
import com.robin.facedemo.domain.repository.FaceRepository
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
            Face(
                id = file.absolutePath,
                name = name,
                imagePath = file.absolutePath,
                label = label
            )
        }.sortedBy { it.label }
    }

    override suspend fun addFace(bitmap: Bitmap, name: String): Face = withContext(Dispatchers.IO) {
        // Reuse label if name exists, otherwise create new
        val label = storage.allocateLabelForName(name)
        val file = storage.saveFaceBitmap(bitmap, label)
        Face(
            id = file.absolutePath,
            name = name,
            imagePath = file.absolutePath,
            label = label
        )
    }

    override suspend fun getFaceName(label: Int): String? = withContext(Dispatchers.IO) {
        storage.findNameByLabel(label)
    }

    override suspend fun getTrainingData(): List<Pair<File, Int>> = withContext(Dispatchers.IO) {
        val files = storage.listFaceImageFiles()
        files.mapNotNull { file ->
            val label = storage.parseLabelFromFileName(file) ?: return@mapNotNull null
            Pair(file, label)
        }
    }
    
    override suspend fun getNewLabel(): Int = withContext(Dispatchers.IO) {
        storage.getNewLabel()
    }

    override suspend fun deleteFaces(faces: List<Face>) = withContext(Dispatchers.IO) {
        val paths = faces.map { it.imagePath }
        storage.deleteByImagePaths(paths)
    }
}
