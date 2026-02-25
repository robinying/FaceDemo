package com.robin.facedemo.domain.repository

import android.graphics.Bitmap
import com.robin.facedemo.domain.model.Face
import java.io.File

interface FaceRepository {
    suspend fun getAllFaces(): List<Face>
    suspend fun addFace(bitmap: Bitmap, name: String): Face
    suspend fun getFaceName(label: Int): String?
    suspend fun getTrainingData(): List<Pair<File, Int>>
    suspend fun getNewLabel(): Int
    suspend fun deleteFaces(faces: List<Face>)
}
