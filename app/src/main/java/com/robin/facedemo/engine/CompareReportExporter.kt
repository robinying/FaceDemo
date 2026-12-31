package com.robin.facedemo.engine

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.robin.facedemo.domain.model.CompareResult
import com.robin.facedemo.domain.model.Conclusion
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 端侧离线 1 对 1 人脸比对报告长图导出器（1080×1320 ARGB_8888），
 * 写入系统相册 Pictures/FaceDemo 并返回可用于系统 ShareSheet 分享的 MediaStore Uri。
 */
object CompareReportExporter {

    private const val WIDTH = 1080
    private const val HEIGHT = 1320

    suspend fun savePairReportToGallery(
        context: Context,
        sourceUri: Uri,
        targetUri: Uri,
        result: CompareResult
    ): Uri = withContext(Dispatchers.IO) {
        val srcBmp = ImageDecoder.decodeUri(context, sourceUri, maxSidePx = 640)
        val dstBmp = try {
            ImageDecoder.decodeUri(context, targetUri, maxSidePx = 640)
        } catch (e: Exception) {
            srcBmp.recycle()
            throw e
        }

        val poster = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888)
        try {
            renderPoster(poster, srcBmp, dstBmp, result)
            insertIntoMediaStore(context, poster)
        } finally {
            srcBmp.recycle()
            dstBmp.recycle()
            poster.recycle()
        }
    }

    private fun renderPoster(
        poster: Bitmap,
        srcBmp: Bitmap,
        dstBmp: Bitmap,
        result: CompareResult
    ) {
        val canvas = Canvas(poster)
        canvas.drawColor(Color.rgb(248, 250, 252))

        val cardPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.FILL
        }
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(226, 232, 240)
            style = Paint.Style.STROKE
            strokeWidth = 3f
        }
        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(15, 23, 42)
            textSize = 46f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        val subtitlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(71, 85, 105)
            textSize = 28f
            textAlign = Paint.Align.CENTER
        }

        // Main card container
        val cardRect = RectF(44f, 44f, WIDTH - 44f, HEIGHT - 44f)
        canvas.drawRoundRect(cardRect, 40f, 40f, cardPaint)
        canvas.drawRoundRect(cardRect, 40f, 40f, borderPaint)

        // Header
        canvas.drawText("FaceDemo 端侧离线比对报告", WIDTH / 2f, 130f, titlePaint)
        val ts = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
        canvas.drawText("生成时间：$ts · 本地推理零云端", WIDTH / 2f, 178f, subtitlePaint)

        // Side-by-side rounded photos
        val photoSize = 410f
        val leftRect = RectF(96f, 224f, 96f + photoSize, 224f + photoSize)
        val rightRect = RectF(WIDTH - 96f - photoSize, 224f, WIDTH - 96f, 224f + photoSize)
        drawCenterCroppedRoundedBitmap(canvas, srcBmp, leftRect, 28f)
        drawCenterCroppedRoundedBitmap(canvas, dstBmp, rightRect, 28f)

        val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(51, 65, 85)
            textSize = 30f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        val leftLabel = result.sourceAttributes?.let { "${result.sourceLabel} · ${it.displayText}" } ?: result.sourceLabel
        val rightLabel = result.targetAttributes?.let { "${result.targetLabel} · ${it.displayText}" } ?: result.targetLabel
        canvas.drawText(leftLabel, leftRect.centerX(), leftRect.bottom + 46f, labelPaint)
        canvas.drawText(rightLabel, rightRect.centerX(), rightRect.bottom + 46f, labelPaint)

        // Accent colors by conclusion
        val (accentColor, containerColor) = when (result.conclusion) {
            Conclusion.HIGH_MATCH -> Color.rgb(21, 128, 61) to Color.rgb(220, 252, 231)
            Conclusion.POSSIBLE_MATCH -> Color.rgb(180, 83, 9) to Color.rgb(254, 243, 199)
            Conclusion.DIFFERENT -> Color.rgb(185, 28, 28) to Color.rgb(254, 226, 226)
        }

        // Circular similarity gauge
        val gaugeRadius = 128f
        val gaugeCx = WIDTH / 2f
        val gaugeCy = 860f
        val gaugeOval = RectF(
            gaugeCx - gaugeRadius,
            gaugeCy - gaugeRadius,
            gaugeCx + gaugeRadius,
            gaugeCy + gaugeRadius
        )
        val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(226, 232, 240)
            style = Paint.Style.STROKE
            strokeWidth = 24f
            strokeCap = Paint.Cap.ROUND
        }
        val arcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = accentColor
            style = Paint.Style.STROKE
            strokeWidth = 24f
            strokeCap = Paint.Cap.ROUND
        }
        canvas.drawArc(gaugeOval, 135f, 270f, false, trackPaint)
        val sweep = (result.similarity.coerceIn(0f, 100f) / 100f) * 270f
        canvas.drawArc(gaugeOval, 135f, sweep, false, arcPaint)

        val percentPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = accentColor
            textSize = 58f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText(String.format(Locale.US, "%.1f%%", result.similarity), gaugeCx, gaugeCy + 14f, percentPaint)
        canvas.drawText("相似度", gaugeCx, gaugeCy + 56f, subtitlePaint)

        // Conclusion pill
        val badgeText = result.conclusion.label
        val badgeTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = accentColor
            textSize = 34f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        val badgeW = badgeTextPaint.measureText(badgeText) + 72f
        val badgeRect = RectF(gaugeCx - badgeW / 2f, 1020f, gaugeCx + badgeW / 2f, 1086f)
        val badgeBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = containerColor
            style = Paint.Style.FILL
        }
        canvas.drawRoundRect(badgeRect, 33f, 33f, badgeBgPaint)
        canvas.drawText(badgeText, gaugeCx, badgeRect.centerY() + 12f, badgeTextPaint)

        // Metrics row
        val metricsY = 1165f
        val metricValuePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(15, 23, 42)
            textSize = 34f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        val metricTitlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(100, 116, 139)
            textSize = 24f
            textAlign = Paint.Align.CENTER
        }
        val col1 = WIDTH * 0.22f
        val col2 = WIDTH * 0.50f
        val col3 = WIDTH * 0.78f
        canvas.drawText(String.format(Locale.US, "%.4f", result.distance), col1, metricsY, metricValuePaint)
        canvas.drawText("余弦距离", col1, metricsY + 38f, metricTitlePaint)

        canvas.drawText(String.format(Locale.US, "%.2f", result.threshold), col2, metricsY, metricValuePaint)
        canvas.drawText("判定阈值", col2, metricsY + 38f, metricTitlePaint)

        canvas.drawText("ArcFace FP16", col3, metricsY, metricValuePaint)
        canvas.drawText("端侧引擎", col3, metricsY + 38f, metricTitlePaint)
    }

    private fun drawCenterCroppedRoundedBitmap(
        canvas: Canvas,
        bitmap: Bitmap,
        dest: RectF,
        cornerRadius: Float
    ) {
        val bw = bitmap.width
        val bh = bitmap.height
        val side = minOf(bw, bh)
        val left = (bw - side) / 2
        val top = (bh - side) / 2
        val srcRect = Rect(left, top, left + side, top + side)

        val saveCount = canvas.save()
        val clipPath = Path().apply {
            addRoundRect(dest, cornerRadius, cornerRadius, Path.Direction.CW)
        }
        canvas.clipPath(clipPath)
        canvas.drawBitmap(bitmap, srcRect, dest, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
        canvas.restoreToCount(saveCount)
    }

    private fun insertIntoMediaStore(context: Context, bitmap: Bitmap): Uri {
        val ts = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val displayName = "FaceDemo_Report_$ts.jpg"
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, displayName)
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/FaceDemo")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
        }

        val resolver = context.contentResolver
        val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            ?: throw IllegalStateException("无法创建报告图片文件")

        try {
            resolver.openOutputStream(uri)?.use { out ->
                if (!bitmap.compress(Bitmap.CompressFormat.JPEG, 92, out)) {
                    throw IllegalStateException("写入报告图片失败")
                }
            } ?: throw IllegalStateException("无法写入相册输出流")

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                values.clear()
                values.put(MediaStore.Images.Media.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
            }
            return uri
        } catch (e: Exception) {
            resolver.delete(uri, null, null)
            throw e
        }
    }
}
