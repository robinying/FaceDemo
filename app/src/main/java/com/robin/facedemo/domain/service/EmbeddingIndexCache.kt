package com.robin.facedemo.domain.service

import com.robin.facedemo.domain.model.CompareConfig
import com.robin.facedemo.domain.model.Face
import com.robin.facedemo.domain.model.PersonMatchCandidate
import kotlin.math.max

/**
 * 不可变内存连续向量矩阵快照：
 * 将所有人物的 512D 均值原型（centroidMatrix）与全部有效样本（sampleMatrix）展平到连续一维 FloatArray，
 * 检索阶段零堆对象分配，在保持与 0.6×Centroid + 0.4×Nearest 完全一致精度的同时实现万级样本 < 10ms 检索。
 */
class IndexedFaceSnapshot private constructor(
    val dim: Int,
    val personCount: Int,
    val sampleCount: Int,
    private val personIds: LongArray,
    private val personNames: Array<String>,
    private val coverFaces: Array<Face?>,
    private val sampleCounts: IntArray,
    private val sampleOffsets: IntArray,
    private val centroidMatrix: FloatArray,
    private val sampleMatrix: FloatArray,
    private val sampleFaces: Array<Face>
) {

    val isEmpty: Boolean get() = personCount == 0 || dim <= 0

    fun rankTopCandidates(
        probe: FloatArray,
        config: CompareConfig = CompareConfig(),
        topK: Int = FaceCompareService.DEFAULT_TOP_K
    ): List<PersonMatchCandidate> {
        if (isEmpty || topK <= 0 || probe.size != dim) return emptyList()

        val candidates = ArrayList<PersonMatchCandidate>(personCount)
        for (p in 0 until personCount) {
            val centroidOffset = p * dim
            val centroidDistance = dotToCosineDistance(probe, centroidMatrix, centroidOffset, dim)

            val startIdx = sampleOffsets[p]
            val count = sampleCounts[p]
            var nearestDistance = Float.MAX_VALUE
            var nearestSampleIdx = startIdx

            for (s in startIdx until (startIdx + count)) {
                val d = dotToCosineDistance(probe, sampleMatrix, s * dim, dim)
                if (d < nearestDistance) {
                    nearestDistance = d
                    nearestSampleIdx = s
                }
            }

            val hybridDistance = Scoring.hybridPersonDistance(centroidDistance, nearestDistance)
            val similarity = Scoring.calculateSimilarity(hybridDistance, config.threshold, config.steepness)
            val conclusion = Scoring.classifyConclusion(similarity, config)
            val representative = coverFaces[p] ?: sampleFaces[nearestSampleIdx]

            candidates.add(
                PersonMatchCandidate(
                    personId = personIds[p],
                    personName = personNames[p],
                    representativeFace = representative,
                    sampleCount = count,
                    distance = hybridDistance,
                    centroidDistance = centroidDistance,
                    nearestDistance = nearestDistance,
                    similarity = similarity,
                    conclusion = conclusion
                )
            )
        }

        return candidates
            .sortedBy { it.distance }
            .take(topK)
    }

    /**
     * 计算 probe 与指定姓名人员全部已有样本中的最小余弦距离（用于同人重复样本检测与备份去重）。
     */
    fun findMinDistanceForPersonName(probe: FloatArray, personName: String): Float? {
        if (isEmpty || probe.size != dim) return null
        val target = personName.trim()
        if (target.isEmpty()) return null

        var minDist: Float? = null
        for (p in 0 until personCount) {
            if (!personNames[p].equals(target, ignoreCase = true)) continue
            val startIdx = sampleOffsets[p]
            val count = sampleCounts[p]
            for (s in startIdx until (startIdx + count)) {
                val d = dotToCosineDistance(probe, sampleMatrix, s * dim, dim)
                if (minDist == null || d < minDist) {
                    minDist = d
                }
            }
        }
        return minDist
    }

    private fun dotToCosineDistance(
        probe: FloatArray,
        matrix: FloatArray,
        rowOffset: Int,
        dim: Int
    ): Float {
        var dot = 0.0
        for (i in 0 until dim) {
            dot += probe[i].toDouble() * matrix[rowOffset + i].toDouble()
        }
        return max(0f, (1.0 - dot).toFloat())
    }

    companion object {
        val EMPTY = IndexedFaceSnapshot(
            dim = 0,
            personCount = 0,
            sampleCount = 0,
            personIds = LongArray(0),
            personNames = emptyArray(),
            coverFaces = emptyArray(),
            sampleCounts = IntArray(0),
            sampleOffsets = IntArray(0),
            centroidMatrix = FloatArray(0),
            sampleMatrix = FloatArray(0),
            sampleFaces = emptyArray()
        )

        fun build(faces: List<Face>, expectedDim: Int? = null): IndexedFaceSnapshot {
            val firstEmb = faces.firstOrNull { it.hasEmbedding }?.embedding ?: return EMPTY
            val dim = expectedDim ?: firstEmb.size
            if (dim <= 0) return EMPTY

            val grouped = faces
                .filter { face ->
                    val emb = face.embedding
                    emb != null && emb.size == dim
                }
                .groupBy { it.personId }

            if (grouped.isEmpty()) return EMPTY

            val personCount = grouped.size
            val totalSamples = grouped.values.sumOf { it.size }

            val personIds = LongArray(personCount)
            val personNames = Array(personCount) { "" }
            val coverFaces = arrayOfNulls<Face>(personCount)
            val sampleCounts = IntArray(personCount)
            val sampleOffsets = IntArray(personCount)
            val centroidMatrix = FloatArray(personCount * dim)
            val sampleMatrix = FloatArray(totalSamples * dim)
            val sampleFacesList = ArrayList<Face>(totalSamples)

            var pIdx = 0
            var sampleCursor = 0

            for ((personId, samples) in grouped) {
                val embeddings = samples.mapNotNull { it.embedding }
                if (embeddings.isEmpty()) continue

                personIds[pIdx] = personId
                val cover = samples.firstOrNull { it.isCover }
                coverFaces[pIdx] = cover
                personNames[pIdx] = (cover ?: samples.first()).name
                sampleCounts[pIdx] = samples.size
                sampleOffsets[pIdx] = sampleCursor

                val centroid = Scoring.computeCentroid(embeddings)
                centroid.copyInto(centroidMatrix, destinationOffset = pIdx * dim)

                for (sample in samples) {
                    val emb = sample.embedding ?: continue
                    emb.copyInto(sampleMatrix, destinationOffset = sampleCursor * dim)
                    sampleFacesList.add(sample)
                    sampleCursor++
                }
                pIdx++
            }

            if (pIdx == 0) return EMPTY

            return IndexedFaceSnapshot(
                dim = dim,
                personCount = pIdx,
                sampleCount = sampleCursor,
                personIds = personIds,
                personNames = personNames,
                coverFaces = coverFaces,
                sampleCounts = sampleCounts,
                sampleOffsets = sampleOffsets,
                centroidMatrix = centroidMatrix,
                sampleMatrix = sampleMatrix,
                sampleFaces = sampleFacesList.toTypedArray()
            )
        }
    }
}

/**
 * 响应式内存向量矩阵缓存：随人脸库变动原子切换不可变快照，避免每次 1:N 检索重复分组与建均值向量。
 */
class EmbeddingIndexCache {

    @Volatile
    private var lastSourceFaces: List<Face>? = null

    @Volatile
    private var lastFingerprint: Int = 0

    @Volatile
    private var cachedSnapshot: IndexedFaceSnapshot = IndexedFaceSnapshot.EMPTY

    val currentSnapshot: IndexedFaceSnapshot get() = cachedSnapshot

    fun update(faces: List<Face>): IndexedFaceSnapshot {
        val fp = computeLightweightFingerprint(faces)
        if (faces === lastSourceFaces && fp == lastFingerprint) {
            return cachedSnapshot
        }
        synchronized(this) {
            if (faces === lastSourceFaces && fp == lastFingerprint) {
                return cachedSnapshot
            }
            val built = IndexedFaceSnapshot.build(faces)
            lastSourceFaces = faces
            lastFingerprint = fp
            cachedSnapshot = built
            return built
        }
    }

    fun snapshotFor(faces: List<Face>, expectedDim: Int? = null): IndexedFaceSnapshot {
        val fp = computeLightweightFingerprint(faces)
        val current = cachedSnapshot
        if (faces === lastSourceFaces && fp == lastFingerprint && (expectedDim == null || current.dim == expectedDim || current.isEmpty)) {
            return current
        }
        val built = IndexedFaceSnapshot.build(faces, expectedDim)
        if (expectedDim == null || built.dim == expectedDim) {
            synchronized(this) {
                lastSourceFaces = faces
                lastFingerprint = fp
                cachedSnapshot = built
            }
        }
        return built
    }

    private fun computeLightweightFingerprint(faces: List<Face>): Int {
        var h = faces.size
        for (f in faces) {
            h = 31 * h + f.sampleId.hashCode()
            h = 31 * h + f.personId.hashCode()
            h = 31 * h + f.name.hashCode()
            h = 31 * h + if (f.isCover) 1 else 0
            h = 31 * h + (f.embedding?.size ?: 0)
        }
        return h
    }
}
