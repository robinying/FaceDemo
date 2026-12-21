package com.robin.facedemo.engine

import android.graphics.Bitmap
import com.robin.facedemo.domain.model.FacePose
import com.robin.facedemo.domain.model.FaceQualityReport
import kotlin.math.abs

/**
 * 录入人脸质量评估器（零额外模型）：
 * 1. 头部姿态（Yaw / Pitch / Roll）检查；
 * 2. 双眼睁开概率检查（防闭眼照）；
 * 3. 拉普拉斯方差清晰度检查（防模糊照）。
 */
object FaceQualityEvaluator {

    const val MAX_YAW_DEG = 24f
    const val MAX_PITCH_DEG = 22f
    const val MAX_ROLL_DEG = 22f
    const val MIN_EYE_OPEN_PROB = 0.42f
    const val MIN_SHARPNESS_SCORE = 28f

    fun evaluate(alignedBitmap: Bitmap, detected: DetectedFaceInfo): FaceQualityReport {
        val w = alignedBitmap.width
        val h = alignedBitmap.height
        val pixels = IntArray(w * h)
        alignedBitmap.getPixels(pixels, 0, w, 0, 0, w, h)
        val sharpness = computeLaplacianVariance(pixels, w, h)
        return evaluateMetrics(
            pose = detected.pose,
            leftEyeOpenProb = detected.leftEyeOpenProb,
            rightEyeOpenProb = detected.rightEyeOpenProb,
            sharpnessScore = sharpness
        )
    }

    fun evaluateMetrics(
        pose: FacePose,
        leftEyeOpenProb: Float?,
        rightEyeOpenProb: Float?,
        sharpnessScore: Float
    ): FaceQualityReport {
        val issues = mutableListOf<String>()

        if (abs(pose.yaw) > MAX_YAW_DEG) {
            issues.add("请正视镜头，避免大幅侧脸（偏航 ${pose.yaw.toInt()}°）")
        }
        if (abs(pose.pitch) > MAX_PITCH_DEG) {
            issues.add("请平视镜头，避免明显低头或仰头（俯仰 ${pose.pitch.toInt()}°）")
        }
        if (abs(pose.roll) > MAX_ROLL_DEG) {
            issues.add("请保持头部端正，避免歪头（倾斜 ${pose.roll.toInt()}°）")
        }
        if ((leftEyeOpenProb != null && leftEyeOpenProb < MIN_EYE_OPEN_PROB) ||
            (rightEyeOpenProb != null && rightEyeOpenProb < MIN_EYE_OPEN_PROB)
        ) {
            issues.add("检测到闭眼或眯眼，请睁开双眼后重试")
        }
        if (sharpnessScore < MIN_SHARPNESS_SCORE) {
            issues.add("画面偏模糊（清晰度 ${sharpnessScore.toInt()}），请保持稳定并对焦")
        }

        return FaceQualityReport(
            isAcceptable = issues.isEmpty(),
            sharpnessScore = sharpnessScore,
            pose = pose,
            leftEyeOpenProb = leftEyeOpenProb,
            rightEyeOpenProb = rightEyeOpenProb,
            issues = issues
        )
    }

    /**
     * 计算 4 邻域拉普拉斯算子响应方差，衡量图像高频边缘清晰度。
     */
    internal fun computeLaplacianVariance(pixels: IntArray, w: Int, h: Int): Float {
        if (w < 3 || h < 3) return 0f
        val gray = IntArray(w * h)
        for (i in pixels.indices) {
            val p = pixels[i]
            val r = (p ushr 16) and 0xFF
            val g = (p ushr 8) and 0xFF
            val b = p and 0xFF
            gray[i] = (r * 77 + g * 150 + b * 29) ushr 8
        }

        var sum = 0.0
        var sumSq = 0.0
        var count = 0
        for (y in 1 until h - 1) {
            val row = y * w
            for (x in 1 until w - 1) {
                val idx = row + x
                val lap = 4 * gray[idx] -
                    gray[idx - 1] - gray[idx + 1] -
                    gray[idx - w] - gray[idx + w]
                sum += lap
                sumSq += lap.toDouble() * lap.toDouble()
                count++
            }
        }
        if (count == 0) return 0f
        val mean = sum / count
        return (sumSq / count - mean * mean).toFloat().coerceAtLeast(0f)
    }
}
