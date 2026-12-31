package com.robin.facedemo.engine

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.util.Log
import com.robin.facedemo.domain.exception.FaceCompareException
import com.robin.facedemo.domain.model.FaceExtractionResult
import com.robin.facedemo.domain.model.NormalizedRect
import com.robin.facedemo.domain.service.LivenessObservation
import com.robin.facedemo.domain.service.Scoring
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.nio.FloatBuffer
import kotlin.math.min

/**
 * 基于 ML Kit + 纯 Kotlin 对齐 + ONNX Runtime (w600k_mbf.onnx + genderage.onnx) 的端侧人脸分析引擎。
 */
class OnnxInsightFaceEngine(
    private val context: Context,
    private val modelAssetPath: String = DEFAULT_MODEL_ASSET_PATH
) : FaceEngine {

    companion object {
        private const val TAG = "OnnxInsightFaceEngine"
        const val DEFAULT_MODEL_ASSET_PATH = "models/w600k_mbf.onnx"
        const val MODEL_FILE_NAME = "w600k_mbf_fp16.onnx"
        const val INPUT_SIZE = FaceAligner.TARGET_SIZE
        const val EMBEDDING_DIM = 512
    }

    private val detector = MlKitFaceDetector()
    internal val genderAgeEngine = GenderAgeEngine(context)
    private val initMutex = Mutex()

    @Volatile
    private var ortEnv: OrtEnvironment? = null

    @Volatile
    private var ortSession: OrtSession? = null

    private suspend fun getOrCreateSession(): Pair<OrtEnvironment, OrtSession> {
        val env = ortEnv
        val session = ortSession
        if (env != null && session != null) return env to session

        return initMutex.withLock {
            val cachedEnv = ortEnv
            val cachedSession = ortSession
            if (cachedEnv != null && cachedSession != null) {
                return@withLock cachedEnv to cachedSession
            }

            try {
                val modelFile = ensureModelFileCopied()
                val newEnv = OrtEnvironment.getEnvironment()
                val cores = Runtime.getRuntime().availableProcessors()
                val threads = min(4, (cores / 2).coerceAtLeast(2))

                val options = OrtSession.SessionOptions().apply {
                    setIntraOpNumThreads(threads)
                    setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
                }

                val newSession = newEnv.createSession(modelFile.absolutePath, options)
                ortEnv = newEnv
                ortSession = newSession
                Log.i(TAG, "Loaded ONNX model (${modelFile.length()} bytes), inputs=${newSession.inputNames}")
                newEnv to newSession
            } catch (e: Exception) {
                throw FaceCompareException.EngineException("加载 ONNX 模型失败: ${e.message}", e)
            }
        }
    }

    private fun ensureModelFileCopied(): File {
        val modelDir = File(context.filesDir, "models").apply { if (!exists()) mkdirs() }
        File(modelDir, "w600k_mbf.onnx").takeIf { it.exists() }?.delete()
        val outFile = File(modelDir, MODEL_FILE_NAME)
        if (outFile.exists() && outFile.length() > 5_000_000L) {
            return outFile
        }

        val tmpFile = File(modelDir, "$MODEL_FILE_NAME.tmp")
        context.assets.open(modelAssetPath).use { input ->
            FileOutputStream(tmpFile).use { output ->
                input.copyTo(output, bufferSize = 64 * 1024)
            }
        }
        if (outFile.exists()) outFile.delete()
        tmpFile.renameTo(outFile)
        return outFile
    }

    override suspend fun warmup() = withContext(Dispatchers.IO) {
        try {
            getOrCreateSession()
            genderAgeEngine.warmup()
        } catch (e: Exception) {
            Log.w(TAG, "Background ONNX warmup skipped: ${e.message}")
        }
        Unit
    }

    override suspend fun extractFromUri(
        uri: Uri,
        returnAlignedBitmap: Boolean
    ): FaceExtractionResult = withContext(Dispatchers.Default) {
        val decoded = ImageDecoder.decodeUri(context, uri)
        try {
            extractFromBitmap(decoded, returnAlignedBitmap)
        } finally {
            decoded.recycle()
        }
    }

    override suspend fun extractFromFile(
        file: File,
        returnAlignedBitmap: Boolean
    ): FaceExtractionResult = withContext(Dispatchers.Default) {
        val decoded = ImageDecoder.decodeFile(file)
        try {
            extractFromBitmap(decoded, returnAlignedBitmap)
        } finally {
            decoded.recycle()
        }
    }

    override suspend fun extractFromBitmap(
        bitmap: Bitmap,
        returnAlignedBitmap: Boolean
    ): FaceExtractionResult = withContext(Dispatchers.Default) {
        val detected = detector.detectPrimaryFace(bitmap)
        val aligned = FaceAligner.alignFace(bitmap, detected)
        try {
            val embedding = runInference(aligned)
            val quality = FaceQualityEvaluator.evaluate(aligned, detected)
            val attributes = genderAgeEngine.predict(bitmap, detected.boundingBox, detected.pose.roll)
            FaceExtractionResult(
                encoding = embedding,
                alignedBitmap = if (returnAlignedBitmap) aligned else null,
                faceCount = detected.faceCount,
                warnings = detected.warnings,
                attributes = attributes,
                quality = quality
            )
        } finally {
            if (!returnAlignedBitmap) {
                aligned.recycle()
            }
        }
    }

    override suspend fun extractAllFromUri(uri: Uri): GroupExtractionResult =
        withContext(Dispatchers.Default) {
            val decoded = ImageDecoder.decodeUri(context, uri)
            try {
                val imgW = decoded.width.coerceAtLeast(1)
                val imgH = decoded.height.coerceAtLeast(1)
                val allDetected = detector.detectAllFaces(decoded)
                val extracted = allDetected.map { face ->
                    val aligned = FaceAligner.alignFace(decoded, face)
                    val emb = runInference(aligned)
                    val attrs = genderAgeEngine.predict(decoded, face.boundingBox, face.pose.roll)
                    val box = NormalizedRect(
                        left = (face.boundingBox.left.toFloat() / imgW).coerceIn(0f, 1f),
                        top = (face.boundingBox.top.toFloat() / imgH).coerceIn(0f, 1f),
                        right = (face.boundingBox.right.toFloat() / imgW).coerceIn(0f, 1f),
                        bottom = (face.boundingBox.bottom.toFloat() / imgH).coerceIn(0f, 1f)
                    )
                    ExtractedGroupFace(
                        box = box,
                        encoding = emb,
                        attributes = attrs,
                        alignedBitmap = aligned,
                        warnings = face.warnings
                    )
                }
                GroupExtractionResult(
                    imageWidth = imgW,
                    imageHeight = imgH,
                    faces = extracted
                )
            } finally {
                decoded.recycle()
            }
        }

    override suspend fun observeLiveFrame(bitmap: Bitmap): LivenessObservation =
        withContext(Dispatchers.Default) {
            val detected = detector.detectPrimaryFaceOrNull(bitmap)
            if (detected == null) {
                LivenessObservation(facePresent = false)
            } else {
                val w = bitmap.width.coerceAtLeast(1)
                val h = bitmap.height.coerceAtLeast(1)
                val box = NormalizedRect(
                    left = (detected.boundingBox.left.toFloat() / w).coerceIn(0f, 1f),
                    top = (detected.boundingBox.top.toFloat() / h).coerceIn(0f, 1f),
                    right = (detected.boundingBox.right.toFloat() / w).coerceIn(0f, 1f),
                    bottom = (detected.boundingBox.bottom.toFloat() / h).coerceIn(0f, 1f)
                )
                LivenessObservation(
                    facePresent = true,
                    pose = detected.pose,
                    leftEyeOpenProb = detected.leftEyeOpenProb,
                    rightEyeOpenProb = detected.rightEyeOpenProb,
                    smilingProb = detected.smilingProb,
                    boundingBox = box,
                    frameWidth = w,
                    frameHeight = h
                )
            }
        }

    override suspend fun observeMultiLiveFrame(
        bitmap: Bitmap,
        maxFaces: Int
    ): LiveMultiFrameObservation = withContext(Dispatchers.Default) {
        val tracked = detector.detectAllFacesLive(bitmap, maxFaces)
        LiveMultiFrameObservation(
            frameWidth = bitmap.width.coerceAtLeast(1),
            frameHeight = bitmap.height.coerceAtLeast(1),
            faces = tracked
        )
    }

    override suspend fun extractEmbeddingForDetectedFace(
        bitmap: Bitmap,
        detected: DetectedFaceInfo
    ): FloatArray = withContext(Dispatchers.Default) {
        val aligned = FaceAligner.alignFace(bitmap, detected)
        try {
            runInference(aligned)
        } finally {
            aligned.recycle()
        }
    }

    override suspend fun extractShotMetricsFromUri(uri: Uri): List<ShotFaceExtraction> =
        withContext(Dispatchers.Default) {
            val decoded = ImageDecoder.decodeUri(context, uri)
            try {
                val faces = detector.detectAllFaces(decoded)
                faces.mapIndexed { idx, detected ->
                    val aligned = FaceAligner.alignFace(decoded, detected)
                    try {
                        val emb = runInference(aligned)
                        val quality = FaceQualityEvaluator.evaluate(aligned, detected)
                        ShotFaceExtraction(
                            index = idx + 1,
                            encoding = emb,
                            leftEyeOpenProb = detected.leftEyeOpenProb,
                            rightEyeOpenProb = detected.rightEyeOpenProb,
                            smilingProb = detected.smilingProb,
                            pose = detected.pose,
                            sharpnessScore = quality.sharpnessScore
                        )
                    } finally {
                        aligned.recycle()
                    }
                }
            } finally {
                decoded.recycle()
            }
        }

    internal suspend fun runInference(aligned112: Bitmap): FloatArray {
        val (env, session) = getOrCreateSession()
        val inputName = session.inputNames.firstOrNull()
            ?: throw FaceCompareException.EngineException("ONNX 模型缺少输入节点")

        val floatBuffer = preprocessRgbNchw(aligned112)
        val shape = longArrayOf(1L, 3L, INPUT_SIZE.toLong(), INPUT_SIZE.toLong())

        return try {
            OnnxTensor.createTensor(env, floatBuffer, shape).use { inputTensor ->
                session.run(mapOf(inputName to inputTensor)).use { results ->
                    val rawOutput = results[0].value
                    val rawEmbedding: FloatArray = when (rawOutput) {
                        is Array<*> -> (rawOutput[0] as? FloatArray)
                            ?: throw FaceCompareException.EngineException("输出张量格式异常")
                        is FloatArray -> rawOutput
                        else -> throw FaceCompareException.EngineException(
                            "不支持的输出张量类型: ${rawOutput?.javaClass?.simpleName}"
                        )
                    }
                    Scoring.l2Normalize(rawEmbedding)
                }
            }
        } catch (e: FaceCompareException) {
            throw e
        } catch (e: Exception) {
            throw FaceCompareException.EngineException("ONNX 推理失败: ${e.message}", e)
        }
    }

    private fun preprocessRgbNchw(bitmap: Bitmap): FloatBuffer {
        val area = INPUT_SIZE * INPUT_SIZE
        val pixels = IntArray(area)
        bitmap.getPixels(pixels, 0, INPUT_SIZE, 0, 0, INPUT_SIZE, INPUT_SIZE)

        val buffer = FloatBuffer.allocate(3 * area)
        val data = buffer.array()
        for (i in 0 until area) {
            val pixel = pixels[i]
            val r = ((pixel shr 16) and 0xFF)
            val g = ((pixel shr 8) and 0xFF)
            val b = (pixel and 0xFF)
            data[i] = (r - 127.5f) / 127.5f
            data[area + i] = (g - 127.5f) / 127.5f
            data[2 * area + i] = (b - 127.5f) / 127.5f
        }
        buffer.rewind()
        return buffer
    }

    override fun close() {
        try {
            ortSession?.close()
        } catch (_: Exception) {
        }
        try {
            genderAgeEngine.close()
        } catch (_: Exception) {
        }
        try {
            detector.close()
        } catch (_: Exception) {
        }
        ortSession = null
    }
}
