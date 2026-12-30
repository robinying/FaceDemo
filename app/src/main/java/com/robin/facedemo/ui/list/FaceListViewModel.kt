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

enum class LibraryViewMode(val label: String) {
    BY_PERSON("按人分组"),
    ALL_SAMPLES("全部样本")
}

data class PersonSummary(
    val personId: Long,
    val name: String,
    val coverFace: Face,
    val samples: List<Face>,
    val latestCreatedAt: Long
) {
    val sampleCount: Int get() = samples.size
}

data class PendingFaceImport(
    val alignedBitmap: Bitmap,
    val embedding: FloatArray,
    val warnings: List<String>,
    val qualityScore: Float? = null
)

data class FaceLibraryUiState(
    val faces: List<Face> = emptyList(),
    val viewMode: LibraryViewMode = LibraryViewMode.BY_PERSON,
    val searchQuery: String = "",
    val isLoading: Boolean = false,
    val isImporting: Boolean = false,
    val selectedIds: Set<String> = emptySet(),
    val selectedPersonIds: Set<Long> = emptySet(),
    val pendingImport: PendingFaceImport? = null
) {
    val isSelectionMode: Boolean
        get() = selectedIds.isNotEmpty() || selectedPersonIds.isNotEmpty()

    val selectionCount: Int
        get() = if (viewMode == LibraryViewMode.BY_PERSON) selectedPersonIds.size else selectedIds.size

    val filteredFaces: List<Face>
        get() {
            val q = searchQuery.trim()
            return if (q.isEmpty()) faces
            else faces.filter { it.name.contains(q, ignoreCase = true) }
        }

    val personSummaries: List<PersonSummary>
        get() = faces
            .groupBy { it.personId }
            .map { (personId, samples) ->
                val sorted = samples.sortedWith(
                    compareByDescending<Face> { it.isCover }
                        .thenByDescending { it.createdAt }
                        .thenByDescending { it.sampleId }
                )
                val cover = sorted.first()
                PersonSummary(
                    personId = personId,
                    name = cover.name,
                    coverFace = cover,
                    samples = sorted,
                    latestCreatedAt = samples.maxOfOrNull { it.createdAt } ?: 0L
                )
            }
            .sortedBy { it.name.lowercase() }

    val filteredPersons: List<PersonSummary>
        get() {
            val q = searchQuery.trim()
            return if (q.isEmpty()) personSummaries
            else personSummaries.filter { it.name.contains(q, ignoreCase = true) }
        }

    val distinctPersonCount: Int
        get() = faces.map { it.personId }.toSet().size

    fun personById(personId: Long): PersonSummary? =
        personSummaries.firstOrNull { it.personId == personId }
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
                val validPersonIds = faces.map { it.personId }.toSet()
                _uiState.update { state ->
                    state.copy(
                        faces = faces,
                        isLoading = false,
                        selectedIds = state.selectedIds.intersect(validIds),
                        selectedPersonIds = state.selectedPersonIds.intersect(validPersonIds)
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

    fun setViewMode(mode: LibraryViewMode) {
        _uiState.update {
            it.copy(
                viewMode = mode,
                selectedIds = emptySet(),
                selectedPersonIds = emptySet()
            )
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
                                warnings = result.warnings,
                                qualityScore = result.quality?.sharpnessScore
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

    fun importSampleForPerson(uri: Uri, personName: String) {
        if (_uiState.value.isImporting) return
        viewModelScope.launch {
            _uiState.update { it.copy(isImporting = true) }
            try {
                val result = faceEngine.extractFromUri(uri, returnAlignedBitmap = true)
                val aligned = result.alignedBitmap
                if (aligned != null) {
                    repository.addFace(
                        bitmap = aligned,
                        name = personName,
                        embedding = result.encoding,
                        qualityScore = result.quality?.sharpnessScore
                    )
                    aligned.recycle()
                    _uiState.update { it.copy(isImporting = false) }
                    _events.trySend("已为「$personName」追加 1 条样本")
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
                repository.addFace(
                    bitmap = pending.alignedBitmap,
                    name = trimmed,
                    embedding = pending.embedding,
                    qualityScore = pending.qualityScore
                )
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

    fun setPersonCoverSample(personId: Long, sampleId: Long) {
        viewModelScope.launch {
            try {
                repository.setPersonCoverSample(personId, sampleId)
                _events.trySend("已更新封面头像")
            } catch (e: Exception) {
                _events.trySend("设置封面失败: ${e.message}")
            }
        }
    }

    fun deleteSingleSample(face: Face) {
        viewModelScope.launch {
            try {
                repository.deleteFaces(listOf(face))
                _events.trySend("已删除 1 条样本")
            } catch (e: Exception) {
                _events.trySend("删除失败: ${e.message}")
            }
        }
    }

    fun deletePerson(personId: Long) {
        viewModelScope.launch {
            try {
                repository.deletePerson(personId)
                _events.trySend("已删除该人员及全部样本")
            } catch (e: Exception) {
                _events.trySend("删除人员失败: ${e.message}")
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

    fun togglePersonSelection(personId: Long) {
        _uiState.update { state ->
            val next = if (personId in state.selectedPersonIds) {
                state.selectedPersonIds - personId
            } else {
                state.selectedPersonIds + personId
            }
            state.copy(selectedPersonIds = next)
        }
    }

    fun clearSelection() {
        _uiState.update { it.copy(selectedIds = emptySet(), selectedPersonIds = emptySet()) }
    }

    fun deleteSelected() {
        val state = _uiState.value
        if (state.viewMode == LibraryViewMode.BY_PERSON && state.selectedPersonIds.isNotEmpty()) {
            val personIds = state.selectedPersonIds.toList()
            viewModelScope.launch {
                try {
                    personIds.forEach { repository.deletePerson(it) }
                    _uiState.update { it.copy(selectedPersonIds = emptySet()) }
                    _events.trySend("已删除 ${personIds.size} 位人员及其全部样本")
                } catch (e: Exception) {
                    _events.trySend("删除失败: ${e.message}")
                }
            }
            return
        }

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
