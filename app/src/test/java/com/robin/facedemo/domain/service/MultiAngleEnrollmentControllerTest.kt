package com.robin.facedemo.domain.service

import com.robin.facedemo.domain.model.FacePose
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MultiAngleEnrollmentControllerTest {

    private fun obs(
        yaw: Float = 0f,
        pitch: Float = 0f,
        roll: Float = 0f,
        eye: Float = 0.85f
    ) = LivenessObservation(
        facePresent = true,
        pose = FacePose(yaw = yaw, pitch = pitch, roll = roll),
        leftEyeOpenProb = eye,
        rightEyeOpenProb = eye
    )

    @Test
    fun `completes 3-step front-left-right sequence with 2 stable frames per step`() {
        val controller = MultiAngleEnrollmentController()
        val started = controller.start()
        assertEquals(EnrollmentStep.FRONT, started.currentStep)

        // Front: frame 1 holds steady, frame 2 triggers capture
        val f1 = controller.onObservation(obs(yaw = 2f), sharpnessScore = 60f)
        assertNull(f1.shouldCaptureStep)
        assertEquals(1, f1.state.stableFrameCount)

        val f2 = controller.onObservation(obs(yaw = -3f), sharpnessScore = 62f)
        assertEquals(EnrollmentStep.FRONT, f2.shouldCaptureStep)

        val afterFront = controller.confirmStepCaptured(EnrollmentStep.FRONT)
        assertEquals(EnrollmentStep.LEFT, afterFront.currentStep)
        assertTrue(EnrollmentStep.FRONT in afterFront.completedSteps)

        // Left: bad pose resets counter, then 2 good frames capture
        assertNull(controller.onObservation(obs(yaw = 18f)).shouldCaptureStep)
        val reset = controller.onObservation(obs(yaw = 3f))
        assertEquals(0, reset.state.stableFrameCount)
        assertNull(controller.onObservation(obs(yaw = 16f)).shouldCaptureStep)
        val l2 = controller.onObservation(obs(yaw = 20f))
        assertEquals(EnrollmentStep.LEFT, l2.shouldCaptureStep)
        val afterLeft = controller.confirmStepCaptured(EnrollmentStep.LEFT)
        assertEquals(EnrollmentStep.RIGHT, afterLeft.currentStep)

        // Right: 2 good frames capture -> ready to confirm
        assertNull(controller.onObservation(obs(yaw = -18f)).shouldCaptureStep)
        val r2 = controller.onObservation(obs(yaw = -22f))
        assertEquals(EnrollmentStep.RIGHT, r2.shouldCaptureStep)
        val done = controller.confirmStepCaptured(EnrollmentStep.RIGHT)
        assertTrue(done.isReadyToConfirm)
        assertEquals(setOf(EnrollmentStep.FRONT, EnrollmentStep.LEFT, EnrollmentStep.RIGHT), done.completedSteps)
    }

    @Test
    fun `skip and retake work cleanly without losing completed steps`() {
        val controller = MultiAngleEnrollmentController()
        controller.start()

        // Cannot skip FRONT when nothing captured yet
        assertFalse(controller.currentState.canSkipCurrentStep)

        controller.confirmStepCaptured(EnrollmentStep.FRONT)
        assertEquals(EnrollmentStep.LEFT, controller.currentState.currentStep)
        assertTrue(controller.currentState.canSkipCurrentStep)

        // Skip LEFT -> advances to RIGHT
        val afterSkip = controller.skipCurrentStep()
        assertEquals(EnrollmentStep.RIGHT, afterSkip.currentStep)
        assertTrue(EnrollmentStep.LEFT in afterSkip.skippedSteps)

        // Skip RIGHT -> ready to confirm with 1 captured front photo
        val ready = controller.skipCurrentStep()
        assertTrue(ready.isReadyToConfirm)
        assertEquals(setOf(EnrollmentStep.FRONT), ready.completedSteps)

        // Retake LEFT brings controller back to LEFT step
        val retake = controller.retakeStep(EnrollmentStep.LEFT)
        assertFalse(retake.isReadyToConfirm)
        assertEquals(EnrollmentStep.LEFT, retake.currentStep)
        assertFalse(EnrollmentStep.LEFT in retake.skippedSteps)
    }

    @Test
    fun `blurry or closed-eye frame resets stability counter`() {
        val controller = MultiAngleEnrollmentController()
        controller.start()

        assertEquals(1, controller.onObservation(obs(yaw = 0f), sharpnessScore = 50f).state.stableFrameCount)
        val closedEye = controller.onObservation(obs(yaw = 0f, eye = 0.2f), sharpnessScore = 50f)
        assertEquals(0, closedEye.state.stableFrameCount)
        assertFalse(closedEye.state.isPoseAligned)

        assertEquals(1, controller.onObservation(obs(yaw = 0f), sharpnessScore = 50f).state.stableFrameCount)
        val blurry = controller.onObservation(obs(yaw = 0f), sharpnessScore = 10f)
        assertEquals(0, blurry.state.stableFrameCount)
    }
}
