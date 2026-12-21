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
import com.robin.facedemo.domain.model.GroupFaceItem
import com.robin.facedemo.domain.model.GroupPhotoResult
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
     * 合照多人脸同时识别：检测照片内所有人脸并逐一与本地人脸库比对，返回归一化坐标框、姓名、相似度与年龄/性别属性。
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
            val (bestFace, bestDist) = findBestMatch(extracted.encoding, validLibrary)
            val sim = if (bestFace != null) {
                Scoring.calculateSimilarity(bestDist, config.threshold, config.steepness)
            } else 0f
            val conclusion = if (bestFace != null) {
                Scoring.classifyConclusion(sim, config)
            } else Conclusion.DIFFERENT

            GroupFaceItem(
                index = idx + 1,
                box = extracted.box,
                matchedFace = if (conclusion != Conclusion.DIFFERENT) bestFace else null,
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
     * 相机实时帧 1:N 向量检索。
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
                warnings = probe.warnings + "人脸库暂无有效特征向量，请先录入人脸",
                attributes = probe.attributes
            )
        }

        val (bestFace, bestDistance) = findBestMatch(probe.encoding, validFaces)
        val similarity = Scoring.calculateSimilarity(bestDistance, config.threshold, config.steepness)
        val conclusion = Scoring.classifyConclusion(similarity, config)

        FaceMatchResult(
            matchedFace = bestFace,
            distance = bestDistance,
            similarity = similarity,
            conclusion = conclusion,
            warnings = probe.warnings,
            attributes = probe.attributes
        )
    }

    private fun findBestMatch(probe: FloatArray, library: List<Face>): Pair<Face?, Float> {
        var bestFace: Face? = null
        var bestDistance = Float.MAX_VALUE
        for (face in library) {
            val emb = face.embedding ?: continue
            if (emb.size != probe.size) continue
            val dist = Scoring.cosineDistance(probe, emb)
            if (dist < bestDistance) {
                bestDistance = dist
                bestFace = face
            }
        }
        return bestFace to (if (bestFace != null) bestDistance else 2f)
    }
}
