package com.robin.facedemo.domain.service

import com.robin.facedemo.domain.model.FacePose
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LivenessVerifierTest {

    @Test
    fun `default start picks two distinct challenges with 10s countdown`() {
        var now = 1_000L
        val verifier = LivenessVerifier(clockMs = { now })
        val started = verifier.start()

        assertTrue(started.isActive)
        assertEquals(2, started.challenges.size)
        assertEquals(2, started.challenges.toSet().size)
        assertEquals(0, started.currentStepIndex)
        assertEquals(10, started.remainingSeconds)
    }

    @Test
    fun `two-step blink then turn head passes sequentially and rejects pre-angled static photo`() {
        var now = 0L
        val verifier = LivenessVerifier(clockMs = { now })
        verifier.start(listOf(LivenessChallenge.BLINK, LivenessChallenge.TURN_HEAD))

        // Step 1: BLINK (open -> close -> reopen)
        now = 500L
        assertFalse(verifier.onObservation(LivenessObservation(true, leftEyeOpenProb = 0.85f, rightEyeOpenProb = 0.85f)).isPassed)
        now = 1_000L
        assertFalse(verifier.onObservation(LivenessObservation(true, leftEyeOpenProb = 0.12f, rightEyeOpenProb = 0.15f)).isPassed)
        now = 1_500L
        val afterBlink = verifier.onObservation(LivenessObservation(true, leftEyeOpenProb = 0.80f, rightEyeOpenProb = 0.78f))
        assertFalse(afterBlink.isPassed)
        assertEquals(1, afterBlink.currentStepIndex)
        assertEquals(LivenessChallenge.TURN_HEAD, afterBlink.challenge)

        // Step 2: Static pre-angled photo (yaw=-22 without neutral baseline) must NOT pass
        now = 2_000L
        assertFalse(verifier.onObservation(LivenessObservation(true, pose = FacePose(yaw = -22f))).isPassed)

        // Observe neutral frontal baseline first, then turn
        now = 2_500L
        assertFalse(verifier.onObservation(LivenessObservation(true, pose = FacePose(yaw = 3f))).isPassed)
        now = 3_000L
        val finalState = verifier.onObservation(LivenessObservation(true, pose = FacePose(yaw = -20f)))
        assertTrue(finalState.isPassed)
        assertFalse(finalState.isActive)
    }

    @Test
    fun `smile challenge requires neutral baseline before smiling`() {
        var now = 0L
        val verifier = LivenessVerifier(clockMs = { now })
        verifier.start(listOf(LivenessChallenge.SMILE))

        // Static smiling photo without neutral baseline must not immediately pass
        now = 400L
        assertFalse(verifier.onObservation(LivenessObservation(true, smilingProb = 0.90f)).isPassed)

        // Neutral then smile passes
        now = 800L
        assertFalse(verifier.onObservation(LivenessObservation(true, smilingProb = 0.20f)).isPassed)
        now = 1_200L
        assertTrue(verifier.onObservation(LivenessObservation(true, smilingProb = 0.82f)).isPassed)
    }

    @Test
    fun `times out after 10 seconds`() {
        var now = 10_000L
        val verifier = LivenessVerifier(clockMs = { now })
        verifier.start(listOf(LivenessChallenge.BLINK, LivenessChallenge.SMILE))

        now = 15_000L
        val mid = verifier.onObservation(LivenessObservation(true, leftEyeOpenProb = 0.8f, rightEyeOpenProb = 0.8f))
        assertTrue(mid.isActive)
        assertEquals(5, mid.remainingSeconds)

        now = 20_000L
        val timedOut = verifier.onObservation(LivenessObservation(true, leftEyeOpenProb = 0.8f, rightEyeOpenProb = 0.8f))
        assertFalse(timedOut.isActive)
        assertFalse(timedOut.isPassed)
        assertTrue(timedOut.isTimedOut)
        assertTrue(timedOut.isFailed)
        assertEquals(0, timedOut.remainingSeconds)
    }

    @Test
    fun `anti-swap uses strict cap of 0_55 even with lenient threshold`() {
        val v1 = Scoring.l2Normalize(floatArrayOf(1f, 0f, 0f))
        val vSame = Scoring.l2Normalize(floatArrayOf(0.95f, 0.31f, 0f)) // dist ~ 0.05
        val vDifferent = Scoring.l2Normalize(floatArrayOf(0.40f, 0.916f, 0f)) // dist ~ 0.60

        val (passSame, _) = LivenessVerifier.isAntiSwapPassed(v1, vSame, userThreshold = 0.72f)
        assertTrue(passSame)

        // Even when user threshold is lenient (0.72), anti-swap caps at 0.55 so dist=0.60 must fail
        val (passSwap, distSwap) = LivenessVerifier.isAntiSwapPassed(v1, vDifferent, userThreshold = 0.72f)
        assertFalse("Expected swap distance $distSwap > 0.55 to fail", passSwap)
    }
}
