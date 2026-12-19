package com.robin.facedemo.engine

import android.graphics.Bitmap
import android.graphics.PointF
import android.graphics.Rect
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetector
import com.google.mlkit.vision.face.FaceDetectorOptions
import com.google.mlkit.vision.face.FaceLandmark
import com.robin.facedemo.domain.exception.FaceCompareException
import kotlinx.coroutines.tasks.await
import java.io.Closeable

data class DetectedFaceInfo(
    val boundingBox: Rect,
    val fivePoints: List<PointF>?,
    val faceCount: Int,
    val warnings: List<String>
)

class MlKitFaceDetector : Closeable {

    private val detector: FaceDetector by lazy {
        val options = FaceDetectorOptions.Builder()
            .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_ACCURATE)
            .setLandmarkMode(FaceDetectorOptions.LANDMARK_MODE_ALL)
            .setMinFaceSize(0.08f)
            .build()
        FaceDetection.getClient(options)
    }

    suspend fun detectPrimaryFace(bitmap: Bitmap): DetectedFaceInfo {
        val inputImage = InputImage.fromBitmap(bitmap, 0)
        val faces = try {
            detector.process(inputImage).await()
        } catch (e: Exception) {
            throw FaceCompareException.EngineException("ML Kit 人脸检测失败: ${e.message}", e)
        }

        if (faces.isEmpty()) {
            throw FaceCompareException.NoFaceDetectedException()
        }

        val warnings = mutableListOf<String>()
        if (faces.size > 1) {
            warnings.add("检测到 ${faces.size} 张人脸，已自动选择面积最大的人脸")
        }

        val primary = faces.maxBy { it.boundingBox.width() * it.boundingBox.height() }

        val leftEye = primary.getLandmark(FaceLandmark.LEFT_EYE)?.position
        val rightEye = primary.getLandmark(FaceLandmark.RIGHT_EYE)?.position
        val nose = primary.getLandmark(FaceLandmark.NOSE_BASE)?.position
        val mouthLeft = primary.getLandmark(FaceLandmark.MOUTH_LEFT)?.position
        val mouthRight = primary.getLandmark(FaceLandmark.MOUTH_RIGHT)?.position

        val landmarks = if (leftEye != null && rightEye != null && nose != null &&
            mouthLeft != null && mouthRight != null
        ) {
            listOf(leftEye, rightEye, nose, mouthLeft, mouthRight)
        } else {
            warnings.add("部分面部关键点缺失（可能为侧脸或遮挡），已降级为边框居中裁剪")
            null
        }

        return DetectedFaceInfo(
            boundingBox = primary.boundingBox,
            fivePoints = landmarks,
            faceCount = faces.size,
            warnings = warnings
        )
    }

    override fun close() {
        detector.close()
    }
}
