package com.robin.facedemo.engine

import android.graphics.Bitmap
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.robin.facedemo.domain.exception.FaceCompareException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class OnnxInsightFaceEngineTest {

    @Test
    fun testModelAssetExistsAndEngineRejectsBlankImageGracefully() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val assetsList = context.assets.list("models")?.toList().orEmpty()
        assertTrue("Expected w600k_mbf.onnx in assets/models", assetsList.contains("w600k_mbf.onnx"))

        val engine = OnnxInsightFaceEngine(context)
        val blank = Bitmap.createBitmap(240, 240, Bitmap.Config.ARGB_8888)
        try {
            engine.extractFromBitmap(blank)
            fail("Expected NoFaceDetectedException on blank bitmap")
        } catch (e: FaceCompareException.NoFaceDetectedException) {
            // Expected behavior
            assertTrue(e.message!!.isNotEmpty())
        } finally {
            blank.recycle()
            engine.close()
        }
    }

    @Test
    fun testOnnxArcFaceInferenceProducesNormalized512dVector() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val engine = OnnxInsightFaceEngine(context)
        val input = Bitmap.createBitmap(112, 112, Bitmap.Config.ARGB_8888)
        try {
            // Warm up + measure inference
            val t0 = System.nanoTime()
            val vec1 = engine.runInference(input)
            val firstMs = (System.nanoTime() - t0) / 1_000_000L

            val t1 = System.nanoTime()
            val vec2 = engine.runInference(input)
            val secondMs = (System.nanoTime() - t1) / 1_000_000L

            android.util.Log.i("OnnxInsightFaceEngineTest", "First=${firstMs}ms, Warm=${secondMs}ms")

            org.junit.Assert.assertEquals(512, vec1.size)
            var sumSq = 0.0
            for (v in vec1) sumSq += v.toDouble() * v.toDouble()
            org.junit.Assert.assertEquals(1.0, kotlin.math.sqrt(sumSq), 1e-4)

            val dist = com.robin.facedemo.domain.service.Scoring.cosineDistance(vec1, vec2)
            org.junit.Assert.assertEquals(0f, dist, 1e-5f)
        } finally {
            input.recycle()
            engine.close()
        }
    }

    @Test
    fun testGenderAgeFp16InferenceProducesValidAttributes() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val assetsList = context.assets.list("models")?.toList().orEmpty()
        assertTrue("Expected genderage.onnx in assets/models", assetsList.contains("genderage.onnx"))

        val gaEngine = GenderAgeEngine(context)
        val input = Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888)
        try {
            val attrs = gaEngine.runInference(input)
            assertTrue(attrs.displayText == "男" || attrs.displayText == "女")
        } finally {
            input.recycle()
            gaEngine.close()
        }
    }
}
