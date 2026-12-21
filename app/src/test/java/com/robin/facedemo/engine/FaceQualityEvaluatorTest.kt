package com.robin.facedemo.engine

import com.robin.facedemo.domain.model.FacePose
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FaceQualityEvaluatorTest {

    @Test
    fun `acceptable frontal sharp open-eye face passes quality check`() {
        val report = FaceQualityEvaluator.evaluateMetrics(
            pose = FacePose(yaw = 5f, pitch = -3f, roll = 2f),
            leftEyeOpenProb = 0.92f,
            rightEyeOpenProb = 0.88f,
            sharpnessScore = 120f
        )
        assertTrue(report.isAcceptable)
        assertTrue(report.issues.isEmpty())
    }

    @Test
    fun `side pose closed eyes and blurry image are rejected with clear issues`() {
        val report = FaceQualityEvaluator.evaluateMetrics(
            pose = FacePose(yaw = 35f, pitch = 0f, roll = 0f),
            leftEyeOpenProb = 0.1f,
            rightEyeOpenProb = 0.8f,
            sharpnessScore = 10f
        )
        assertFalse(report.isAcceptable)
        assertTrue(report.issues.size >= 3)
    }

    @Test
    fun `laplacian variance distinguishes sharp checkerboard from flat blurry image`() {
        val w = 32
        val h = 32
        val flat = IntArray(w * h) { (0xFF shl 24) or (128 shl 16) or (128 shl 8) or 128 }
        val sharp = IntArray(w * h) { i ->
            val v = if (((i / w) + (i % w)) % 2 == 0) 240 else 20
            (0xFF shl 24) or (v shl 16) or (v shl 8) or v
        }
        val flatVar = FaceQualityEvaluator.computeLaplacianVariance(flat, w, h)
        val sharpVar = FaceQualityEvaluator.computeLaplacianVariance(sharp, w, h)
        assertTrue("Expected flat < 1, got $flatVar", flatVar < 1f)
        assertTrue("Expected sharp > 1000, got $sharpVar", sharpVar > 1000f)
    }
}
