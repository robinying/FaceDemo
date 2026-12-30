package com.robin.facedemo.domain.model

data class CompareResult(
    val sourceLabel: String,
    val targetLabel: String,
    val distance: Float,
    val threshold: Float,
    val similarity: Float,
    val conclusion: Conclusion,
    val warnings: List<String> = emptyList(),
    val sourceAttributes: FaceAttributes? = null,
    val targetAttributes: FaceAttributes? = null
)

data class BatchCompareItem(
    val targetUriString: String,
    val displayName: String,
    val distance: Float? = null,
    val similarity: Float? = null,
    val conclusion: Conclusion? = null,
    val warnings: List<String> = emptyList(),
    val error: String? = null,
    val attributes: FaceAttributes? = null
) {
    val isSuccess: Boolean get() = error == null && similarity != null
}

data class BatchCompareResult(
    val sourceUriString: String,
    val items: List<BatchCompareItem>,
    val sourceWarnings: List<String> = emptyList(),
    val sourceAttributes: FaceAttributes? = null
)

data class PersonMatchCandidate(
    val personId: Long,
    val personName: String,
    val representativeFace: Face,
    val sampleCount: Int,
    val distance: Float,
    val centroidDistance: Float,
    val nearestDistance: Float,
    val similarity: Float,
    val conclusion: Conclusion
)

data class FaceMatchResult(
    val matchedFace: Face?,
    val distance: Float,
    val similarity: Float,
    val conclusion: Conclusion,
    val warnings: List<String> = emptyList(),
    val attributes: FaceAttributes? = null,
    val topCandidates: List<PersonMatchCandidate> = emptyList()
)
