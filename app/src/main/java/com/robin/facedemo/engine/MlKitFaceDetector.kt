package com.robin.facedemo.engine

import android.graphics.Bitmap
import android.graphics.PointF
import android.graphics.Rect
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.Face
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetector
import com.google.mlkit.vision.face.FaceDetectorOptions
import com.google.mlkit.vision.face.FaceLandmark
import com.robin.facedemo.domain.exception.FaceCompareException
import com.robin.facedemo.domain.model.FacePose
import kotlinx.coroutines.tasks.await
import java.io.Closeable

data class DetectedFaceInfo(
    val boundingBox: Rect,
    val fivePoints: List<PointF>?,
    val faceCount: Int,
    val warnings: List<String>,
    val pose: FacePose = FacePose(),
    val leftEyeOpenProb: Float? = null,
    val rightEyeOpenProb: Float? = null,
    val smilingProb: Float? = null
)

data class LiveTrackedFace(
    val trackingId: Int?,
    val detected: DetectedFaceInfo
)

class MlKitFaceDetector : Closeable {

    private val detector: FaceDetector by lazy {
        val options = FaceDetectorOptions.Builder()
            .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_ACCURATE)
            .setLandmarkMode(FaceDetectorOptions.LANDMARK_MODE_ALL)
            .setClassificationMode(FaceDetectorOptions.CLASSIFICATION_MODE_ALL)
            .setMinFaceSize(0.06f)
            .build()
        FaceDetection.getClient(options)
    }

    private val liveTrackerDetector: FaceDetector by lazy {
        val options = FaceDetectorOptions.Builder()
            .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST)
            .setLandmarkMode(FaceDetectorOptions.LANDMARK_MODE_ALL)
            .setClassificationMode(FaceDetectorOptions.CLASSIFICATION_MODE_ALL)
            .enableTracking()
            .setMinFaceSize(0.08f)
            .build()
        FaceDetection.getClient(options)
    }

    suspend fun detectPrimaryFace(bitmap: Bitmap): DetectedFaceInfo {
        val faces = processRaw(detector, bitmap)
        if (faces.isEmpty()) {
            throw FaceCompareException.NoFaceDetectedException()
        }
        val warnings = mutableListOf<String>()
        if (faces.size > 1) {
            warnings.add("检测到 ${faces.size} 张人脸，已自动选择面积最大的人脸")
        }
        val primary = faces.maxBy { it.boundingBox.width() * it.boundingBox.height() }
        return toDetectedFaceInfo(primary, faces.size, warnings)
    }

    suspend fun detectPrimaryFaceOrNull(bitmap: Bitmap): DetectedFaceInfo? {
        val faces = try {
            processRaw(detector, bitmap)
        } catch (_: Exception) {
            return null
        }
        if (faces.isEmpty()) return null
        val primary = faces.maxBy { it.boundingBox.width() * it.boundingBox.height() }
        return toDetectedFaceInfo(primary, faces.size, mutableListOf())
    }

    suspend fun detectAllFaces(bitmap: Bitmap): List<DetectedFaceInfo> {
        val faces = processRaw(detector, bitmap)
        if (faces.isEmpty()) {
            throw FaceCompareException.NoFaceDetectedException()
        }
        return faces
            .sortedBy { it.boundingBox.left }
            .map { face -> toDetectedFaceInfo(face, faces.size, mutableListOf()) }
    }

    /**
     * 相机连续识别 / 打卡专用轻量级多人脸追踪（开启 ML Kit enableTracking()，单帧上限 maxFaces）。
     */
    suspend fun detectAllFacesLive(bitmap: Bitmap, maxFaces: Int = 4): List<LiveTrackedFace> {
        val faces = try {
            processRaw(liveTrackerDetector, bitmap)
        } catch (_: Exception) {
            return emptyList()
        }
        if (faces.isEmpty()) return emptyList()
        return faces
            .sortedByDescending { it.boundingBox.width() * it.boundingBox.height() }
            .take(maxFaces)
            .map { face ->
                LiveTrackedFace(
                    trackingId = face.trackingId,
                    detected = toDetectedFaceInfo(face, faces.size, mutableListOf())
                )
            }
    }

    private suspend fun processRaw(client: FaceDetector, bitmap: Bitmap): List<Face> {
        val inputImage = InputImage.fromBitmap(bitmap, 0)
        return try {
            client.process(inputImage).await()
        } catch (e: Exception) {
            throw FaceCompareException.EngineException("ML Kit 人脸检测失败: ${e.message}", e)
        }
    }

    private fun toDetectedFaceInfo(
        face: Face,
        totalCount: Int,
        warnings: MutableList<String>
    ): DetectedFaceInfo {
        val leftEye = face.getLandmark(FaceLandmark.LEFT_EYE)?.position
        val rightEye = face.getLandmark(FaceLandmark.RIGHT_EYE)?.position
        val nose = face.getLandmark(FaceLandmark.NOSE_BASE)?.position
        val mouthLeft = face.getLandmark(FaceLandmark.MOUTH_LEFT)?.position
        val mouthRight = face.getLandmark(FaceLandmark.MOUTH_RIGHT)?.position

        val landmarks = if (leftEye != null && rightEye != null && nose != null &&
            mouthLeft != null && mouthRight != null
        ) {
            listOf(leftEye, rightEye, nose, mouthLeft, mouthRight)
        } else {
            warnings.add("部分面部关键点缺失（可能为侧脸或遮挡），已降级为边框居中裁剪")
            null
        }

        return DetectedFaceInfo(
            boundingBox = face.boundingBox,
            fivePoints = landmarks,
            faceCount = totalCount,
            warnings = warnings,
            pose = FacePose(
                yaw = face.headEulerAngleY,
                pitch = face.headEulerAngleX,
                roll = face.headEulerAngleZ
            ),
            leftEyeOpenProb = face.leftEyeOpenProbability,
            rightEyeOpenProb = face.rightEyeOpenProbability,
            smilingProb = face.smilingProbability
        )
    }

    override fun close() {
        try {
            detector.close()
        } catch (_: Exception) {
        }
        try {
            liveTrackerDetector.close()
        } catch (_: Exception) {
        }
    }
}
