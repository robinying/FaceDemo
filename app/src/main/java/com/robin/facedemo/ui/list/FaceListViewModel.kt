package com.robin.facedemo.ui.list

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.robin.facedemo.FaceDemoApplication
import com.robin.facedemo.domain.model.Face
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class PendingFaceImport(
    val alignedBitmap: Bitmap,
    val embedding: FloatArray,
    val warnings: List<String>
)

data class FaceLibraryUiState(
    val faces: List<Face> = emptyList(),
    val isLoading: Boolean = false,
    val isImporting: Boolean = false,
    val selectedIds: Set<String> = emptySet(),
    val pendingImport: PendingFaceImport? = null,
    val snackbarMessage: String? = null
) {
    val isSelectionMode: Boolean get() = selectedIds.isNotEmpty()
}

class FaceListViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as FaceDemoApplication
    private val repository = app.faceRepository
    private val faceEngine = app.faceEngine

    private val _uiState = MutableStateFlow(FaceLibraryUiState())
    val uiState: StateFlow<FaceLibraryUiState> = _uiState.asStateFlow()

    init {
        loadFaces()
    }

    fun loadFaces() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }
            try {
                val migrated = repository.ensureEmbeddingsMigrated(faceEngine)
                val faces = repository.getAllFaces()
                _uiState.update {
                    it.copy(
                        faces = faces,
                        isLoading = false,
                        selectedIds = it.selectedIds.intersect(faces.map { f -> f.id }.toSet()),
                        snackbarMessage = if (migrated > 0) "已为 $migrated 条旧样本自动补算特征向量" else it.snackbarMessage
                    )
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        snackbarMessage = "加载人脸库失败: ${e.message}"
                    )
                }
            }
        }
    }

    fun importFromUri(uri: Uri) {
        if (_uiState.value.isImporting) return
        viewModelScope.launch {
            _uiState.update { it.copy(isImporting = true) }
            try {
                val result = faceEngine.extractFromUri(uri, returnAlignedBitmap = true)
                val aligned = result.alignedBitmap
                if (aligned != null) {
                    _uiState.update {
                        it.copy(
                            isImporting = false,
                            pendingImport = PendingFaceImport(
                                alignedBitmap = aligned,
                                embedding = result.encoding,
                                warnings = result.warnings
                            )
                        )
                    }
                } else {
                    _uiState.update {
                        it.copy(isImporting = false, snackbarMessage = "未能提取人脸图像")
                    }
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isImporting = false,
                        snackbarMessage = e.message ?: "未检测到人脸或无法读取图片"
                    )
                }
            }
        }
    }

    fun confirmPendingImport(name: String) {
        val pending = _uiState.value.pendingImport ?: return
        val trimmed = name.trim()
        if (trimmed.isEmpty()) {
            _uiState.update { it.copy(snackbarMessage = "请输入姓名") }
            return
        }
        viewModelScope.launch {
            try {
                repository.addFace(pending.alignedBitmap, trimmed, pending.embedding)
                pending.alignedBitmap.recycle()
                _uiState.update { it.copy(pendingImport = null, snackbarMessage = "已保存：$trimmed") }
                loadFaces()
            } catch (e: Exception) {
                _uiState.update { it.copy(snackbarMessage = "保存失败: ${e.message}") }
            }
        }
    }

    fun dismissPendingImport() {
        _uiState.value.pendingImport?.alignedBitmap?.recycle()
        _uiState.update { it.copy(pendingImport = null) }
    }

    fun toggleSelection(faceId: String) {
        _uiState.update { state ->
            val next = if (faceId in state.selectedIds) {
                state.selectedIds - faceId
            } else {
                state.selectedIds + faceId
            }
            state.copy(selectedIds = next)
        }
    }

    fun clearSelection() {
        _uiState.update { it.copy(selectedIds = emptySet()) }
    }

    fun deleteSelected() {
        val state = _uiState.value
        val toDelete = state.faces.filter { it.id in state.selectedIds }
        if (toDelete.isEmpty()) return

        viewModelScope.launch {
            try {
                repository.deleteFaces(toDelete)
                _uiState.update {
                    it.copy(
                        selectedIds = emptySet(),
                        snackbarMessage = "已删除 ${toDelete.size} 条人脸数据"
                    )
                }
                loadFaces()
            } catch (e: Exception) {
                _uiState.update { it.copy(snackbarMessage = "删除失败: ${e.message}") }
            }
        }
    }

    fun consumeSnackbar() {
        _uiState.update { it.copy(snackbarMessage = null) }
    }
}
