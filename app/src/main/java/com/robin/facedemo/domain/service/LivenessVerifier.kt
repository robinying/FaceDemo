package com.robin.facedemo.domain.service

import com.robin.facedemo.domain.model.FacePose
import com.robin.facedemo.domain.model.NormalizedRect
import kotlin.math.abs
import kotlin.math.ceil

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
    val challenges: List<LivenessChallenge> = emptyList(),
    val currentStepIndex: Int = 0,
    val challenge: LivenessChallenge = LivenessChallenge.BLINK,
    val remainingSeconds: Int = LivenessVerifier.TIMEOUT_SECONDS,
    val isPassed: Boolean = false,
    val isTimedOut: Boolean = false,
    val isFailed: Boolean = false,
    val failureReason: String? = null,
    val hint: String = ""
) {
    val totalSteps: Int get() = challenges.size.coerceAtLeast(1)
}

/**
 * 纯 Kotlin 多动作活体状态机（零额外模型，基于 ML Kit 分类与欧拉角）：
 * - 固定 2 步随机不重复动作组合 + 10 秒总限时倒计时
 * - 自然初始态防静态照秒过：
 *   - BLINK：睁眼 (>=0.58) -> 闭眼 (<=0.34) -> 再睁眼 (>=0.50)
 *   - TURN_HEAD：先正脸基线 (|yaw| <= 10°) -> 再明显偏转 (|yaw| >= 15°)
 *   - SMILE：先自然态基线 (smilingProb <= 0.45) -> 再微笑 (>= 0.68)
 * - 提供起止帧 512D 防换脸校验工具方法（阈值上限 min(userThreshold, 0.55f)）
 */
class LivenessVerifier(
    private val clockMs: () -> Long = System::currentTimeMillis
) {

    companion object {
        const val REQUIRED_STEPS = 2
        const val TIMEOUT_MS = 10_000L
        const val TIMEOUT_SECONDS = 10
        const val ANTI_SWAP_MAX_THRESHOLD = 0.55f

        const val BLINK_OPEN_START = 0.58f
        const val BLINK_CLOSE = 0.34f
        const val BLINK_REOPEN = 0.50f
        const val NEUTRAL_YAW_MAX_DEG = 10f
        const val TURN_YAW_MIN_DEG = 15f
        const val NEUTRAL_SMILE_MAX_PROB = 0.45f
        const val SMILE_MIN_PROB = 0.68f

        fun isAntiSwapPassed(
            startEmbedding: FloatArray,
            endEmbedding: FloatArray,
            userThreshold: Float
        ): Pair<Boolean, Float> {
            val strictThreshold = minOf(userThreshold, ANTI_SWAP_MAX_THRESHOLD)
            val distance = Scoring.cosineDistance(startEmbedding, endEmbedding)
            return (distance <= strictThreshold) to distance
        }
    }

    private var stepPhase = 0
    private var startedAtMs = 0L
    private var state = LivenessState()

    val currentState: LivenessState get() = state

    fun start(challenges: List<LivenessChallenge>? = null): LivenessState {
        val sequence = if (!challenges.isNullOrEmpty()) {
            challenges.distinct()
        } else {
            LivenessChallenge.entries.shuffled().take(REQUIRED_STEPS)
        }
        require(sequence.isNotEmpty()) { "At least one liveness challenge is required" }

        stepPhase = 0
        startedAtMs = clockMs()
        val first = sequence.first()
        state = LivenessState(
            isActive = true,
            challenges = sequence,
            currentStepIndex = 0,
            challenge = first,
            remainingSeconds = TIMEOUT_SECONDS,
            isPassed = false,
            isTimedOut = false,
            isFailed = false,
            failureReason = null,
            hint = formatStepHint(0, sequence.size, first, TIMEOUT_SECONDS)
        )
        return state
    }

    fun reset(): LivenessState {
        stepPhase = 0
        startedAtMs = 0L
        state = LivenessState()
        return state
    }

    fun markFailed(reason: String): LivenessState {
        stepPhase = 0
        state = state.copy(
            isActive = false,
            isPassed = false,
            isFailed = true,
            failureReason = reason,
            hint = reason
        )
        return state
    }

    fun onObservation(obs: LivenessObservation): LivenessState {
        if (!state.isActive || state.isPassed) return state

        val elapsedMs = (clockMs() - startedAtMs).coerceAtLeast(0L)
        if (elapsedMs >= TIMEOUT_MS) {
            val reason = "活体检测超时（${TIMEOUT_SECONDS}秒），请重试"
            state = state.copy(
                isActive = false,
                isPassed = false,
                isTimedOut = true,
                isFailed = true,
                remainingSeconds = 0,
                failureReason = reason,
                hint = reason
            )
            return state
        }

        val remainingSec = ceil((TIMEOUT_MS - elapsedMs) / 1000.0).toInt().coerceIn(1, TIMEOUT_SECONDS)

        if (!obs.facePresent) {
            state = state.copy(
                remainingSeconds = remainingSec,
                hint = "未检测到人脸，请正对镜头 · ${state.challenge.prompt}（${remainingSec}s）"
            )
            return state
        }

        val stepPassed = when (state.challenge) {
            LivenessChallenge.BLINK -> evaluateBlink(obs.leftEyeOpenProb, obs.rightEyeOpenProb)
            LivenessChallenge.TURN_HEAD -> evaluateTurnHead(obs.pose.yaw)
            LivenessChallenge.SMILE -> evaluateSmile(obs.smilingProb)
        }

        if (stepPassed) {
            val nextIndex = state.currentStepIndex + 1
            if (nextIndex < state.challenges.size) {
                stepPhase = 0
                val nextChallenge = state.challenges[nextIndex]
                state = state.copy(
                    currentStepIndex = nextIndex,
                    challenge = nextChallenge,
                    remainingSeconds = remainingSec,
                    hint = formatStepHint(nextIndex, state.challenges.size, nextChallenge, remainingSec)
                )
            } else {
                state = state.copy(
                    isActive = false,
                    isPassed = true,
                    remainingSeconds = remainingSec,
                    hint = "活体动作通过，正在校验身份…"
                )
            }
        } else {
            val subHint = baselineGuidanceHint(state.challenge)
            state = state.copy(
                remainingSeconds = remainingSec,
                hint = if (subHint != null) {
                    "活体校验 (${state.currentStepIndex + 1}/${state.totalSteps})：$subHint · ${remainingSec}s"
                } else {
                    formatStepHint(state.currentStepIndex, state.totalSteps, state.challenge, remainingSec)
                }
            )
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
        when (stepPhase) {
            0 -> if (avgEye >= BLINK_OPEN_START) stepPhase = 1
            1 -> if (avgEye <= BLINK_CLOSE) stepPhase = 2
            2 -> if (avgEye >= BLINK_REOPEN) return true
        }
        return false
    }

    private fun evaluateTurnHead(yaw: Float): Boolean {
        return when (stepPhase) {
            0 -> {
                if (abs(yaw) <= NEUTRAL_YAW_MAX_DEG) {
                    stepPhase = 1
                }
                false
            }
            else -> abs(yaw) >= TURN_YAW_MIN_DEG
        }
    }

    private fun evaluateSmile(smilingProb: Float?): Boolean {
        val prob = smilingProb ?: return false
        return when (stepPhase) {
            0 -> {
                if (prob <= NEUTRAL_SMILE_MAX_PROB) {
                    stepPhase = 1
                }
                false
            }
            else -> prob >= SMILE_MIN_PROB
        }
    }

    private fun baselineGuidanceHint(challenge: LivenessChallenge): String? {
        if (stepPhase != 0) return null
        return when (challenge) {
            LivenessChallenge.TURN_HEAD -> "请先正视镜头，再轻微左右摇头"
            LivenessChallenge.SMILE -> "请先保持自然表情，再微笑一下"
            LivenessChallenge.BLINK -> null
        }
    }

    private fun formatStepHint(
        stepIndex: Int,
        totalSteps: Int,
        challenge: LivenessChallenge,
        remainingSeconds: Int
    ): String = "活体校验 (${stepIndex + 1}/$totalSteps)：${challenge.prompt} · 剩余 ${remainingSeconds}s"
}
