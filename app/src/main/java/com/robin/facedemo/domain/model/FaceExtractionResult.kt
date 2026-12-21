package com.robin.facedemo.domain.model

import android.graphics.Bitmap

data class FaceExtractionResult(
    val encoding: FloatArray,
    val alignedBitmap: Bitmap? = null,
    val faceCount: Int = 1,
    val warnings: List<String> = emptyList(),
    val attributes: FaceAttributes? = null,
    val quality: FaceQualityReport? = null
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is FaceExtractionResult) return false
        return (encoding contentEquals other.encoding) &&
            alignedBitmap == other.alignedBitmap &&
            faceCount == other.faceCount &&
            warnings == other.warnings &&
            attributes == other.attributes &&
            quality == other.quality
    }

    override fun hashCode(): Int {
        var result = encoding.contentHashCode()
        result = 31 * result + (alignedBitmap?.hashCode() ?: 0)
        result = 31 * result + faceCount
        result = 31 * result + warnings.hashCode()
        result = 31 * result + (attributes?.hashCode() ?: 0)
        result = 31 * result + (quality?.hashCode() ?: 0)
        return result
    }
}
