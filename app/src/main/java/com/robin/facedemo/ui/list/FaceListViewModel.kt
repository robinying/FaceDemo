package com.robin.facedemo.ui.list

import android.graphics.Bitmap
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.robin.facedemo.data.local.AppSettingsStore
import com.robin.facedemo.domain.model.Face
import com.robin.facedemo.domain.repository.FaceRepository
import com.robin.facedemo.domain.service.DuplicateCheckResult
import com.robin.facedemo.domain.service.DuplicateInspection
import com.robin.facedemo.domain.service.DuplicateSampleChecker
import com.robin.facedemo.domain.service.EmbeddingIndexCache
import com.robin.facedemo.domain.service.Scoring
import com.robin.facedemo.engine.FaceEngine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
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
    val qualityScore: Float? = null,
    val initialInspection: DuplicateInspection = DuplicateInspection(DuplicateCheckResult.Clean)
)

data class BatchImportCandidate(
    val uriString: String,
    val alignedBitmap: Bitmap,
    val embedding: FloatArray,
    val qualityScore: Float?,
    val suggestedName: String?,
    val suggestedSimilarity: Float?,
    val isDuplicateOfExisting: Boolean
)

data class BatchImportState(
    val isScanning: Boolean = false,
    val scannedCount: Int = 0,
    val totalCount: Int = 0,
    val failedCount: Int = 0,
    val candidates: List<BatchImportCandidate> = emptyList(),
    val isSaving: Boolean = false
)

data class FaceLibraryUiState(
    val faces: List<Face> = emptyList(),
    val viewMode: LibraryViewMode = LibraryViewMode.BY_PERSON,
    val searchQuery: String = "",
    val isLoading: Boolean = false,
    val isImporting: Boolean = false,
    val selectedIds: Set<String> = emptySet(),
    val selectedPersonIds: Set<Long> = emptySet(),
    val pendingImport: PendingFaceImport? = null,
    val batchImport: BatchImportState? = null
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
    private val faceEngine: FaceEngine,
    private val settingsStore: AppSettingsStore,
    private val indexCache: EmbeddingIndexCache
) : ViewModel() {

    private val _uiState = MutableStateFlow(FaceLibraryUiState())
    val uiState: StateFlow<FaceLibraryUiState> = _uiState.asStateFlow()

    private val _events = Channel<String>(Channel.BUFFERED)
    val events: Flow<String> = _events.receiveAsFlow()

    private var batchImportJob: Job? = null

    init {
        viewModelScope.launch {
            repository.facesFlow.collect { faces ->
                indexCache.update(faces)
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
                val faces = repository.getAllFaces()
                indexCache.update(faces)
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

    fun importFromUris(uris: List<Uri>) {
        if (uris.isEmpty()) return
        if (uris.size == 1) {
            importFromUri(uris.first())
        } else {
            startBatchImport(uris)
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
                    val inspection = DuplicateSampleChecker.inspect(
                        probeEmbedding = result.encoding,
                        targetPersonName = null,
                        snapshot = indexCache.currentSnapshot,
                        config = settingsStore.current.toCompareConfig()
                    )
                    _uiState.update {
                        it.copy(
                            isImporting = false,
                            pendingImport = PendingFaceImport(
                                alignedBitmap = aligned,
                                embedding = result.encoding,
                                warnings = result.warnings,
                                qualityScore = result.quality?.sharpnessScore,
                                initialInspection = inspection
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

    fun inspectPendingImportForName(targetName: String): DuplicateInspection {
        val pending = _uiState.value.pendingImport ?: return DuplicateInspection(DuplicateCheckResult.Clean)
        return DuplicateSampleChecker.inspect(
            probeEmbedding = pending.embedding,
            targetPersonName = targetName,
            snapshot = indexCache.currentSnapshot,
            config = settingsStore.current.toCompareConfig()
        )
    }

    private fun startBatchImport(uris: List<Uri>) {
        dismissBatchImport()
        batchImportJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    batchImport = BatchImportState(
                        isScanning = true,
                        scannedCount = 0,
                        totalCount = uris.size
                    )
                )
            }
            val config = settingsStore.current.toCompareConfig()
            val snapshot = indexCache.currentSnapshot
            val candidates = mutableListOf<BatchImportCandidate>()
            var failed = 0

            try {
                for ((idx, uri) in uris.withIndex()) {
                    try {
                        val res = faceEngine.extractFromUri(uri, returnAlignedBitmap = true)
                        val aligned = res.alignedBitmap
                        if (aligned != null) {
                            val inspection = DuplicateSampleChecker.inspect(
                                probeEmbedding = res.encoding,
                                targetPersonName = null,
                                snapshot = snapshot,
                                config = config
                            )
                            val suggested = inspection.suggestedPersonName
                            val minSameDist = suggested?.let {
                                snapshot.findMinDistanceForPersonName(res.encoding, it)
                            }
                            candidates.add(
                                BatchImportCandidate(
                                    uriString = uri.toString(),
                                    alignedBitmap = aligned,
                                    embedding = res.encoding,
                                    qualityScore = res.quality?.sharpnessScore,
                                    suggestedName = suggested,
                                    suggestedSimilarity = inspection.suggestedSimilarity,
                                    isDuplicateOfExisting = minSameDist != null &&
                                        minSameDist < DuplicateSampleChecker.SAME_PERSON_DUPLICATE_DISTANCE
                                )
                            )
                        } else {
                            failed++
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        failed++
                    }
                    _uiState.update { state ->
                        state.copy(
                            batchImport = state.batchImport?.copy(
                                scannedCount = idx + 1,
                                failedCount = failed,
                                candidates = candidates.toList()
                            )
                        )
                    }
                }

                _uiState.update { state ->
                    state.copy(
                        batchImport = state.batchImport?.copy(isScanning = false)
                    )
                }
            } catch (_: CancellationException) {
                recycleBatchCandidates(candidates)
            }
        }
    }

    fun confirmBatchImport(
        fallbackName: String,
        useAutoSuggestedNames: Boolean,
        skipDuplicates: Boolean
    ) {
        val batch = _uiState.value.batchImport ?: return
        if (batch.isScanning || batch.isSaving) return
        val trimmedFallback = fallbackName.trim()
        val hasAnyTarget = batch.candidates.any { cand ->
            val resolved = if (useAutoSuggestedNames && !cand.suggestedName.isNullOrBlank()) {
                cand.suggestedName
            } else {
                trimmedFallback
            }
            resolved.isNotBlank()
        }
        if (!hasAnyTarget) {
            _events.trySend("请输入默认人员姓名")
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(batchImport = batch.copy(isSaving = true)) }
            try {
                val snapshot = indexCache.currentSnapshot
                val sessionEmbeddingsByName = HashMap<String, MutableList<FloatArray>>()
                var saved = 0
                var skipped = 0

                for (cand in batch.candidates) {
                    val targetName = if (useAutoSuggestedNames && !cand.suggestedName.isNullOrBlank()) {
                        cand.suggestedName
                    } else {
                        trimmedFallback
                    }
                    if (targetName.isBlank()) {
                        skipped++
                        continue
                    }

                    if (skipDuplicates) {
                        val existingDist = snapshot.findMinDistanceForPersonName(cand.embedding, targetName)
                        val sessionDup = sessionEmbeddingsByName[targetName.lowercase()]?.any { prev ->
                            prev.size == cand.embedding.size &&
                                Scoring.cosineDistance(prev, cand.embedding) < DuplicateSampleChecker.SAME_PERSON_DUPLICATE_DISTANCE
                        } == true
                        if ((existingDist != null && existingDist < DuplicateSampleChecker.SAME_PERSON_DUPLICATE_DISTANCE) ||
                            sessionDup
                        ) {
                            skipped++
                            continue
                        }
                    }

                    if (!cand.alignedBitmap.isRecycled) {
                        repository.addFace(
                            bitmap = cand.alignedBitmap,
                            name = targetName,
                            embedding = cand.embedding,
                            qualityScore = cand.qualityScore
                        )
                        sessionEmbeddingsByName.getOrPut(targetName.lowercase()) { mutableListOf() }.add(cand.embedding)
                        saved++
                    }
                }

                recycleBatchCandidates(batch.candidates)
                _uiState.update { it.copy(batchImport = null) }
                val skipSuffix = if (skipped > 0) "，跳过重复/未命名 $skipped 张" else ""
                _events.trySend("批量导入完成：成功入库 $saved 张$skipSuffix")
            } catch (e: Exception) {
                _uiState.update { it.copy(batchImport = batch.copy(isSaving = false)) }
                _events.trySend("批量导入失败: ${e.message}")
            }
        }
    }

    fun dismissBatchImport() {
        batchImportJob?.cancel()
        batchImportJob = null
        _uiState.value.batchImport?.candidates?.let { recycleBatchCandidates(it) }
        _uiState.update { it.copy(batchImport = null) }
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

    private fun recycleBatchCandidates(candidates: List<BatchImportCandidate>) {
        candidates.forEach { cand ->
            if (!cand.alignedBitmap.isRecycled) cand.alignedBitmap.recycle()
        }
    }

    override fun onCleared() {
        super.onCleared()
        batchImportJob?.cancel()
        _uiState.value.pendingImport?.alignedBitmap?.let { if (!it.isRecycled) it.recycle() }
        _uiState.value.batchImport?.candidates?.let { recycleBatchCandidates(it) }
    }
}
