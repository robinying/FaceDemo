package com.robin.facedemo.ui.compare

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.robin.facedemo.di.UriDisplayNameResolver
import com.robin.facedemo.domain.model.BatchCompareResult
import com.robin.facedemo.domain.model.CompareResult
import com.robin.facedemo.domain.model.GroupPhotoResult
import com.robin.facedemo.domain.repository.FaceRepository
import com.robin.facedemo.domain.service.FaceCompareService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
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
    val groupResult: GroupPhotoResult? = null,
    val groupError: String? = null
)

class CompareViewModel(
    private val compareService: FaceCompareService,
    private val faceRepository: FaceRepository,
    private val displayNameResolver: UriDisplayNameResolver
) : ViewModel() {

    private val _uiState = MutableStateFlow(CompareUiState())
    val uiState: StateFlow<CompareUiState> = _uiState.asStateFlow()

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
                val result = compareService.comparePair(src, dst)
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
                val namedTargets = targets.mapIndexed { idx, uri ->
                    uri to (displayNameResolver.resolve(uri) ?: "照片 ${idx + 1}")
                }
                val result = compareService.compareBatch(
                    sourceUri = src,
                    targets = namedTargets,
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
        _uiState.update {
            it.copy(groupPhotoUri = uri, groupResult = null, groupError = null)
        }
    }

    fun analyzeGroupPhoto() {
        val uri = _uiState.value.groupPhotoUri ?: return
        if (_uiState.value.isAnalyzingGroup) return

        viewModelScope.launch {
            _uiState.update { it.copy(isAnalyzingGroup = true, groupResult = null, groupError = null) }
            try {
                val enrolled = faceRepository.getAllFaces()
                val result = compareService.analyzeGroupPhoto(uri, enrolled)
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
}
