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
import com.robin.facedemo.domain.model.FaceMatchResult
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
            warnings = warnings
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
                    warnings = targetRes.warnings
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
            sourceWarnings = sourceRes.warnings
        )
    }

    /**
     * 相机实时帧 1:N 向量检索（完全替代旧版 LBPH，无需任何训练步骤）。
     */
    suspend fun matchAgainstLibrary(
        frameBitmap: Bitmap,
        enrolledFaces: List<Face>,
        config: CompareConfig = defaultConfig
    ): FaceMatchResult = withContext(Dispatchers.Default) {
        val probe = engine.extractFromBitmap(frameBitmap, returnAlignedBitmap = false)
        val validFaces = enrolledFaces.filter { it.hasEmbedding }

        if (validFaces.isEmpty()) {
            return@withContext FaceMatchResult(
                matchedFace = null,
                distance = 2f,
                similarity = 0f,
                conclusion = Conclusion.DIFFERENT,
                warnings = probe.warnings + "人脸库暂无有效特征向量，请先录入人脸"
            )
        }

        var bestFace: Face? = null
        var bestDistance = Float.MAX_VALUE

        for (face in validFaces) {
            val emb = face.embedding ?: continue
            if (emb.size != probe.encoding.size) continue
            val dist = Scoring.cosineDistance(probe.encoding, emb)
            if (dist < bestDistance) {
                bestDistance = dist
                bestFace = face
            }
        }

        val similarity = Scoring.calculateSimilarity(bestDistance, config.threshold, config.steepness)
        val conclusion = Scoring.classifyConclusion(similarity, config)

        FaceMatchResult(
            matchedFace = bestFace,
            distance = bestDistance,
            similarity = similarity,
            conclusion = conclusion,
            warnings = probe.warnings
        )
    }
}
