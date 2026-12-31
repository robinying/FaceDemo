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
import com.robin.facedemo.domain.model.HistoryType
import com.robin.facedemo.domain.model.RecognitionHistoryItem
import com.robin.facedemo.domain.repository.FaceRepository
import com.robin.facedemo.domain.repository.HistoryRepository
import com.robin.facedemo.domain.service.BestShotItem
import com.robin.facedemo.domain.service.BestShotScorer
import com.robin.facedemo.domain.service.EmbeddingIndexCache
import com.robin.facedemo.domain.service.FaceCompareService
import com.robin.facedemo.domain.service.Scoring
import com.robin.facedemo.domain.service.ShotFaceMetric
import com.robin.facedemo.engine.CompareReportExporter
import com.robin.facedemo.engine.FaceEngine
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
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

enum class CompareMode(val shortLabel: String) {
    PAIR("1对1"),
    BATCH("1对多"),
    GROUP("合照"),
    BEST_SHOT("选片")
}

data class CompareUiState(
    val mode: CompareMode = CompareMode.PAIR,
    // 1v1
    val sourceUri: Uri? = null,
    val targetUri: Uri? = null,
    val isComparingPair: Boolean = false,
    val isSavingPairReport: Boolean = false,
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
    val isRenderingMaskPreview: Boolean = false,
    // Best-Shot Burst Picker
    val bestShotUris: List<Uri> = emptyList(),
    val isAnalyzingBestShot: Boolean = false,
    val bestShotCompleted: Int = 0,
    val bestShotTotal: Int = 0,
    val bestShotItems: List<BestShotItem> = emptyList(),
    val bestShotError: String? = null
)

class CompareViewModel(
    private val appContext: Context,
    private val compareService: FaceCompareService,
    private val faceEngine: FaceEngine,
    private val faceRepository: FaceRepository,
    private val historyRepository: HistoryRepository,
    private val indexCache: EmbeddingIndexCache,
    private val settingsStore: AppSettingsStore,
    private val displayNameResolver: UriDisplayNameResolver
) : ViewModel() {

    private val _uiState = MutableStateFlow(CompareUiState())
    val uiState: StateFlow<CompareUiState> = _uiState.asStateFlow()

    private val _events = Channel<String>(Channel.BUFFERED)
    val events: Flow<String> = _events.receiveAsFlow()

    private val _shareImageEvents = Channel<Uri>(Channel.BUFFERED)
    val shareImageEvents: Flow<Uri> = _shareImageEvents.receiveAsFlow()

    private var batchJob: Job? = null
    private var bestShotJob: Job? = null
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
                recordHistorySafely(
                    RecognitionHistoryItem(
                        type = HistoryType.PAIR,
                        similarity = result.similarity,
                        distance = result.distance,
                        threshold = config.threshold,
                        summary = "1对1比对：${result.conclusion.label}"
                    )
                )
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

    fun exportPairReport(shareAfterSave: Boolean) {
        val state = _uiState.value
        val src = state.sourceUri ?: return
        val dst = state.targetUri ?: return
        val res = state.pairResult ?: return
        if (state.isSavingPairReport) return

        viewModelScope.launch {
            _uiState.update { it.copy(isSavingPairReport = true) }
            try {
                val savedUri = CompareReportExporter.savePairReportToGallery(
                    context = appContext,
                    sourceUri = src,
                    targetUri = dst,
                    result = res
                )
                _uiState.update { it.copy(isSavingPairReport = false) }
                if (shareAfterSave) {
                    _shareImageEvents.trySend(savedUri)
                } else {
                    _events.trySend("已保存比对报告长图到相册（Pictures/FaceDemo）")
                }
            } catch (e: Exception) {
                _uiState.update { it.copy(isSavingPairReport = false) }
                _events.trySend("报告生成失败: ${e.message}")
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
                val top = result.items.firstOrNull { it.isSuccess }
                val okCount = result.items.count { it.isSuccess }
                recordHistorySafely(
                    RecognitionHistoryItem(
                        type = HistoryType.BATCH,
                        personName = top?.displayName,
                        similarity = top?.similarity,
                        distance = top?.distance,
                        threshold = config.threshold,
                        summary = "1对多批量比对：成功 $okCount/${result.items.size} 张"
                    )
                )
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
                val matchedNames = result.faces.mapNotNull { it.matchedFace?.name }.distinct()
                recordHistorySafely(
                    RecognitionHistoryItem(
                        type = HistoryType.GROUP,
                        personName = matchedNames.take(3).joinToString("、").takeIf { it.isNotEmpty() },
                        threshold = config.threshold,
                        summary = "合照标注：识别 ${result.faces.count { it.matchedFace != null }}/${result.faces.size} 人"
                    )
                )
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

    // --- A4: Best-Shot Burst Picker ---

    fun setBestShotUris(uris: List<Uri>) {
        _uiState.update {
            it.copy(
                bestShotUris = uris,
                bestShotItems = emptyList(),
                bestShotError = null
            )
        }
    }

    fun analyzeBestShots() {
        val uris = _uiState.value.bestShotUris
        if (uris.size < 2 || _uiState.value.isAnalyzingBestShot) return

        bestShotJob?.cancel()
        bestShotJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isAnalyzingBestShot = true,
                    bestShotCompleted = 0,
                    bestShotTotal = uris.size,
                    bestShotItems = emptyList(),
                    bestShotError = null
                )
            }
            try {
                val config = settingsStore.current.toCompareConfig()
                val enrolled = faceRepository.getAllFaces()
                val snapshot = indexCache.update(enrolled)
                val scored = ArrayList<BestShotItem>(uris.size)

                for ((idx, uri) in uris.withIndex()) {
                    coroutineContext.ensureActive()
                    val displayName = displayNameResolver.resolve(uri) ?: "连拍 ${idx + 1}"
                    val item = try {
                        val extractedFaces = faceEngine.extractShotMetricsFromUri(uri)
                        val metrics = extractedFaces.map { f ->
                            val matchedName = if (!snapshot.isEmpty) {
                                val top = snapshot.rankTopCandidates(f.encoding, config, topK = 1).firstOrNull()
                                if (top != null && top.conclusion != Conclusion.DIFFERENT) top.personName else null
                            } else null

                            ShotFaceMetric(
                                index = f.index,
                                displayLabel = matchedName ?: "#${f.index}",
                                leftEyeOpenProb = f.leftEyeOpenProb,
                                rightEyeOpenProb = f.rightEyeOpenProb,
                                smilingProb = f.smilingProb,
                                pose = f.pose,
                                sharpnessScore = f.sharpnessScore
                            )
                        }
                        BestShotScorer.scorePhoto(uri.toString(), displayName, metrics)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        BestShotItem(
                            uriString = uri.toString(),
                            displayName = displayName,
                            error = e.message ?: "未检测到人脸"
                        )
                    }
                    scored.add(item)
                    _uiState.update { it.copy(bestShotCompleted = idx + 1) }
                }

                val ranked = BestShotScorer.rankPhotos(scored)
                _uiState.update {
                    it.copy(
                        isAnalyzingBestShot = false,
                        bestShotItems = ranked
                    )
                }
            } catch (_: CancellationException) {
                _uiState.update {
                    it.copy(isAnalyzingBestShot = false, bestShotError = "已取消最佳选片")
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isAnalyzingBestShot = false,
                        bestShotError = e.message ?: "选片分析失败"
                    )
                }
            }
        }
    }

    fun cancelBestShot() {
        bestShotJob?.cancel()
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
            } catch (e: Exception) {
                _uiState.update { it.copy(isRenderingMaskPreview = false) }
                _events.trySend("打码预览生成失败: ${e.message}")
            }
        }
    }

    private suspend fun recordHistorySafely(item: RecognitionHistoryItem) {
        try {
            historyRepository.record(item)
        } catch (_: Exception) {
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
        batchJob?.cancel()
        bestShotJob?.cancel()
        maskPreviewJob?.cancel()
        recycleGroupBitmaps(_uiState.value.groupResult)
        clearCachedPreviewBase()
    }
}
