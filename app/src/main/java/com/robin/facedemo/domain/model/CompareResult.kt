package com.robin.facedemo.domain.model

data class CompareResult(
    val sourceLabel: String,
    val targetLabel: String,
    val distance: Float,
    val threshold: Float,
    val similarity: Float,
    val conclusion: Conclusion,
    val warnings: List<String> = emptyList()
)

data class BatchCompareItem(
    val targetUriString: String,
    val displayName: String,
    val distance: Float? = null,
    val similarity: Float? = null,
    val conclusion: Conclusion? = null,
    val warnings: List<String> = emptyList(),
    val error: String? = null
) {
    val isSuccess: Boolean get() = error == null && similarity != null
}

data class BatchCompareResult(
    val sourceUriString: String,
    val items: List<BatchCompareItem>,
    val sourceWarnings: List<String> = emptyList()
)

data class FaceMatchResult(
    val matchedFace: Face?,
    val distance: Float,
    val similarity: Float,
    val conclusion: Conclusion,
    val warnings: List<String> = emptyList()
)
