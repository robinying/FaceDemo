package com.robin.facedemo.engine

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.robin.facedemo.domain.model.GroupPhotoResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 将合照原图合成为标注图或隐私打码图并保存到系统相册（Pictures/FaceDemo）。
 */
object GroupPhotoExporter {

    suspend fun saveAnnotatedToGallery(
        context: Context,
        photoUri: Uri,
        result: GroupPhotoResult
    ): Uri = withContext(Dispatchers.IO) {
        val base = ImageDecoder.decodeUri(context, photoUri, maxSidePx = 1600)
        val mutable = base.copy(Bitmap.Config.ARGB_8888, true)
        base.recycle()

        try {
            drawAnnotations(mutable, result)
            insertIntoMediaStore(context, mutable, prefix = "FaceDemo_Group")
        } finally {
            mutable.recycle()
        }
    }

    suspend fun saveMaskedToGallery(
        context: Context,
        photoUri: Uri,
        result: GroupPhotoResult,
        maskedIndices: Set<Int>,
        style: MaskStyle
    ): Uri = withContext(Dispatchers.IO) {
        val base = ImageDecoder.decodeUri(context, photoUri, maxSidePx = 1600)
        val masked = try {
            GroupPhotoMasker.applyMasks(
                source = base,
                faces = result.faces,
                maskedIndices = maskedIndices,
                style = style
            )
        } finally {
            base.recycle()
        }

        try {
            insertIntoMediaStore(context, masked, prefix = "FaceDemo_Masked")
        } finally {
            masked.recycle()
        }
    }

    private fun drawAnnotations(bitmap: Bitmap, result: GroupPhotoResult) {
        val canvas = Canvas(bitmap)
        val w = bitmap.width.toFloat()
        val h = bitmap.height.toFloat()
        val baseStroke = (minOf(w, h) * 0.0045f).coerceIn(3f, 9f)
        val textSize = (minOf(w, h) * 0.028f).coerceIn(22f, 44f)

        val boxPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = baseStroke
        }
        val tagBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
        }
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            this.textSize = textSize
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }

        val radius = baseStroke * 2.5f
        val padH = textSize * 0.45f
        val padV = textSize * 0.25f

        for (item in result.faces) {
            val matched = item.matchedFace
            val accentColor = if (matched != null) Color.rgb(34, 197, 94) else Color.rgb(245, 158, 11)
            val tagBgColor = if (matched != null) Color.argb(230, 21, 128, 61) else Color.argb(230, 180, 83, 9)

            val left = item.box.left * w
            val top = item.box.top * h
            val right = item.box.right * w
            val bottom = item.box.bottom * h

            boxPaint.color = accentColor
            canvas.drawRoundRect(RectF(left, top, right, bottom), radius, radius, boxPaint)

            val label = if (matched != null) {
                "#${item.index} ${matched.name} ${String.format(Locale.US, "%.0f%%", item.similarity)}"
            } else {
                "#${item.index} 未知"
            }

            val textW = textPaint.measureText(label)
            val fm = textPaint.fontMetrics
            val textH = fm.descent - fm.ascent
            val pillW = textW + padH * 2f
            val pillH = textH + padV * 2f

            val pillLeft = left.coerceIn(4f, (w - pillW - 4f).coerceAtLeast(4f))
            val pillTop = (top - pillH - 6f).coerceAtLeast(4f)

            tagBgPaint.color = tagBgColor
            canvas.drawRoundRect(
                RectF(pillLeft, pillTop, pillLeft + pillW, pillTop + pillH),
                radius,
                radius,
                tagBgPaint
            )
            canvas.drawText(label, pillLeft + padH, pillTop + padV - fm.ascent, textPaint)
        }
    }

    private fun insertIntoMediaStore(context: Context, bitmap: Bitmap, prefix: String): Uri {
        val ts = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val displayName = "${prefix}_$ts.jpg"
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
            ?: throw IllegalStateException("无法创建相册图片文件")

        try {
            resolver.openOutputStream(uri)?.use { out ->
                if (!bitmap.compress(Bitmap.CompressFormat.JPEG, 92, out)) {
                    throw IllegalStateException("写入图片数据失败")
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
