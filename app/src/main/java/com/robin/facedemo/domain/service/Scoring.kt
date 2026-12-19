package com.robin.facedemo.domain.service

import com.robin.facedemo.domain.model.CompareConfig
import com.robin.facedemo.domain.model.Conclusion
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.sqrt

object Scoring {

    fun l2Normalize(vector: FloatArray): FloatArray {
        var sumSq = 0.0
        for (v in vector) {
            sumSq += v.toDouble() * v.toDouble()
        }
        val norm = sqrt(sumSq)
        if (norm <= 1e-12) return vector.copyOf()
        return FloatArray(vector.size) { i -> (vector[i] / norm).toFloat() }
    }

    /**
     * 余弦距离：假定 v1、v2 已 L2 归一化，范围 [0, 2]，严格对齐 Python 端。
     */
    fun cosineDistance(v1: FloatArray, v2: FloatArray): Float {
        require(v1.size == v2.size) { "Embedding dimensions mismatch: ${v1.size} vs ${v2.size}" }
        var dot = 0.0
        for (i in v1.indices) {
            dot += v1[i].toDouble() * v2[i].toDouble()
        }
        return max(0f, (1.0 - dot).toFloat())
    }

    /**
     * Sigmoid 相似度评分，与 Python 端 service.py 公式完全一致。
     */
    fun calculateSimilarity(
        distance: Float,
        threshold: Float = CompareConfig().threshold,
        steepness: Float = CompareConfig().steepness
    ): Float {
        if (distance <= 0f) return 100f
        val exponent = steepness * (distance - threshold) / threshold
        return when {
            exponent >= 700f -> 0f
            exponent <= -700f -> 100f
            else -> (100.0 / (1.0 + exp(exponent.toDouble()))).toFloat()
        }
    }

    fun classifyConclusion(
        similarity: Float,
        config: CompareConfig = CompareConfig()
    ): Conclusion {
        return when {
            similarity >= config.highCutoff -> Conclusion.HIGH_MATCH
            similarity >= config.mediumCutoff -> Conclusion.POSSIBLE_MATCH
            else -> Conclusion.DIFFERENT
        }
    }
}
