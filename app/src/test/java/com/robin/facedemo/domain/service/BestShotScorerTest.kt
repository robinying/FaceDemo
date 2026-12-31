package com.robin.facedemo.domain.service

import com.robin.facedemo.domain.model.FacePose
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BestShotScorerTest {

    @Test
    fun `ranks all-eyes-open smiling sharp photo above photo with one closed eye`() {
        val greatShot = BestShotScorer.scorePhoto(
            uriString = "uri://shot1",
            displayName = "IMG_001.jpg",
            faces = listOf(
                ShotFaceMetric(1, "Alice", 0.92f, 0.90f, 0.88f, FacePose(2f, 1f, 0f), 110f),
                ShotFaceMetric(2, "Bob", 0.85f, 0.87f, 0.76f, FacePose(-3f, 2f, 1f), 105f)
            )
        )
        val blinkShot = BestShotScorer.scorePhoto(
            uriString = "uri://shot2",
            displayName = "IMG_002.jpg",
            faces = listOf(
                ShotFaceMetric(1, "Alice", 0.95f, 0.94f, 0.92f, FacePose(0f, 0f, 0f), 120f),
                ShotFaceMetric(2, "Bob", 0.10f, 0.15f, 0.80f, FacePose(0f, 0f, 0f), 120f)
            )
        )
        val noFaceShot = BestShotScorer.scorePhoto("uri://shot3", "IMG_003.jpg", emptyList())

        val ranked = BestShotScorer.rankPhotos(listOf(noFaceShot, blinkShot, greatShot))

        assertEquals("IMG_001.jpg", ranked[0].displayName)
        assertTrue(ranked[0].closedEyeLabels.isEmpty())
        assertTrue(ranked[0].totalScore > ranked[1].totalScore)

        assertEquals("IMG_002.jpg", ranked[1].displayName)
        assertEquals(listOf("Bob"), ranked[1].closedEyeLabels)
        assertEquals(0.5f, ranked[1].eyeOpenRatio, 1e-4f)

        assertEquals("IMG_003.jpg", ranked[2].displayName)
        assertFalse(ranked[2].isSuccess)
    }
}
