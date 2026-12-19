package com.robin.facedemo.ui.list

import android.graphics.Bitmap
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.robin.facedemo.domain.model.Face
import com.robin.facedemo.domain.repository.FaceRepository
import com.robin.facedemo.engine.FaceEngine
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class PendingFaceImport(
    val alignedBitmap: Bitmap,
    val embedding: FloatArray,
    val warnings: List<String>
)

data class FaceLibraryUiState(
    val faces: List<Face> = emptyList(),
    val searchQuery: String = "",
    val isLoading: Boolean = false,
    val isImporting: Boolean = false,
    val selectedIds: Set<String> = emptySet(),
    val pendingImport: PendingFaceImport? = null
) {
    val isSelectionMode: Boolean get() = selectedIds.isNotEmpty()
    val filteredFaces: List<Face>
        get() {
            val q = searchQuery.trim()
            return if (q.isEmpty()) faces
            else faces.filter { it.name.contains(q, ignoreCase = true) }
        }
    val distinctPersonCount: Int
        get() = faces.map { it.personId }.toSet().size
}

class FaceListViewModel(
    private val repository: FaceRepository,
    private val faceEngine: FaceEngine
) : ViewModel() {

    private val _uiState = MutableStateFlow(FaceLibraryUiState())
    val uiState: StateFlow<FaceLibraryUiState> = _uiState.asStateFlow()

    private val _events = Channel<String>(Channel.BUFFERED)
    val events: Flow<String> = _events.receiveAsFlow()

    init {
        viewModelScope.launch {
            repository.facesFlow.collect { faces ->
                val validIds = faces.map { it.id }.toSet()
                _uiState.update { state ->
                    state.copy(
                        faces = faces,
                        isLoading = false,
                        selectedIds = state.selectedIds.intersect(validIds)
                    )
                }
            }
        }
        loadFaces()
    }

    fun loadFaces() {
        viewModelScope.launch {
            if (_uiState.value.faces.isEmpty()) {
                _uiState.update { it.copy(isLoading = true) }
            }
            try {
                val migrated = repository.ensureEmbeddingsMigrated(faceEngine)
                if (migrated > 0) {
                    _events.trySend("已为 $migrated 条旧样本自动补算特征向量")
                }
                repository.getAllFaces()
            } catch (e: Exception) {
                _uiState.update { it.copy(isLoading = false) }
                _events.trySend("加载人脸库失败: ${e.message}")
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
                    _uiState.update { it.copy(isImporting = false) }
                    _events.trySend("未能提取人脸图像")
                }
            } catch (e: Exception) {
                _uiState.update { it.copy(isImporting = false) }
                _events.trySend(e.message ?: "未检测到人脸或无法读取图片")
            }
        }
    }

    fun confirmPendingImport(name: String) {
        val pending = _uiState.value.pendingImport ?: return
        val trimmed = name.trim()
        if (trimmed.isEmpty()) {
            _events.trySend("请输入姓名")
            return
        }
        viewModelScope.launch {
            try {
                repository.addFace(pending.alignedBitmap, trimmed, pending.embedding)
                pending.alignedBitmap.recycle()
                _uiState.update { it.copy(pendingImport = null) }
                _events.trySend("已保存：$trimmed")
            } catch (e: Exception) {
                _events.trySend("保存失败: ${e.message}")
            }
        }
    }

    fun dismissPendingImport() {
        _uiState.value.pendingImport?.alignedBitmap?.recycle()
        _uiState.update { it.copy(pendingImport = null) }
    }

    fun updateSearchQuery(query: String) {
        _uiState.update { it.copy(searchQuery = query) }
    }

    fun renamePerson(personId: Long, newName: String) {
        val trimmed = newName.trim()
        if (trimmed.isEmpty()) {
            _events.trySend("姓名不能为空")
            return
        }
        viewModelScope.launch {
            try {
                repository.renamePerson(personId, trimmed)
                _events.trySend("已更名为：$trimmed")
            } catch (e: Exception) {
                _events.trySend("重命名失败: ${e.message}")
            }
        }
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
                _uiState.update { it.copy(selectedIds = emptySet()) }
                _events.trySend("已删除 ${toDelete.size} 条人脸数据")
            } catch (e: Exception) {
                _events.trySend("删除失败: ${e.message}")
            }
        }
    }
}
