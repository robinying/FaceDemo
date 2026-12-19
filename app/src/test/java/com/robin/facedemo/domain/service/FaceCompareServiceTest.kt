package com.robin.facedemo.domain.service

import android.graphics.Bitmap
import android.net.Uri
import com.robin.facedemo.domain.exception.FaceCompareException
import com.robin.facedemo.domain.model.Conclusion
import com.robin.facedemo.domain.model.FaceExtractionResult
import com.robin.facedemo.engine.FaceEngine
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mockito.kotlin.mock
import java.io.File

class FaceCompareServiceTest {

    private class FakeFaceEngine(
        private val results: Map<Uri, Result<FaceExtractionResult>>
    ) : FaceEngine {
        var sourceCallCount = 0
        var sourceUriTracked: Uri? = null

        override suspend fun extractFromUri(uri: Uri, returnAlignedBitmap: Boolean): FaceExtractionResult {
            if (uri === sourceUriTracked) sourceCallCount++
            return results.getValue(uri).getOrThrow()
        }

        override suspend fun extractFromFile(file: File, returnAlignedBitmap: Boolean): FaceExtractionResult {
            throw UnsupportedOperationException()
        }

        override suspend fun extractFromBitmap(bitmap: Bitmap, returnAlignedBitmap: Boolean): FaceExtractionResult {
            throw UnsupportedOperationException()
        }

        override fun close() = Unit
    }

    @Test
    fun `compareBatch encodes source once, sorts descending, and tolerates single failure`() = runTest {
        val sourceUri = mock<Uri>()
        val sameUri = mock<Uri>()
        val diffUri = mock<Uri>()
        val badUri = mock<Uri>()

        val engine = FakeFaceEngine(
            mapOf(
                sourceUri to Result.success(FaceExtractionResult(encoding = floatArrayOf(1f, 0f, 0f))),
                sameUri to Result.success(FaceExtractionResult(encoding = floatArrayOf(1f, 0f, 0f))),
                diffUri to Result.success(FaceExtractionResult(encoding = floatArrayOf(0f, 1f, 0f))),
                badUri to Result.failure(FaceCompareException.NoFaceDetectedException("未检测到人脸"))
            )
        ).apply { sourceUriTracked = sourceUri }

        val service = FaceCompareService(engine)
        val result = service.compareBatch(
            sourceUri = sourceUri,
            targets = listOf(diffUri to "Diff", badUri to "Bad", sameUri to "Same")
        )

        assertEquals(1, engine.sourceCallCount)
        assertEquals(3, result.items.size)
        assertEquals("Same", result.items[0].displayName)
        assertEquals(Conclusion.HIGH_MATCH, result.items[0].conclusion)
        assertEquals("Diff", result.items[1].displayName)
        assertEquals(Conclusion.DIFFERENT, result.items[1].conclusion)
        assertEquals("Bad", result.items[2].displayName)
        assertFalse(result.items[2].isSuccess)
        assertTrue(result.items[2].error!!.contains("未检测到人脸"))
    }
}
