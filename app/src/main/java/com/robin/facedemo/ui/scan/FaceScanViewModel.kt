package com.robin.facedemo.ui.scan

import android.graphics.Bitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.robin.facedemo.data.local.AppSettingsStore
import com.robin.facedemo.domain.model.FaceAttributes
import com.robin.facedemo.domain.model.FaceMatchResult
import com.robin.facedemo.domain.model.FaceQualityReport
import com.robin.facedemo.domain.model.NormalizedRect
import com.robin.facedemo.domain.repository.FaceRepository
import com.robin.facedemo.domain.service.FaceCompareService
import com.robin.facedemo.domain.service.LivenessState
import com.robin.facedemo.domain.service.LivenessVerifier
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
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs

enum class CameraFilterType(val label: String) {
    NONE("原图"),
    CARTOON("卡通"),
    SKETCH("素描"),
    OIL("油画"),
    SEPIA("复古")
}

data class PendingQualityOverride(
    val personName: String,
    val alignedBitmap: Bitmap,
    val encoding: FloatArray,
    val quality: FaceQualityReport,
    val attributes: FaceAttributes?
)

data class TrackedFaceOverlay(
    val box: NormalizedRect,
    val frameWidth: Int,
    val frameHeight: Int,
    val isGoodPose: Boolean,
    val hint: String? = null
)

data class FaceScanUiState(
    val statusMessage: String = "准备就绪，正对镜头即可录入或识别",
    val isBusy: Boolean = false,
    val selectedFilter: CameraFilterType = CameraFilterType.NONE,
    val useFrontCamera: Boolean = true,
    val livenessEnabled: Boolean = false,
    val livenessState: LivenessState = LivenessState(),
    val trackedFace: TrackedFaceOverlay? = null,
    val enrolledCount: Int = 0,
    val matchResult: FaceMatchResult? = null,
    val pendingQualityOverride: PendingQualityOverride? = null
)

class FaceScanViewModel(
    private val repository: FaceRepository,
    private val faceEngine: FaceEngine,
    private val compareService: FaceCompareService,
    private val settingsStore: AppSettingsStore
) : ViewModel() {

    private val _uiState = MutableStateFlow(FaceScanUiState())
    val uiState: StateFlow<FaceScanUiState> = _uiState.asStateFlow()

    private val _events = Channel<String>(Channel.BUFFERED)
    val events: Flow<String> = _events.receiveAsFlow()

    private val livenessVerifier = LivenessVerifier()
    private val livenessFrameBusy = AtomicBoolean(false)

    init {
        viewModelScope.launch {
            repository.facesFlow.collect { faces ->
                _uiState.update { it.copy(enrolledCount = faces.size) }
            }
        }
        viewModelScope.launch {
            try {
                repository.getAllFaces()
            } catch (_: Exception) {
            }
        }
    }

    fun setFilter(filter: CameraFilterType) {
        _uiState.update { it.copy(selectedFilter = filter) }
    }

    fun toggleCameraLens() {
        _uiState.update { it.copy(useFrontCamera = !it.useFrontCamera) }
    }

    fun toggleLivenessEnabled() {
        val next = !_uiState.value.livenessEnabled
        val resetState = livenessVerifier.reset()
        _uiState.update {
            it.copy(
                livenessEnabled = next,
                livenessState = resetState,
                statusMessage = if (next) "已开启活体防伪，点击识别将进行动作校验" else "已关闭活体校验"
            )
        }
    }

    fun cancelLiveness() {
        val resetState = livenessVerifier.reset()
        _uiState.update {
            it.copy(livenessState = resetState, statusMessage = "已取消活体检测")
        }
    }

    fun setStatus(msg: String) {
        _uiState.update { it.copy(statusMessage = msg) }
    }

    fun startLivenessForRecognition() {
        if (_uiState.value.isBusy) return
        val started = livenessVerifier.start()
        _uiState.update {
            it.copy(
                livenessState = started,
                matchResult = null,
                statusMessage = started.hint
            )
        }
    }

    /**
     * 相机分析线程周期性回调（~4.5fps）：
     * 1. 始终更新实时人脸追踪框与姿态引导；
     * 2. 当处于活体检测中时，推进活体状态机，通过后自动触发 1:N 识别。
     */
    fun onLiveTrackingFrame(frameSnapshot: Bitmap) {
        if (_uiState.value.isBusy) {
            frameSnapshot.recycle()
            return
        }
        if (!livenessFrameBusy.compareAndSet(false, true)) {
            frameSnapshot.recycle()
            return
        }

        viewModelScope.launch {
            var passed = false
            try {
                val obs = faceEngine.observeLiveFrame(frameSnapshot)
                val tracked = if (obs.facePresent && obs.boundingBox != null && obs.frameWidth > 0) {
                    val goodPose = abs(obs.pose.yaw) <= FaceQualityEvaluator.MAX_YAW_DEG &&
                        abs(obs.pose.pitch) <= FaceQualityEvaluator.MAX_PITCH_DEG &&
                        abs(obs.pose.roll) <= FaceQualityEvaluator.MAX_ROLL_DEG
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

                if (_uiState.value.livenessState.isActive) {
                    val next = livenessVerifier.onObservation(obs)
                    _uiState.update {
                        it.copy(
                            trackedFace = tracked,
                            livenessState = next,
                            statusMessage = next.hint
                        )
                    }
                    passed = next.isPassed
                } else {
                    _uiState.update { it.copy(trackedFace = tracked) }
                }
            } catch (_: Exception) {
            } finally {
                livenessFrameBusy.set(false)
                if (passed) {
                    recognizeFromFrame(frameSnapshot)
                } else if (!frameSnapshot.isRecycled) {
                    frameSnapshot.recycle()
                }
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
                    // 质量未通过：弹出质量提示对话框，允许重拍或强制保存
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
                    repository.addFace(aligned, name, extracted.encoding)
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
                repository.addFace(pending.alignedBitmap, pending.personName, pending.encoding)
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
                val faces = repository.getAllFaces()
                val match = compareService.matchAgainstLibrary(
                    frameBitmap = frameBitmap,
                    enrolledFaces = faces,
                    config = settingsStore.current.toCompareConfig()
                )
                val attrText = match.attributes?.let { " · ${it.displayText}" }.orEmpty()
                val msg = if (match.matchedFace != null) {
                    "识别完成：${match.matchedFace.name}（${String.format("%.1f%%", match.similarity)}）$attrText"
                } else {
                    "人脸库为空$attrText，请先录入人脸"
                }
                _uiState.update {
                    it.copy(
                        isBusy = false,
                        matchResult = match,
                        livenessState = livenessVerifier.reset(),
                        statusMessage = msg
                    )
                }
            } catch (e: Exception) {
                val msg = e.message ?: "未检测到清晰人脸"
                _uiState.update {
                    it.copy(
                        isBusy = false,
                        matchResult = null,
                        livenessState = livenessVerifier.reset(),
                        statusMessage = "识别失败：$msg"
                    )
                }
                _events.trySend(msg)
            } finally {
                if (!frameBitmap.isRecycled) frameBitmap.recycle()
            }
        }
    }
}
