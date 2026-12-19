package com.robin.facedemo.engine

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder as PlatformImageDecoder
import android.graphics.Matrix
import android.net.Uri
import android.util.Log
import androidx.exifinterface.media.ExifInterface
import com.robin.facedemo.domain.exception.FaceCompareException
import java.io.File
import java.io.InputStream
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * 负责安全解码相册 Uri / 本地 File：
 * 1. 优先使用 Android 9+ 原生 ImageDecoder（单次打开流、原生支持 EXIF 旋转纠偏与 HEIC/WebP、直接按长边 <= maxSidePx 缩放）；
 * 2. 异常时自动回退至 BitmapFactory + ExifInterface 降采样解码；
 * 3. 确保输出为可读取像素的软件 ARGB_8888 Bitmap，避免 HARDWARE Bitmap 报错与 OOM。
 */
object ImageDecoder {

    private const val TAG = "ImageDecoder"
    const val DEFAULT_MAX_SIDE = 1280

    fun decodeUri(context: Context, uri: Uri, maxSidePx: Int = DEFAULT_MAX_SIDE): Bitmap {
        try {
            val source = PlatformImageDecoder.createSource(context.contentResolver, uri)
            return decodeWithPlatformDecoder(source, maxSidePx)
        } catch (e: Exception) {
            Log.w(TAG, "Platform ImageDecoder failed for $uri, falling back to BitmapFactory: ${e.message}")
        }

        return decodeUriWithBitmapFactory(context, uri, maxSidePx)
    }

    fun decodeFile(file: File, maxSidePx: Int = DEFAULT_MAX_SIDE): Bitmap {
        if (!file.exists()) {
            throw FaceCompareException.ImageLoadException("文件不存在: ${file.name}")
        }
        try {
            val source = PlatformImageDecoder.createSource(file)
            return decodeWithPlatformDecoder(source, maxSidePx)
        } catch (e: Exception) {
            Log.w(TAG, "Platform ImageDecoder failed for ${file.name}, falling back to BitmapFactory: ${e.message}")
        }

        return decodeFileWithBitmapFactory(file, maxSidePx)
    }

    private fun decodeWithPlatformDecoder(
        source: PlatformImageDecoder.Source,
        maxSidePx: Int
    ): Bitmap {
        val decoded = PlatformImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            decoder.allocator = PlatformImageDecoder.ALLOCATOR_SOFTWARE
            val width = info.size.width
            val height = info.size.height
            val longest = max(width, height)
            if (longest > maxSidePx && width > 0 && height > 0) {
                val scale = maxSidePx.toFloat() / longest.toFloat()
                val targetW = max(1, (width * scale).roundToInt())
                val targetH = max(1, (height * scale).roundToInt())
                decoder.setTargetSize(targetW, targetH)
            }
        }
        return if (decoded.config == Bitmap.Config.ARGB_8888) {
            decoded
        } else {
            val copy = decoded.copy(Bitmap.Config.ARGB_8888, false)
            decoded.recycle()
            copy
        }
    }

    private fun decodeUriWithBitmapFactory(
        context: Context,
        uri: Uri,
        maxSidePx: Int
    ): Bitmap {
        val resolver = context.contentResolver

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        val boundsStream = resolver.openInputStream(uri)
            ?: throw FaceCompareException.ImageLoadException("无法打开图片流: $uri")
        boundsStream.use { stream ->
            BitmapFactory.decodeStream(stream, null, bounds)
        }

        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            throw FaceCompareException.ImageLoadException("图片格式无效或已损坏")
        }

        val sampleSize = calculateInSampleSize(bounds.outWidth, bounds.outHeight, maxSidePx)
        val decodeOptions = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }

        val decodeStream = resolver.openInputStream(uri)
            ?: throw FaceCompareException.ImageLoadException("无法打开图片流: $uri")
        val decoded = decodeStream.use { stream ->
            BitmapFactory.decodeStream(stream, null, decodeOptions)
        } ?: throw FaceCompareException.ImageLoadException("解码图片失败")

        val orientation = try {
            resolver.openInputStream(uri)?.use { stream ->
                readExifOrientation(stream)
            } ?: ExifInterface.ORIENTATION_NORMAL
        } catch (_: Exception) {
            ExifInterface.ORIENTATION_NORMAL
        }

        return applyExifAndResize(decoded, orientation, maxSidePx)
    }

    private fun decodeFileWithBitmapFactory(file: File, maxSidePx: Int): Bitmap {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            throw FaceCompareException.ImageLoadException("图片文件无法解析: ${file.name}")
        }

        val sampleSize = calculateInSampleSize(bounds.outWidth, bounds.outHeight, maxSidePx)
        val decodeOptions = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val decoded = BitmapFactory.decodeFile(file.absolutePath, decodeOptions)
            ?: throw FaceCompareException.ImageLoadException("解码文件失败: ${file.name}")

        val orientation = try {
            ExifInterface(file.absolutePath).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL
            )
        } catch (_: Exception) {
            ExifInterface.ORIENTATION_NORMAL
        }

        return applyExifAndResize(decoded, orientation, maxSidePx)
    }

    private fun readExifOrientation(inputStream: InputStream): Int {
        return try {
            ExifInterface(inputStream).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL
            )
        } catch (_: Exception) {
            ExifInterface.ORIENTATION_NORMAL
        }
    }

    internal fun calculateInSampleSize(width: Int, height: Int, maxSidePx: Int): Int {
        var sampleSize = 1
        var longest = max(width, height)
        while (longest / 2 >= maxSidePx) {
            sampleSize *= 2
            longest /= 2
        }
        return sampleSize
    }

    private fun applyExifAndResize(source: Bitmap, orientation: Int, maxSidePx: Int): Bitmap {
        val matrix = Matrix()
        var needsTransform = false

        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> {
                matrix.postRotate(90f)
                needsTransform = true
            }
            ExifInterface.ORIENTATION_ROTATE_180 -> {
                matrix.postRotate(180f)
                needsTransform = true
            }
            ExifInterface.ORIENTATION_ROTATE_270 -> {
                matrix.postRotate(270f)
                needsTransform = true
            }
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> {
                matrix.postScale(-1f, 1f)
                needsTransform = true
            }
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> {
                matrix.postScale(1f, -1f)
                needsTransform = true
            }
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                matrix.postRotate(90f)
                matrix.postScale(-1f, 1f)
                needsTransform = true
            }
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                matrix.postRotate(270f)
                matrix.postScale(-1f, 1f)
                needsTransform = true
            }
        }

        val longest = max(source.width, source.height)
        if (longest > maxSidePx) {
            val scale = maxSidePx.toFloat() / longest.toFloat()
            matrix.postScale(scale, scale)
            needsTransform = true
        }

        if (!needsTransform) {
            return if (source.config == Bitmap.Config.ARGB_8888) {
                source
            } else {
                val copy = source.copy(Bitmap.Config.ARGB_8888, false)
                source.recycle()
                copy
            }
        }

        val transformed = Bitmap.createBitmap(source, 0, 0, source.width, source.height, matrix, true)
        if (transformed !== source) {
            source.recycle()
        }
        return transformed
    }
}
