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
import androidx.compose.material.icons.rounded.FaceRetouchingNatural
import androidx.compose.material.icons.rounded.PersonAdd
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
import androidx.compose.ui.graphics.Color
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
import com.robin.facedemo.ui.components.ConclusionBadge
import com.robin.facedemo.ui.components.conclusionColor
import java.io.File
import java.util.Locale
import java.util.concurrent.Executors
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
                                        // 保存最新无滤镜原帧供 ML Kit + ONNX 录入/识别
                                        val prevClean = latestCleanFrame.getAndSet(upright)
                                        prevClean?.recycle()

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

                // 开启非原图滤镜时，在 PreviewView 上层叠加实时滤镜画面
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

            // 顶部悬浮状态胶囊 + 前后摄切换按钮
            Row(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(top = 12.dp, start = 16.dp, end = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Surface(
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.86f),
                    shape = RoundedCornerShape(999.dp),
                    modifier = Modifier.weight(1f, fill = false)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (state.isBusy) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                        }
                        Text(
                            text = state.statusMessage,
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurface
                        )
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

            // 底部控制面板与结果卡片
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                state.matchResult?.let { match ->
                    match.matchedFace?.let { matched ->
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
                                AsyncImage(
                                    model = File(matched.imagePath),
                                    contentDescription = matched.name,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .size(54.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = matched.name,
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold
                                    )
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
                                ConclusionBadge(conclusion = match.conclusion)
                            }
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
                                enabled = !state.isBusy && hasCameraPermission,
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
                                    val snapshot = copyLatestFrame(latestCleanFrame)
                                    if (snapshot != null) {
                                        viewModel.recognizeFromFrame(snapshot)
                                    } else {
                                        viewModel.setStatus("尚未获取到相机画面，请稍候")
                                    }
                                },
                                enabled = !state.isBusy && hasCameraPermission,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp),
                                shape = RoundedCornerShape(14.dp)
                            ) {
                                Icon(Icons.Rounded.FaceRetouchingNatural, contentDescription = null)
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("立即识别")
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
