package com.robin.facedemo.domain.model

import android.graphics.Bitmap

enum class Gender(val label: String) {
    MALE("男"),
    FEMALE("女")
}

data class FaceAttributes(
    val gender: Gender
) {
    val displayText: String get() = gender.label
}

data class FacePose(
    val yaw: Float = 0f,
    val pitch: Float = 0f,
    val roll: Float = 0f
)

data class FaceQualityReport(
    val isAcceptable: Boolean,
    val sharpnessScore: Float,
    val pose: FacePose,
    val leftEyeOpenProb: Float?,
    val rightEyeOpenProb: Float?,
    val issues: List<String>
)

data class NormalizedRect(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float
)

data class GroupFaceItem(
    val index: Int,
    val box: NormalizedRect,
    val matchedFace: Face?,
    val distance: Float,
    val similarity: Float,
    val conclusion: Conclusion,
    val attributes: FaceAttributes? = null,
    val alignedBitmap: Bitmap? = null,
    val encoding: FloatArray? = null
)

data class GroupPhotoResult(
    val imageWidth: Int,
    val imageHeight: Int,
    val faces: List<GroupFaceItem>,
    val warnings: List<String> = emptyList()
)
