package com.robin.facedemo.ui.scan

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CameraFilterProcessorTest {

    private fun sampleGradientPixels(w: Int, h: Int): IntArray {
        val pixels = IntArray(w * h)
        for (y in 0 until h) {
            for (x in 0 until w) {
                val r = (x * 255 / (w - 1)) and 0xFF
                val g = (y * 255 / (h - 1)) and 0xFF
                val b = ((x + y) * 127 / (w + h)) and 0xFF
                pixels[y * w + x] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
            }
        }
        return pixels
    }

    @Test
    fun `cartoon sketch and oil pixel pipelines preserve size and alpha`() {
        val w = 32
        val h = 32
        val src = sampleGradientPixels(w, h)

        val cartoon = CameraFilterProcessor.processCartoonPixels(src, w, h)
        val sketch = CameraFilterProcessor.processSketchPixels(src, w, h)
        val oil = CameraFilterProcessor.processOilPixels(src, w, h)

        assertEquals(src.size, cartoon.size)
        assertEquals(src.size, sketch.size)
        assertEquals(src.size, oil.size)
        assertTrue(cartoon.all { (it ushr 24) == 0xFF })
        assertTrue(sketch.all { (it ushr 24) == 0xFF })
        assertTrue(oil.all { (it ushr 24) == 0xFF })
    }
}
