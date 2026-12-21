package com.robin.facedemo.ui.scan

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Matrix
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
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Cameraswitch
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.FaceRetouchingNatural
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.robin.facedemo.ui.components.AttributeChip
import com.robin.facedemo.ui.components.ConclusionBadge
import com.robin.facedemo.ui.components.WarningBanner
import com.robin.facedemo.ui.components.conclusionColor
import java.io.File
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

@Composable
fun ScanScreen(
    viewModel: FaceScanViewModel,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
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
    val livenessActiveRef = remember { AtomicBoolean(false) }
    val lastLivenessSampleMs = remember { AtomicLong(0L) }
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

    LaunchedEffect(state.livenessState.isActive) {
        livenessActiveRef.set(state.livenessState.isActive)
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
                                        val intervalMs = if (livenessActiveRef.get()) 160L else 220L
                                        if (now - lastLivenessSampleMs.get() >= intervalMs) {
                                            lastLivenessSampleMs.set(now)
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

                // 实时人脸追踪四角取景框（按 PreviewView FILL_CENTER 坐标精准映射）
                state.trackedFace?.let { tracked ->
                    FaceTrackingOverlayCanvas(
                        tracked = tracked,
                        modifier = Modifier.fillMaxSize()
                    )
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
                        tint = Color.White.copy(alpha = 0.8f),
                        modifier = Modifier.size(56.dp)
                    )
                    Text(
                        text = "需要相机权限以进行实时人脸录入与识别",
                        color = Color.White,
                        style = MaterialTheme.typography.bodyLarge
                    )
                    Button(onClick = { permissionLauncher.launch(Manifest.permission.CAMERA) }) {
                        Text("授予相机权限")
                    }
                }
            }

            // 顶部悬浮状态胶囊 + 活体引导条 + 前后摄切换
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
                        color = if (state.livenessState.isActive) {
                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.94f)
                        } else {
                            MaterialTheme.colorScheme.surface.copy(alpha = 0.86f)
                        },
                        shape = RoundedCornerShape(999.dp),
                        modifier = Modifier.weight(1f, fill = false)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (state.isBusy || state.livenessState.isActive) {
                                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                            }
                            Text(
                                text = state.statusMessage,
                                style = MaterialTheme.typography.labelLarge,
                                color = if (state.livenessState.isActive) {
                                    MaterialTheme.colorScheme.onPrimaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                }
                            )
                            if (state.livenessState.isActive) {
                                IconButton(
                                    onClick = { viewModel.cancelLiveness() },
                                    modifier = Modifier.size(22.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Close,
                                        contentDescription = "取消活体检测",
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.width(8.dp))

                    Surface(
                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.86f),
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

            // 底部控制面板与识别结果卡片（含性别/年龄属性徽章）
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                state.matchResult?.let { match ->
                    val (accent, _) = conclusionColor(match.conclusion)
                    ElevatedCard(
                        shape = RoundedCornerShape(18.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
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
                                    fontWeight = FontWeight.Bold
                                )
                                if (match.matchedFace != null) {
                                    Text(
                                        text = String.format(
                                            Locale.US,
                                            "相似度 %.1f%% · 距离 %.3f",
                                            match.similarity,
                                            match.distance
                                        ),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = accent
                                    )
                                }
                                match.attributes?.let { attrs ->
                                    AttributeChip(attributes = attrs)
                                }
                            }
                            ConclusionBadge(conclusion = match.conclusion)
                        }
                    }
                }

                Surface(
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
                    shape = RoundedCornerShape(22.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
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

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            FilledTonalButton(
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
                                enabled = !state.isBusy && !state.livenessState.isActive && hasCameraPermission,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp),
                                shape = RoundedCornerShape(14.dp)
                            ) {
                                Icon(Icons.Rounded.PersonAdd, contentDescription = null)
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("录入人脸")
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
                                enabled = !state.isBusy && !state.livenessState.isActive && hasCameraPermission,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp),
                                shape = RoundedCornerShape(14.dp)
                            ) {
                                Icon(Icons.Rounded.FaceRetouchingNatural, contentDescription = null)
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(if (state.livenessEnabled) "活体识别" else "立即识别")
                            }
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
    val frameW = tracked.frameWidth.coerceAtLeast(1).toFloat()
    val frameH = tracked.frameHeight.coerceAtLeast(1).toFloat()
    val accent = if (tracked.isGoodPose) Color(0xFF22C55E) else Color(0xFFF59E0B)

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

        // Top-left bracket
        drawLine(accent, Offset(left, top + cornerLen), Offset(left, top), strokePx, StrokeCap.Round)
        drawLine(accent, Offset(left, top), Offset(left + cornerLen, top), strokePx, StrokeCap.Round)
        // Top-right bracket
        drawLine(accent, Offset(right - cornerLen, top), Offset(right, top), strokePx, StrokeCap.Round)
        drawLine(accent, Offset(right, top), Offset(right, top + cornerLen), strokePx, StrokeCap.Round)
        // Bottom-left bracket
        drawLine(accent, Offset(left, bottom - cornerLen), Offset(left, bottom), strokePx, StrokeCap.Round)
        drawLine(accent, Offset(left, bottom), Offset(left + cornerLen, bottom), strokePx, StrokeCap.Round)
        // Bottom-right bracket
        drawLine(accent, Offset(right - cornerLen, bottom), Offset(right, bottom), strokePx, StrokeCap.Round)
        drawLine(accent, Offset(right, bottom), Offset(right, bottom - cornerLen), strokePx, StrokeCap.Round)
    }
}
