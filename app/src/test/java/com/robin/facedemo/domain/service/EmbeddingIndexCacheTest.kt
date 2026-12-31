package com.robin.facedemo.domain.service

import com.robin.facedemo.domain.model.CompareConfig
import com.robin.facedemo.domain.model.Face
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class EmbeddingIndexCacheTest {

    @Test
    fun `flat matrix snapshot matches naive hybrid centroid calculation within 1e-5`() {
        val probe = Scoring.l2Normalize(floatArrayOf(0.9f, 0.35f, 0.25f, 0.05f))
        val alice1 = Scoring.l2Normalize(floatArrayOf(0.95f, 0.25f, 0.15f, 0.10f))
        val alice2 = Scoring.l2Normalize(floatArrayOf(0.80f, 0.50f, 0.30f, 0.12f))
        val bob1 = Scoring.l2Normalize(floatArrayOf(0.20f, 0.90f, 0.35f, 0.15f))

        val faces = listOf(
            Face("1", "Alice", "/a1.png", 1, alice1, personId = 1L, sampleId = 1L, isCover = true),
            Face("2", "Alice", "/a2.png", 1, alice2, personId = 1L, sampleId = 2L),
            Face("3", "Bob", "/b1.png", 2, bob1, personId = 2L, sampleId = 3L)
        )

        val snapshot = IndexedFaceSnapshot.build(faces)
        val ranked = snapshot.rankTopCandidates(probe, CompareConfig(), topK = 3)

        assertEquals(2, ranked.size)
        assertEquals("Alice", ranked[0].personName)
        assertEquals(1L, ranked[0].representativeFace.sampleId)
        assertEquals(2, ranked[0].sampleCount)

        val expectedCentroid = Scoring.computeCentroid(listOf(alice1, alice2))
        val expectedCentroidDist = Scoring.cosineDistance(probe, expectedCentroid)
        val expectedNearestDist = minOf(
            Scoring.cosineDistance(probe, alice1),
            Scoring.cosineDistance(probe, alice2)
        )
        val expectedHybrid = Scoring.hybridPersonDistance(expectedCentroidDist, expectedNearestDist)

        assertEquals(expectedHybrid, ranked[0].distance, 1e-5f)
        assertEquals(expectedCentroidDist, ranked[0].centroidDistance, 1e-5f)
        assertEquals(expectedNearestDist, ranked[0].nearestDistance, 1e-5f)
    }

    @Test
    fun `scales cleanly to 2000 samples of 512D embeddings`() {
        val rng = Random(42)
        val dim = 512
        val faces = ArrayList<Face>(2000)
        for (i in 0 until 2000) {
            val personId = (i / 4) + 1L
            val raw = FloatArray(dim) { rng.nextFloat() - 0.5f }
            faces.add(
                Face(
                    id = "${i + 1}",
                    name = "Person_$personId",
                    imagePath = "/p$i.png",
                    label = personId.toInt(),
                    embedding = Scoring.l2Normalize(raw),
                    personId = personId,
                    sampleId = (i + 1).toLong()
                )
            )
        }

        val cache = EmbeddingIndexCache()
        val snapshot = cache.update(faces)
        assertEquals(500, snapshot.personCount)
        assertEquals(2000, snapshot.sampleCount)

        val targetFace = faces[1234]
        val top = snapshot.rankTopCandidates(targetFace.embedding!!, CompareConfig(), topK = 3)
        assertEquals(3, top.size)
        assertEquals(targetFace.personId, top[0].personId)

        val minSelf = snapshot.findMinDistanceForPersonName(targetFace.embedding!!, targetFace.name)
        assertNotNull(minSelf)
        assertTrue(minSelf!! < 1e-4f)
    }
}
