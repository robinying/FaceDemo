package com.robin.facedemo.engine

import android.graphics.Bitmap
import android.net.Uri
import com.robin.facedemo.domain.model.FaceExtractionResult
import java.io.Closeable
import java.io.File

interface FaceEngine : Closeable {
    suspend fun warmup() {}
    suspend fun extractFromUri(uri: Uri, returnAlignedBitmap: Boolean = false): FaceExtractionResult
    suspend fun extractFromFile(file: File, returnAlignedBitmap: Boolean = false): FaceExtractionResult
    suspend fun extractFromBitmap(bitmap: Bitmap, returnAlignedBitmap: Boolean = false): FaceExtractionResult
}
