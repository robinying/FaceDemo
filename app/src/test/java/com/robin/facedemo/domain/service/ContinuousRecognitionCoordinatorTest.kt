package com.robin.facedemo.domain.service

import com.robin.facedemo.domain.model.Conclusion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ContinuousRecognitionCoordinatorTest {

    private fun aliceMatch() = LiveFaceMatchInfo(
        personId = 1L,
        personName = "Alice",
        similarity = 95.2f,
        distance = 0.16f,
        conclusion = Conclusion.HIGH_MATCH
    )

    @Test
    fun `reuses cached trackingId within 1_5s TTL and refreshes after expiration`() {
        val coordinator = ContinuousRecognitionCoordinator()

        assertEquals(listOf(10, 11), coordinator.selectTrackingIdsNeedingInference(listOf(10, 11), nowMs = 1_000L))
        coordinator.putRecognitionResult(10, aliceMatch(), nowMs = 1_000L)

        // At 2,000ms (1.0s elapsed < 1.5s), id=10 is cached while id=11 still needs inference
        assertEquals(listOf(11), coordinator.selectTrackingIdsNeedingInference(listOf(10, 11), nowMs = 2_000L))
        assertNotNull(coordinator.getCachedResult(10, nowMs = 2_000L))

        // At 2,500ms (1.5s elapsed >= 1.5s), id=10 expires and needs refresh
        assertEquals(listOf(10), coordinator.selectTrackingIdsNeedingInference(listOf(10), nowMs = 2_500L))
    }

    @Test
    fun `caps active tracking list to max 4 faces and evicts vanished tracks`() {
        val coordinator = ContinuousRecognitionCoordinator()
        val selected = coordinator.selectTrackingIdsNeedingInference(listOf(1, 2, 3, 4, 5, 6), nowMs = 0L)
        assertEquals(listOf(1, 2, 3, 4), selected)

        coordinator.putRecognitionResult(1, aliceMatch(), nowMs = 0L)
        // Vanish id=1 for 4 seconds (> 3.5s eviction threshold)
        coordinator.selectTrackingIdsNeedingInference(listOf(2), nowMs = 4_000L)
        assertNull(coordinator.getCachedResult(1, nowMs = 4_000L))
    }

    @Test
    fun `enforces 5-minute anti-duplicate check-in cooldown per person`() {
        val coordinator = ContinuousRecognitionCoordinator()

        assertTrue(coordinator.tryAcquireCheckIn(personId = 42L, nowMs = 10_000L))
        assertTrue(coordinator.isInCheckInCooldown(personId = 42L, nowMs = 10_001L))
        assertFalse(coordinator.tryAcquireCheckIn(personId = 42L, nowMs = 10_000L + 299_999L))

        // Different person can check in immediately
        assertTrue(coordinator.tryAcquireCheckIn(personId = 99L, nowMs = 20_000L))

        // Same person allowed again at >= 5 minutes
        assertTrue(coordinator.tryAcquireCheckIn(personId = 42L, nowMs = 10_000L + 300_000L))
    }
}
