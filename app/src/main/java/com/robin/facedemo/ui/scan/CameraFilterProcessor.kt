package com.robin.facedemo.ui.scan

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * 纯 Kotlin / Android 实时滤镜处理器（零 OpenCV 依赖）：
 * - CARTOON：赛璐璐卡通（快速双通道平滑 + 预计算色阶 LUT + 饱和度增强 + 干净 Sobel 深炭描边）
 * - SKETCH：铅笔素描（O(N) 滑动窗口高斯近似模糊 + Color Dodge）
 * - OIL：油画（降采样色块平滑 + 强烈色阶聚合 + 双线性放大）
 * - SEPIA：复古（硬件友好 ColorMatrix）
 */
object CameraFilterProcessor {

    private val cartoonLut = IntArray(256) { i ->
        val q = ((i / 26) * 26 + 13).coerceAtMost(255)
        ((q * 68 + i * 32) / 100).coerceIn(0, 255)
    }

    private val oilLut = IntArray(256) { i ->
        ((i / 32) * 32 + 16).coerceAtMost(255)
    }

    private val sepiaPaint by lazy {
        val cm = ColorMatrix().apply {
            set(
                floatArrayOf(
                    0.393f, 0.769f, 0.189f, 0f, 0f,
                    0.349f, 0.686f, 0.168f, 0f, 0f,
                    0.272f, 0.534f, 0.131f, 0f, 0f,
                    0f, 0f, 0f, 1f, 0f
                )
            )
        }
        Paint(Paint.FILTER_BITMAP_FLAG).apply { colorFilter = ColorMatrixColorFilter(cm) }
    }

    fun applyFilter(source: Bitmap, filter: CameraFilterType): Bitmap {
        return when (filter) {
            CameraFilterType.NONE -> source.copy(Bitmap.Config.ARGB_8888, false)
            CameraFilterType.SEPIA -> applySepia(source)
            CameraFilterType.CARTOON -> applyCartoon(source)
            CameraFilterType.SKETCH -> applySketch(source)
            CameraFilterType.OIL -> applyOil(source)
        }
    }

    private fun applySepia(source: Bitmap): Bitmap {
        val out = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
        Canvas(out).drawBitmap(source, 0f, 0f, sepiaPaint)
        return out
    }

    private fun applyCartoon(source: Bitmap): Bitmap {
        // 统一缩放到宽 ~300px 以保证 30fps 实时帧率
        val (workBmp, recycledWork) = downscaleForWork(source, targetMaxSide = 320)
        try {
            val w = workBmp.width
            val h = workBmp.height
            val pixels = IntArray(w * h)
            workBmp.getPixels(pixels, 0, w, 0, 0, w, h)
            val outPixels = processCartoonPixels(pixels, w, h)
            val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            out.setPixels(outPixels, 0, w, 0, 0, w, h)
            return out
        } finally {
            if (recycledWork) workBmp.recycle()
        }
    }

    private fun applySketch(source: Bitmap): Bitmap {
        val (workBmp, recycledWork) = downscaleForWork(source, targetMaxSide = 360)
        try {
            val w = workBmp.width
            val h = workBmp.height
            val pixels = IntArray(w * h)
            workBmp.getPixels(pixels, 0, w, 0, 0, w, h)
            val outPixels = processSketchPixels(pixels, w, h)
            val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            out.setPixels(outPixels, 0, w, 0, 0, w, h)
            return out
        } finally {
            if (recycledWork) workBmp.recycle()
        }
    }

    private fun applyOil(source: Bitmap): Bitmap {
        val (workBmp, recycledWork) = downscaleForWork(source, targetMaxSide = 220)
        try {
            val w = workBmp.width
            val h = workBmp.height
            val pixels = IntArray(w * h)
            workBmp.getPixels(pixels, 0, w, 0, 0, w, h)
            val outPixels = processOilPixels(pixels, w, h)
            val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            out.setPixels(outPixels, 0, w, 0, 0, w, h)
            return out
        } finally {
            if (recycledWork) workBmp.recycle()
        }
    }

    private fun downscaleForWork(source: Bitmap, targetMaxSide: Int): Pair<Bitmap, Boolean> {
        val longest = max(source.width, source.height)
        if (longest <= targetMaxSide) return source to false
        val scale = targetMaxSide.toFloat() / longest.toFloat()
        val dstW = max(1, (source.width * scale).toInt())
        val dstH = max(1, (source.height * scale).toInt())
        return Bitmap.createScaledBitmap(source, dstW, dstH, true) to true
    }

    internal fun processCartoonPixels(src: IntArray, w: Int, h: Int): IntArray {
        val size = w * h
        val r = IntArray(size)
        val g = IntArray(size)
        val b = IntArray(size)
        val gray = IntArray(size)

        for (i in 0 until size) {
            val p = src[i]
            val cr = (p ushr 16) and 0xFF
            val cg = (p ushr 8) and 0xFF
            val cb = p and 0xFF
            r[i] = cr
            g[i] = cg
            b[i] = cb
            gray[i] = (cr * 77 + cg * 150 + cb * 29) ushr 8
        }

        // 1. 两次保边平滑（滑动窗口近似 + 边缘感知，形成赛璐璐平涂感）
        val rSmooth = boxBlurChannel(boxBlurChannel(r, w, h, radius = 2), w, h, radius = 2)
        val gSmooth = boxBlurChannel(boxBlurChannel(g, w, h, radius = 2), w, h, radius = 2)
        val bSmooth = boxBlurChannel(boxBlurChannel(b, w, h, radius = 2), w, h, radius = 2)

        // 2. 灰度轻度降噪后计算 Sobel 边缘强度，生成干净的漫画深炭描边
        val graySmooth = boxBlurChannel(gray, w, h, radius = 1)
        val out = IntArray(size)

        for (y in 0 until h) {
            val rowOff = y * w
            val yUp = max(0, y - 1) * w
            val yDn = min(h - 1, y + 1) * w
            for (x in 0 until w) {
                val idx = rowOff + x
                val xL = max(0, x - 1)
                val xR = min(w - 1, x + 1)

                // Sobel Gx / Gy
                val gx = -graySmooth[yUp + xL] + graySmooth[yUp + xR] -
                    2 * graySmooth[rowOff + xL] + 2 * graySmooth[rowOff + xR] -
                    graySmooth[yDn + xL] + graySmooth[yDn + xR]
                val gy = -graySmooth[yUp + xL] - 2 * graySmooth[yUp + x] - graySmooth[yUp + xR] +
                    graySmooth[yDn + xL] + 2 * graySmooth[yDn + x] + graySmooth[yDn + xR]
                val mag = abs(gx) + abs(gy)

                // 色阶 LUT + 饱和度增强 (1.28x)
                val qr = cartoonLut[rSmooth[idx]]
                val qg = cartoonLut[gSmooth[idx]]
                val qb = cartoonLut[bSmooth[idx]]
                val luma = (qr * 77 + qg * 150 + qb * 29) ushr 8

                var fr = (luma + ((qr - luma) * 128) / 100 + 6).coerceIn(0, 255)
                var fg = (luma + ((qg - luma) * 128) / 100 + 6).coerceIn(0, 255)
                var fb = (luma + ((qb - luma) * 128) / 100 + 6).coerceIn(0, 255)

                // 柔和深炭描边（阈值 105..210 平滑过渡，避免皮肤麻点与硬锯齿）
                if (mag > 105) {
                    val edgeStrength = ((mag - 105) * 220 / 105).coerceIn(0, 220)
                    val keep = 255 - edgeStrength
                    fr = (fr * keep + 28 * edgeStrength) ushr 8
                    fg = (fg * keep + 30 * edgeStrength) ushr 8
                    fb = (fb * keep + 38 * edgeStrength) ushr 8
                }

                out[idx] = (0xFF shl 24) or (fr shl 16) or (fg shl 8) or fb
            }
        }
        return out
    }

    internal fun processSketchPixels(src: IntArray, w: Int, h: Int): IntArray {
        val size = w * h
        val gray = IntArray(size)
        val inv = IntArray(size)
        for (i in 0 until size) {
            val p = src[i]
            val g = (((p ushr 16) and 0xFF) * 77 + ((p ushr 8) and 0xFF) * 150 + (p and 0xFF) * 29) ushr 8
            gray[i] = g
            inv[i] = 255 - g
        }
        val blurInv = boxBlurChannel(boxBlurChannel(inv, w, h, radius = 5), w, h, radius = 5)
        val out = IntArray(size)
        for (i in 0 until size) {
            val denom = max(1, 255 - blurInv[i])
            val v = min(255, (gray[i] shl 8) / denom)
            out[i] = (0xFF shl 24) or (v shl 16) or (v shl 8) or v
        }
        return out
    }

    internal fun processOilPixels(src: IntArray, w: Int, h: Int): IntArray {
        val size = w * h
        val r = IntArray(size)
        val g = IntArray(size)
        val b = IntArray(size)
        for (i in 0 until size) {
            val p = src[i]
            r[i] = (p ushr 16) and 0xFF
            g[i] = (p ushr 8) and 0xFF
            b[i] = p and 0xFF
        }
        val rs = boxBlurChannel(boxBlurChannel(r, w, h, radius = 3), w, h, radius = 3)
        val gs = boxBlurChannel(boxBlurChannel(g, w, h, radius = 3), w, h, radius = 3)
        val bs = boxBlurChannel(boxBlurChannel(b, w, h, radius = 3), w, h, radius = 3)
        val out = IntArray(size)
        for (i in 0 until size) {
            val cr = oilLut[rs[i]]
            val cg = oilLut[gs[i]]
            val cb = oilLut[bs[i]]
            out[i] = (0xFF shl 24) or (cr shl 16) or (cg shl 8) or cb
        }
        return out
    }

    /**
     * O(N) 可分离滑动窗口均值模糊（水平 + 垂直）。
     */
    private fun boxBlurChannel(src: IntArray, w: Int, h: Int, radius: Int): IntArray {
        val tmp = IntArray(w * h)
        val dst = IntArray(w * h)
        val window = radius * 2 + 1

        // Horizontal pass
        for (y in 0 until h) {
            val row = y * w
            var sum = 0
            for (k in -radius..radius) {
                sum += src[row + k.coerceIn(0, w - 1)]
            }
            for (x in 0 until w) {
                tmp[row + x] = sum / window
                val removeIdx = (x - radius).coerceIn(0, w - 1)
                val addIdx = (x + radius + 1).coerceIn(0, w - 1)
                sum += src[row + addIdx] - src[row + removeIdx]
            }
        }

        // Vertical pass
        for (x in 0 until w) {
            var sum = 0
            for (k in -radius..radius) {
                sum += tmp[k.coerceIn(0, h - 1) * w + x]
            }
            for (y in 0 until h) {
                dst[y * w + x] = sum / window
                val removeIdx = (y - radius).coerceIn(0, h - 1)
                val addIdx = (y + radius + 1).coerceIn(0, h - 1)
                sum += tmp[addIdx * w + x] - tmp[removeIdx * w + x]
            }
        }
        return dst
    }
}
