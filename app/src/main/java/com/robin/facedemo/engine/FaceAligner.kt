package com.robin.facedemo.engine

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PointF
import android.graphics.Rect
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * 纯 Kotlin 2D 相似变换（Umeyama 4 自由度最小二乘闭式解），
 * 将检测到的 5 点关键点对齐裁剪为 ArcFace 标准 112x112 人脸图，零 OpenCV 依赖。
 */
object FaceAligner {

    const val TARGET_SIZE = 112

    // ArcFace 官方 112x112 5 点模板坐标：左眼、右眼、鼻尖、左嘴角、右嘴角
    val ARC_FACE_DST_COORDS: List<Pair<Float, Float>> = listOf(
        38.2946f to 51.6963f,
        73.5318f to 51.5014f,
        56.0252f to 71.7366f,
        41.5493f to 92.3655f,
        70.7299f to 92.2041f
    )

    /**
     * 计算从 src -> dst 的 2D 相似变换 3x3 矩阵（行优先 9 元素）：
     * [ a, -b, tx ]
     * [ b,  a, ty ]
     * [ 0,  0,  1 ]
     */
    fun estimateSimilarityTransform(
        src: List<Pair<Float, Float>>,
        dst: List<Pair<Float, Float>> = ARC_FACE_DST_COORDS
    ): FloatArray {
        require(src.size == dst.size && src.size >= 2) {
            "Need matching point pairs (>= 2), got src=${src.size}, dst=${dst.size}"
        }
        val n = src.size.toDouble()
        var meanSrcX = 0.0
        var meanSrcY = 0.0
        var meanDstX = 0.0
        var meanDstY = 0.0
        for (i in src.indices) {
            meanSrcX += src[i].first
            meanSrcY += src[i].second
            meanDstX += dst[i].first
            meanDstY += dst[i].second
        }
        meanSrcX /= n
        meanSrcY /= n
        meanDstX /= n
        meanDstY /= n

        var denom = 0.0
        var numA = 0.0
        var numB = 0.0
        for (i in src.indices) {
            val sx = src[i].first - meanSrcX
            val sy = src[i].second - meanSrcY
            val dx = dst[i].first - meanDstX
            val dy = dst[i].second - meanDstY
            denom += sx * sx + sy * sy
            numA += sx * dx + sy * dy
            numB += sx * dy - sy * dx
        }

        if (denom <= 1e-9) {
            return floatArrayOf(1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f)
        }

        val a = numA / denom
        val b = numB / denom
        val tx = meanDstX - (a * meanSrcX - b * meanSrcY)
        val ty = meanDstY - (b * meanSrcX + a * meanSrcY)

        return floatArrayOf(
            a.toFloat(), (-b).toFloat(), tx.toFloat(),
            b.toFloat(), a.toFloat(), ty.toFloat(),
            0f, 0f, 1f
        )
    }

    fun alignFace(source: Bitmap, detected: DetectedFaceInfo): Bitmap {
        val fivePoints = detected.fivePoints
        return if (fivePoints != null && fivePoints.size == 5) {
            alignByFivePoints(source, fivePoints)
        } else {
            cropFallback(source, detected.boundingBox)
        }
    }

    private fun alignByFivePoints(source: Bitmap, landmarks: List<PointF>): Bitmap {
        val srcCoords = landmarks.map { it.x to it.y }
        val matrixValues = estimateSimilarityTransform(srcCoords, ARC_FACE_DST_COORDS)
        val matrix = Matrix().apply { setValues(matrixValues) }

        val output = Bitmap.createBitmap(TARGET_SIZE, TARGET_SIZE, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        canvas.drawBitmap(source, matrix, paint)
        return output
    }

    /**
     * 兜底策略：关键点缺失时，将 boundingBox 外扩 15% 并居中裁剪缩放到 112x112。
     */
    private fun cropFallback(source: Bitmap, box: Rect): Bitmap {
        val marginX = (box.width() * 0.15f).roundToInt()
        val marginY = (box.height() * 0.15f).roundToInt()

        val left = max(0, box.left - marginX)
        val top = max(0, box.top - marginY)
        val right = min(source.width, box.right + marginX)
        val bottom = min(source.height, box.bottom + marginY)

        val cropW = max(1, right - left)
        val cropH = max(1, bottom - top)

        val output = Bitmap.createBitmap(TARGET_SIZE, TARGET_SIZE, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        val srcRect = Rect(left, top, left + cropW, top + cropH)
        val dstRect = Rect(0, 0, TARGET_SIZE, TARGET_SIZE)
        canvas.drawBitmap(source, srcRect, dstRect, paint)
        return output
    }
}
