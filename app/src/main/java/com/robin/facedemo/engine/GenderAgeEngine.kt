package com.robin.facedemo.engine

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.util.Log
import com.robin.facedemo.domain.model.FaceAttributes
import com.robin.facedemo.domain.model.Gender
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.Closeable
import java.io.File
import java.io.FileOutputStream
import java.nio.FloatBuffer
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * InsightFace `genderage.onnx` (FP16, 0.65MB) 端侧年龄与性别推理引擎。
 * 规格：输入 [1, 3, 96, 96] RGB [0..255] float32 -> 输出 [1, 3] (femaleLogit, maleLogit, age/100)。
 */
class GenderAgeEngine(
    private val context: Context,
    private val modelAssetPath: String = DEFAULT_MODEL_ASSET_PATH
) : Closeable {

    companion object {
        private const val TAG = "GenderAgeEngine"
        const val DEFAULT_MODEL_ASSET_PATH = "models/genderage.onnx"
        const val MODEL_FILE_NAME = "genderage_fp16.onnx"
        const val INPUT_SIZE = 96
    }

    private val initMutex = Mutex()

    @Volatile
    private var ortEnv: OrtEnvironment? = null

    @Volatile
    private var ortSession: OrtSession? = null

    suspend fun warmup() = withContext(Dispatchers.IO) {
        try {
            getOrCreateSession()
        } catch (e: Exception) {
            Log.w(TAG, "GenderAge warmup skipped: ${e.message}")
        }
        Unit
    }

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

            val modelFile = ensureModelCopied()
            val newEnv = OrtEnvironment.getEnvironment()
            val options = OrtSession.SessionOptions().apply {
                setIntraOpNumThreads(2)
                setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
            }
            val newSession = newEnv.createSession(modelFile.absolutePath, options)
            ortEnv = newEnv
            ortSession = newSession
            Log.i(TAG, "Loaded genderage ONNX (${modelFile.length()} bytes)")
            newEnv to newSession
        }
    }

    private fun ensureModelCopied(): File {
        val modelDir = File(context.filesDir, "models").apply { if (!exists()) mkdirs() }
        val outFile = File(modelDir, MODEL_FILE_NAME)
        if (outFile.exists() && outFile.length() > 400_000L) {
            return outFile
        }
        val tmp = File(modelDir, "$MODEL_FILE_NAME.tmp")
        context.assets.open(modelAssetPath).use { input ->
            FileOutputStream(tmp).use { output ->
                input.copyTo(output, bufferSize = 32 * 1024)
            }
        }
        if (outFile.exists()) outFile.delete()
        tmp.renameTo(outFile)
        return outFile
    }

    suspend fun predict(
        sourceBitmap: Bitmap,
        faceBox: Rect,
        rollDegrees: Float = 0f
    ): FaceAttributes? =
        withContext(Dispatchers.Default) {
            val crop = cropAlignedSquare96(sourceBitmap, faceBox, rollDegrees)
            try {
                runInference(crop)
            } catch (e: Exception) {
                Log.w(TAG, "GenderAge inference failed: ${e.message}")
                null
            } finally {
                crop.recycle()
            }
        }

    internal suspend fun runInference(crop96: Bitmap): FaceAttributes {
        val (env, session) = getOrCreateSession()
        val inputName = session.inputNames.first()
        val buffer = preprocessRgbRawNchw(crop96)
        val shape = longArrayOf(1L, 3L, INPUT_SIZE.toLong(), INPUT_SIZE.toLong())

        return OnnxTensor.createTensor(env, buffer, shape).use { tensor ->
            session.run(mapOf(inputName to tensor)).use { results ->
                val raw = results[0].value
                val out: FloatArray = when (raw) {
                    is Array<*> -> raw[0] as FloatArray
                    is FloatArray -> raw
                    else -> throw IllegalStateException("Unexpected output type")
                }
                val gender = if (out[1] >= out[0]) Gender.MALE else Gender.FEMALE
                FaceAttributes(gender = gender)
            }
        }
    }

    /**
     * 针对 ML Kit 人脸框（比 RetinaFace 框偏大 ~15-20%）采用 1.2x 边界钳制正方形裁剪，
     * 避免近景出现纯黑填充边，并在头部倾斜 >= 3° 时通过 Matrix 旋转摆正，再缩放至 96x96。
     */
    private fun cropAlignedSquare96(source: Bitmap, box: Rect, rollDegrees: Float): Bitmap {
        val desiredSide = (max(box.width(), box.height()) * 1.2f).coerceAtLeast(16f)
        val maxAvailable = min(source.width, source.height).toFloat().coerceAtLeast(16f)
        val side = min(desiredSide, maxAvailable)
        val half = side / 2f

        val cx = box.exactCenterX().coerceIn(half, (source.width - half).coerceAtLeast(half))
        val cy = box.exactCenterY().coerceIn(half, (source.height - half).coerceAtLeast(half))

        val scale = INPUT_SIZE.toFloat() / side
        val matrix = Matrix().apply {
            postTranslate(-cx, -cy)
            if (abs(rollDegrees) >= 3f) {
                postRotate(-rollDegrees)
            }
            postScale(scale, scale)
            postTranslate(INPUT_SIZE / 2f, INPUT_SIZE / 2f)
        }

        val output = Bitmap.createBitmap(INPUT_SIZE, INPUT_SIZE, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        canvas.drawBitmap(source, matrix, paint)
        return output
    }

    private fun preprocessRgbRawNchw(bitmap: Bitmap): FloatBuffer {
        val area = INPUT_SIZE * INPUT_SIZE
        val pixels = IntArray(area)
        bitmap.getPixels(pixels, 0, INPUT_SIZE, 0, 0, INPUT_SIZE, INPUT_SIZE)

        val buffer = FloatBuffer.allocate(3 * area)
        val data = buffer.array()
        for (i in 0 until area) {
            val p = pixels[i]
            data[i] = ((p ushr 16) and 0xFF).toFloat()
            data[area + i] = ((p ushr 8) and 0xFF).toFloat()
            data[2 * area + i] = (p and 0xFF).toFloat()
        }
        buffer.rewind()
        return buffer
    }

    override fun close() {
        try {
            ortSession?.close()
        } catch (_: Exception) {
        }
        ortSession = null
    }
}
