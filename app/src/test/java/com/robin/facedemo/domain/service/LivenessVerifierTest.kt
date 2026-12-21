package com.robin.facedemo.domain.service

import com.robin.facedemo.domain.model.FacePose
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LivenessVerifierTest {

    @Test
    fun `blink challenge passes on open-close-open sequence`() {
        val verifier = LivenessVerifier()
        verifier.start(LivenessChallenge.BLINK)

        assertFalse(verifier.onObservation(LivenessObservation(true, leftEyeOpenProb = 0.85f, rightEyeOpenProb = 0.85f)).isPassed)
        assertFalse(verifier.onObservation(LivenessObservation(true, leftEyeOpenProb = 0.12f, rightEyeOpenProb = 0.15f)).isPassed)
        val finalState = verifier.onObservation(LivenessObservation(true, leftEyeOpenProb = 0.80f, rightEyeOpenProb = 0.78f))
        assertTrue(finalState.isPassed)
    }

    @Test
    fun `turn head challenge passes when yaw exceeds threshold`() {
        val verifier = LivenessVerifier()
        verifier.start(LivenessChallenge.TURN_HEAD)

        assertFalse(verifier.onObservation(LivenessObservation(true, pose = FacePose(yaw = 5f))).isPassed)
        assertTrue(verifier.onObservation(LivenessObservation(true, pose = FacePose(yaw = -20f))).isPassed)
    }

    @Test
    fun `smile challenge passes when smiling probability exceeds threshold`() {
        val verifier = LivenessVerifier()
        verifier.start(LivenessChallenge.SMILE)

        assertFalse(verifier.onObservation(LivenessObservation(true, smilingProb = 0.2f)).isPassed)
        assertTrue(verifier.onObservation(LivenessObservation(true, smilingProb = 0.85f)).isPassed)
    }
}
