package com.robin.facedemo.domain.service

import com.robin.facedemo.domain.model.FacePose
import kotlin.math.abs

data class ShotFaceMetric(
    val index: Int,
    val displayLabel: String,
    val leftEyeOpenProb: Float?,
    val rightEyeOpenProb: Float?,
    val smilingProb: Float?,
    val pose: FacePose = FacePose(),
    val sharpnessScore: Float = 0f
)

data class BestShotItem(
    val uriString: String,
    val displayName: String,
    val faceCount: Int = 0,
    val totalScore: Float = 0f,
    val eyeOpenRatio: Float = 0f,
    val avgSharpness: Float = 0f,
    val avgSmile: Float = 0f,
    val avgPoseScore: Float = 0f,
    val closedEyeLabels: List<String> = emptyList(),
    val error: String? = null
) {
    val isSuccess: Boolean get() = error == null && faceCount > 0
}

/**
 * 连拍合照「最佳表情选片」纯 Kotlin 评分引擎（零新模型）：
 * 综合得分 = 全员睁眼率 50% + 平均清晰度 25% + 平均微笑度 15% + 正脸度 10%
 */
object BestShotScorer {

    const val MIN_EYE_OPEN_PROB = 0.45f
    const val REFERENCE_SHARPNESS = 120f

    fun scorePhoto(
        uriString: String,
        displayName: String,
        faces: List<ShotFaceMetric>
    ): BestShotItem {
        if (faces.isEmpty()) {
            return BestShotItem(
                uriString = uriString,
                displayName = displayName,
                error = "未检测到人脸"
            )
        }

        val closedLabels = mutableListOf<String>()
        var openCount = 0
        var sharpnessSum = 0f
        var smileSum = 0f
        var poseSum = 0f

        for (face in faces) {
            val leftOpen = (face.leftEyeOpenProb ?: 1f) >= MIN_EYE_OPEN_PROB
            val rightOpen = (face.rightEyeOpenProb ?: 1f) >= MIN_EYE_OPEN_PROB
            if (leftOpen && rightOpen) {
                openCount++
            } else {
                closedLabels.add(face.displayLabel)
            }

            sharpnessSum += face.sharpnessScore.coerceAtLeast(0f)
            smileSum += (face.smilingProb ?: 0.5f).coerceIn(0f, 1f)

            val yawPenalty = abs(face.pose.yaw) / 35f
            val pitchPenalty = abs(face.pose.pitch) / 30f
            val rollPenalty = abs(face.pose.roll) / 30f
            poseSum += (1f - (yawPenalty + pitchPenalty + rollPenalty) / 3f).coerceIn(0f, 1f)
        }

        val n = faces.size.toFloat()
        val eyeOpenRatio = (openCount / n).coerceIn(0f, 1f)
        val avgSharpness = sharpnessSum / n
        val sharpnessNorm = (avgSharpness / REFERENCE_SHARPNESS).coerceIn(0f, 1f)
        val avgSmile = (smileSum / n).coerceIn(0f, 1f)
        val avgPoseScore = (poseSum / n).coerceIn(0f, 1f)

        val totalScore = (
            (eyeOpenRatio * 0.50f +
                sharpnessNorm * 0.25f +
                avgSmile * 0.15f +
                avgPoseScore * 0.10f) * 100f
            ).coerceIn(0f, 100f)

        return BestShotItem(
            uriString = uriString,
            displayName = displayName,
            faceCount = faces.size,
            totalScore = totalScore,
            eyeOpenRatio = eyeOpenRatio,
            avgSharpness = avgSharpness,
            avgSmile = avgSmile,
            avgPoseScore = avgPoseScore,
            closedEyeLabels = closedLabels
        )
    }

    fun rankPhotos(items: List<BestShotItem>): List<BestShotItem> {
        return items.sortedWith(
            compareByDescending<BestShotItem> { it.isSuccess }
                .thenByDescending { it.totalScore }
                .thenByDescending { it.faceCount }
                .thenByDescending { it.avgSharpness }
        )
    }
}
