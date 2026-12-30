package com.robin.facedemo.ui.compare

import android.content.Context
import android.graphics.Bitmap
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
import com.robin.facedemo.engine.GroupDisplayMode
import com.robin.facedemo.engine.GroupPhotoExporter
import com.robin.facedemo.engine.GroupPhotoMasker
import com.robin.facedemo.engine.ImageDecoder
import com.robin.facedemo.engine.MaskPreset
import com.robin.facedemo.engine.MaskStyle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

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
    // Group Photo & Inline Privacy Masking
    val groupPhotoUri: Uri? = null,
    val isAnalyzingGroup: Boolean = false,
    val isSavingGroupPhoto: Boolean = false,
    val groupResult: GroupPhotoResult? = null,
    val groupError: String? = null,
    val groupDisplayMode: GroupDisplayMode = GroupDisplayMode.ANNOTATE,
    val maskStyle: MaskStyle = MaskStyle.BLUR,
    val maskedFaceIndices: Set<Int> = emptySet(),
    val maskedPreviewBitmap: Bitmap? = null,
    val isRenderingMaskPreview: Boolean = false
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
    private var maskPreviewJob: Job? = null
    private var cachedGroupPreviewUri: Uri? = null
    private var cachedGroupPreviewBase: Bitmap? = null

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
        maskPreviewJob?.cancel()
        recycleGroupBitmaps(_uiState.value.groupResult)
        clearCachedPreviewBase()
        _uiState.update {
            it.copy(
                groupPhotoUri = uri,
                groupResult = null,
                groupError = null,
                groupDisplayMode = GroupDisplayMode.ANNOTATE,
                maskedFaceIndices = emptySet(),
                maskedPreviewBitmap = null,
                isRenderingMaskPreview = false
            )
        }
    }

    fun analyzeGroupPhoto() {
        val uri = _uiState.value.groupPhotoUri ?: return
        if (_uiState.value.isAnalyzingGroup) return

        maskPreviewJob?.cancel()
        viewModelScope.launch {
            recycleGroupBitmaps(_uiState.value.groupResult)
            _uiState.update {
                it.copy(
                    isAnalyzingGroup = true,
                    groupResult = null,
                    groupError = null,
                    maskedPreviewBitmap = null
                )
            }
            try {
                val config = settingsStore.current.toCompareConfig()
                val enrolled = faceRepository.getAllFaces()
                val result = compareService.analyzeGroupPhoto(uri, enrolled, config)
                val defaultMasked = result.faces
                    .filter { it.matchedFace == null }
                    .map { it.index }
                    .toSet()

                _uiState.update {
                    it.copy(
                        isAnalyzingGroup = false,
                        groupResult = result,
                        maskedFaceIndices = defaultMasked
                    )
                }
                if (_uiState.value.groupDisplayMode == GroupDisplayMode.MASK) {
                    refreshMaskPreview()
                }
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

    fun setGroupDisplayMode(mode: GroupDisplayMode) {
        if (_uiState.value.groupDisplayMode == mode) return
        _uiState.update { it.copy(groupDisplayMode = mode) }
        if (mode == GroupDisplayMode.MASK) {
            refreshMaskPreview()
        }
    }

    fun setMaskStyle(style: MaskStyle) {
        if (_uiState.value.maskStyle == style) return
        _uiState.update { it.copy(maskStyle = style) }
        if (_uiState.value.groupDisplayMode == GroupDisplayMode.MASK) {
            refreshMaskPreview()
        }
    }

    fun applyMaskPreset(preset: MaskPreset) {
        val result = _uiState.value.groupResult ?: return
        val nextMasked = when (preset) {
            MaskPreset.STRANGERS_ONLY -> result.faces.filter { it.matchedFace == null }.map { it.index }.toSet()
            MaskPreset.ALL -> result.faces.map { it.index }.toSet()
            MaskPreset.NONE -> emptySet()
        }
        _uiState.update { it.copy(maskedFaceIndices = nextMasked) }
        if (_uiState.value.groupDisplayMode == GroupDisplayMode.MASK) {
            refreshMaskPreview()
        }
    }

    fun toggleFaceMask(faceIndex: Int) {
        _uiState.update { state ->
            val next = if (faceIndex in state.maskedFaceIndices) {
                state.maskedFaceIndices - faceIndex
            } else {
                state.maskedFaceIndices + faceIndex
            }
            state.copy(maskedFaceIndices = next)
        }
        if (_uiState.value.groupDisplayMode == GroupDisplayMode.MASK) {
            refreshMaskPreview()
        }
    }

    /**
     * 将合照中检测到的未知人脸一键录入 Room 人脸库，立即刷新标注并自动取消已入库人员的打码。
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
                    val newlyMatchedIndices = mutableSetOf<Int>()
                    val updatedFaces = current.faces.map { faceItem ->
                        val itemEmb = faceItem.encoding
                        if (faceItem.index == item.index) {
                            newlyMatchedIndices.add(faceItem.index)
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
                                newlyMatchedIndices.add(faceItem.index)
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
                    _uiState.update { state ->
                        state.copy(
                            groupResult = current.copy(
                                faces = updatedFaces,
                                warnings = emptyList()
                            ),
                            maskedFaceIndices = state.maskedFaceIndices - newlyMatchedIndices
                        )
                    }
                    if (_uiState.value.groupDisplayMode == GroupDisplayMode.MASK) {
                        refreshMaskPreview()
                    }
                }
                _events.trySend("已将「$trimmed」录入人脸库")
            } catch (e: Exception) {
                _events.trySend("入库失败: ${e.message}")
            }
        }
    }

    fun saveCurrentGroupPhoto() {
        val state = _uiState.value
        val uri = state.groupPhotoUri ?: return
        val result = state.groupResult ?: return
        if (state.isSavingGroupPhoto) return

        viewModelScope.launch {
            _uiState.update { it.copy(isSavingGroupPhoto = true) }
            try {
                if (state.groupDisplayMode == GroupDisplayMode.MASK) {
                    GroupPhotoExporter.saveMaskedToGallery(
                        context = appContext,
                        photoUri = uri,
                        result = result,
                        maskedIndices = state.maskedFaceIndices,
                        style = state.maskStyle
                    )
                    _uiState.update { it.copy(isSavingGroupPhoto = false) }
                    _events.trySend("已保存隐私打码合照到相册（Pictures/FaceDemo）")
                } else {
                    GroupPhotoExporter.saveAnnotatedToGallery(appContext, uri, result)
                    _uiState.update { it.copy(isSavingGroupPhoto = false) }
                    _events.trySend("已保存标注合照到相册（Pictures/FaceDemo）")
                }
            } catch (e: Exception) {
                _uiState.update { it.copy(isSavingGroupPhoto = false) }
                _events.trySend("保存失败: ${e.message}")
            }
        }
    }

    private fun refreshMaskPreview() {
        val state = _uiState.value
        val uri = state.groupPhotoUri ?: return
        val result = state.groupResult ?: return
        val maskedIndices = state.maskedFaceIndices
        val style = state.maskStyle

        maskPreviewJob?.cancel()
        maskPreviewJob = viewModelScope.launch {
            _uiState.update { it.copy(isRenderingMaskPreview = true) }
            try {
                val rendered = withContext(Dispatchers.Default) {
                    val base = getOrDecodePreviewBase(uri)
                    GroupPhotoMasker.applyMasks(
                        source = base,
                        faces = result.faces,
                        maskedIndices = maskedIndices,
                        style = style
                    )
                }
                _uiState.update {
                    it.copy(
                        maskedPreviewBitmap = rendered,
                        isRenderingMaskPreview = false
                    )
                }
            } catch (_: CancellationException) {
                // Superseded by newer selection
            } catch (e: Exception) {
                _uiState.update { it.copy(isRenderingMaskPreview = false) }
                _events.trySend("打码预览生成失败: ${e.message}")
            }
        }
    }

    private fun getOrDecodePreviewBase(uri: Uri): Bitmap {
        val cached = cachedGroupPreviewBase
        if (cachedGroupPreviewUri == uri && cached != null && !cached.isRecycled) {
            return cached
        }
        clearCachedPreviewBase()
        val decoded = ImageDecoder.decodeUri(appContext, uri, maxSidePx = 960)
        cachedGroupPreviewUri = uri
        cachedGroupPreviewBase = decoded
        return decoded
    }

    private fun clearCachedPreviewBase() {
        cachedGroupPreviewBase?.let { if (!it.isRecycled) it.recycle() }
        cachedGroupPreviewBase = null
        cachedGroupPreviewUri = null
    }

    private fun recycleGroupBitmaps(result: GroupPhotoResult?) {
        result?.faces?.forEach { item ->
            item.alignedBitmap?.let { if (!it.isRecycled) it.recycle() }
        }
    }

    override fun onCleared() {
        super.onCleared()
        maskPreviewJob?.cancel()
        recycleGroupBitmaps(_uiState.value.groupResult)
        clearCachedPreviewBase()
    }
}
