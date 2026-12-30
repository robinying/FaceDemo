package com.robin.facedemo.domain.service

import com.robin.facedemo.domain.model.Conclusion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sqrt

class ScoringTest {

    @Test
    fun `l2Normalize produces unit length vector`() {
        val v = floatArrayOf(3f, 4f)
        val norm = Scoring.l2Normalize(v)
        assertEquals(0.6f, norm[0], 1e-5f)
        assertEquals(0.8f, norm[1], 1e-5f)
        val len = sqrt(norm[0] * norm[0] + norm[1] * norm[1])
        assertEquals(1f, len, 1e-5f)
    }

    @Test
    fun `computeCentroid averages embeddings and normalizes to unit length`() {
        val v1 = floatArrayOf(1f, 0f)
        val v2 = floatArrayOf(0f, 1f)
        val centroid = Scoring.computeCentroid(listOf(v1, v2))
        val expected = (1.0 / sqrt(2.0)).toFloat()
        assertEquals(expected, centroid[0], 1e-5f)
        assertEquals(expected, centroid[1], 1e-5f)
    }

    @Test
    fun `hybridPersonDistance blends centroid and nearest and equals exact distance for single sample`() {
        assertEquals(0.35f, Scoring.hybridPersonDistance(0.35f, 0.35f), 1e-6f)
        assertEquals(0.6f * 0.4f + 0.4f * 0.2f, Scoring.hybridPersonDistance(0.4f, 0.2f), 1e-6f)
    }

    @Test
    fun `cosineDistance matches identical and orthogonal vectors`() {
        val v1 = floatArrayOf(1f, 0f, 0f)
        val v2 = floatArrayOf(0f, 1f, 0f)
        assertEquals(0f, Scoring.cosineDistance(v1, v1), 1e-5f)
        assertEquals(1f, Scoring.cosineDistance(v1, v2), 1e-5f)
    }

    @Test
    fun `calculateSimilarity aligns with Python sigmoid formula`() {
        assertEquals(100f, Scoring.calculateSimilarity(0f), 1e-4f)
        assertEquals(50f, Scoring.calculateSimilarity(0.65f, threshold = 0.65f, steepness = 6.0f), 1e-3f)
        val highSim = Scoring.calculateSimilarity(0.25f, threshold = 0.65f, steepness = 6.0f)
        assertTrue("Expected > 95% for distance=0.25, got $highSim", highSim > 95f)
        val lowSim = Scoring.calculateSimilarity(1.0f, threshold = 0.65f, steepness = 6.0f)
        assertTrue("Expected < 5% for distance=1.0, got $lowSim", lowSim < 5f)
    }

    @Test
    fun `classifyConclusion matches cutoff boundaries`() {
        assertEquals(Conclusion.HIGH_MATCH, Scoring.classifyConclusion(80f))
        assertEquals(Conclusion.POSSIBLE_MATCH, Scoring.classifyConclusion(79.9f))
        assertEquals(Conclusion.POSSIBLE_MATCH, Scoring.classifyConclusion(50f))
        assertEquals(Conclusion.DIFFERENT, Scoring.classifyConclusion(49.9f))
    }
}
