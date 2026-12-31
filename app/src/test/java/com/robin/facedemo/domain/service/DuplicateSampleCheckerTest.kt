package com.robin.facedemo.domain.service

import com.robin.facedemo.domain.model.CompareConfig
import com.robin.facedemo.domain.model.Face
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DuplicateSampleCheckerTest {

    @Test
    fun `detects same-person near duplicate below 0_12 distance`() {
        val aliceEmb = Scoring.l2Normalize(floatArrayOf(1f, 0f, 0f))
        val nearDup = Scoring.l2Normalize(floatArrayOf(0.99f, 0.14f, 0f)) // dist ~ 0.01
        val snapshot = IndexedFaceSnapshot.build(
            listOf(Face("1", "Alice", "/a.png", 1, aliceEmb, personId = 1L, sampleId = 1L))
        )

        val inspection = DuplicateSampleChecker.inspect(nearDup, "Alice", snapshot, CompareConfig())
        assertTrue(inspection.result is DuplicateCheckResult.SamePersonDuplicate)
        val dup = inspection.result as DuplicateCheckResult.SamePersonDuplicate
        assertEquals("Alice", dup.personName)
        assertTrue(dup.distance < DuplicateSampleChecker.SAME_PERSON_DUPLICATE_DISTANCE)
    }

    @Test
    fun `detects conflict when probe closely matches another existing person`() {
        val aliceEmb = Scoring.l2Normalize(floatArrayOf(1f, 0f, 0f))
        val probe = Scoring.l2Normalize(floatArrayOf(0.96f, 0.28f, 0f))
        val snapshot = IndexedFaceSnapshot.build(
            listOf(Face("1", "Alice", "/a.png", 1, aliceEmb, personId = 1L, sampleId = 1L))
        )

        val inspection = DuplicateSampleChecker.inspect(probe, "NewName", snapshot, CompareConfig())
        assertTrue(inspection.result is DuplicateCheckResult.OtherPersonConflict)
        val conflict = inspection.result as DuplicateCheckResult.OtherPersonConflict
        assertEquals("Alice", conflict.existingPersonName)
        assertTrue(conflict.similarity >= 80f)
        assertEquals("Alice", inspection.suggestedPersonName)
    }

    @Test
    fun `returns clean for distinct new person`() {
        val aliceEmb = Scoring.l2Normalize(floatArrayOf(1f, 0f, 0f))
        val bobEmb = Scoring.l2Normalize(floatArrayOf(0f, 1f, 0f))
        val snapshot = IndexedFaceSnapshot.build(
            listOf(Face("1", "Alice", "/a.png", 1, aliceEmb, personId = 1L, sampleId = 1L))
        )

        val inspection = DuplicateSampleChecker.inspect(bobEmb, "Bob", snapshot, CompareConfig())
        assertEquals(DuplicateCheckResult.Clean, inspection.result)
    }
}
