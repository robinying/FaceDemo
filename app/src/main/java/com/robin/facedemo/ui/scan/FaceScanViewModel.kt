package com.robin.facedemo.ui.scan

import android.graphics.Bitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.robin.facedemo.domain.model.FaceMatchResult
import com.robin.facedemo.domain.repository.FaceRepository
import com.robin.facedemo.domain.service.FaceCompareService
import com.robin.facedemo.engine.FaceEngine
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class CameraFilterType(val label: String) {
    NONE("原图"),
    CARTOON("卡通"),
    SKETCH("素描"),
    OIL("油画"),
    SEPIA("复古")
}

data class FaceScanUiState(
    val statusMessage: String = "准备就绪，正对镜头即可录入或识别",
    val isBusy: Boolean = false,
    val selectedFilter: CameraFilterType = CameraFilterType.NONE,
    val useFrontCamera: Boolean = true,
    val enrolledCount: Int = 0,
    val matchResult: FaceMatchResult? = null
)

class FaceScanViewModel(
    private val repository: FaceRepository,
    private val faceEngine: FaceEngine,
    private val compareService: FaceCompareService
) : ViewModel() {

    private val _uiState = MutableStateFlow(FaceScanUiState())
    val uiState: StateFlow<FaceScanUiState> = _uiState.asStateFlow()

    private val _events = Channel<String>(Channel.BUFFERED)
    val events: Flow<String> = _events.receiveAsFlow()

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

    fun setStatus(msg: String) {
        _uiState.update { it.copy(statusMessage = msg) }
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
            _uiState.update { it.copy(isBusy = true, statusMessage = "正在提取人脸特征…", matchResult = null) }
            try {
                val extracted = faceEngine.extractFromBitmap(frameBitmap, returnAlignedBitmap = true)
                val aligned = extracted.alignedBitmap
                if (aligned != null) {
                    repository.addFace(aligned, name, extracted.encoding)
                    aligned.recycle()
                }
                val total = repository.getAllFaces().size
                _uiState.update {
                    it.copy(
                        isBusy = false,
                        enrolledCount = total,
                        statusMessage = "已录入「$name」，现可直接识别（人脸库 $total 条）"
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

    fun recognizeFromFrame(frameBitmap: Bitmap) {
        if (_uiState.value.isBusy) {
            frameBitmap.recycle()
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, statusMessage = "正在端侧推理比对…") }
            try {
                val faces = repository.getAllFaces()
                val match = compareService.matchAgainstLibrary(frameBitmap, faces)
                val msg = if (match.matchedFace != null) {
                    "识别完成：${match.matchedFace.name}（${String.format("%.1f%%", match.similarity)}）"
                } else {
                    "人脸库为空，请先录入人脸"
                }
                _uiState.update {
                    it.copy(
                        isBusy = false,
                        matchResult = match,
                        statusMessage = msg
                    )
                }
            } catch (e: Exception) {
                val msg = e.message ?: "未检测到清晰人脸"
                _uiState.update {
                    it.copy(isBusy = false, matchResult = null, statusMessage = "识别失败：$msg")
                }
                _events.trySend(msg)
            } finally {
                if (!frameBitmap.isRecycled) frameBitmap.recycle()
            }
        }
    }
}
