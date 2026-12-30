package com.robin.facedemo.domain.service

import com.robin.facedemo.engine.FaceQualityEvaluator
import kotlin.math.abs

enum class EnrollmentStep(val title: String, val instruction: String) {
    FRONT("正面", "请正视镜头，保持自然表情"),
    LEFT("微左转", "请轻微向左转头（约 15°~25°）"),
    RIGHT("微右转", "请轻微向右转头（约 15°~25°）")
}

data class MultiAngleEnrollmentState(
    val isActive: Boolean = false,
    val currentStep: EnrollmentStep = EnrollmentStep.FRONT,
    val completedSteps: Set<EnrollmentStep> = emptySet(),
    val skippedSteps: Set<EnrollmentStep> = emptySet(),
    val stableFrameCount: Int = 0,
    val requiredStableFrames: Int = MultiAngleEnrollmentController.REQUIRED_STABLE_FRAMES,
    val isPoseAligned: Boolean = false,
    val isReadyToConfirm: Boolean = false,
    val hint: String = ""
) {
    val totalSteps: Int get() = EnrollmentStep.entries.size
    val currentStepNumber: Int get() = currentStep.ordinal + 1
    val canSkipCurrentStep: Boolean
        get() = isActive && !isReadyToConfirm && (currentStep != EnrollmentStep.FRONT || completedSteps.isNotEmpty())
}

data class EnrollmentTickResult(
    val state: MultiAngleEnrollmentState,
    val shouldCaptureStep: EnrollmentStep? = null
)

/**
 * 纯 Kotlin 3 步多角度引导式建档状态机：
 * 正面 (|yaw| <= 12°) -> 微左转 (yaw in [12°, 28°]) -> 微右转 (yaw in [-28°, -12°])
 * 连续 2 帧姿态、睁眼与清晰度达标自动发出抓拍信号；支持跳过与单步重拍。
 */
class MultiAngleEnrollmentController {

    companion object {
        const val REQUIRED_STABLE_FRAMES = 2
        const val FRONT_MAX_YAW_DEG = 12f
        const val SIDE_MIN_YAW_DEG = 12f
        const val SIDE_MAX_YAW_DEG = 28f
        const val MAX_PITCH_DEG = 18f
        const val MAX_ROLL_DEG = 18f
        const val MIN_EYE_OPEN_PROB = 0.45f
    }

    private var state = MultiAngleEnrollmentState()
    val currentState: MultiAngleEnrollmentState get() = state

    fun start(): MultiAngleEnrollmentState {
        state = MultiAngleEnrollmentState(
            isActive = true,
            currentStep = EnrollmentStep.FRONT,
            completedSteps = emptySet(),
            skippedSteps = emptySet(),
            stableFrameCount = 0,
            isPoseAligned = false,
            isReadyToConfirm = false,
            hint = EnrollmentStep.FRONT.instruction
        )
        return state
    }

    fun reset(): MultiAngleEnrollmentState {
        state = MultiAngleEnrollmentState()
        return state
    }

    fun onObservation(
        obs: LivenessObservation,
        sharpnessScore: Float? = null
    ): EnrollmentTickResult {
        if (!state.isActive || state.isReadyToConfirm) {
            return EnrollmentTickResult(state)
        }

        if (!obs.facePresent) {
            state = state.copy(
                stableFrameCount = 0,
                isPoseAligned = false,
                hint = "未检测到人脸，请将面部置于取景框内"
            )
            return EnrollmentTickResult(state)
        }

        val issue = validatePose(state.currentStep, obs, sharpnessScore)
        if (issue != null) {
            state = state.copy(
                stableFrameCount = 0,
                isPoseAligned = false,
                hint = issue
            )
            return EnrollmentTickResult(state)
        }

        val nextStable = state.stableFrameCount + 1
        return if (nextStable >= REQUIRED_STABLE_FRAMES) {
            state = state.copy(
                stableFrameCount = REQUIRED_STABLE_FRAMES,
                isPoseAligned = true,
                hint = "正在抓拍「${state.currentStep.title}」…"
            )
            EnrollmentTickResult(state, shouldCaptureStep = state.currentStep)
        } else {
            state = state.copy(
                stableFrameCount = nextStable,
                isPoseAligned = true,
                hint = "姿态良好，请保持稳定（$nextStable/$REQUIRED_STABLE_FRAMES）"
            )
            EnrollmentTickResult(state)
        }
    }

    fun confirmStepCaptured(step: EnrollmentStep): MultiAngleEnrollmentState {
        val nextCompleted = state.completedSteps + step
        val nextSkipped = state.skippedSteps - step
        return advanceAfterResolution(nextCompleted, nextSkipped)
    }

    fun rejectCurrentCapture(reason: String): MultiAngleEnrollmentState {
        state = state.copy(
            stableFrameCount = 0,
            isPoseAligned = false,
            hint = reason
        )
        return state
    }

    fun skipCurrentStep(): MultiAngleEnrollmentState {
        if (!state.canSkipCurrentStep) return state
        val nextSkipped = state.skippedSteps + state.currentStep
        return advanceAfterResolution(state.completedSteps, nextSkipped)
    }

    fun retakeStep(step: EnrollmentStep): MultiAngleEnrollmentState {
        val nextCompleted = state.completedSteps - step
        val nextSkipped = state.skippedSteps - step
        state = state.copy(
            isActive = true,
            currentStep = step,
            completedSteps = nextCompleted,
            skippedSteps = nextSkipped,
            stableFrameCount = 0,
            isPoseAligned = false,
            isReadyToConfirm = false,
            hint = "重新采集「${step.title}」：${step.instruction}"
        )
        return state
    }

    private fun advanceAfterResolution(
        completed: Set<EnrollmentStep>,
        skipped: Set<EnrollmentStep>
    ): MultiAngleEnrollmentState {
        val nextPending = EnrollmentStep.entries.firstOrNull {
            it !in completed && it !in skipped
        }
        state = if (nextPending != null) {
            state.copy(
                currentStep = nextPending,
                completedSteps = completed,
                skippedSteps = skipped,
                stableFrameCount = 0,
                isPoseAligned = false,
                isReadyToConfirm = false,
                hint = nextPending.instruction
            )
        } else {
            state.copy(
                completedSteps = completed,
                skippedSteps = skipped,
                stableFrameCount = 0,
                isPoseAligned = true,
                isReadyToConfirm = completed.isNotEmpty(),
                hint = "已完成多角度采集（${completed.size} 张），请输入姓名保存"
            )
        }
        return state
    }

    private fun validatePose(
        step: EnrollmentStep,
        obs: LivenessObservation,
        sharpnessScore: Float?
    ): String? {
        if (abs(obs.pose.pitch) > MAX_PITCH_DEG) {
            return "请平视镜头，避免明显抬头或低头"
        }
        if (abs(obs.pose.roll) > MAX_ROLL_DEG) {
            return "请保持头部端正，避免歪头"
        }
        if ((obs.leftEyeOpenProb != null && obs.leftEyeOpenProb < MIN_EYE_OPEN_PROB) ||
            (obs.rightEyeOpenProb != null && obs.rightEyeOpenProb < MIN_EYE_OPEN_PROB)
        ) {
            return "请睁开双眼，保持自然注视"
        }
        if (sharpnessScore != null && sharpnessScore < FaceQualityEvaluator.MIN_SHARPNESS_SCORE) {
            return "画面偏模糊，请保持设备稳定"
        }

        val yaw = obs.pose.yaw
        return when (step) {
            EnrollmentStep.FRONT -> {
                if (abs(yaw) <= FRONT_MAX_YAW_DEG) null else "请正视镜头（当前偏航 ${yaw.toInt()}°）"
            }
            EnrollmentStep.LEFT -> when {
                yaw < SIDE_MIN_YAW_DEG -> "请再向左轻微转头一点"
                yaw > SIDE_MAX_YAW_DEG -> "向左转得太大，请稍微回正一点"
                else -> null
            }
            EnrollmentStep.RIGHT -> when {
                yaw > -SIDE_MIN_YAW_DEG -> "请再向右轻微转头一点"
                yaw < -SIDE_MAX_YAW_DEG -> "向右转得太大，请稍微回正一点"
                else -> null
            }
        }
    }
}
