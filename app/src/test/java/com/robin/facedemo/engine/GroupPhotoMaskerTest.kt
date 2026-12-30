package com.robin.facedemo.engine

import com.robin.facedemo.domain.model.NormalizedRect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GroupPhotoMaskerTest {

    private fun createCheckerboardPixels(w: Int, h: Int): IntArray {
        return IntArray(w * h) { idx ->
            val x = idx % w
            val y = idx / w
            if (((x / 4) + (y / 4)) % 2 == 0) {
                0xFF2040E0.toInt()
            } else {
                0xFFE0B020.toInt()
            }
        }
    }

    @Test
    fun `computeExpandedPixelRect expands by 12 percent and clamps within bounds`() {
        val box = NormalizedRect(left = 0.02f, top = 0.02f, right = 0.52f, bottom = 0.52f)
        val rect = GroupPhotoMasker.computeExpandedPixelRect(box, imageW = 200, imageH = 200)
        assertEquals(0, rect.left)
        assertEquals(0, rect.top)
        assertTrue(rect.right > 104)
        assertTrue(rect.bottom > 104)
        assertTrue(rect.right <= 200)
        assertTrue(rect.bottom <= 200)
    }

    @Test
    fun `blur modifies center face pixels while leaving outer corners untouched`() {
        val w = 120
        val h = 120
        val original = createCheckerboardPixels(w, h)
        val pixels = original.copyOf()
        val rect = PixelRect(30, 30, 90, 90)

        GroupPhotoMasker.applyBlurToPixelRegion(pixels, w, h, rect)

        // Corner outside rect must remain identical
        assertEquals(original[0], pixels[0])
        assertEquals(original[w * h - 1], pixels[w * h - 1])

        // Center pixel must change and preserve full alpha
        val centerIdx = 60 * w + 60
        assertNotEquals(original[centerIdx], pixels[centerIdx])
        assertEquals(0xFF, (pixels[centerIdx] ushr 24) and 0xFF)
    }

    @Test
    fun `mosaic modifies face region while preserving outside pixels and alpha`() {
        val w = 120
        val h = 120
        val original = createCheckerboardPixels(w, h)
        val pixels = original.copyOf()
        val rect = PixelRect(24, 24, 96, 96)

        GroupPhotoMasker.applyMosaicToPixelRegion(pixels, w, h, rect)

        assertEquals(original[0], pixels[0])
        assertEquals(original[w * h - 1], pixels[w * h - 1])

        var changed = 0
        for (y in 40 until 80) {
            for (x in 40 until 80) {
                val idx = y * w + x
                assertEquals(0xFF, (pixels[idx] ushr 24) and 0xFF)
                if (pixels[idx] != original[idx]) changed++
            }
        }
        assertTrue("Expected mosaic to modify pixels inside face region", changed > 200)
    }

    @Test
    fun `sticker badge covers face center and leaves corners untouched`() {
        val w = 100
        val h = 100
        val original = createCheckerboardPixels(w, h)
        val pixels = original.copyOf()
        val rect = PixelRect(25, 25, 75, 75)

        GroupPhotoMasker.applyStickerBadgeToPixelRegion(pixels, w, h, rect, variant = 1)

        assertEquals(original[0], pixels[0])
        assertEquals(0xFF38BDF8.toInt(), pixels[50 * w + 50])
    }
}
