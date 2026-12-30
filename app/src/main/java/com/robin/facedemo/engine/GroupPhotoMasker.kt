package com.robin.facedemo.engine

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import com.robin.facedemo.domain.model.GroupFaceItem
import com.robin.facedemo.domain.model.NormalizedRect
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

enum class GroupDisplayMode(val label: String) {
    ANNOTATE("标注视图"),
    MASK("隐私打码")
}

enum class MaskStyle(val label: String) {
    BLUR("高斯模糊"),
    MOSAIC("像素马赛克"),
    EMOJI("表情贴纸")
}

enum class MaskPreset(val label: String) {
    STRANGERS_ONLY("仅陌生人"),
    ALL("全员打码"),
    NONE("取消全部")
}

data class PixelRect(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int
) {
    val width: Int get() = (right - left).coerceAtLeast(0)
    val height: Int get() = (bottom - top).coerceAtLeast(0)
    val isEmpty: Boolean get() = width <= 0 || height <= 0
}

/**
 * 纯 Kotlin + Android Canvas 合照隐私打码引擎（零三方库、零 RenderScript，全版本 API 28~36 一致）：
 * - BLUR：降采样 3 遍可分离盒式模糊（近似高斯分布）+ 椭圆抗锯齿融合
 * - MOSAIC：自适应分块均值像素马赛克 + 椭圆/圆角区域覆盖
 * - EMOJI：纯 Canvas 绘制 4 款高辨识度矢量表情贴纸（零字体缺失风险）
 */
object GroupPhotoMasker {

    const val DEFAULT_EXPAND_FRACTION = 0.12f

    fun computeExpandedPixelRect(
        box: NormalizedRect,
        imageW: Int,
        imageH: Int,
        expandFraction: Float = DEFAULT_EXPAND_FRACTION
    ): PixelRect {
        if (imageW <= 0 || imageH <= 0) return PixelRect(0, 0, 0, 0)
        val rawLeft = box.left.coerceIn(0f, 1f) * imageW
        val rawTop = box.top.coerceIn(0f, 1f) * imageH
        val rawRight = box.right.coerceIn(0f, 1f) * imageW
        val rawBottom = box.bottom.coerceIn(0f, 1f) * imageH

        val padX = (rawRight - rawLeft) * expandFraction
        val padY = (rawBottom - rawTop) * expandFraction

        val left = (rawLeft - padX).roundToInt().coerceIn(0, imageW - 1)
        val top = (rawTop - padY).roundToInt().coerceIn(0, imageH - 1)
        val right = (rawRight + padX).roundToInt().coerceIn(left + 1, imageW)
        val bottom = (rawBottom + padY).roundToInt().coerceIn(top + 1, imageH)
        return PixelRect(left, top, right, bottom)
    }

    /**
     * 对给定合照 Bitmap 施加隐私打码，返回全新的 ARGB_8888 Bitmap（不修改原图）。
     */
    fun applyMasks(
        source: Bitmap,
        faces: List<GroupFaceItem>,
        maskedIndices: Set<Int>,
        style: MaskStyle
    ): Bitmap {
        val output = source.copy(Bitmap.Config.ARGB_8888, true)
        val targets = faces.filter { it.index in maskedIndices }
        if (targets.isEmpty()) return output

        val w = output.width
        val h = output.height

        when (style) {
            MaskStyle.BLUR, MaskStyle.MOSAIC -> {
                val pixels = IntArray(w * h)
                output.getPixels(pixels, 0, w, 0, 0, w, h)
                for (face in targets) {
                    val rect = computeExpandedPixelRect(face.box, w, h)
                    if (rect.isEmpty) continue
                    if (style == MaskStyle.BLUR) {
                        applyBlurToPixelRegion(pixels, w, h, rect)
                    } else {
                        applyMosaicToPixelRegion(pixels, w, h, rect)
                    }
                }
                output.setPixels(pixels, 0, w, 0, 0, w, h)
            }
            MaskStyle.EMOJI -> {
                val canvas = Canvas(output)
                for (face in targets) {
                    val rect = computeExpandedPixelRect(face.box, w, h)
                    if (rect.isEmpty) continue
                    drawVectorEmojiSticker(canvas, rect, variant = face.index)
                }
            }
        }
        return output
    }

    /**
     * 纯 Kotlin 高斯近似模糊（降采样 + 3 遍可分离盒式模糊 + 椭圆遮罩写入），便于独立 JVM 单测。
     */
    internal fun applyBlurToPixelRegion(
        pixels: IntArray,
        imageW: Int,
        imageH: Int,
        rect: PixelRect
    ) {
        val rw = rect.width
        val rh = rect.height
        if (rw < 2 || rh < 2) return

        val scale = max(1, min(4, min(rw, rh) / 14))
        val sw = max(2, rw / scale)
        val sh = max(2, rh / scale)
        val small = IntArray(sw * sh)

        // 1. Box-average downsample into small buffer
        for (sy in 0 until sh) {
            val y0 = rect.top + (sy * rh) / sh
            val y1 = max(y0 + 1, rect.top + ((sy + 1) * rh) / sh).coerceAtMost(rect.bottom)
            for (sx in 0 until sw) {
                val x0 = rect.left + (sx * rw) / sw
                val x1 = max(x0 + 1, rect.left + ((sx + 1) * rw) / sw).coerceAtMost(rect.right)
                var sumR = 0
                var sumG = 0
                var sumB = 0
                var count = 0
                for (y in y0 until y1) {
                    val row = y * imageW
                    for (x in x0 until x1) {
                        val p = pixels[row + x]
                        sumR += (p ushr 16) and 0xFF
                        sumG += (p ushr 8) and 0xFF
                        sumB += p and 0xFF
                        count++
                    }
                }
                if (count > 0) {
                    small[sy * sw + sx] = (0xFF shl 24) or
                        ((sumR / count) shl 16) or
                        ((sumG / count) shl 8) or
                        (sumB / count)
                }
            }
        }

        // 2. Three-pass separable box blur on small buffer
        val radius = max(2, min(sw, sh) / 6)
        val temp = IntArray(sw * sh)
        repeat(3) {
            boxBlurHorizontal(small, temp, sw, sh, radius)
            boxBlurVertical(temp, small, sw, sh, radius)
        }

        // 3. Bilinear upsample back inside soft-feathered ellipse mask
        val cx = rect.left + rw / 2f
        val cy = rect.top + rh / 2f
        val rx = (rw / 2f).coerceAtLeast(1f)
        val ry = (rh / 2f).coerceAtLeast(1f)

        for (y in rect.top until rect.bottom) {
            val dy = (y + 0.5f - cy) / ry
            val dy2 = dy * dy
            val fy = ((y - rect.top).toFloat() / rh) * (sh - 1)
            val sy0 = fy.toInt().coerceIn(0, sh - 1)
            val sy1 = (sy0 + 1).coerceAtMost(sh - 1)
            val wy = fy - sy0
            val rowOffset = y * imageW

            for (x in rect.left until rect.right) {
                val dx = (x + 0.5f - cx) / rx
                val distSq = dx * dx + dy2
                if (distSq > 1f) continue

                val fx = ((x - rect.left).toFloat() / rw) * (sw - 1)
                val sx0 = fx.toInt().coerceIn(0, sw - 1)
                val sx1 = (sx0 + 1).coerceAtMost(sw - 1)
                val wx = fx - sx0

                val c00 = small[sy0 * sw + sx0]
                val c10 = small[sy0 * sw + sx1]
                val c01 = small[sy1 * sw + sx0]
                val c11 = small[sy1 * sw + sx1]

                val blurR = bilerp((c00 ushr 16) and 0xFF, (c10 ushr 16) and 0xFF, (c01 ushr 16) and 0xFF, (c11 ushr 16) and 0xFF, wx, wy)
                val blurG = bilerp((c00 ushr 8) and 0xFF, (c10 ushr 8) and 0xFF, (c01 ushr 8) and 0xFF, (c11 ushr 8) and 0xFF, wx, wy)
                val blurB = bilerp(c00 and 0xFF, c10 and 0xFF, c01 and 0xFF, c11 and 0xFF, wx, wy)

                val blend = if (distSq > 0.78f) ((1f - distSq) / 0.22f).coerceIn(0f, 1f) else 1f
                val idx = rowOffset + x
                val orig = pixels[idx]
                val origA = orig and (0xFF shl 24)
                val origR = (orig ushr 16) and 0xFF
                val origG = (orig ushr 8) and 0xFF
                val origB = orig and 0xFF

                val outR = (origR + (blurR - origR) * blend).roundToInt().coerceIn(0, 255)
                val outG = (origG + (blurG - origG) * blend).roundToInt().coerceIn(0, 255)
                val outB = (origB + (blurB - origB) * blend).roundToInt().coerceIn(0, 255)
                pixels[idx] = origA or (outR shl 16) or (outG shl 8) or outB
            }
        }
    }

    /**
     * 纯 Kotlin 像素马赛克（按块均值填充椭圆区域），便于独立 JVM 单测。
     */
    internal fun applyMosaicToPixelRegion(
        pixels: IntArray,
        imageW: Int,
        imageH: Int,
        rect: PixelRect
    ) {
        val rw = rect.width
        val rh = rect.height
        if (rw < 2 || rh < 2) return

        val blockSize = (min(rw, rh) / 9).coerceIn(6, 36)
        val cx = rect.left + rw / 2f
        val cy = rect.top + rh / 2f
        val rx = (rw / 2f).coerceAtLeast(1f)
        val ry = (rh / 2f).coerceAtLeast(1f)

        var by = rect.top
        while (by < rect.bottom) {
            val yEnd = min(by + blockSize, rect.bottom)
            var bx = rect.left
            while (bx < rect.right) {
                val xEnd = min(bx + blockSize, rect.right)
                var sumR = 0
                var sumG = 0
                var sumB = 0
                var count = 0

                for (y in by until yEnd) {
                    val row = y * imageW
                    for (x in bx until xEnd) {
                        val p = pixels[row + x]
                        sumR += (p ushr 16) and 0xFF
                        sumG += (p ushr 8) and 0xFF
                        sumB += p and 0xFF
                        count++
                    }
                }
                if (count > 0) {
                    val avgRgb = ((sumR / count) shl 16) or ((sumG / count) shl 8) or (sumB / count)
                    for (y in by until yEnd) {
                        val dy = (y + 0.5f - cy) / ry
                        val dy2 = dy * dy
                        val row = y * imageW
                        for (x in bx until xEnd) {
                            val dx = (x + 0.5f - cx) / rx
                            if (dx * dx + dy2 <= 1f) {
                                val idx = row + x
                                val origA = pixels[idx] and (0xFF shl 24)
                                pixels[idx] = origA or avgRgb
                            }
                        }
                    }
                }
                bx += blockSize
            }
            by += blockSize
        }
    }

    /**
     * 纯 Kotlin 像素贴纸渲染（用于 JVM 单测验证贴纸覆盖逻辑），与 Canvas 矢量贴纸保持一致区域覆盖。
     */
    internal fun applyStickerBadgeToPixelRegion(
        pixels: IntArray,
        imageW: Int,
        imageH: Int,
        rect: PixelRect,
        variant: Int
    ) {
        val rw = rect.width
        val rh = rect.height
        if (rw < 2 || rh < 2) return
        val palette = intArrayOf(
            0xFFFACC15.toInt(),
            0xFF38BDF8.toInt(),
            0xFFFB923C.toInt(),
            0xFFA78BFA.toInt()
        )
        val fillRgb = palette[Math.floorMod(variant, palette.size)] and 0x00FFFFFF
        val cx = rect.left + rw / 2f
        val cy = rect.top + rh / 2f
        val radius = (max(rw, rh) * 0.5f).coerceAtLeast(1f)
        val r2 = radius * radius

        for (y in rect.top until rect.bottom) {
            val dy = y + 0.5f - cy
            val row = y * imageW
            for (x in rect.left until rect.right) {
                val dx = x + 0.5f - cx
                if (dx * dx + dy * dy <= r2) {
                    val idx = row + x
                    val origA = pixels[idx] and (0xFF shl 24)
                    pixels[idx] = origA or fillRgb
                }
            }
        }
    }

    /**
     * 使用 Android Canvas 绘制 4 款抗锯齿矢量表情贴纸（笑脸 / 墨镜酷脸 / 眨眼 / 开心大笑）。
     */
    private fun drawVectorEmojiSticker(canvas: Canvas, rect: PixelRect, variant: Int) {
        val cx = rect.left + rect.width / 2f
        val cy = rect.top + rect.height / 2f
        val r = max(rect.width, rect.height) * 0.52f

        val bgPalette = intArrayOf(
            Color.rgb(254, 215, 75),  // 暖黄
            Color.rgb(125, 211, 252), // 清新蓝
            Color.rgb(253, 186, 116), // 活力橙
            Color.rgb(196, 181, 253)  // 淡紫
        )
        val idx = Math.floorMod(variant, bgPalette.size)

        val circlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = bgPalette[idx]
        }
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            color = Color.WHITE
            strokeWidth = (r * 0.08f).coerceIn(2f, 10f)
        }
        val inkPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(30, 41, 59)
            style = Paint.Style.FILL
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        val blushPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(95, 244, 63, 94)
            style = Paint.Style.FILL
        }

        // Badge base + white ring
        canvas.drawCircle(cx, cy, r, circlePaint)
        canvas.drawCircle(cx, cy, r, borderPaint)

        // Subtle rosy cheeks
        canvas.drawCircle(cx - r * 0.42f, cy + r * 0.14f, r * 0.14f, blushPaint)
        canvas.drawCircle(cx + r * 0.42f, cy + r * 0.14f, r * 0.14f, blushPaint)

        val strokeW = (r * 0.09f).coerceAtLeast(2f)

        when (idx) {
            1 -> {
                // Cool sunglasses variant
                val glassTop = cy - r * 0.30f
                val glassBottom = cy + r * 0.04f
                val leftGlass = RectF(cx - r * 0.62f, glassTop, cx - r * 0.08f, glassBottom)
                val rightGlass = RectF(cx + r * 0.08f, glassTop, cx + r * 0.62f, glassBottom)
                canvas.drawRoundRect(leftGlass, r * 0.12f, r * 0.12f, inkPaint)
                canvas.drawRoundRect(rightGlass, r * 0.12f, r * 0.12f, inkPaint)
                inkPaint.style = Paint.Style.STROKE
                inkPaint.strokeWidth = strokeW * 0.9f
                canvas.drawLine(cx - r * 0.10f, cy - r * 0.16f, cx + r * 0.10f, cy - r * 0.16f, inkPaint)
                val smileRect = RectF(cx - r * 0.34f, cy + r * 0.02f, cx + r * 0.34f, cy + r * 0.50f)
                canvas.drawArc(smileRect, 20f, 140f, false, inkPaint)
            }
            2 -> {
                // Cheerful wink variant
                canvas.drawCircle(cx - r * 0.30f, cy - r * 0.14f, r * 0.10f, inkPaint)
                inkPaint.style = Paint.Style.STROKE
                inkPaint.strokeWidth = strokeW
                val winkRect = RectF(cx + r * 0.14f, cy - r * 0.24f, cx + r * 0.46f, cy - r * 0.02f)
                canvas.drawArc(winkRect, 200f, 140f, false, inkPaint)
                val smileRect = RectF(cx - r * 0.38f, cy + r * 0.04f, cx + r * 0.38f, cy + r * 0.52f)
                canvas.drawArc(smileRect, 15f, 150f, false, inkPaint)
            }
            3 -> {
                // Happy arched eyes + big grin
                inkPaint.style = Paint.Style.STROKE
                inkPaint.strokeWidth = strokeW
                val leftEyeArc = RectF(cx - r * 0.48f, cy - r * 0.26f, cx - r * 0.14f, cy - r * 0.02f)
                val rightEyeArc = RectF(cx + r * 0.14f, cy - r * 0.26f, cx + r * 0.48f, cy - r * 0.02f)
                canvas.drawArc(leftEyeArc, 200f, 140f, false, inkPaint)
                canvas.drawArc(rightEyeArc, 200f, 140f, false, inkPaint)
                val smileRect = RectF(cx - r * 0.40f, cy + r * 0.02f, cx + r * 0.40f, cy + r * 0.54f)
                canvas.drawArc(smileRect, 15f, 150f, false, inkPaint)
            }
            else -> {
                // Classic friendly smile
                canvas.drawCircle(cx - r * 0.30f, cy - r * 0.16f, r * 0.10f, inkPaint)
                canvas.drawCircle(cx + r * 0.30f, cy - r * 0.16f, r * 0.10f, inkPaint)
                inkPaint.style = Paint.Style.STROKE
                inkPaint.strokeWidth = strokeW
                val smileRect = RectF(cx - r * 0.38f, cy + r * 0.02f, cx + r * 0.38f, cy + r * 0.52f)
                canvas.drawArc(smileRect, 18f, 144f, false, inkPaint)
            }
        }
    }

    private fun boxBlurHorizontal(src: IntArray, dst: IntArray, w: Int, h: Int, radius: Int) {
        val window = radius * 2 + 1
        for (y in 0 until h) {
            val row = y * w
            var sumR = 0
            var sumG = 0
            var sumB = 0
            for (k in -radius..radius) {
                val p = src[row + k.coerceIn(0, w - 1)]
                sumR += (p ushr 16) and 0xFF
                sumG += (p ushr 8) and 0xFF
                sumB += p and 0xFF
            }
            for (x in 0 until w) {
                dst[row + x] = (0xFF shl 24) or
                    ((sumR / window) shl 16) or
                    ((sumG / window) shl 8) or
                    (sumB / window)

                val outP = src[row + (x - radius).coerceIn(0, w - 1)]
                val inP = src[row + (x + radius + 1).coerceIn(0, w - 1)]
                sumR += ((inP ushr 16) and 0xFF) - ((outP ushr 16) and 0xFF)
                sumG += ((inP ushr 8) and 0xFF) - ((outP ushr 8) and 0xFF)
                sumB += (inP and 0xFF) - (outP and 0xFF)
            }
        }
    }

    private fun boxBlurVertical(src: IntArray, dst: IntArray, w: Int, h: Int, radius: Int) {
        val window = radius * 2 + 1
        for (x in 0 until w) {
            var sumR = 0
            var sumG = 0
            var sumB = 0
            for (k in -radius..radius) {
                val p = src[k.coerceIn(0, h - 1) * w + x]
                sumR += (p ushr 16) and 0xFF
                sumG += (p ushr 8) and 0xFF
                sumB += p and 0xFF
            }
            for (y in 0 until h) {
                dst[y * w + x] = (0xFF shl 24) or
                    ((sumR / window) shl 16) or
                    ((sumG / window) shl 8) or
                    (sumB / window)

                val outP = src[(y - radius).coerceIn(0, h - 1) * w + x]
                val inP = src[(y + radius + 1).coerceIn(0, h - 1) * w + x]
                sumR += ((inP ushr 16) and 0xFF) - ((outP ushr 16) and 0xFF)
                sumG += ((inP ushr 8) and 0xFF) - ((outP ushr 8) and 0xFF)
                sumB += (inP and 0xFF) - (outP and 0xFF)
            }
        }
    }

    private fun bilerp(c00: Int, c10: Int, c01: Int, c11: Int, wx: Float, wy: Float): Float {
        val top = c00 + (c10 - c00) * wx
        val bottom = c01 + (c11 - c01) * wx
        return top + (bottom - top) * wy
    }
}
