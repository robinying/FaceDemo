package com.robin.facedemo.domain.service

import android.graphics.Bitmap
import android.net.Uri
import com.robin.facedemo.domain.exception.FaceCompareException
import com.robin.facedemo.domain.model.BatchCompareItem
import com.robin.facedemo.domain.model.BatchCompareResult
import com.robin.facedemo.domain.model.CompareConfig
import com.robin.facedemo.domain.model.CompareResult
import com.robin.facedemo.domain.model.Conclusion
import com.robin.facedemo.domain.model.Face
import com.robin.facedemo.domain.model.FaceAttributes
import com.robin.facedemo.domain.model.FaceMatchResult
import com.robin.facedemo.domain.model.GroupFaceItem
import com.robin.facedemo.domain.model.GroupPhotoResult
import com.robin.facedemo.domain.model.PersonMatchCandidate
import com.robin.facedemo.engine.FaceEngine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext

class FaceCompareService(
    private val engine: FaceEngine,
    private val defaultConfig: CompareConfig = CompareConfig()
) {

    companion object {
        const val DEFAULT_TOP_K = 3
    }

    suspend fun comparePair(
        sourceUri: Uri,
        targetUri: Uri,
        sourceLabel: String = "照片 A",
        targetLabel: String = "照片 B",
        config: CompareConfig = defaultConfig
    ): CompareResult = withContext(Dispatchers.Default) {
        val sourceRes = engine.extractFromUri(sourceUri, returnAlignedBitmap = false)
        val targetRes = engine.extractFromUri(targetUri, returnAlignedBitmap = false)

        val distance = Scoring.cosineDistance(sourceRes.encoding, targetRes.encoding)
        val similarity = Scoring.calculateSimilarity(distance, config.threshold, config.steepness)
        val conclusion = Scoring.classifyConclusion(similarity, config)

        val warnings = buildList {
            sourceRes.warnings.forEach { add("[$sourceLabel] $it") }
            targetRes.warnings.forEach { add("[$targetLabel] $it") }
        }

        CompareResult(
            sourceLabel = sourceLabel,
            targetLabel = targetLabel,
            distance = distance,
            threshold = config.threshold,
            similarity = similarity,
            conclusion = conclusion,
            warnings = warnings,
            sourceAttributes = sourceRes.attributes,
            targetAttributes = targetRes.attributes
        )
    }

    suspend fun compareBatch(
        sourceUri: Uri,
        targets: List<Pair<Uri, String>>,
        config: CompareConfig = defaultConfig,
        onItemDone: (completed: Int, total: Int) -> Unit = { _, _ -> }
    ): BatchCompareResult = withContext(Dispatchers.Default) {
        val sourceRes = engine.extractFromUri(sourceUri, returnAlignedBitmap = false)
        val total = targets.size
        val results = ArrayList<BatchCompareItem>(total)

        for ((index, targetPair) in targets.withIndex()) {
            coroutineContext.ensureActive()
            val (targetUri, displayName) = targetPair
            val item = try {
                val targetRes = engine.extractFromUri(targetUri, returnAlignedBitmap = false)
                val distance = Scoring.cosineDistance(sourceRes.encoding, targetRes.encoding)
                val similarity = Scoring.calculateSimilarity(distance, config.threshold, config.steepness)
                val conclusion = Scoring.classifyConclusion(similarity, config)
                BatchCompareItem(
                    targetUriString = targetUri.toString(),
                    displayName = displayName,
                    distance = distance,
                    similarity = similarity,
                    conclusion = conclusion,
                    warnings = targetRes.warnings,
                    attributes = targetRes.attributes
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: FaceCompareException) {
                BatchCompareItem(
                    targetUriString = targetUri.toString(),
                    displayName = displayName,
                    error = e.message ?: "比对失败"
                )
            } catch (e: Exception) {
                BatchCompareItem(
                    targetUriString = targetUri.toString(),
                    displayName = displayName,
                    error = e.message ?: "未知错误"
                )
            }
            results.add(item)
            onItemDone(index + 1, total)
        }

        val sorted = results.sortedWith(
            compareByDescending<BatchCompareItem> { it.isSuccess }
                .thenByDescending { it.similarity ?: -1f }
        )

        BatchCompareResult(
            sourceUriString = sourceUri.toString(),
            items = sorted,
            sourceWarnings = sourceRes.warnings,
            sourceAttributes = sourceRes.attributes
        )
    }

    /**
     * 合照多人脸同时识别：检测照片内所有人脸并逐一按人物混合原型与本地人脸库比对。
     */
    suspend fun analyzeGroupPhoto(
        photoUri: Uri,
        enrolledFaces: List<Face>,
        config: CompareConfig = defaultConfig
    ): GroupPhotoResult = withContext(Dispatchers.Default) {
        val group = engine.extractAllFromUri(photoUri)
        val validLibrary = enrolledFaces.filter { it.hasEmbedding }
        val warnings = mutableListOf<String>()
        if (validLibrary.isEmpty()) {
            warnings.add("本地人脸库暂无样本，仅展示检测到的人脸框与性别属性")
        }

        val items = group.faces.mapIndexed { idx, extracted ->
            val top = rankPersonCandidates(
                probe = extracted.encoding,
                library = validLibrary,
                config = config,
                topK = 1
            ).firstOrNull()

            val bestDist = top?.distance ?: 2f
            val sim = top?.similarity ?: 0f
            val conclusion = top?.conclusion ?: Conclusion.DIFFERENT

            GroupFaceItem(
                index = idx + 1,
                box = extracted.box,
                matchedFace = if (conclusion != Conclusion.DIFFERENT) top?.representativeFace else null,
                distance = bestDist,
                similarity = sim,
                conclusion = conclusion,
                attributes = extracted.attributes,
                alignedBitmap = extracted.alignedBitmap,
                encoding = extracted.encoding
            )
        }

        GroupPhotoResult(
            imageWidth = group.imageWidth,
            imageHeight = group.imageHeight,
            faces = items,
            warnings = warnings
        )
    }

    /**
     * 相机实时帧 1:N 向量检索（混合原型融合 + 按人去重 Top-K 候选）。
     */
    suspend fun matchAgainstLibrary(
        frameBitmap: Bitmap,
        enrolledFaces: List<Face>,
        config: CompareConfig = defaultConfig,
        topK: Int = DEFAULT_TOP_K
    ): FaceMatchResult = withContext(Dispatchers.Default) {
        val probe = engine.extractFromBitmap(frameBitmap, returnAlignedBitmap = false)
        matchEmbeddingAgainstLibrary(
            probeEncoding = probe.encoding,
            enrolledFaces = enrolledFaces,
            config = config,
            warnings = probe.warnings,
            attributes = probe.attributes,
            topK = topK
        )
    }

    /**
     * 使用已提取的特征向量直接执行 1:N 检索（避免活体防换脸校验后二次重复推理）。
     */
    fun matchEmbeddingAgainstLibrary(
        probeEncoding: FloatArray,
        enrolledFaces: List<Face>,
        config: CompareConfig = defaultConfig,
        warnings: List<String> = emptyList(),
        attributes: FaceAttributes? = null,
        topK: Int = DEFAULT_TOP_K
    ): FaceMatchResult {
        val validFaces = enrolledFaces.filter { it.hasEmbedding }

        if (validFaces.isEmpty()) {
            return FaceMatchResult(
                matchedFace = null,
                distance = 2f,
                similarity = 0f,
                conclusion = Conclusion.DIFFERENT,
                warnings = warnings + "人脸库暂无有效特征向量，请先录入人脸",
                attributes = attributes,
                topCandidates = emptyList()
            )
        }

        val candidates = rankPersonCandidates(
            probe = probeEncoding,
            library = validFaces,
            config = config,
            topK = topK
        )
        val best = candidates.firstOrNull()
            ?: return FaceMatchResult(
                matchedFace = null,
                distance = 2f,
                similarity = 0f,
                conclusion = Conclusion.DIFFERENT,
                warnings = warnings + "人脸库无维度匹配的有效特征向量",
                attributes = attributes,
                topCandidates = emptyList()
            )

        return FaceMatchResult(
            matchedFace = best.representativeFace,
            distance = best.distance,
            similarity = best.similarity,
            conclusion = best.conclusion,
            warnings = warnings,
            attributes = attributes,
            topCandidates = candidates
        )
    }

    /**
     * 按 personId 聚合多样本，计算 0.6 × Centroid + 0.4 × Nearest 混合距离并返回 Top-K 人物候选。
     */
    internal fun rankPersonCandidates(
        probe: FloatArray,
        library: List<Face>,
        config: CompareConfig = defaultConfig,
        topK: Int = DEFAULT_TOP_K
    ): List<PersonMatchCandidate> {
        if (library.isEmpty() || topK <= 0) return emptyList()

        val byPerson = library
            .filter { face ->
                val emb = face.embedding
                emb != null && emb.size == probe.size
            }
            .groupBy { it.personId }

        if (byPerson.isEmpty()) return emptyList()

        val candidates = ArrayList<PersonMatchCandidate>(byPerson.size)
        for ((personId, samples) in byPerson) {
            val embeddings = samples.mapNotNull { it.embedding }
            if (embeddings.isEmpty()) continue

            val centroid = Scoring.computeCentroid(embeddings)
            val centroidDistance = Scoring.cosineDistance(probe, centroid)

            var nearestDistance = Float.MAX_VALUE
            var nearestFace = samples.first()
            for (sample in samples) {
                val emb = sample.embedding ?: continue
                val d = Scoring.cosineDistance(probe, emb)
                if (d < nearestDistance) {
                    nearestDistance = d
                    nearestFace = sample
                }
            }

            val hybridDistance = Scoring.hybridPersonDistance(centroidDistance, nearestDistance)
            val similarity = Scoring.calculateSimilarity(hybridDistance, config.threshold, config.steepness)
            val conclusion = Scoring.classifyConclusion(similarity, config)
            val representative = samples.firstOrNull { it.isCover } ?: nearestFace

            candidates.add(
                PersonMatchCandidate(
                    personId = personId,
                    personName = representative.name,
                    representativeFace = representative,
                    sampleCount = samples.size,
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
}
