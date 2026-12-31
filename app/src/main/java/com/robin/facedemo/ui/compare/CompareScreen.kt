package com.robin.facedemo.ui.compare

import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Collections
import androidx.compose.material.icons.rounded.Compare
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.robin.facedemo.domain.model.BatchCompareItem
import com.robin.facedemo.domain.model.GroupFaceItem
import com.robin.facedemo.domain.model.GroupPhotoResult
import com.robin.facedemo.domain.service.BestShotItem
import com.robin.facedemo.engine.GroupDisplayMode
import com.robin.facedemo.engine.MaskPreset
import com.robin.facedemo.engine.MaskStyle
import com.robin.facedemo.ui.components.AttributeChip
import com.robin.facedemo.ui.components.ConclusionBadge
import com.robin.facedemo.ui.theme.LocalExtendedColors
import com.robin.facedemo.ui.components.SimilarityGauge
import com.robin.facedemo.ui.components.WarningBanner
import com.robin.facedemo.ui.components.conclusionColor
import java.util.Locale
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CompareScreen(
    viewModel: CompareViewModel,
    onOpenHistory: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val context = LocalContext.current

    LaunchedEffect(viewModel) {
        viewModel.events.collect { msg ->
            snackbarHostState.showSnackbar(msg)
        }
    }

    LaunchedEffect(viewModel) {
        viewModel.shareImageEvents.collect { uri ->
            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                type = "image/jpeg"
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(Intent.createChooser(shareIntent, "分享比对报告"))
        }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            CenterAlignedTopAppBar(
                title = {
                    Text(
                        text = "端侧人脸比对",
                        style = MaterialTheme.typography.titleLarge
                    )
                },
                actions = {
                    IconButton(onClick = onOpenHistory) {
                        Icon(
                            imageVector = Icons.Rounded.History,
                            contentDescription = "识别与比对历史"
                        )
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp)
        ) {
            SingleChoiceSegmentedButtonRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 12.dp)
            ) {
                CompareMode.entries.forEachIndexed { idx, mode ->
                    SegmentedButton(
                        selected = state.mode == mode,
                        onClick = { viewModel.setMode(mode) },
                        shape = SegmentedButtonDefaults.itemShape(
                            index = idx,
                            count = CompareMode.entries.size
                        ),
                        icon = {},
                        label = {
                            Text(
                                text = mode.shortLabel,
                                maxLines = 1,
                                softWrap = false,
                                style = MaterialTheme.typography.labelLarge
                            )
                        }
                    )
                }
            }

            when (state.mode) {
                CompareMode.PAIR -> PairCompareContent(state = state, viewModel = viewModel)
                CompareMode.BATCH -> BatchCompareContent(state = state, viewModel = viewModel)
                CompareMode.GROUP -> GroupPhotoContent(state = state, viewModel = viewModel)
                CompareMode.BEST_SHOT -> BestShotContent(state = state, viewModel = viewModel)
            }
        }
    }
}

@Composable
private fun PairCompareContent(
    state: CompareUiState,
    viewModel: CompareViewModel
) {
    val sourcePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri -> if (uri != null) viewModel.setSourceUri(uri) }

    val targetPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri -> if (uri != null) viewModel.setTargetUri(uri) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            PhotoPickerCard(
                label = "照片 A",
                uri = state.sourceUri,
                modifier = Modifier.weight(1f),
                onClick = {
                    sourcePicker.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                    )
                }
            )
            PhotoPickerCard(
                label = "照片 B",
                uri = state.targetUri,
                modifier = Modifier.weight(1f),
                onClick = {
                    targetPicker.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                    )
                }
            )
        }

        Button(
            onClick = { viewModel.comparePair() },
            enabled = state.sourceUri != null && state.targetUri != null && !state.isComparingPair,
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp),
            shape = RoundedCornerShape(14.dp)
        ) {
            if (state.isComparingPair) {
                CircularProgressIndicator(
                    modifier = Modifier.size(20.dp),
                    strokeWidth = 2.5.dp,
                    color = MaterialTheme.colorScheme.onPrimary
                )
                Spacer(modifier = Modifier.width(10.dp))
                Text("端侧推理比对中…")
            } else {
                Icon(Icons.Rounded.Compare, contentDescription = null)
                Spacer(modifier = Modifier.width(8.dp))
                Text("开始离线比对")
            }
        }

        state.pairError?.let { err ->
            ErrorCard(message = err)
        }

        state.pairResult?.let { res ->
            ElevatedCard(
                shape = RoundedCornerShape(20.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    SimilarityGauge(
                        similarity = res.similarity,
                        conclusion = res.conclusion
                    )
                    ConclusionBadge(conclusion = res.conclusion)

                    if (res.sourceAttributes != null || res.targetAttributes != null) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)
                        ) {
                            res.sourceAttributes?.let {
                                AttributeChip(attributes = it, prefix = "A")
                            }
                            res.targetAttributes?.let {
                                AttributeChip(attributes = it, prefix = "B")
                            }
                        }
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly
                    ) {
                        MetricChip(
                            title = "余弦距离",
                            value = String.format(Locale.US, "%.4f", res.distance)
                        )
                        MetricChip(
                            title = "判定阈值",
                            value = String.format(Locale.US, "%.2f", res.threshold)
                        )
                        MetricChip(
                            title = "模型引擎",
                            value = "ArcFace FP16"
                        )
                    }
                    if (res.warnings.isNotEmpty()) {
                        WarningBanner(warnings = res.warnings)
                    }

                    HorizontalDivider(modifier = Modifier.padding(top = 4.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        FilledTonalButton(
                            onClick = { viewModel.exportPairReport(shareAfterSave = false) },
                            enabled = !state.isSavingPairReport,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("保存报告图", maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = { viewModel.exportPairReport(shareAfterSave = true) },
                            enabled = !state.isSavingPairReport,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("分享报告", maxLines = 1)
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))
    }
}

@Composable
private fun BestShotContent(
    state: CompareUiState,
    viewModel: CompareViewModel
) {
    val context = LocalContext.current
    val extendedColors = LocalExtendedColors.current
    val multiPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(maxItems = 20)
    ) { uris -> if (uris.isNotEmpty()) viewModel.setBestShotUris(uris) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            ElevatedCard(
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AutoAwesome,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Text("连拍合照最佳选片", style = MaterialTheme.typography.titleMedium)
                    }
                    Text(
                        text = "一次挑选 2~20 张连拍合照，自动按全员睁眼率 (50%)、清晰度 (25%)、微笑度 (15%) 与正脸度 (10%) 综合选出最佳一张，并标注闭眼人员。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilledTonalButton(
                            onClick = {
                                multiPicker.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                )
                            },
                            enabled = !state.isAnalyzingBestShot,
                            contentPadding = PaddingValues(horizontal = 12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(Icons.Rounded.Collections, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                if (state.bestShotUris.isEmpty()) "选择连拍"
                                else "已选 ${state.bestShotUris.size} 张",
                                maxLines = 1
                            )
                        }

                        Button(
                            onClick = { viewModel.analyzeBestShots() },
                            enabled = state.bestShotUris.size >= 2 && !state.isAnalyzingBestShot,
                            contentPadding = PaddingValues(horizontal = 12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Text(
                                if (state.isAnalyzingBestShot) {
                                    "分析中 (${state.bestShotCompleted}/${state.bestShotTotal})"
                                } else {
                                    "评选最佳"
                                },
                                maxLines = 1
                            )
                        }

                        if (state.isAnalyzingBestShot) {
                            OutlinedButton(
                                onClick = { viewModel.cancelBestShot() },
                                modifier = Modifier.height(48.dp),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Icon(Icons.Rounded.Close, contentDescription = "取消")
                            }
                        }
                    }
                }
            }
        }

        if (state.isAnalyzingBestShot && state.bestShotTotal > 0) {
            item {
                LinearProgressIndicator(
                    progress = { state.bestShotCompleted.toFloat() / state.bestShotTotal.toFloat() },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(RoundedCornerShape(999.dp))
                )
            }
        }

        state.bestShotError?.let { err ->
            item { ErrorCard(message = err) }
        }

        val champion = state.bestShotItems.firstOrNull { it.isSuccess }
        if (champion != null) {
            item {
                ElevatedCard(
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Surface(
                                color = extendedColors.highMatchContainer,
                                shape = RoundedCornerShape(999.dp)
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.CheckCircle,
                                        contentDescription = null,
                                        tint = extendedColors.highMatch,
                                        modifier = Modifier.size(15.dp)
                                    )
                                    Text(
                                        text = "最佳推荐 Top 1",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = extendedColors.highMatch
                                    )
                                }
                            }
                            Text(
                                text = String.format(Locale.US, "综合 %.1f 分", champion.totalScore),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = extendedColors.highMatch
                            )
                        }

                        AsyncImage(
                            model = Uri.parse(champion.uriString),
                            contentDescription = champion.displayName,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(1.4f)
                                .clip(RoundedCornerShape(14.dp))
                        )

                        Text(
                            text = if (champion.closedEyeLabels.isEmpty()) {
                                "全员睁眼 ✓ · 共 ${champion.faceCount} 人 · 平均微笑 ${(champion.avgSmile * 100).roundToInt()}% · 清晰度 ${champion.avgSharpness.roundToInt()}"
                            } else {
                                "闭眼提醒：${champion.closedEyeLabels.joinToString("、")} · 共 ${champion.faceCount} 人"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = if (champion.closedEyeLabels.isEmpty()) {
                                extendedColors.highMatch
                            } else {
                                extendedColors.possibleMatch
                            }
                        )

                        FilledTonalButton(
                            onClick = {
                                val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                    type = "image/*"
                                    putExtra(Intent.EXTRA_STREAM, Uri.parse(champion.uriString))
                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                }
                                context.startActivity(Intent.createChooser(shareIntent, "分享最佳合照"))
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("分享最佳原图")
                        }
                    }
                }
            }

            item {
                Text(
                    text = "全部连拍评分排行（${state.bestShotItems.size} 张）",
                    style = MaterialTheme.typography.titleMedium
                )
            }

            itemsIndexed(state.bestShotItems, key = { idx, item -> "${idx}_${item.uriString}" }) { idx, item ->
                BestShotRankRow(rank = idx + 1, item = item)
            }
        }
    }
}

@Composable
private fun BestShotRankRow(
    rank: Int,
    item: BestShotItem
) {
    val extendedColors = LocalExtendedColors.current
    ElevatedCard(
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .clip(CircleShape)
                    .background(
                        if (item.isSuccess && rank == 1) extendedColors.highMatchContainer
                        else MaterialTheme.colorScheme.surfaceVariant
                    ),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = if (item.isSuccess) "$rank" else "!",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = if (item.isSuccess && rank == 1) extendedColors.highMatch
                    else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            AsyncImage(
                model = Uri.parse(item.uriString),
                contentDescription = item.displayName,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(56.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
            )

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = item.displayName,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    if (item.isSuccess) {
                        Text(
                            text = String.format(Locale.US, "%.1f 分", item.totalScore),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = if (rank == 1) extendedColors.highMatch else MaterialTheme.colorScheme.primary
                        )
                    }
                }
                if (item.isSuccess) {
                    Text(
                        text = if (item.closedEyeLabels.isEmpty()) {
                            "全员睁眼 ✓ · ${item.faceCount} 人 · 微笑 ${(item.avgSmile * 100).roundToInt()}% · 清晰 ${item.avgSharpness.roundToInt()}"
                        } else {
                            "闭眼：${item.closedEyeLabels.joinToString("、")} · 睁眼率 ${(item.eyeOpenRatio * 100).roundToInt()}%"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = if (item.closedEyeLabels.isEmpty()) {
                            extendedColors.highMatch
                        } else {
                            extendedColors.possibleMatch
                        },
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                } else {
                    Text(
                        text = item.error ?: "分析失败",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        }
    }
}

@Composable
private fun BatchCompareContent(
    state: CompareUiState,
    viewModel: CompareViewModel
) {
    val sourcePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri -> if (uri != null) viewModel.setBatchSourceUri(uri) }

    val multiPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(maxItems = 50)
    ) { uris -> if (uris.isNotEmpty()) viewModel.setBatchTargetUris(uris) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            ElevatedCard(
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(84.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                            .clickable {
                                sourcePicker.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                )
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        if (state.batchSourceUri != null) {
                            AsyncImage(
                                model = state.batchSourceUri,
                                contentDescription = "源照片",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.AddPhotoAlternate,
                                contentDescription = "选择源照片",
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    }

                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = if (state.batchSourceUri == null) "1. 选择基准源照片" else "基准源照片已就绪",
                            style = MaterialTheme.typography.titleMedium
                        )
                        FilledTonalButton(
                            onClick = {
                                multiPicker.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                )
                            },
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(
                                Icons.Rounded.Collections,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                if (state.batchTargetUris.isEmpty()) "2. 选择多张目标图"
                                else "已选 ${state.batchTargetUris.size} 张目标图"
                            )
                        }
                    }
                }
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = { viewModel.compareBatch() },
                    enabled = state.batchSourceUri != null &&
                        state.batchTargetUris.isNotEmpty() &&
                        !state.isComparingBatch,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Text(
                        if (state.isComparingBatch)
                            "比对中 (${state.batchCompleted}/${state.batchTotal})"
                        else
                            "开始批量比对"
                    )
                }

                if (state.isComparingBatch) {
                    OutlinedButton(
                        onClick = { viewModel.cancelBatch() },
                        modifier = Modifier.height(48.dp),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Icon(Icons.Rounded.Close, contentDescription = "取消")
                    }
                }
            }
        }

        if (state.isComparingBatch && state.batchTotal > 0) {
            item {
                LinearProgressIndicator(
                    progress = { state.batchCompleted.toFloat() / state.batchTotal.toFloat() },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(RoundedCornerShape(999.dp))
                )
            }
        }

        state.batchError?.let { err ->
            item { ErrorCard(message = err) }
        }

        state.batchResult?.let { batch ->
            if (batch.sourceWarnings.isNotEmpty()) {
                item { WarningBanner(warnings = batch.sourceWarnings) }
            }
            item {
                val successCount = batch.items.count { it.isSuccess }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "比对排行榜（成功 $successCount / ${batch.items.size}）",
                        style = MaterialTheme.typography.titleMedium
                    )
                    batch.sourceAttributes?.let {
                        AttributeChip(attributes = it, prefix = "源图")
                    }
                }
            }
            itemsIndexed(batch.items, key = { idx, item -> "${idx}_${item.targetUriString}" }) { index, item ->
                BatchResultRow(rank = index + 1, item = item)
            }
        }
    }
}

@Composable
private fun GroupPhotoContent(
    state: CompareUiState,
    viewModel: CompareViewModel
) {
    val groupPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri -> if (uri != null) viewModel.setGroupPhotoUri(uri) }

    var enrollingFace by remember { mutableStateOf<GroupFaceItem?>(null) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            if (state.groupPhotoUri == null) {
                ElevatedCard(
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(210.dp)
                        .clickable {
                            groupPicker.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        }
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .border(
                                width = 1.dp,
                                color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f),
                                shape = RoundedCornerShape(18.dp)
                            ),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Groups,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(44.dp)
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text("选择多人合照照片", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = "自动标注每位成员姓名、相似度与性别",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else {
                AnnotatedGroupPhotoCard(
                    photoUri = state.groupPhotoUri,
                    result = state.groupResult,
                    displayMode = state.groupDisplayMode,
                    maskedFaceIndices = state.maskedFaceIndices,
                    maskedPreviewBitmap = state.maskedPreviewBitmap,
                    isRenderingMaskPreview = state.isRenderingMaskPreview,
                    onPickAnother = {
                        groupPicker.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                        )
                    },
                    onToggleFaceMask = { idx -> viewModel.toggleFaceMask(idx) }
                )
            }
        }

        if (state.groupResult != null) {
            item {
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    GroupDisplayMode.entries.forEachIndexed { idx, mode ->
                        SegmentedButton(
                            selected = state.groupDisplayMode == mode,
                            onClick = { viewModel.setGroupDisplayMode(mode) },
                            shape = SegmentedButtonDefaults.itemShape(
                                index = idx,
                                count = GroupDisplayMode.entries.size
                            ),
                            label = { Text(mode.label, maxLines = 1) }
                        )
                    }
                }
            }

            if (state.groupDisplayMode == GroupDisplayMode.MASK) {
                item {
                    ElevatedCard(
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "快捷选人（也可点击照片人脸或下方列表开关）",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            val strangers = state.groupResult.faces
                                .filter { it.matchedFace == null }
                                .map { it.index }
                                .toSet()
                            val allIndices = state.groupResult.faces.map { it.index }.toSet()

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                MaskPreset.entries.forEach { preset ->
                                    val selected = when (preset) {
                                        MaskPreset.STRANGERS_ONLY ->
                                            strangers.isNotEmpty() && state.maskedFaceIndices == strangers
                                        MaskPreset.ALL ->
                                            allIndices.isNotEmpty() && state.maskedFaceIndices == allIndices
                                        MaskPreset.NONE -> state.maskedFaceIndices.isEmpty()
                                    }
                                    FilterChip(
                                        selected = selected,
                                        onClick = { viewModel.applyMaskPreset(preset) },
                                        modifier = Modifier.weight(1f),
                                        label = {
                                            Text(
                                                text = preset.label,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                style = MaterialTheme.typography.labelMedium
                                            )
                                        }
                                    )
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                MaskStyle.entries.forEach { style ->
                                    FilterChip(
                                        selected = state.maskStyle == style,
                                        onClick = { viewModel.setMaskStyle(style) },
                                        modifier = Modifier.weight(1f),
                                        label = {
                                            Text(
                                                text = style.label,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                style = MaterialTheme.typography.labelMedium
                                            )
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Button(
                    onClick = { viewModel.analyzeGroupPhoto() },
                    enabled = state.groupPhotoUri != null && !state.isAnalyzingGroup,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    if (state.isAnalyzingGroup) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.5.dp,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("识别中…")
                    } else {
                        Icon(Icons.Rounded.Groups, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("全员标注")
                    }
                }

                if (state.groupResult != null) {
                    FilledTonalButton(
                        onClick = { viewModel.saveCurrentGroupPhoto() },
                        enabled = !state.isSavingGroupPhoto,
                        modifier = Modifier.height(48.dp),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        if (state.isSavingGroupPhoto) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp
                            )
                        } else {
                            Icon(Icons.Rounded.Download, contentDescription = null)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                if (state.groupDisplayMode == GroupDisplayMode.MASK) "保存打码图"
                                else "保存标注图"
                            )
                        }
                    }
                }
            }
        }

        state.groupError?.let { err ->
            item { ErrorCard(message = err) }
        }

        state.groupResult?.let { res ->
            if (res.warnings.isNotEmpty()) {
                item { WarningBanner(warnings = res.warnings) }
            }
            item {
                val matchedCount = res.faces.count { it.matchedFace != null }
                val subtitle = if (state.groupDisplayMode == GroupDisplayMode.MASK) {
                    "检测到 ${res.faces.size} 张人脸（已打码 ${state.maskedFaceIndices.size} 人）"
                } else {
                    "检测到 ${res.faces.size} 张人脸（已识别 $matchedCount 人）"
                }
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.titleMedium
                )
            }
            items(res.faces, key = { it.index }) { faceItem ->
                GroupFaceRow(
                    item = faceItem,
                    isMaskMode = state.groupDisplayMode == GroupDisplayMode.MASK,
                    isMasked = faceItem.index in state.maskedFaceIndices,
                    onToggleMask = { viewModel.toggleFaceMask(faceItem.index) },
                    onQuickEnroll = { enrollingFace = faceItem }
                )
            }
        }
    }

    enrollingFace?.let { target ->
        var personName by remember(target) { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { enrollingFace = null },
            title = { Text("一键录入未知人员 #${target.index}") },
            text = {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    target.alignedBitmap?.let { bmp ->
                        if (!bmp.isRecycled) {
                            Image(
                                bitmap = bmp.asImageBitmap(),
                                contentDescription = "待入库人脸",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(104.dp)
                                    .clip(RoundedCornerShape(14.dp))
                            )
                        }
                    }
                    OutlinedTextField(
                        value = personName,
                        onValueChange = { personName = it },
                        label = { Text("请输入姓名") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.quickEnrollGroupFace(target, personName)
                        enrollingFace = null
                    },
                    enabled = personName.isNotBlank()
                ) {
                    Text("保存入库")
                }
            },
            dismissButton = {
                TextButton(onClick = { enrollingFace = null }) {
                    Text("取消")
                }
            }
        )
    }
}

@Composable
private fun AnnotatedGroupPhotoCard(
    photoUri: Uri,
    result: GroupPhotoResult?,
    displayMode: GroupDisplayMode,
    maskedFaceIndices: Set<Int>,
    maskedPreviewBitmap: Bitmap?,
    isRenderingMaskPreview: Boolean,
    onPickAnother: () -> Unit,
    onToggleFaceMask: (Int) -> Unit
) {
    val extendedColors = LocalExtendedColors.current
    val onTagColor = MaterialTheme.colorScheme.onPrimary
    val ratio = if (result != null && result.imageWidth > 0 && result.imageHeight > 0) {
        (result.imageWidth.toFloat() / result.imageHeight.toFloat()).coerceIn(0.6f, 1.9f)
    } else {
        1.33f
    }

    ElevatedCard(
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(ratio)
                // Pure black letterbox background for photo preview framing
                .background(Color.Black)
                .pointerInput(result, displayMode) {
                    detectTapGestures { offset ->
                        if (displayMode == GroupDisplayMode.MASK && result != null &&
                            size.width > 0 && size.height > 0
                        ) {
                            val nx = offset.x / size.width
                            val ny = offset.y / size.height
                            val hit = result.faces.firstOrNull { face ->
                                val padX = (face.box.right - face.box.left) * 0.14f
                                val padY = (face.box.bottom - face.box.top) * 0.14f
                                nx in (face.box.left - padX)..(face.box.right + padX) &&
                                    ny in (face.box.top - padY)..(face.box.bottom + padY)
                            }
                            if (hit != null) {
                                onToggleFaceMask(hit.index)
                                return@detectTapGestures
                            }
                        }
                        onPickAnother()
                    }
                }
        ) {
            val boxWidthPx = constraints.maxWidth.toFloat()
            val boxHeightPx = constraints.maxHeight.toFloat()

            if (displayMode == GroupDisplayMode.MASK &&
                maskedPreviewBitmap != null &&
                !maskedPreviewBitmap.isRecycled
            ) {
                Image(
                    bitmap = maskedPreviewBitmap.asImageBitmap(),
                    contentDescription = "隐私打码预览",
                    contentScale = ContentScale.FillBounds,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                AsyncImage(
                    model = photoUri,
                    contentDescription = "合照",
                    contentScale = ContentScale.FillBounds,
                    modifier = Modifier.fillMaxSize()
                )
            }

            if (result != null && displayMode == GroupDisplayMode.ANNOTATE) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    result.faces.forEach { item ->
                        val color = if (item.matchedFace != null) {
                            extendedColors.highMatch
                        } else {
                            extendedColors.possibleMatch
                        }
                        val left = item.box.left * size.width
                        val top = item.box.top * size.height
                        val width = (item.box.right - item.box.left) * size.width
                        val height = (item.box.bottom - item.box.top) * size.height
                        drawRoundRect(
                            color = color,
                            topLeft = Offset(left, top),
                            size = Size(width, height),
                            cornerRadius = CornerRadius(8.dp.toPx(), 8.dp.toPx()),
                            style = Stroke(width = 2.5.dp.toPx())
                        )
                    }
                }

                result.faces.forEach { item ->
                    val labelColor = if (item.matchedFace != null) {
                        extendedColors.highMatch
                    } else {
                        extendedColors.possibleMatch
                    }
                    val tagText = if (item.matchedFace != null) {
                        "#${item.index} ${item.matchedFace.name}"
                    } else {
                        "#${item.index} 未知"
                    }
                    val xPx = (item.box.left * boxWidthPx).roundToInt().coerceIn(0, (boxWidthPx * 0.72f).roundToInt())
                    val yPx = ((item.box.top * boxHeightPx) - 56f).roundToInt().coerceAtLeast(4)

                    Surface(
                        color = labelColor.copy(alpha = 0.92f),
                        contentColor = onTagColor,
                        shape = RoundedCornerShape(6.dp),
                        modifier = Modifier.offset { IntOffset(xPx, yPx) }
                    ) {
                        Text(
                            text = tagText,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
            } else if (result != null && displayMode == GroupDisplayMode.MASK) {
                // Subtle indicator rings so users know faces are directly tappable
                val ringColor = MaterialTheme.colorScheme.primary
                val unmaskedRingColor = MaterialTheme.colorScheme.outline
                Canvas(modifier = Modifier.fillMaxSize()) {
                    result.faces.forEach { item ->
                        val isMasked = item.index in maskedFaceIndices
                        val left = item.box.left * size.width
                        val top = item.box.top * size.height
                        val width = (item.box.right - item.box.left) * size.width
                        val height = (item.box.bottom - item.box.top) * size.height
                        drawRoundRect(
                            color = if (isMasked) ringColor.copy(alpha = 0.75f)
                            else unmaskedRingColor.copy(alpha = 0.55f),
                            topLeft = Offset(left, top),
                            size = Size(width, height),
                            cornerRadius = CornerRadius(8.dp.toPx(), 8.dp.toPx()),
                            style = Stroke(width = if (isMasked) 2.dp.toPx() else 1.2.dp.toPx())
                        )
                    }
                }
            }

            if (isRenderingMaskPreview) {
                Surface(
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.85f),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.align(Alignment.Center)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                        Text("渲染打码预览…", style = MaterialTheme.typography.labelMedium)
                    }
                }
            }

            Surface(
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.88f),
                shape = RoundedCornerShape(999.dp),
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(12.dp)
                    .clickable(onClick = onPickAnother)
            ) {
                Text(
                    text = "更换合照",
                    style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                )
            }
        }
    }
}

@Composable
private fun GroupFaceRow(
    item: GroupFaceItem,
    isMaskMode: Boolean,
    isMasked: Boolean,
    onToggleMask: () -> Unit,
    onQuickEnroll: () -> Unit
) {
    val (accent, _) = conclusionColor(item.conclusion)
    ElevatedCard(
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            val thumb = item.alignedBitmap
            if (thumb != null && !thumb.isRecycled) {
                Image(
                    bitmap = thumb.asImageBitmap(),
                    contentDescription = "#${item.index}",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(48.dp)
                        .clip(RoundedCornerShape(10.dp))
                )
            } else {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "#${item.index}",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                }
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = "#${item.index} ${item.matchedFace?.name ?: "未知人员"}",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    item.attributes?.let { AttributeChip(attributes = it) }
                    if (item.matchedFace != null) {
                        Text(
                            text = String.format(Locale.US, "相似度 %.1f%%", item.similarity),
                            style = MaterialTheme.typography.labelLarge,
                            color = accent,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }

            if (isMaskMode) {
                FilterChip(
                    selected = isMasked,
                    onClick = onToggleMask,
                    leadingIcon = {
                        Icon(
                            imageVector = if (isMasked) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                    },
                    label = {
                        Text(
                            text = if (isMasked) "已打码" else "未打码",
                            style = MaterialTheme.typography.labelMedium
                        )
                    }
                )
            } else if (item.matchedFace == null && item.alignedBitmap != null && item.encoding != null) {
                FilledTonalButton(
                    onClick = onQuickEnroll,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PersonAdd,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("一键入库", style = MaterialTheme.typography.labelMedium)
                }
            } else {
                ConclusionBadge(conclusion = item.conclusion)
            }
        }
    }
}

@Composable
private fun BatchResultRow(
    rank: Int,
    item: BatchCompareItem
) {
    ElevatedCard(
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .clip(CircleShape)
                    .background(
                        if (item.isSuccess && rank <= 3) MaterialTheme.colorScheme.primaryContainer
                        else MaterialTheme.colorScheme.surfaceVariant
                    ),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = if (item.isSuccess) "$rank" else "!",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = if (item.isSuccess && rank <= 3) MaterialTheme.colorScheme.onPrimaryContainer
                    else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            AsyncImage(
                model = Uri.parse(item.targetUriString),
                contentDescription = item.displayName,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(56.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
            )

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = item.displayName,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (item.isSuccess && item.conclusion != null && item.similarity != null) {
                    val (accent, _) = conclusionColor(item.conclusion)
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = String.format(Locale.US, "%.1f%%", item.similarity),
                            style = MaterialTheme.typography.titleMedium,
                            color = accent,
                            fontWeight = FontWeight.Bold
                        )
                        ConclusionBadge(conclusion = item.conclusion)
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        item.attributes?.let { AttributeChip(attributes = it) }
                        item.distance?.let { dist ->
                            Text(
                                text = String.format(Locale.US, "距离 %.3f", dist),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                } else {
                    Text(
                        text = item.error ?: "比对失败",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        }
    }
}

@Composable
private fun PhotoPickerCard(
    label: String,
    uri: Uri?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    ElevatedCard(
        shape = RoundedCornerShape(18.dp),
        modifier = modifier
            .aspectRatio(0.88f)
            .clickable(onClick = onClick)
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            if (uri != null) {
                AsyncImage(
                    model = uri,
                    contentDescription = label,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
                Surface(
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.85f),
                    shape = RoundedCornerShape(999.dp),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(10.dp)
                ) {
                    Text(
                        text = "$label · 点击更换",
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .border(
                            width = 1.dp,
                            color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f),
                            shape = RoundedCornerShape(18.dp)
                        ),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AddPhotoAlternate,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(36.dp)
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "选择$label",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun MetricChip(title: String, value: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold
        )
        Text(
            text = title,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun ErrorCard(message: String) {
    Surface(
        color = MaterialTheme.colorScheme.errorContainer,
        contentColor = MaterialTheme.colorScheme.onErrorContainer,
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(Icons.Rounded.ErrorOutline, contentDescription = null)
            Text(text = message, style = MaterialTheme.typography.bodyMedium)
        }
    }
}
