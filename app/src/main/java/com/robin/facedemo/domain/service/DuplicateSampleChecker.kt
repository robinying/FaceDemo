package com.robin.facedemo.domain.service

import com.robin.facedemo.domain.model.CompareConfig

sealed class DuplicateCheckResult {
    data object Clean : DuplicateCheckResult()
    data class SamePersonDuplicate(
        val personName: String,
        val distance: Float
    ) : DuplicateCheckResult()

    data class OtherPersonConflict(
        val existingPersonName: String,
        val similarity: Float,
        val distance: Float
    ) : DuplicateCheckResult()
}

data class DuplicateInspection(
    val result: DuplicateCheckResult,
    val suggestedPersonName: String? = null,
    val suggestedSimilarity: Float? = null
)

/**
 * 入库防重与跨人冲突检测器：
 * - 同人已有样本余弦距离 < 0.12：判定为高度重复样本（建议跳过，防止人脸库样本膨胀）
 * - 命中库内其他人员且相似度 >= 80%：判定为疑似同人异名冲突，提示用户合并归属
 */
object DuplicateSampleChecker {

    const val SAME_PERSON_DUPLICATE_DISTANCE = 0.12f
    const val CONFLICT_MIN_SIMILARITY = 80f

    fun inspect(
        probeEmbedding: FloatArray,
        targetPersonName: String?,
        snapshot: IndexedFaceSnapshot,
        config: CompareConfig = CompareConfig()
    ): DuplicateInspection {
        if (snapshot.isEmpty) {
            return DuplicateInspection(DuplicateCheckResult.Clean)
        }

        val normalizedTarget = targetPersonName?.trim().orEmpty()
        if (normalizedTarget.isNotEmpty()) {
            val minSameDist = snapshot.findMinDistanceForPersonName(probeEmbedding, normalizedTarget)
            if (minSameDist != null && minSameDist < SAME_PERSON_DUPLICATE_DISTANCE) {
                return DuplicateInspection(
                    result = DuplicateCheckResult.SamePersonDuplicate(
                        personName = normalizedTarget,
                        distance = minSameDist
                    ),
                    suggestedPersonName = normalizedTarget,
                    suggestedSimilarity = Scoring.calculateSimilarity(minSameDist, config.threshold, config.steepness)
                )
            }
        }

        val topCandidates = snapshot.rankTopCandidates(probeEmbedding, config, topK = 3)
        val topConflict = topCandidates.firstOrNull { candidate ->
            candidate.similarity >= CONFLICT_MIN_SIMILARITY &&
                (normalizedTarget.isEmpty() || !candidate.personName.equals(normalizedTarget, ignoreCase = true))
        }

        if (topConflict != null) {
            return DuplicateInspection(
                result = DuplicateCheckResult.OtherPersonConflict(
                    existingPersonName = topConflict.personName,
                    similarity = topConflict.similarity,
                    distance = topConflict.distance
                ),
                suggestedPersonName = topConflict.personName,
                suggestedSimilarity = topConflict.similarity
            )
        }

        val topMatch = topCandidates.firstOrNull()
        return DuplicateInspection(
            result = DuplicateCheckResult.Clean,
            suggestedPersonName = topMatch?.takeIf { it.similarity >= CONFLICT_MIN_SIMILARITY }?.personName,
            suggestedSimilarity = topMatch?.takeIf { it.similarity >= CONFLICT_MIN_SIMILARITY }?.similarity
        )
    }
}
