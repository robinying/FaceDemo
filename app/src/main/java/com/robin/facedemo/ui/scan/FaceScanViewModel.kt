package com.robin.facedemo.ui.scan

import android.app.Application
import android.graphics.Bitmap
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.robin.facedemo.FaceDemoApplication
import com.robin.facedemo.domain.model.FaceMatchResult
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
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
    val enrolledCount: Int = 0,
    val matchResult: FaceMatchResult? = null,
    val snackbarMessage: String? = null
)

class FaceScanViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as FaceDemoApplication
    private val repository = app.faceRepository
    private val faceEngine = app.faceEngine
    private val compareService = app.faceCompareService

    private val _uiState = MutableStateFlow(FaceScanUiState())
    val uiState: StateFlow<FaceScanUiState> = _uiState.asStateFlow()

    init {
        refreshLibraryStats()
    }

    fun setFilter(filter: CameraFilterType) {
        _uiState.update { it.copy(selectedFilter = filter) }
    }

    fun setStatus(msg: String) {
        _uiState.update { it.copy(statusMessage = msg) }
    }

    fun consumeSnackbar() {
        _uiState.update { it.copy(snackbarMessage = null) }
    }

    fun refreshLibraryStats() {
        viewModelScope.launch {
            try {
                repository.ensureEmbeddingsMigrated(faceEngine)
                val faces = repository.getAllFaces()
                _uiState.update { it.copy(enrolledCount = faces.size) }
            } catch (_: Exception) {
            }
        }
    }

    /**
     * 录入当前帧（由 ML Kit 重新检测 5 点关键点 + ArcFace 112x112 对齐 + 提取 512 维向量并落盘）。
     * 录入完成后立即可被识别，无需任何训练步骤。
     */
    fun enrollFromFrame(frameBitmap: Bitmap, personName: String) {
        val name = personName.trim()
        if (name.isEmpty()) {
            frameBitmap.recycle()
            _uiState.update { it.copy(snackbarMessage = "请输入姓名后再录入") }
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
                        statusMessage = "已录入「$name」，现可直接识别（人脸库 $total 条）",
                        snackbarMessage = "录入成功：$name"
                    )
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isBusy = false,
                        statusMessage = "录入失败：${e.message ?: "未检测到清晰人脸"}",
                        snackbarMessage = e.message ?: "录入失败"
                    )
                }
            } finally {
                if (!frameBitmap.isRecycled) frameBitmap.recycle()
            }
        }
    }

    /**
     * 实时帧免训练 1:N 向量检索。
     */
    fun recognizeFromFrame(frameBitmap: Bitmap) {
        if (_uiState.value.isBusy) {
            frameBitmap.recycle()
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, statusMessage = "正在端侧推理比对…") }
            try {
                repository.ensureEmbeddingsMigrated(faceEngine)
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
                        enrolledCount = faces.size,
                        matchResult = match,
                        statusMessage = msg
                    )
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isBusy = false,
                        matchResult = null,
                        statusMessage = "识别失败：${e.message ?: "未检测到清晰人脸"}",
                        snackbarMessage = e.message ?: "识别失败"
                    )
                }
            } finally {
                if (!frameBitmap.isRecycled) frameBitmap.recycle()
            }
        }
    }
}
