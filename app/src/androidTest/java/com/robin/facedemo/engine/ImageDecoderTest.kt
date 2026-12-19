package com.robin.facedemo.engine

import android.graphics.Bitmap
import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.FileOutputStream

@RunWith(AndroidJUnit4::class)
class ImageDecoderTest {

    @Test
    fun testDecodeUriDownscalesLargeImageAndReturnsSoftwareArgb8888() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val tempFile = File(context.cacheDir, "test_large_image.jpg")
        try {
            val large = Bitmap.createBitmap(2400, 1600, Bitmap.Config.ARGB_8888)
            FileOutputStream(tempFile).use { out ->
                large.compress(Bitmap.CompressFormat.JPEG, 85, out)
            }
            large.recycle()

            val decoded = ImageDecoder.decodeUri(context, Uri.fromFile(tempFile), maxSidePx = 1280)
            try {
                assertEquals(Bitmap.Config.ARGB_8888, decoded.config)
                assertTrue("Expected width <= 1280, got ${decoded.width}", decoded.width <= 1280)
                assertTrue("Expected height <= 1280, got ${decoded.height}", decoded.height <= 1280)
            } finally {
                decoded.recycle()
            }
        } finally {
            tempFile.delete()
        }
    }
}
