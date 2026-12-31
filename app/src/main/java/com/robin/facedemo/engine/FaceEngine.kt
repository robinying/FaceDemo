package com.robin.facedemo.engine

import android.graphics.Bitmap
import android.net.Uri
import com.robin.facedemo.domain.model.FaceAttributes
import com.robin.facedemo.domain.model.FaceExtractionResult
import com.robin.facedemo.domain.model.FacePose
import com.robin.facedemo.domain.model.NormalizedRect
import com.robin.facedemo.domain.service.LivenessObservation
import java.io.Closeable
import java.io.File

data class ExtractedGroupFace(
    val box: NormalizedRect,
    val encoding: FloatArray,
    val attributes: FaceAttributes? = null,
    val alignedBitmap: Bitmap? = null,
    val warnings: List<String> = emptyList()
)

data class GroupExtractionResult(
    val imageWidth: Int,
    val imageHeight: Int,
    val faces: List<ExtractedGroupFace>
)

data class LiveMultiFrameObservation(
    val frameWidth: Int,
    val frameHeight: Int,
    val faces: List<LiveTrackedFace>
)

data class ShotFaceExtraction(
    val index: Int,
    val encoding: FloatArray,
    val leftEyeOpenProb: Float?,
    val rightEyeOpenProb: Float?,
    val smilingProb: Float?,
    val pose: FacePose,
    val sharpnessScore: Float
)

interface FaceEngine : Closeable {
    suspend fun warmup() {}
    suspend fun extractFromUri(uri: Uri, returnAlignedBitmap: Boolean = false): FaceExtractionResult
    suspend fun extractFromFile(file: File, returnAlignedBitmap: Boolean = false): FaceExtractionResult
    suspend fun extractFromBitmap(bitmap: Bitmap, returnAlignedBitmap: Boolean = false): FaceExtractionResult
    suspend fun extractAllFromUri(uri: Uri): GroupExtractionResult =
        throw UnsupportedOperationException("extractAllFromUri not implemented")
    suspend fun observeLiveFrame(bitmap: Bitmap): LivenessObservation =
        LivenessObservation(facePresent = false)
    suspend fun observeMultiLiveFrame(bitmap: Bitmap, maxFaces: Int = 4): LiveMultiFrameObservation =
        LiveMultiFrameObservation(bitmap.width, bitmap.height, emptyList())
    suspend fun extractEmbeddingForDetectedFace(bitmap: Bitmap, detected: DetectedFaceInfo): FloatArray =
        throw UnsupportedOperationException("extractEmbeddingForDetectedFace not implemented")
    suspend fun extractShotMetricsFromUri(uri: Uri): List<ShotFaceExtraction> =
        throw UnsupportedOperationException("extractShotMetricsFromUri not implemented")
}
