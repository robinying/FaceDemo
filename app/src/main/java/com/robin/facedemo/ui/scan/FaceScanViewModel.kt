package com.robin.facedemo.ui.scan

import android.graphics.Bitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.robin.facedemo.data.local.AppSettingsStore
import com.robin.facedemo.domain.model.Conclusion
import com.robin.facedemo.domain.model.FaceAttributes
import com.robin.facedemo.domain.model.FaceMatchResult
import com.robin.facedemo.domain.model.FaceQualityReport
import com.robin.facedemo.domain.model.HistoryType
import com.robin.facedemo.domain.model.NormalizedRect
import com.robin.facedemo.domain.model.RecognitionHistoryItem
import com.robin.facedemo.domain.repository.FaceRepository
import com.robin.facedemo.domain.repository.HistoryRepository
import com.robin.facedemo.domain.service.ContinuousRecognitionCoordinator
import com.robin.facedemo.domain.service.EmbeddingIndexCache
import com.robin.facedemo.domain.service.EnrollmentStep
import com.robin.facedemo.domain.service.FaceCompareService
import com.robin.facedemo.domain.service.LiveFaceMatchInfo
import com.robin.facedemo.domain.service.LivenessState
import com.robin.facedemo.domain.service.LivenessVerifier
import com.robin.facedemo.domain.service.MultiAngleEnrollmentController
import com.robin.facedemo.domain.service.MultiAngleEnrollmentState
import com.robin.facedemo.engine.FaceEngine
import com.robin.facedemo.engine.FaceQualityEvaluator
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.Calendar
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs

enum class CameraFilterType(val label: String) {
    NONE("原图"),
    CARTOON("卡通"),
    SKETCH("素描"),
    OIL("油画"),
    SEPIA("复古")
}

enum class ScanCameraMode(val label: String) {
    MANUAL("手动"),
    CONTINUOUS("连续识别"),
    CHECK_IN("签到打卡")
}

data class PendingQualityOverride(
    val personName: String,
    val alignedBitmap: Bitmap,
    val encoding: FloatArray,
    val quality: FaceQualityReport,
    val attributes: FaceAttributes?
)

data class CapturedAngleSample(
    val step: EnrollmentStep,
    val alignedBitmap: Bitmap,
    val encoding: FloatArray,
    val qualityScore: Float
)

data class TrackedFaceOverlay(
    val box: NormalizedRect,
    val frameWidth: Int,
    val frameHeight: Int,
    val isGoodPose: Boolean,
    val hint: String? = null
)

data class LiveFaceOverlayItem(
    val trackingId: Int,
    val box: NormalizedRect,
    val frameWidth: Int,
    val frameHeight: Int,
    val isGoodPose: Boolean,
    val match: LiveFaceMatchInfo? = null
)

data class FaceScanUiState(
    val cameraMode: ScanCameraMode = ScanCameraMode.MANUAL,
    val statusMessage: String = "准备就绪，正对镜头即可录入或识别",
    val isBusy: Boolean = false,
    val selectedFilter: CameraFilterType = CameraFilterType.NONE,
    val useFrontCamera: Boolean = true,
    val livenessEnabled: Boolean = false,
    val livenessState: LivenessState = LivenessState(),
    val multiAngleState: MultiAngleEnrollmentState = MultiAngleEnrollmentState(),
    val capturedAngleSamples: Map<EnrollmentStep, CapturedAngleSample> = emptyMap(),
    val isCapturingAngle: Boolean = false,
    val trackedFace: TrackedFaceOverlay? = null,
    val liveFaces: List<LiveFaceOverlayItem> = emptyList(),
    val todayCheckInCount: Int = 0,
    val enrolledCount: Int = 0,
    val matchResult: FaceMatchResult? = null,
    val pendingQualityOverride: PendingQualityOverride? = null
)

class FaceScanViewModel(
    private val repository: FaceRepository,
    private val faceEngine: FaceEngine,
    private val compareService: FaceCompareService,
    private val settingsStore: AppSettingsStore,
    private val historyRepository: HistoryRepository,
    private val indexCache: EmbeddingIndexCache
) : ViewModel() {

    private val _uiState = MutableStateFlow(FaceScanUiState())
    val uiState: StateFlow<FaceScanUiState> = _uiState.asStateFlow()

    private val _events = Channel<String>(Channel.BUFFERED)
    val events: Flow<String> = _events.receiveAsFlow()

    private val _checkInChimes = Channel<String>(Channel.BUFFERED)
    val checkInChimes: Flow<String> = _checkInChimes.receiveAsFlow()

    private val livenessVerifier = LivenessVerifier()
    private val multiAngleController = MultiAngleEnrollmentController()
    private val continuousCoordinator = ContinuousRecognitionCoordinator()
    private val liveFrameBusy = AtomicBoolean(false)
    private val startEmbeddingBusy = AtomicBoolean(false)

    @Volatile
    private var startLivenessEmbedding: FloatArray? = null

    init {
        viewModelScope.launch {
            repository.facesFlow.collect { faces ->
                indexCache.update(faces)
                _uiState.update { it.copy(enrolledCount = faces.size) }
            }
        }
        viewModelScope.launch {
            historyRepository.observeTodayCheckInCount(startOfTodayMs()).collect { count ->
                _uiState.update { it.copy(todayCheckInCount = count) }
            }
        }
        viewModelScope.launch {
            try {
                val faces = repository.getAllFaces()
                indexCache.update(faces)
            } catch (_: Exception) {
            }
        }
    }

    fun setCameraMode(mode: ScanCameraMode) {
        if (_uiState.value.cameraMode == mode) return
        resetLivenessSession()
        clearCapturedAngleSamples()
        val resetMulti = multiAngleController.reset()
        continuousCoordinator.clearTracks()

        val msg = when (mode) {
            ScanCameraMode.MANUAL -> "准备就绪，正对镜头即可录入或识别"
            ScanCameraMode.CONTINUOUS -> "连续识别中：支持最多 4 人同框实时 AR 名牌"
            ScanCameraMode.CHECK_IN -> "签到打卡已开启：识别命中自动记账（5 分钟防重）"
        }
        _uiState.update {
            it.copy(
                cameraMode = mode,
                livenessState = livenessVerifier.currentState,
                multiAngleState = resetMulti,
                capturedAngleSamples = emptyMap(),
                trackedFace = null,
                liveFaces = emptyList(),
                matchResult = null,
                statusMessage = msg
            )
        }
    }

    fun setFilter(filter: CameraFilterType) {
        _uiState.update { it.copy(selectedFilter = filter) }
    }

    fun toggleCameraLens() {
        continuousCoordinator.clearTracks()
        _uiState.update { it.copy(useFrontCamera = !it.useFrontCamera, liveFaces = emptyList()) }
    }

    fun toggleLivenessEnabled() {
        val next = !_uiState.value.livenessEnabled
        resetLivenessSession()
        _uiState.update {
            it.copy(
                livenessEnabled = next,
                livenessState = livenessVerifier.currentState,
                statusMessage = if (next) "已开启 2 步活体防伪，点击识别将进行动作与防换脸校验" else "已关闭活体校验"
            )
        }
    }

    fun cancelLiveness() {
        resetLivenessSession()
        _uiState.update {
            it.copy(livenessState = livenessVerifier.currentState, statusMessage = "已取消活体检测")
        }
    }

    fun setStatus(msg: String) {
        _uiState.update { it.copy(statusMessage = msg) }
    }

    fun startLivenessForRecognition() {
        if (_uiState.value.isBusy || _uiState.value.multiAngleState.isActive) return
        startLivenessEmbedding = null
        startEmbeddingBusy.set(false)
        val started = livenessVerifier.start()
        _uiState.update {
            it.copy(
                livenessState = started,
                matchResult = null,
                statusMessage = started.hint
            )
        }
    }

    // --- 3-Step Multi-Angle Guided Enrollment ---

    fun startMultiAngleEnrollment() {
        if (_uiState.value.isBusy) return
        resetLivenessSession()
        clearCapturedAngleSamples()
        val started = multiAngleController.start()
        _uiState.update {
            it.copy(
                cameraMode = ScanCameraMode.MANUAL,
                livenessState = livenessVerifier.currentState,
                multiAngleState = started,
                capturedAngleSamples = emptyMap(),
                matchResult = null,
                statusMessage = "多角度建档 (${started.currentStepNumber}/${started.totalSteps})：${started.hint}"
            )
        }
    }

    fun cancelMultiAngleEnrollment() {
        clearCapturedAngleSamples()
        val resetState = multiAngleController.reset()
        _uiState.update {
            it.copy(
                multiAngleState = resetState,
                capturedAngleSamples = emptyMap(),
                isCapturingAngle = false,
                statusMessage = "已取消多角度建档"
            )
        }
    }

    fun skipMultiAngleStep() {
        val next = multiAngleController.skipCurrentStep()
        _uiState.update {
            it.copy(
                multiAngleState = next,
                statusMessage = next.hint
            )
        }
    }

    fun retakeMultiAngleStep(step: EnrollmentStep) {
        val existing = _uiState.value.capturedAngleSamples[step]
        existing?.alignedBitmap?.let { if (!it.isRecycled) it.recycle() }
        val nextSamples = _uiState.value.capturedAngleSamples - step
        val next = multiAngleController.retakeStep(step)
        _uiState.update {
            it.copy(
                multiAngleState = next,
                capturedAngleSamples = nextSamples,
                statusMessage = next.hint
            )
        }
    }

    fun confirmMultiAngleEnrollment(personName: String) {
        val name = personName.trim()
        if (name.isEmpty()) {
            _events.trySend("请输入姓名后再保存")
            return
        }
        val samples = _uiState.value.capturedAngleSamples.values
            .sortedBy { it.step.ordinal }
        if (samples.isEmpty()) {
            _events.trySend("请至少采集 1 张有效人脸")
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, statusMessage = "正在写入多角度样本…") }
            try {
                for (sample in samples) {
                    if (!sample.alignedBitmap.isRecycled) {
                        repository.addFace(
                            bitmap = sample.alignedBitmap,
                            name = name,
                            embedding = sample.encoding,
                            qualityScore = sample.qualityScore
                        )
                    }
                }
                clearCapturedAngleSamples()
                val resetState = multiAngleController.reset()
                val total = repository.getAllFaces().size
                _uiState.update {
                    it.copy(
                        isBusy = false,
                        multiAngleState = resetState,
                        capturedAngleSamples = emptyMap(),
                        enrolledCount = total,
                        statusMessage = "已多角度录入「$name」${samples.size} 张样本（人脸库 $total 条）"
                    )
                }
                _events.trySend("多角度建档成功：$name（${samples.size} 张）")
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(isBusy = false, statusMessage = "保存失败：${e.message}")
                }
                _events.trySend("保存失败: ${e.message}")
            }
        }
    }

    /**
     * 相机分析线程周期性回调：
     * - CONTINUOUS / CHECK_IN：最多 4 人同框追踪 + trackingId 1.5s 缓存推理 + AR 名牌 + 5 分钟防重打卡；
     * - MANUAL：单人脸追踪框 + 3 步多角度自动建档 + 2 步活体防换脸。
     */
    fun onLiveTrackingFrame(frameSnapshot: Bitmap) {
        val current = _uiState.value
        if (current.isBusy || current.isCapturingAngle) {
            frameSnapshot.recycle()
            return
        }
        if (!liveFrameBusy.compareAndSet(false, true)) {
            frameSnapshot.recycle()
            return
        }

        viewModelScope.launch {
            var keepFrameForRecognition = false
            var keepFrameForMultiAngleStep: EnrollmentStep? = null
            try {
                val mode = _uiState.value.cameraMode
                if (mode != ScanCameraMode.MANUAL) {
                    processMultiFaceContinuousFrame(frameSnapshot, isCheckInMode = (mode == ScanCameraMode.CHECK_IN))
                    return@launch
                }

                val obs = faceEngine.observeLiveFrame(frameSnapshot)
                val tracked = if (obs.facePresent && obs.boundingBox != null && obs.frameWidth > 0) {
                    val goodPose = if (_uiState.value.multiAngleState.isActive) {
                        _uiState.value.multiAngleState.isPoseAligned
                    } else {
                        abs(obs.pose.yaw) <= FaceQualityEvaluator.MAX_YAW_DEG &&
                            abs(obs.pose.pitch) <= FaceQualityEvaluator.MAX_PITCH_DEG &&
                            abs(obs.pose.roll) <= FaceQualityEvaluator.MAX_ROLL_DEG
                    }
                    val hint = when {
                        abs(obs.pose.yaw) > FaceQualityEvaluator.MAX_YAW_DEG -> "请正视镜头"
                        abs(obs.pose.pitch) > FaceQualityEvaluator.MAX_PITCH_DEG -> "请平视镜头"
                        abs(obs.pose.roll) > FaceQualityEvaluator.MAX_ROLL_DEG -> "请端正头部"
                        else -> null
                    }
                    TrackedFaceOverlay(
                        box = obs.boundingBox,
                        frameWidth = obs.frameWidth,
                        frameHeight = obs.frameHeight,
                        isGoodPose = goodPose,
                        hint = hint
                    )
                } else null

                if (_uiState.value.multiAngleState.isActive && !_uiState.value.multiAngleState.isReadyToConfirm) {
                    val tick = multiAngleController.onObservation(obs)
                    val updatedTracked = tracked?.copy(isGoodPose = tick.state.isPoseAligned)
                    _uiState.update {
                        it.copy(
                            trackedFace = updatedTracked,
                            multiAngleState = tick.state,
                            statusMessage = "多角度建档 (${tick.state.currentStepNumber}/${tick.state.totalSteps})：${tick.state.hint}"
                        )
                    }
                    keepFrameForMultiAngleStep = tick.shouldCaptureStep
                } else if (_uiState.value.livenessState.isActive) {
                    if (obs.facePresent &&
                        startLivenessEmbedding == null &&
                        startEmbeddingBusy.compareAndSet(false, true)
                    ) {
                        val copyForStart = try {
                            frameSnapshot.copy(Bitmap.Config.ARGB_8888, false)
                        } catch (_: Exception) {
                            startEmbeddingBusy.set(false)
                            null
                        }
                        if (copyForStart != null) {
                            captureStartLivenessEmbedding(copyForStart)
                        }
                    }

                    val next = livenessVerifier.onObservation(obs)
                    _uiState.update {
                        it.copy(
                            trackedFace = tracked,
                            livenessState = next,
                            statusMessage = next.hint
                        )
                    }
                    if (next.isTimedOut) {
                        startLivenessEmbedding = null
                        _events.trySend(next.failureReason ?: "活体检测超时，请重试")
                    }
                    keepFrameForRecognition = next.isPassed
                } else {
                    _uiState.update { it.copy(trackedFace = tracked) }
                }
            } catch (_: Exception) {
            } finally {
                liveFrameBusy.set(false)
                when {
                    keepFrameForMultiAngleStep != null -> {
                        captureAngleSample(frameSnapshot, keepFrameForMultiAngleStep)
                    }
                    keepFrameForRecognition -> {
                        recognizeAfterLiveness(frameSnapshot)
                    }
                    !frameSnapshot.isRecycled -> {
                        frameSnapshot.recycle()
                    }
                }
            }
        }
    }

    private suspend fun processMultiFaceContinuousFrame(
        frameSnapshot: Bitmap,
        isCheckInMode: Boolean
    ) {
        val multi = faceEngine.observeMultiLiveFrame(
            frameSnapshot,
            maxFaces = ContinuousRecognitionCoordinator.MAX_FACES_PER_FRAME
        )
        if (multi.faces.isEmpty()) {
            _uiState.update { it.copy(liveFaces = emptyList(), trackedFace = null) }
            return
        }

        val nowMs = System.currentTimeMillis()
        val config = settingsStore.current.toCompareConfig()
        val snapshot = indexCache.currentSnapshot

        val keyedFaces = multi.faces.mapIndexed { idx, tracked ->
            val stableId = tracked.trackingId ?: -(idx + 1)
            stableId to tracked.detected
        }
        val needInferenceIds = continuousCoordinator
            .selectTrackingIdsNeedingInference(keyedFaces.map { it.first }, nowMs)
            .toHashSet()

        val overlays = ArrayList<LiveFaceOverlayItem>(keyedFaces.size)
        var newlyCheckedInName: String? = null

        for ((trackId, detected) in keyedFaces) {
            if (trackId in needInferenceIds && !snapshot.isEmpty) {
                try {
                    val emb = faceEngine.extractEmbeddingForDetectedFace(frameSnapshot, detected)
                    val top = compareService.rankPersonCandidates(emb, snapshot, config, topK = 1).firstOrNull()
                    val matchInfo = if (top != null && top.conclusion != Conclusion.DIFFERENT) {
                        val checkedIn = if (isCheckInMode && continuousCoordinator.tryAcquireCheckIn(top.personId, nowMs)) {
                            recordHistorySafely(
                                RecognitionHistoryItem(
                                    type = HistoryType.CHECK_IN,
                                    personId = top.personId,
                                    personName = top.personName,
                                    similarity = top.similarity,
                                    distance = top.distance,
                                    threshold = config.threshold,
                                    summary = "签到打卡成功：${top.personName}",
                                    createdAt = nowMs
                                )
                            )
                            newlyCheckedInName = top.personName
                            true
                        } else {
                            isCheckInMode && continuousCoordinator.isInCheckInCooldown(top.personId, nowMs)
                        }
                        LiveFaceMatchInfo(
                            personId = top.personId,
                            personName = top.personName,
                            similarity = top.similarity,
                            distance = top.distance,
                            conclusion = top.conclusion,
                            isCheckedInCooldown = checkedIn
                        )
                    } else {
                        LiveFaceMatchInfo(
                            personId = null,
                            personName = null,
                            similarity = top?.similarity ?: 0f,
                            distance = top?.distance ?: 2f,
                            conclusion = Conclusion.DIFFERENT,
                            isCheckedInCooldown = false
                        )
                    }
                    continuousCoordinator.putRecognitionResult(trackId, matchInfo, nowMs)
                } catch (_: Exception) {
                }
            }

            val cached = continuousCoordinator.getCachedResult(trackId, nowMs)
            val box = NormalizedRect(
                left = (detected.boundingBox.left.toFloat() / multi.frameWidth).coerceIn(0f, 1f),
                top = (detected.boundingBox.top.toFloat() / multi.frameHeight).coerceIn(0f, 1f),
                right = (detected.boundingBox.right.toFloat() / multi.frameWidth).coerceIn(0f, 1f),
                bottom = (detected.boundingBox.bottom.toFloat() / multi.frameHeight).coerceIn(0f, 1f)
            )
            val goodPose = abs(detected.pose.yaw) <= FaceQualityEvaluator.MAX_YAW_DEG &&
                abs(detected.pose.pitch) <= FaceQualityEvaluator.MAX_PITCH_DEG &&
                abs(detected.pose.roll) <= FaceQualityEvaluator.MAX_ROLL_DEG

            overlays.add(
                LiveFaceOverlayItem(
                    trackingId = trackId,
                    box = box,
                    frameWidth = multi.frameWidth,
                    frameHeight = multi.frameHeight,
                    isGoodPose = goodPose,
                    match = cached
                )
            )
        }

        val recognizedNames = overlays.mapNotNull { it.match?.personName }.distinct()
        val statusText = when {
            snapshot.isEmpty -> "本地人脸库为空，请先在手动模式录入人脸"
            newlyCheckedInName != null -> "打卡成功：$newlyCheckedInName"
            recognizedNames.isNotEmpty() -> {
                val prefix = if (isCheckInMode) "签到模式" else "实时识别"
                "$prefix：${recognizedNames.joinToString("、")}"
            }
            else -> if (isCheckInMode) "签到模式：检测到 ${overlays.size} 人（未匹配）" else "连续识别：检测到 ${overlays.size} 人（未知）"
        }

        _uiState.update {
            it.copy(
                liveFaces = overlays,
                trackedFace = null,
                statusMessage = statusText
            )
        }
        newlyCheckedInName?.let { _checkInChimes.trySend("签到成功：$it") }
    }

    private fun captureStartLivenessEmbedding(frameCopy: Bitmap) {
        viewModelScope.launch {
            try {
                val res = faceEngine.extractFromBitmap(frameCopy, returnAlignedBitmap = false)
                if (_uiState.value.livenessState.isActive || _uiState.value.livenessState.isPassed) {
                    startLivenessEmbedding = res.encoding
                }
            } catch (_: Exception) {
                startEmbeddingBusy.set(false)
            } finally {
                if (!frameCopy.isRecycled) frameCopy.recycle()
            }
        }
    }

    private fun captureAngleSample(frameBitmap: Bitmap, step: EnrollmentStep) {
        viewModelScope.launch {
            _uiState.update { it.copy(isCapturingAngle = true) }
            try {
                val extracted = faceEngine.extractFromBitmap(frameBitmap, returnAlignedBitmap = true)
                val aligned = extracted.alignedBitmap
                val sharpness = extracted.quality?.sharpnessScore ?: 0f

                if (aligned == null || sharpness < FaceQualityEvaluator.MIN_SHARPNESS_SCORE) {
                    aligned?.recycle()
                    val rejected = multiAngleController.rejectCurrentCapture(
                        "画面偏模糊（清晰度 ${sharpness.toInt()}），请保持稳定"
                    )
                    _uiState.update {
                        it.copy(
                            isCapturingAngle = false,
                            multiAngleState = rejected,
                            statusMessage = rejected.hint
                        )
                    }
                    return@launch
                }

                val sample = CapturedAngleSample(
                    step = step,
                    alignedBitmap = aligned,
                    encoding = extracted.encoding,
                    qualityScore = sharpness
                )
                val nextState = multiAngleController.confirmStepCaptured(step)
                _uiState.update { state ->
                    state.capturedAngleSamples[step]?.alignedBitmap?.let { old ->
                        if (!old.isRecycled) old.recycle()
                    }
                    state.copy(
                        isCapturingAngle = false,
                        multiAngleState = nextState,
                        capturedAngleSamples = state.capturedAngleSamples + (step to sample),
                        statusMessage = if (nextState.isReadyToConfirm) {
                            nextState.hint
                        } else {
                            "已采「${step.title}」· 下一步：${nextState.currentStep.title}"
                        }
                    )
                }
            } catch (e: Exception) {
                val rejected = multiAngleController.rejectCurrentCapture("抓拍未检测到清晰人脸，请重试")
                _uiState.update {
                    it.copy(
                        isCapturingAngle = false,
                        multiAngleState = rejected,
                        statusMessage = rejected.hint
                    )
                }
            } finally {
                if (!frameBitmap.isRecycled) frameBitmap.recycle()
            }
        }
    }

    fun enrollFromFrame(frameBitmap: Bitmap, personName: String) {
        val name = personName.trim()
        if (name.isEmpty()) {
            frameBitmap.recycle()
            _events.trySend("请输入姓名后再录入")
            return
        }
        if (_uiState.value.isBusy) {
            frameBitmap.recycle()
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, statusMessage = "正在检测质量与提取特征…", matchResult = null) }
            try {
                val extracted = faceEngine.extractFromBitmap(frameBitmap, returnAlignedBitmap = true)
                val aligned = extracted.alignedBitmap
                val quality = extracted.quality

                if (aligned != null && quality != null && !quality.isAcceptable) {
                    _uiState.update {
                        it.copy(
                            isBusy = false,
                            statusMessage = "质量检测未通过：${quality.issues.firstOrNull().orEmpty()}",
                            pendingQualityOverride = PendingQualityOverride(
                                personName = name,
                                alignedBitmap = aligned,
                                encoding = extracted.encoding,
                                quality = quality,
                                attributes = extracted.attributes
                            )
                        )
                    }
                    return@launch
                }

                if (aligned != null) {
                    repository.addFace(
                        bitmap = aligned,
                        name = name,
                        embedding = extracted.encoding,
                        qualityScore = quality?.sharpnessScore
                    )
                    aligned.recycle()
                }
                val total = repository.getAllFaces().size
                val attrSuffix = extracted.attributes?.let { " · ${it.displayText}" }.orEmpty()
                _uiState.update {
                    it.copy(
                        isBusy = false,
                        enrolledCount = total,
                        statusMessage = "已录入「$name」$attrSuffix（人脸库 $total 条）"
                    )
                }
                _events.trySend("录入成功：$name")
            } catch (e: Exception) {
                val msg = e.message ?: "未检测到清晰人脸"
                _uiState.update {
                    it.copy(isBusy = false, statusMessage = "录入失败：$msg")
                }
                _events.trySend(msg)
            } finally {
                if (!frameBitmap.isRecycled) frameBitmap.recycle()
            }
        }
    }

    fun confirmQualityOverride() {
        val pending = _uiState.value.pendingQualityOverride ?: return
        viewModelScope.launch {
            try {
                repository.addFace(
                    bitmap = pending.alignedBitmap,
                    name = pending.personName,
                    embedding = pending.encoding,
                    qualityScore = pending.quality.sharpnessScore
                )
                pending.alignedBitmap.recycle()
                val total = repository.getAllFaces().size
                _uiState.update {
                    it.copy(
                        pendingQualityOverride = null,
                        enrolledCount = total,
                        statusMessage = "已录入「${pending.personName}」（人脸库 $total 条）"
                    )
                }
                _events.trySend("已保存：${pending.personName}")
            } catch (e: Exception) {
                _events.trySend("保存失败: ${e.message}")
            }
        }
    }

    fun dismissQualityOverride() {
        _uiState.value.pendingQualityOverride?.alignedBitmap?.recycle()
        _uiState.update {
            it.copy(pendingQualityOverride = null, statusMessage = "请调整姿态后重新录入")
        }
    }

    fun recognizeFromFrame(frameBitmap: Bitmap) {
        if (_uiState.value.isBusy) {
            frameBitmap.recycle()
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, statusMessage = "正在端侧推理比对…") }
            try {
                val config = settingsStore.current.toCompareConfig()
                val faces = repository.getAllFaces()
                val match = compareService.matchAgainstLibrary(
                    frameBitmap = frameBitmap,
                    enrolledFaces = faces,
                    config = config
                )
                publishMatchSuccess(match, config.threshold)
            } catch (e: Exception) {
                publishMatchError(e.message ?: "未检测到清晰人脸")
            } finally {
                if (!frameBitmap.isRecycled) frameBitmap.recycle()
            }
        }
    }

    private fun recognizeAfterLiveness(frameBitmap: Bitmap) {
        if (_uiState.value.isBusy) {
            frameBitmap.recycle()
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, statusMessage = "正在执行防换脸校验与 1:N 识别…") }
            try {
                val probe = faceEngine.extractFromBitmap(frameBitmap, returnAlignedBitmap = false)
                val config = settingsStore.current.toCompareConfig()
                val startEmb = startLivenessEmbedding
                if (startEmb != null && startEmb.size == probe.encoding.size) {
                    val (samePerson, swapDist) = LivenessVerifier.isAntiSwapPassed(
                        startEmbedding = startEmb,
                        endEmbedding = probe.encoding,
                        userThreshold = config.threshold
                    )
                    if (!samePerson) {
                        val reason = String.format(
                            Locale.US,
                            "活体防伪失败：检测到中途人员更换（距离 %.2f），请重试",
                            swapDist
                        )
                        val failedState = livenessVerifier.markFailed(reason)
                        startLivenessEmbedding = null
                        _uiState.update {
                            it.copy(
                                isBusy = false,
                                matchResult = null,
                                livenessState = failedState,
                                statusMessage = reason
                            )
                        }
                        _events.trySend("检测到中途人员更换，请本人完整完成活体动作")
                        return@launch
                    }
                }

                val faces = repository.getAllFaces()
                val match = compareService.matchEmbeddingAgainstLibrary(
                    probeEncoding = probe.encoding,
                    enrolledFaces = faces,
                    config = config,
                    warnings = probe.warnings,
                    attributes = probe.attributes
                )
                publishMatchSuccess(match, config.threshold)
            } catch (e: Exception) {
                publishMatchError(e.message ?: "未检测到清晰人脸")
            } finally {
                if (!frameBitmap.isRecycled) frameBitmap.recycle()
            }
        }
    }

    private fun publishMatchSuccess(match: FaceMatchResult, threshold: Float) {
        val attrText = match.attributes?.let { " · ${it.displayText}" }.orEmpty()
        val msg = if (match.matchedFace != null) {
            "识别完成：${match.matchedFace.name}（${String.format(Locale.US, "%.1f%%", match.similarity)}）$attrText"
        } else {
            "人脸库为空$attrText，请先录入人脸"
        }
        if (match.matchedFace != null) {
            viewModelScope.launch {
                recordHistorySafely(
                    RecognitionHistoryItem(
                        type = HistoryType.CAMERA_MATCH,
                        personId = match.matchedFace.personId,
                        personName = match.matchedFace.name,
                        similarity = match.similarity,
                        distance = match.distance,
                        threshold = threshold,
                        summary = "实时识别：${match.matchedFace.name}（${match.conclusion.label}）"
                    )
                )
            }
        }
        resetLivenessSession()
        _uiState.update {
            it.copy(
                isBusy = false,
                matchResult = match,
                livenessState = livenessVerifier.currentState,
                statusMessage = msg
            )
        }
    }

    private fun publishMatchError(msg: String) {
        resetLivenessSession()
        _uiState.update {
            it.copy(
                isBusy = false,
                matchResult = null,
                livenessState = livenessVerifier.currentState,
                statusMessage = "识别失败：$msg"
            )
        }
        _events.trySend(msg)
    }

    private suspend fun recordHistorySafely(item: RecognitionHistoryItem) {
        try {
            historyRepository.record(item)
        } catch (_: Exception) {
        }
    }

    private fun startOfTodayMs(): Long {
        val cal = Calendar.getInstance()
        cal.set(Calendar.HOUR_OF_DAY, 0)
        cal.set(Calendar.MINUTE, 0)
        cal.set(Calendar.SECOND, 0)
        cal.set(Calendar.MILLISECOND, 0)
        return cal.timeInMillis
    }

    private fun resetLivenessSession() {
        startLivenessEmbedding = null
        startEmbeddingBusy.set(false)
        livenessVerifier.reset()
    }

    private fun clearCapturedAngleSamples() {
        _uiState.value.capturedAngleSamples.values.forEach { sample ->
            if (!sample.alignedBitmap.isRecycled) {
                sample.alignedBitmap.recycle()
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        clearCapturedAngleSamples()
        _uiState.value.pendingQualityOverride?.alignedBitmap?.let {
            if (!it.isRecycled) it.recycle()
        }
    }
}
