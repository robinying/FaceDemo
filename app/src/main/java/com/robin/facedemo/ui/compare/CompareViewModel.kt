package com.robin.facedemo.ui.compare

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.robin.facedemo.data.local.AppSettingsStore
import com.robin.facedemo.di.UriDisplayNameResolver
import com.robin.facedemo.domain.model.BatchCompareResult
import com.robin.facedemo.domain.model.CompareResult
import com.robin.facedemo.domain.model.Conclusion
import com.robin.facedemo.domain.model.GroupFaceItem
import com.robin.facedemo.domain.model.GroupPhotoResult
import com.robin.facedemo.domain.repository.FaceRepository
import com.robin.facedemo.domain.service.FaceCompareService
import com.robin.facedemo.domain.service.Scoring
import com.robin.facedemo.engine.GroupPhotoExporter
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

enum class CompareMode { PAIR, BATCH, GROUP }

data class CompareUiState(
    val mode: CompareMode = CompareMode.PAIR,
    // 1v1
    val sourceUri: Uri? = null,
    val targetUri: Uri? = null,
    val isComparingPair: Boolean = false,
    val pairResult: CompareResult? = null,
    val pairError: String? = null,
    // 1vN
    val batchSourceUri: Uri? = null,
    val batchTargetUris: List<Uri> = emptyList(),
    val isComparingBatch: Boolean = false,
    val batchCompleted: Int = 0,
    val batchTotal: Int = 0,
    val batchResult: BatchCompareResult? = null,
    val batchError: String? = null,
    // Group Photo
    val groupPhotoUri: Uri? = null,
    val isAnalyzingGroup: Boolean = false,
    val isSavingGroupPhoto: Boolean = false,
    val groupResult: GroupPhotoResult? = null,
    val groupError: String? = null
)

class CompareViewModel(
    private val appContext: Context,
    private val compareService: FaceCompareService,
    private val faceRepository: FaceRepository,
    private val settingsStore: AppSettingsStore,
    private val displayNameResolver: UriDisplayNameResolver
) : ViewModel() {

    private val _uiState = MutableStateFlow(CompareUiState())
    val uiState: StateFlow<CompareUiState> = _uiState.asStateFlow()

    private val _events = Channel<String>(Channel.BUFFERED)
    val events: Flow<String> = _events.receiveAsFlow()

    private var batchJob: Job? = null

    fun setMode(mode: CompareMode) {
        _uiState.update { it.copy(mode = mode) }
    }

    fun setSourceUri(uri: Uri?) {
        _uiState.update { it.copy(sourceUri = uri, pairResult = null, pairError = null) }
    }

    fun setTargetUri(uri: Uri?) {
        _uiState.update { it.copy(targetUri = uri, pairResult = null, pairError = null) }
    }

    fun comparePair() {
        val state = _uiState.value
        val src = state.sourceUri ?: return
        val dst = state.targetUri ?: return
        if (state.isComparingPair) return

        viewModelScope.launch {
            _uiState.update { it.copy(isComparingPair = true, pairError = null, pairResult = null) }
            try {
                val config = settingsStore.current.toCompareConfig()
                val result = compareService.comparePair(src, dst, config = config)
                _uiState.update { it.copy(isComparingPair = false, pairResult = result) }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isComparingPair = false,
                        pairError = e.message ?: "比对失败，请重试"
                    )
                }
            }
        }
    }

    fun setBatchSourceUri(uri: Uri?) {
        _uiState.update {
            it.copy(batchSourceUri = uri, batchResult = null, batchError = null)
        }
    }

    fun setBatchTargetUris(uris: List<Uri>) {
        _uiState.update {
            it.copy(batchTargetUris = uris, batchResult = null, batchError = null)
        }
    }

    fun compareBatch() {
        val state = _uiState.value
        val src = state.batchSourceUri ?: return
        val targets = state.batchTargetUris
        if (targets.isEmpty() || state.isComparingBatch) return

        batchJob?.cancel()
        batchJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isComparingBatch = true,
                    batchCompleted = 0,
                    batchTotal = targets.size,
                    batchResult = null,
                    batchError = null
                )
            }
            try {
                val config = settingsStore.current.toCompareConfig()
                val namedTargets = targets.mapIndexed { idx, uri ->
                    uri to (displayNameResolver.resolve(uri) ?: "照片 ${idx + 1}")
                }
                val result = compareService.compareBatch(
                    sourceUri = src,
                    targets = namedTargets,
                    config = config,
                    onItemDone = { completed, total ->
                        _uiState.update {
                            it.copy(batchCompleted = completed, batchTotal = total)
                        }
                    }
                )
                _uiState.update {
                    it.copy(isComparingBatch = false, batchResult = result)
                }
            } catch (_: CancellationException) {
                _uiState.update {
                    it.copy(isComparingBatch = false, batchError = "已取消批量比对")
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isComparingBatch = false,
                        batchError = e.message ?: "批量比对失败"
                    )
                }
            }
        }
    }

    fun cancelBatch() {
        batchJob?.cancel()
    }

    fun setGroupPhotoUri(uri: Uri?) {
        recycleGroupBitmaps(_uiState.value.groupResult)
        _uiState.update {
            it.copy(groupPhotoUri = uri, groupResult = null, groupError = null)
        }
    }

    fun analyzeGroupPhoto() {
        val uri = _uiState.value.groupPhotoUri ?: return
        if (_uiState.value.isAnalyzingGroup) return

        viewModelScope.launch {
            recycleGroupBitmaps(_uiState.value.groupResult)
            _uiState.update { it.copy(isAnalyzingGroup = true, groupResult = null, groupError = null) }
            try {
                val config = settingsStore.current.toCompareConfig()
                val enrolled = faceRepository.getAllFaces()
                val result = compareService.analyzeGroupPhoto(uri, enrolled, config)
                _uiState.update { it.copy(isAnalyzingGroup = false, groupResult = result) }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isAnalyzingGroup = false,
                        groupError = e.message ?: "合照识别失败"
                    )
                }
            }
        }
    }

    /**
     * 将合照中检测到的未知人脸一键录入 Room 人脸库，并立即在当前合照结果中刷新标注。
     */
    fun quickEnrollGroupFace(item: GroupFaceItem, personName: String) {
        val trimmed = personName.trim()
        val aligned = item.alignedBitmap
        val emb = item.encoding
        if (trimmed.isEmpty() || aligned == null || aligned.isRecycled || emb == null) {
            _events.trySend("无法入库：缺少人脸特征数据")
            return
        }

        viewModelScope.launch {
            try {
                val savedFace = faceRepository.addFace(aligned, trimmed, emb)
                val current = _uiState.value.groupResult
                if (current != null) {
                    val config = settingsStore.current.toCompareConfig()
                    val updatedFaces = current.faces.map { faceItem ->
                        val itemEmb = faceItem.encoding
                        if (faceItem.index == item.index) {
                            faceItem.copy(
                                matchedFace = savedFace,
                                distance = 0f,
                                similarity = 100f,
                                conclusion = Conclusion.HIGH_MATCH
                            )
                        } else if (faceItem.matchedFace == null && itemEmb != null && itemEmb.size == emb.size) {
                            val dist = Scoring.cosineDistance(itemEmb, emb)
                            val sim = Scoring.calculateSimilarity(dist, config.threshold, config.steepness)
                            val concl = Scoring.classifyConclusion(sim, config)
                            if (concl != Conclusion.DIFFERENT) {
                                faceItem.copy(
                                    matchedFace = savedFace,
                                    distance = dist,
                                    similarity = sim,
                                    conclusion = concl
                                )
                            } else faceItem
                        } else {
                            faceItem
                        }
                    }
                    _uiState.update {
                        it.copy(
                            groupResult = current.copy(
                                faces = updatedFaces,
                                warnings = emptyList()
                            )
                        )
                    }
                }
                _events.trySend("已将「$trimmed」录入人脸库")
            } catch (e: Exception) {
                _events.trySend("入库失败: ${e.message}")
            }
        }
    }

    fun saveAnnotatedGroupPhoto() {
        val uri = _uiState.value.groupPhotoUri ?: return
        val result = _uiState.value.groupResult ?: return
        if (_uiState.value.isSavingGroupPhoto) return

        viewModelScope.launch {
            _uiState.update { it.copy(isSavingGroupPhoto = true) }
            try {
                GroupPhotoExporter.saveAnnotatedToGallery(appContext, uri, result)
                _uiState.update { it.copy(isSavingGroupPhoto = false) }
                _events.trySend("已保存标注合照到相册（Pictures/FaceDemo）")
            } catch (e: Exception) {
                _uiState.update { it.copy(isSavingGroupPhoto = false) }
                _events.trySend("保存失败: ${e.message}")
            }
        }
    }

    private fun recycleGroupBitmaps(result: GroupPhotoResult?) {
        result?.faces?.forEach { item ->
            item.alignedBitmap?.let { if (!it.isRecycled) it.recycle() }
        }
    }

    override fun onCleared() {
        super.onCleared()
        recycleGroupBitmaps(_uiState.value.groupResult)
    }
}
