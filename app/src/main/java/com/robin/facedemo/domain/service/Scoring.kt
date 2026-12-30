package com.robin.facedemo.domain.service

import com.robin.facedemo.domain.model.CompareConfig
import com.robin.facedemo.domain.model.Conclusion
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.sqrt

object Scoring {

    const val DEFAULT_CENTROID_WEIGHT = 0.6f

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
     * 计算同一人员多条样本的 L2 归一化均值原型向量（Centroid）。
     */
    fun computeCentroid(embeddings: List<FloatArray>): FloatArray {
        require(embeddings.isNotEmpty()) { "Embeddings list must not be empty" }
        if (embeddings.size == 1) return l2Normalize(embeddings[0])
        val dim = embeddings[0].size
        val sum = DoubleArray(dim)
        for (emb in embeddings) {
            require(emb.size == dim) { "Embedding dimensions mismatch: ${emb.size} vs $dim" }
            for (i in 0 until dim) {
                sum[i] += emb[i].toDouble()
            }
        }
        val mean = FloatArray(dim) { i -> (sum[i] / embeddings.size).toFloat() }
        return l2Normalize(mean)
    }

    /**
     * 人物混合距离：0.6 × Centroid 距离 + 0.4 × 最近样本距离。
     * 单样本时两者相等，严格退化为标准余弦距离。
     */
    fun hybridPersonDistance(
        centroidDistance: Float,
        nearestDistance: Float,
        centroidWeight: Float = DEFAULT_CENTROID_WEIGHT
    ): Float {
        val w = centroidWeight.coerceIn(0f, 1f)
        return max(0f, w * centroidDistance + (1f - w) * nearestDistance)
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
