package com.robin.facedemo.ui.scan

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Matrix
import android.media.AudioManager
import android.media.ToneGenerator
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BurstMode
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Cameraswitch
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.FaceRetouchingNatural
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.robin.facedemo.domain.model.Conclusion
import com.robin.facedemo.domain.model.FaceMatchResult
import com.robin.facedemo.domain.service.EnrollmentStep
import com.robin.facedemo.domain.service.LivenessState
import com.robin.facedemo.domain.service.LivenessVerifier
import com.robin.facedemo.domain.service.MultiAngleEnrollmentState
import com.robin.facedemo.ui.components.AttributeChip
import com.robin.facedemo.ui.components.ConclusionBadge
import com.robin.facedemo.ui.components.WarningBanner
import com.robin.facedemo.ui.components.conclusionColor
import com.robin.facedemo.ui.theme.LocalExtendedColors
import java.io.File
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScanScreen(
    viewModel: FaceScanViewModel,
    onOpenHistory: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val haptic = LocalHapticFeedback.current
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasCameraPermission = granted
        if (!granted) {
            viewModel.setStatus("未授予相机权限，请在系统设置中开启")
        }
    }

    var showEnrollDialog by remember { mutableStateOf(false) }
    var pendingEnrollBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var filteredOverlayBitmap by remember { mutableStateOf<Bitmap?>(null) }

    val latestCleanFrame = remember { AtomicReference<Bitmap?>(null) }
    val activeFilterRef = remember { AtomicReference(CameraFilterType.NONE) }
    val useFrontRef = remember { AtomicReference(true) }
    val fastSampleActiveRef = remember { AtomicBoolean(false) }
    val lastLiveSampleMs = remember { AtomicLong(0L) }
    val analysisExecutor = remember { Executors.newSingleThreadExecutor() }

    LaunchedEffect(state.selectedFilter) {
        activeFilterRef.set(state.selectedFilter)
        if (state.selectedFilter == CameraFilterType.NONE) {
            filteredOverlayBitmap = null
        }
    }

    LaunchedEffect(state.useFrontCamera) {
        useFrontRef.set(state.useFrontCamera)
    }

    LaunchedEffect(state.livenessState.isActive, state.multiAngleState.isActive, state.cameraMode) {
        fastSampleActiveRef.set(
            state.livenessState.isActive ||
                state.multiAngleState.isActive ||
                state.cameraMode != ScanCameraMode.MANUAL
        )
    }

    LaunchedEffect(hasCameraPermission) {
        if (!hasCameraPermission) {
            permissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    LaunchedEffect(viewModel) {
        viewModel.events.collect { msg ->
            snackbarHostState.showSnackbar(msg)
        }
    }

    LaunchedEffect(viewModel) {
        viewModel.checkInChimes.collect { msg ->
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            playCheckInToneSafely()
            snackbarHostState.showSnackbar(msg)
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            analysisExecutor.shutdown()
            latestCleanFrame.getAndSet(null)?.recycle()
            pendingEnrollBitmap?.recycle()
            pendingEnrollBitmap = null
        }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        snackbarHost = { SnackbarHost(snackbarHostState) }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(bottom = innerPadding.calculateBottomPadding())
                // Pure black camera preview letterbox background
                .background(Color.Black)
        ) {
            if (hasCameraPermission) {
                val previewView = remember {
                    PreviewView(context).apply {
                        scaleType = PreviewView.ScaleType.FILL_CENTER
                        implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                    }
                }

                LaunchedEffect(state.useFrontCamera, lifecycleOwner) {
                    val cameraProviderFuture = ProcessCameraProvider.getInstance(context)
                    cameraProviderFuture.addListener(
                        {
                            try {
                                val provider = cameraProviderFuture.get()
                                val preview = Preview.Builder().build().also {
                                    it.surfaceProvider = previewView.surfaceProvider
                                }
                                val resolutionSelector = ResolutionSelector.Builder()
                                    .setResolutionStrategy(
                                        ResolutionStrategy(
                                            android.util.Size(720, 960),
                                            ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER
                                        )
                                    )
                                    .build()

                                val analysis = ImageAnalysis.Builder()
                                    .setResolutionSelector(resolutionSelector)
                                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                                    .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                                    .build()

                                analysis.setAnalyzer(analysisExecutor) { imageProxy ->
                                    try {
                                        val upright = imageProxyToUprightBitmap(
                                            imageProxy = imageProxy,
                                            mirrorHorizontally = useFrontRef.get()
                                        )
                                        val prevClean = latestCleanFrame.getAndSet(upright)
                                        prevClean?.recycle()

                                        val now = System.currentTimeMillis()
                                        val intervalMs = if (fastSampleActiveRef.get()) 160L else 220L
                                        if (now - lastLiveSampleMs.get() >= intervalMs) {
                                            lastLiveSampleMs.set(now)
                                            val copy = upright.copy(Bitmap.Config.ARGB_8888, false)
                                            viewModel.onLiveTrackingFrame(copy)
                                        }

                                        val filter = activeFilterRef.get()
                                        if (filter != CameraFilterType.NONE) {
                                            val filtered = CameraFilterProcessor.applyFilter(upright, filter)
                                            filteredOverlayBitmap = filtered
                                        }
                                    } catch (e: Exception) {
                                        Log.w("ScanScreen", "Frame analysis error: ${e.message}")
                                    } finally {
                                        imageProxy.close()
                                    }
                                }

                                val selector = if (state.useFrontCamera) {
                                    CameraSelector.DEFAULT_FRONT_CAMERA
                                } else {
                                    CameraSelector.DEFAULT_BACK_CAMERA
                                }

                                provider.unbindAll()
                                provider.bindToLifecycle(lifecycleOwner, selector, preview, analysis)
                            } catch (e: Exception) {
                                Log.e("ScanScreen", "CameraX bind failed", e)
                                viewModel.setStatus("相机初始化失败: ${e.message}")
                            }
                        },
                        ContextCompat.getMainExecutor(context)
                    )
                }

                AndroidView(
                    factory = { previewView },
                    modifier = Modifier.fillMaxSize()
                )

                if (state.selectedFilter != CameraFilterType.NONE) {
                    filteredOverlayBitmap?.let { bmp ->
                        if (!bmp.isRecycled) {
                            Image(
                                bitmap = bmp.asImageBitmap(),
                                contentDescription = "滤镜实时预览",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                    }
                }

                if (state.cameraMode != ScanCameraMode.MANUAL && state.liveFaces.isNotEmpty()) {
                    MultiFaceArOverlay(
                        faces = state.liveFaces,
                        isCheckInMode = state.cameraMode == ScanCameraMode.CHECK_IN,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    state.trackedFace?.let { tracked ->
                        FaceTrackingOverlayCanvas(
                            tracked = tracked,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }
            } else {
                Column(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.CameraAlt,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.inverseOnSurface,
                        modifier = Modifier.size(56.dp)
                    )
                    Text(
                        text = "需要相机权限以进行实时人脸录入与识别",
                        color = MaterialTheme.colorScheme.inverseOnSurface,
                        style = MaterialTheme.typography.bodyLarge
                    )
                    Button(onClick = { permissionLauncher.launch(Manifest.permission.CAMERA) }) {
                        Text("授予相机权限")
                    }
                }
            }

            // 顶部悬浮状态栏 + 历史/前后摄按钮 + 打卡统计 / 引导卡片
            Column(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(top = 12.dp, start = 16.dp, end = 16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Surface(
                        color = if (state.livenessState.isActive || state.multiAngleState.isActive) {
                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.94f)
                        } else {
                            MaterialTheme.colorScheme.surface.copy(alpha = 0.88f)
                        },
                        shape = RoundedCornerShape(999.dp),
                        modifier = Modifier.weight(1f, fill = false)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (state.isBusy || state.livenessState.isActive || state.isCapturingAngle) {
                                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                            }
                            Text(
                                text = state.statusMessage,
                                style = MaterialTheme.typography.labelLarge,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                color = if (state.livenessState.isActive || state.multiAngleState.isActive) {
                                    MaterialTheme.colorScheme.onPrimaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                }
                            )
                        }
                    }

                    Spacer(modifier = Modifier.width(8.dp))

                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Surface(
                            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.88f),
                            shape = CircleShape
                        ) {
                            IconButton(onClick = onOpenHistory) {
                                Icon(
                                    imageVector = Icons.Rounded.History,
                                    contentDescription = "识别与打卡历史",
                                    tint = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }

                        Surface(
                            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.88f),
                            shape = CircleShape
                        ) {
                            IconButton(
                                onClick = { viewModel.toggleCameraLens() },
                                enabled = hasCameraPermission
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Cameraswitch,
                                    contentDescription = "切换前后摄像头",
                                    tint = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                }

                if (state.cameraMode == ScanCameraMode.CHECK_IN) {
                    val extended = LocalExtendedColors.current
                    Surface(
                        color = extended.highMatchContainer.copy(alpha = 0.94f),
                        shape = RoundedCornerShape(999.dp),
                        modifier = Modifier.clickable(onClick = onOpenHistory)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.CheckCircle,
                                contentDescription = null,
                                tint = extended.highMatch,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = "今日已签到 ${state.todayCheckInCount} 人 · 点击查看记录",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = extended.highMatch
                            )
                        }
                    }
                }

                if (state.livenessState.isActive) {
                    LivenessProgressCard(
                        livenessState = state.livenessState,
                        onCancel = { viewModel.cancelLiveness() }
                    )
                }

                if (state.multiAngleState.isActive && !state.multiAngleState.isReadyToConfirm) {
                    MultiAngleGuideCard(
                        enrollmentState = state.multiAngleState,
                        capturedSamples = state.capturedAngleSamples,
                        onSkipStep = { viewModel.skipMultiAngleStep() },
                        onCancel = { viewModel.cancelMultiAngleEnrollment() }
                    )
                }
            }

            // 底部控制面板与识别结果卡片
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (state.cameraMode == ScanCameraMode.MANUAL) {
                    state.matchResult?.let { match ->
                        MatchResultWithTopCandidatesCard(match = match)
                    }
                }

                Surface(
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
                    shape = RoundedCornerShape(22.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        // 3-mode camera switcher: 手动 / 连续识别 / 签到打卡
                        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                            ScanCameraMode.entries.forEachIndexed { idx, mode ->
                                SegmentedButton(
                                    selected = state.cameraMode == mode,
                                    onClick = { viewModel.setCameraMode(mode) },
                                    shape = SegmentedButtonDefaults.itemShape(
                                        index = idx,
                                        count = ScanCameraMode.entries.size
                                    ),
                                    label = {
                                        Text(
                                            text = mode.label,
                                            maxLines = 1,
                                            style = MaterialTheme.typography.labelMedium
                                        )
                                    }
                                )
                            }
                        }

                        if (state.cameraMode == ScanCameraMode.MANUAL) {
                            LazyRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                contentPadding = PaddingValues(horizontal = 2.dp)
                            ) {
                                item {
                                    FilterChip(
                                        selected = state.livenessEnabled,
                                        onClick = { viewModel.toggleLivenessEnabled() },
                                        leadingIcon = {
                                            Icon(
                                                imageVector = Icons.Rounded.VerifiedUser,
                                                contentDescription = null,
                                                modifier = Modifier.size(16.dp)
                                            )
                                        },
                                        label = { Text("活体校验") }
                                    )
                                }
                                items(CameraFilterType.entries) { filter ->
                                    FilterChip(
                                        selected = state.selectedFilter == filter,
                                        onClick = { viewModel.setFilter(filter) },
                                        label = { Text(filter.label) }
                                    )
                                }
                            }

                            val actionsEnabled = !state.isBusy &&
                                !state.livenessState.isActive &&
                                !state.multiAngleState.isActive &&
                                hasCameraPermission

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedButton(
                                    onClick = {
                                        val snapshot = copyLatestFrame(latestCleanFrame)
                                        if (snapshot != null) {
                                            pendingEnrollBitmap?.recycle()
                                            pendingEnrollBitmap = snapshot
                                            showEnrollDialog = true
                                        } else {
                                            viewModel.setStatus("尚未获取到相机画面，请稍候")
                                        }
                                    },
                                    enabled = actionsEnabled,
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp),
                                    shape = RoundedCornerShape(14.dp)
                                ) {
                                    Icon(
                                        Icons.Rounded.PersonAdd,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("快速录入", maxLines = 1)
                                }

                                FilledTonalButton(
                                    onClick = { viewModel.startMultiAngleEnrollment() },
                                    enabled = actionsEnabled,
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp),
                                    shape = RoundedCornerShape(14.dp)
                                ) {
                                    Icon(
                                        Icons.Rounded.BurstMode,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("多角度建档", maxLines = 1)
                                }
                            }

                            Button(
                                onClick = {
                                    if (state.livenessEnabled) {
                                        viewModel.startLivenessForRecognition()
                                    } else {
                                        val snapshot = copyLatestFrame(latestCleanFrame)
                                        if (snapshot != null) {
                                            viewModel.recognizeFromFrame(snapshot)
                                        } else {
                                            viewModel.setStatus("尚未获取到相机画面，请稍候")
                                        }
                                    }
                                },
                                enabled = actionsEnabled,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp),
                                shape = RoundedCornerShape(14.dp)
                            ) {
                                Icon(Icons.Rounded.FaceRetouchingNatural, contentDescription = null)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(if (state.livenessEnabled) "开始 2 步活体识别" else "立即识别")
                            }
                        } else {
                            Text(
                                text = if (state.cameraMode == ScanCameraMode.CHECK_IN) {
                                    "自动追踪最多 4 人，命中即记账并开启 5 分钟防重冷却（本地库 ${state.enrolledCount} 条样本）"
                                } else {
                                    "实时自动追踪最多 4 人并绘制 AR 名牌（基于内存向量矩阵缓存 · 本地库 ${state.enrolledCount} 条）"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }

    if (showEnrollDialog) {
        var nameInput by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = {
                showEnrollDialog = false
                pendingEnrollBitmap?.recycle()
                pendingEnrollBitmap = null
            },
            title = { Text("录入当前人脸") },
            text = {
                OutlinedTextField(
                    value = nameInput,
                    onValueChange = { nameInput = it },
                    label = { Text("请输入姓名") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showEnrollDialog = false
                        val bmp = pendingEnrollBitmap
                        pendingEnrollBitmap = null
                        if (bmp != null) {
                            viewModel.enrollFromFrame(bmp, nameInput)
                        }
                    },
                    enabled = nameInput.isNotBlank()
                ) {
                    Text("保存")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        showEnrollDialog = false
                        pendingEnrollBitmap?.recycle()
                        pendingEnrollBitmap = null
                    }
                ) {
                    Text("取消")
                }
            }
        )
    }

    if (state.multiAngleState.isReadyToConfirm && state.capturedAngleSamples.isNotEmpty()) {
        var personName by remember { mutableStateOf("") }
        val orderedSamples = state.capturedAngleSamples.values.sortedBy { it.step.ordinal }

        AlertDialog(
            onDismissRequest = { viewModel.cancelMultiAngleEnrollment() },
            title = { Text("完成多角度建档（${orderedSamples.size} 张）") },
            text = {
                Column(
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        orderedSamples.forEach { sample ->
                            Column(
                                modifier = Modifier.weight(1f),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                if (!sample.alignedBitmap.isRecycled) {
                                    Image(
                                        bitmap = sample.alignedBitmap.asImageBitmap(),
                                        contentDescription = sample.step.title,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier
                                            .size(72.dp)
                                            .clip(RoundedCornerShape(12.dp))
                                    )
                                }
                                Text(
                                    text = "${sample.step.title} · ${sample.qualityScore.roundToInt()}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                TextButton(
                                    onClick = { viewModel.retakeMultiAngleStep(sample.step) },
                                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Refresh,
                                        contentDescription = null,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Spacer(modifier = Modifier.width(2.dp))
                                    Text("重拍", style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }
                    }

                    OutlinedTextField(
                        value = personName,
                        onValueChange = { personName = it },
                        label = { Text("人员姓名（多角度将自动融合原型）") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = { viewModel.confirmMultiAngleEnrollment(personName) },
                    enabled = personName.isNotBlank() && !state.isBusy
                ) {
                    Text("全部入库")
                }
            },
            dismissButton = {
                TextButton(onClick = { viewModel.cancelMultiAngleEnrollment() }) {
                    Text("取消")
                }
            }
        )
    }

    state.pendingQualityOverride?.let { override ->
        AlertDialog(
            onDismissRequest = { viewModel.dismissQualityOverride() },
            title = { Text("人脸质量未达标") },
            text = {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Image(
                        bitmap = override.alignedBitmap.asImageBitmap(),
                        contentDescription = "待录入人脸",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(104.dp)
                            .clip(RoundedCornerShape(14.dp))
                    )
                    WarningBanner(warnings = override.quality.issues)
                    Text(
                        text = "建议重新正视镜头拍摄以获得更高识别准确率，或选择强制保存。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { viewModel.dismissQualityOverride() }) {
                    Text("重新拍摄")
                }
            },
            dismissButton = {
                TextButton(onClick = { viewModel.confirmQualityOverride() }) {
                    Text("仍要保存")
                }
            }
        )
    }
}

@Composable
private fun MultiFaceArOverlay(
    faces: List<LiveFaceOverlayItem>,
    isCheckInMode: Boolean,
    modifier: Modifier = Modifier
) {
    val extendedColors = LocalExtendedColors.current
    val onTagColor = MaterialTheme.colorScheme.onPrimary

    BoxWithConstraints(modifier = modifier) {
        val viewW = constraints.maxWidth.toFloat().coerceAtLeast(1f)
        val viewH = constraints.maxHeight.toFloat().coerceAtLeast(1f)

        Canvas(modifier = Modifier.fillMaxSize()) {
            val strokePx = 3.dp.toPx()
            for (face in faces) {
                val frameW = face.frameWidth.coerceAtLeast(1).toFloat()
                val frameH = face.frameHeight.coerceAtLeast(1).toFloat()
                val scale = maxOf(size.width / frameW, size.height / frameH)
                val offsetX = (size.width - frameW * scale) / 2f
                val offsetY = (size.height - frameH * scale) / 2f

                val left = (face.box.left * frameW * scale + offsetX).coerceIn(0f, size.width)
                val top = (face.box.top * frameH * scale + offsetY).coerceIn(0f, size.height)
                val right = (face.box.right * frameW * scale + offsetX).coerceIn(0f, size.width)
                val bottom = (face.box.bottom * frameH * scale + offsetY).coerceIn(0f, size.height)

                val matched = face.match?.personName != null && face.match.conclusion != Conclusion.DIFFERENT
                val accent = if (matched) extendedColors.highMatch else extendedColors.possibleMatch

                val boxW = (right - left).coerceAtLeast(24f)
                val boxH = (bottom - top).coerceAtLeast(24f)
                val cornerLen = (minOf(boxW, boxH) * 0.22f).coerceIn(16.dp.toPx(), 36.dp.toPx())

                drawLine(accent, Offset(left, top + cornerLen), Offset(left, top), strokePx, StrokeCap.Round)
                drawLine(accent, Offset(left, top), Offset(left + cornerLen, top), strokePx, StrokeCap.Round)
                drawLine(accent, Offset(right - cornerLen, top), Offset(right, top), strokePx, StrokeCap.Round)
                drawLine(accent, Offset(right, top), Offset(right, top + cornerLen), strokePx, StrokeCap.Round)
                drawLine(accent, Offset(left, bottom - cornerLen), Offset(left, bottom), strokePx, StrokeCap.Round)
                drawLine(accent, Offset(left, bottom), Offset(left + cornerLen, bottom), strokePx, StrokeCap.Round)
                drawLine(accent, Offset(right - cornerLen, bottom), Offset(right, bottom), strokePx, StrokeCap.Round)
                drawLine(accent, Offset(right, bottom), Offset(right, bottom - cornerLen), strokePx, StrokeCap.Round)
            }
        }

        faces.forEach { face ->
            val frameW = face.frameWidth.coerceAtLeast(1).toFloat()
            val frameH = face.frameHeight.coerceAtLeast(1).toFloat()
            val scale = maxOf(viewW / frameW, viewH / frameH)
            val offsetX = (viewW - frameW * scale) / 2f
            val offsetY = (viewH - frameH * scale) / 2f

            val leftPx = (face.box.left * frameW * scale + offsetX).roundToInt()
                .coerceIn(8, (viewW * 0.68f).roundToInt().coerceAtLeast(8))
            val topPx = ((face.box.top * frameH * scale + offsetY) - 72f).roundToInt()
                .coerceAtLeast(120)

            val match = face.match
            val isMatched = match?.personName != null && match.conclusion != Conclusion.DIFFERENT
            val pillBg = if (isMatched) extendedColors.highMatch else extendedColors.possibleMatch
            val label = when {
                isMatched && isCheckInMode && match.isCheckedInCooldown ->
                    "${match.personName} · 已签到 ✓"
                isMatched ->
                    "${match.personName} ${String.format(Locale.US, "%.0f%%", match.similarity)}"
                match != null -> "未知人员"
                else -> "识别中…"
            }

            Surface(
                color = pillBg.copy(alpha = 0.92f),
                contentColor = onTagColor,
                shape = RoundedCornerShape(999.dp),
                modifier = Modifier.offset { IntOffset(leftPx, topPx) }
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                )
            }
        }
    }
}

private fun playCheckInToneSafely() {
    try {
        val tone = ToneGenerator(AudioManager.STREAM_NOTIFICATION, 75)
        tone.startTone(ToneGenerator.TONE_PROP_ACK, 130)
    } catch (_: Exception) {
    }
}

@Composable
private fun LivenessProgressCard(
    livenessState: LivenessState,
    onCancel: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        shape = RoundedCornerShape(999.dp)
                    ) {
                        Text(
                            text = "步骤 ${livenessState.currentStepIndex + 1}/${livenessState.totalSteps}",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                    Text(
                        text = livenessState.challenge.prompt,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "${livenessState.remainingSeconds}s",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = if (livenessState.remainingSeconds <= 3) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.primary
                        }
                    )
                    IconButton(onClick = onCancel) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "取消活体校验",
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
            LinearProgressIndicator(
                progress = {
                    (livenessState.remainingSeconds.toFloat() / LivenessVerifier.TIMEOUT_SECONDS)
                        .coerceIn(0f, 1f)
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(RoundedCornerShape(999.dp))
            )
        }
    }
}

@Composable
private fun MultiAngleGuideCard(
    enrollmentState: MultiAngleEnrollmentState,
    capturedSamples: Map<EnrollmentStep, CapturedAngleSample>,
    onSkipStep: () -> Unit,
    onCancel: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    EnrollmentStep.entries.forEach { step ->
                        val isDone = step in enrollmentState.completedSteps
                        val isCurrent = step == enrollmentState.currentStep
                        val containerColor = when {
                            isDone -> LocalExtendedColors.current.highMatchContainer
                            isCurrent -> MaterialTheme.colorScheme.primaryContainer
                            else -> MaterialTheme.colorScheme.surfaceVariant
                        }
                        val contentColor = when {
                            isDone -> LocalExtendedColors.current.highMatch
                            isCurrent -> MaterialTheme.colorScheme.onPrimaryContainer
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        }
                        Surface(
                            color = containerColor,
                            shape = RoundedCornerShape(999.dp)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                if (isDone) {
                                    Icon(
                                        imageVector = Icons.Rounded.CheckCircle,
                                        contentDescription = null,
                                        tint = contentColor,
                                        modifier = Modifier.size(14.dp)
                                    )
                                }
                                Text(
                                    text = step.title,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Medium,
                                    color = contentColor
                                )
                            }
                        }
                    }
                }
                IconButton(onClick = onCancel) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "取消建档",
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            LinearProgressIndicator(
                progress = {
                    val stepFraction = enrollmentState.completedSteps.size.toFloat() / enrollmentState.totalSteps
                    val stableBonus = (enrollmentState.stableFrameCount.toFloat() /
                        enrollmentState.requiredStableFrames) / enrollmentState.totalSteps
                    (stepFraction + stableBonus).coerceIn(0f, 1f)
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(RoundedCornerShape(999.dp))
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    capturedSamples.values.sortedBy { it.step.ordinal }.forEach { sample ->
                        if (!sample.alignedBitmap.isRecycled) {
                            Image(
                                bitmap = sample.alignedBitmap.asImageBitmap(),
                                contentDescription = sample.step.title,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(32.dp)
                                    .clip(RoundedCornerShape(8.dp))
                            )
                        }
                    }
                }

                if (enrollmentState.canSkipCurrentStep) {
                    TextButton(onClick = onSkipStep) {
                        Text("跳过此角度")
                    }
                }
            }
        }
    }
}

@Composable
private fun MatchResultWithTopCandidatesCard(match: FaceMatchResult) {
    val (accent, _) = conclusionColor(match.conclusion)
    var expanded by remember(match) { mutableStateOf(false) }

    ElevatedCard(
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                match.matchedFace?.let { matched ->
                    AsyncImage(
                        model = File(matched.imagePath),
                        contentDescription = matched.name,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(54.dp)
                            .clip(RoundedCornerShape(12.dp))
                    )
                }
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = match.matchedFace?.name ?: "未知人员",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (match.matchedFace != null) {
                        Text(
                            text = String.format(
                                Locale.US,
                                "%.1f%% · 距离 %.3f",
                                match.similarity,
                                match.distance
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                            color = accent,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    match.attributes?.let { attrs ->
                        AttributeChip(attributes = attrs)
                    }
                }
                ConclusionBadge(conclusion = match.conclusion)
            }

            if (match.topCandidates.size > 1) {
                HorizontalDivider()
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { expanded = !expanded }
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Top-${match.topCandidates.size} 候选人物（原型融合排行）",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Icon(
                        imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = if (expanded) "收起候选" else "展开候选",
                        tint = MaterialTheme.colorScheme.primary
                    )
                }

                AnimatedVisibility(visible = expanded) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        match.topCandidates.forEachIndexed { idx, candidate ->
                            val (candAccent, _) = conclusionColor(candidate.conclusion)
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Text(
                                    text = "#${idx + 1}",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                AsyncImage(
                                    model = File(candidate.representativeFace.imagePath),
                                    contentDescription = candidate.personName,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .size(34.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "${candidate.personName}（${candidate.sampleCount}张）",
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = String.format(
                                            Locale.US,
                                            "融合 %.3f（原型 %.3f / 最近 %.3f）",
                                            candidate.distance,
                                            candidate.centroidDistance,
                                            candidate.nearestDistance
                                        ),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Text(
                                    text = String.format(Locale.US, "%.1f%%", candidate.similarity),
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = candAccent
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun copyLatestFrame(ref: AtomicReference<Bitmap?>): Bitmap? {
    val src = ref.get() ?: return null
    return try {
        if (src.isRecycled) null else src.copy(Bitmap.Config.ARGB_8888, false)
    } catch (_: Exception) {
        null
    }
}

private fun imageProxyToUprightBitmap(
    imageProxy: ImageProxy,
    mirrorHorizontally: Boolean
): Bitmap {
    val raw = imageProxy.toBitmap()
    val rotation = imageProxy.imageInfo.rotationDegrees.toFloat()
    if (rotation == 0f && !mirrorHorizontally) {
        return raw
    }
    val matrix = Matrix().apply {
        if (rotation != 0f) postRotate(rotation)
        if (mirrorHorizontally) postScale(-1f, 1f)
    }
    val transformed = Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, matrix, true)
    if (transformed !== raw) {
        raw.recycle()
    }
    return transformed
}

@Composable
private fun FaceTrackingOverlayCanvas(
    tracked: TrackedFaceOverlay,
    modifier: Modifier = Modifier
) {
    val extendedColors = LocalExtendedColors.current
    val frameW = tracked.frameWidth.coerceAtLeast(1).toFloat()
    val frameH = tracked.frameHeight.coerceAtLeast(1).toFloat()
    val accent = if (tracked.isGoodPose) extendedColors.highMatch else extendedColors.possibleMatch

    Canvas(modifier = modifier) {
        val scale = maxOf(size.width / frameW, size.height / frameH)
        val offsetX = (size.width - frameW * scale) / 2f
        val offsetY = (size.height - frameH * scale) / 2f

        val left = (tracked.box.left * frameW * scale + offsetX).coerceIn(0f, size.width)
        val top = (tracked.box.top * frameH * scale + offsetY).coerceIn(0f, size.height)
        val right = (tracked.box.right * frameW * scale + offsetX).coerceIn(0f, size.width)
        val bottom = (tracked.box.bottom * frameH * scale + offsetY).coerceIn(0f, size.height)

        val boxW = (right - left).coerceAtLeast(24f)
        val boxH = (bottom - top).coerceAtLeast(24f)
        val cornerLen = (minOf(boxW, boxH) * 0.22f).coerceIn(18.dp.toPx(), 42.dp.toPx())
        val strokePx = 3.2.dp.toPx()

        drawLine(accent, Offset(left, top + cornerLen), Offset(left, top), strokePx, StrokeCap.Round)
        drawLine(accent, Offset(left, top), Offset(left + cornerLen, top), strokePx, StrokeCap.Round)
        drawLine(accent, Offset(right - cornerLen, top), Offset(right, top), strokePx, StrokeCap.Round)
        drawLine(accent, Offset(right, top), Offset(right, top + cornerLen), strokePx, StrokeCap.Round)
        drawLine(accent, Offset(left, bottom - cornerLen), Offset(left, bottom), strokePx, StrokeCap.Round)
        drawLine(accent, Offset(left, bottom), Offset(left + cornerLen, bottom), strokePx, StrokeCap.Round)
        drawLine(accent, Offset(right - cornerLen, bottom), Offset(right, bottom), strokePx, StrokeCap.Round)
        drawLine(accent, Offset(right, bottom), Offset(right, bottom - cornerLen), strokePx, StrokeCap.Round)
    }
}
