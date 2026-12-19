package com.robin.facedemo.engine

import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.math.cos
import kotlin.math.sin

class FaceAlignerTest {

    @Test
    fun `estimateSimilarityTransform recovers known scale rotation and translation`() {
        val angle = Math.toRadians(25.0)
        val scale = 2.5
        val tx = 140.0
        val ty = -35.0
        val dst = FaceAligner.ARC_FACE_DST_COORDS

        // Generate src by applying inverse-like forward transform, then map src -> dst
        val src = dst.map { (u, v) ->
            val x = scale * (cos(angle) * u - sin(angle) * v) + tx
            val y = scale * (sin(angle) * u + cos(angle) * v) + ty
            x.toFloat() to y.toFloat()
        }

        val m = FaceAligner.estimateSimilarityTransform(src, dst)
        for (i in src.indices) {
            val (x, y) = src[i]
            val mappedX = m[0] * x + m[1] * y + m[2]
            val mappedY = m[3] * x + m[4] * y + m[5]
            assertEquals("Point $i X mismatch", dst[i].first, mappedX, 1e-2f)
            assertEquals("Point $i Y mismatch", dst[i].second, mappedY, 1e-2f)
        }
    }
}
