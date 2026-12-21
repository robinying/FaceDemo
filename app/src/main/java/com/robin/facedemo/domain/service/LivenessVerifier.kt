package com.robin.facedemo.domain.service

import com.robin.facedemo.domain.model.FacePose
import com.robin.facedemo.domain.model.NormalizedRect
import kotlin.math.abs

enum class LivenessChallenge(val prompt: String) {
    BLINK("请眨一眨眼"),
    TURN_HEAD("请轻微左右摇头"),
    SMILE("请微笑一下")
}

data class LivenessObservation(
    val facePresent: Boolean,
    val pose: FacePose = FacePose(),
    val leftEyeOpenProb: Float? = null,
    val rightEyeOpenProb: Float? = null,
    val smilingProb: Float? = null,
    val boundingBox: NormalizedRect? = null,
    val frameWidth: Int = 0,
    val frameHeight: Int = 0
)

data class LivenessState(
    val isActive: Boolean = false,
    val challenge: LivenessChallenge = LivenessChallenge.BLINK,
    val isPassed: Boolean = false,
    val hint: String = ""
)

/**
 * 纯 Kotlin 动作活体状态机（零额外模型，基于 ML Kit 分类与欧拉角）：
 * - BLINK：睁眼 (>=0.60) -> 闭眼 (<=0.32) -> 再次睁眼 (>=0.50)
 * - TURN_HEAD：头部偏航角 |yaw| >= 15°
 * - SMILE：微笑概率 >= 0.68
 */
class LivenessVerifier {

    private var blinkPhase = 0 // 0=waiting open, 1=saw open waiting close, 2=saw close waiting reopen
    private var state = LivenessState()

    val currentState: LivenessState get() = state

    fun start(challenge: LivenessChallenge = LivenessChallenge.entries.random()): LivenessState {
        blinkPhase = 0
        state = LivenessState(
            isActive = true,
            challenge = challenge,
            isPassed = false,
            hint = "活体检测：${challenge.prompt}"
        )
        return state
    }

    fun reset(): LivenessState {
        blinkPhase = 0
        state = LivenessState()
        return state
    }

    fun onObservation(obs: LivenessObservation): LivenessState {
        if (!state.isActive || state.isPassed) return state
        if (!obs.facePresent) {
            state = state.copy(hint = "未检测到人脸，请正对镜头 · ${state.challenge.prompt}")
            return state
        }

        val passed = when (state.challenge) {
            LivenessChallenge.BLINK -> evaluateBlink(obs.leftEyeOpenProb, obs.rightEyeOpenProb)
            LivenessChallenge.TURN_HEAD -> abs(obs.pose.yaw) >= 15f
            LivenessChallenge.SMILE -> (obs.smilingProb ?: 0f) >= 0.68f
        }

        if (passed) {
            state = state.copy(
                isActive = false,
                isPassed = true,
                hint = "活体校验通过，正在识别…"
            )
        } else {
            state = state.copy(hint = "活体检测：${state.challenge.prompt}")
        }
        return state
    }

    private fun evaluateBlink(left: Float?, right: Float?): Boolean {
        val avgEye = when {
            left != null && right != null -> (left + right) / 2f
            left != null -> left
            right != null -> right
            else -> return false
        }
        when (blinkPhase) {
            0 -> if (avgEye >= 0.58f) blinkPhase = 1
            1 -> if (avgEye <= 0.34f) blinkPhase = 2
            2 -> if (avgEye >= 0.50f) return true
        }
        return false
    }
}
