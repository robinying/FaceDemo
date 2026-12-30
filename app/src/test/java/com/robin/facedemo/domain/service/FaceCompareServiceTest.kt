package com.robin.facedemo.domain.service

import android.graphics.Bitmap
import android.net.Uri
import com.robin.facedemo.domain.exception.FaceCompareException
import com.robin.facedemo.domain.model.Conclusion
import com.robin.facedemo.domain.model.Face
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
        private val results: Map<Uri, Result<FaceExtractionResult>> = emptyMap()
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

    @Test
    fun `matchEmbeddingAgainstLibrary groups by person, applies hybrid distance, and returns top-3 unique persons`() {
        val service = FaceCompareService(FakeFaceEngine())
        val probe = Scoring.l2Normalize(floatArrayOf(1f, 0f, 0f))

        val aliceCover = Face(
            id = "1",
            name = "Alice",
            imagePath = "/alice_cover.png",
            label = 1,
            personId = 1L,
            sampleId = 1L,
            embedding = Scoring.l2Normalize(floatArrayOf(0.95f, 0.31f, 0f)),
            isCover = true
        )
        val aliceSide = Face(
            id = "2",
            name = "Alice",
            imagePath = "/alice_side.png",
            label = 1,
            personId = 1L,
            sampleId = 2L,
            embedding = Scoring.l2Normalize(floatArrayOf(0.99f, 0.14f, 0f))
        )
        val bob = Face(
            id = "3",
            name = "Bob",
            imagePath = "/bob.png",
            label = 2,
            personId = 2L,
            sampleId = 3L,
            embedding = Scoring.l2Normalize(floatArrayOf(0.75f, 0.66f, 0f))
        )
        val charlie = Face(
            id = "4",
            name = "Charlie",
            imagePath = "/charlie.png",
            label = 3,
            personId = 3L,
            sampleId = 4L,
            embedding = Scoring.l2Normalize(floatArrayOf(0.3f, 0.95f, 0f))
        )
        val dave = Face(
            id = "5",
            name = "Dave",
            imagePath = "/dave.png",
            label = 4,
            personId = 4L,
            sampleId = 5L,
            embedding = Scoring.l2Normalize(floatArrayOf(0f, 0f, 1f))
        )

        val result = service.matchEmbeddingAgainstLibrary(
            probeEncoding = probe,
            enrolledFaces = listOf(dave, aliceSide, bob, aliceCover, charlie),
            topK = 3
        )

        assertEquals(3, result.topCandidates.size)
        assertEquals(listOf(1L, 2L, 3L), result.topCandidates.map { it.personId })
        assertEquals("Alice", result.matchedFace?.name)
        // Prefer explicitly marked cover sample as representative face
        assertEquals(1L, result.matchedFace?.sampleId)
        assertEquals(2, result.topCandidates[0].sampleCount)

        val expectedCentroid = Scoring.computeCentroid(listOf(aliceSide.embedding!!, aliceCover.embedding!!))
        val expectedCentroidDist = Scoring.cosineDistance(probe, expectedCentroid)
        val expectedNearestDist = Scoring.cosineDistance(probe, aliceSide.embedding!!)
        val expectedHybrid = Scoring.hybridPersonDistance(expectedCentroidDist, expectedNearestDist)
        assertEquals(expectedHybrid, result.distance, 1e-5f)
        assertEquals(Conclusion.HIGH_MATCH, result.conclusion)
    }

    @Test
    fun `single sample person hybrid distance equals exact cosine distance`() {
        val service = FaceCompareService(FakeFaceEngine())
        val probe = Scoring.l2Normalize(floatArrayOf(0.8f, 0.6f, 0f))
        val target = Scoring.l2Normalize(floatArrayOf(0.9f, 0.4359f, 0f))
        val face = Face(id = "10", name = "Solo", imagePath = "/solo.png", label = 10, embedding = target)

        val result = service.matchEmbeddingAgainstLibrary(probe, listOf(face))
        val exactDistance = Scoring.cosineDistance(probe, target)

        assertEquals(exactDistance, result.distance, 1e-5f)
        assertEquals(1, result.topCandidates.size)
    }
}
