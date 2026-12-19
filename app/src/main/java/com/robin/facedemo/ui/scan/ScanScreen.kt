package com.robin.facedemo.ui.scan

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.view.SurfaceView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.FaceRetouchingNatural
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import com.robin.facedemo.ui.components.ConclusionBadge
import com.robin.facedemo.ui.components.conclusionColor
import com.robin.facedemo.ui.widget.PortraitCameraView
import org.opencv.android.CameraBridgeViewBase
import org.opencv.android.OpenCVLoader
import org.opencv.android.Utils
import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc
import java.io.File
import java.util.Locale

@Composable
fun ScanScreen(
    modifier: Modifier = Modifier,
    viewModel: FaceScanViewModel = viewModel()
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

    var openCvReady by remember { mutableStateOf(false) }
    var showEnrollDialog by remember { mutableStateOf(false) }
    var pendingEnrollBitmap by remember { mutableStateOf<Bitmap?>(null) }

    val frameHolder = remember { CameraFrameHolder() }
    var cameraViewRef by remember { mutableStateOf<PortraitCameraView?>(null) }

    LaunchedEffect(state.selectedFilter) {
        frameHolder.currentFilter = state.selectedFilter
    }

    LaunchedEffect(hasCameraPermission) {
        if (hasCameraPermission) {
            openCvReady = OpenCVLoader.initDebug()
            if (!openCvReady) {
                viewModel.setStatus("OpenCV 相机初始化失败")
            }
        } else {
            permissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    LaunchedEffect(state.snackbarMessage) {
        state.snackbarMessage?.let { msg ->
            snackbarHostState.showSnackbar(msg)
            viewModel.consumeSnackbar()
        }
    }

    DisposableEffect(lifecycleOwner, cameraViewRef, openCvReady, hasCameraPermission) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    if (hasCameraPermission && openCvReady) {
                        cameraViewRef?.enableView()
                    }
                }
                Lifecycle.Event.ON_PAUSE -> {
                    cameraViewRef?.disableView()
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            cameraViewRef?.disableView()
            frameHolder.release()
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
            if (hasCameraPermission && openCvReady) {
                AndroidView(
                    factory = { ctx ->
                        PortraitCameraView(ctx, CameraBridgeViewBase.CAMERA_ID_FRONT).apply {
                            visibility = SurfaceView.VISIBLE
                            setCvCameraViewListener(frameHolder)
                            enableView()
                            cameraViewRef = this
                        }
                    },
                    modifier = Modifier.fillMaxSize()
                )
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
                        text = if (!hasCameraPermission) "需要相机权限以进行实时人脸录入与识别" else "正在初始化相机…",
                        color = Color.White,
                        style = MaterialTheme.typography.bodyLarge
                    )
                    if (!hasCameraPermission) {
                        Button(onClick = { permissionLauncher.launch(Manifest.permission.CAMERA) }) {
                            Text("授予相机权限")
                        }
                    }
                }
            }

            // 顶部悬浮状态胶囊
            Surface(
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.86f),
                shape = RoundedCornerShape(999.dp),
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .statusBarsPadding()
                    .padding(top = 12.dp, start = 16.dp, end = 16.dp)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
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
                                    val bmp = frameHolder.captureLatestPortraitBitmap()
                                    if (bmp != null) {
                                        pendingEnrollBitmap?.recycle()
                                        pendingEnrollBitmap = bmp
                                        showEnrollDialog = true
                                    } else {
                                        viewModel.setStatus("尚未获取到相机画面，请稍候")
                                    }
                                },
                                enabled = !state.isBusy && hasCameraPermission && openCvReady,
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
                                    val bmp = frameHolder.captureLatestPortraitBitmap()
                                    if (bmp != null) {
                                        viewModel.recognizeFromFrame(bmp)
                                    } else {
                                        viewModel.setStatus("尚未获取到相机画面，请稍候")
                                    }
                                },
                                enabled = !state.isBusy && hasCameraPermission && openCvReady,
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

/**
 * 承载 OpenCV 相机预览与 5 种实时艺术滤镜，同时线程安全地缓存未加滤镜的竖屏原图帧，
 * 供 ML Kit + ONNX Runtime 执行精准 5 点对齐与 512 维特征提取。
 */
private class CameraFrameHolder : CameraBridgeViewBase.CvCameraViewListener2 {

    @Volatile
    var currentFilter: CameraFilterType = CameraFilterType.NONE

    private val lock = Any()
    private var mRgba: Mat? = null
    private var mFiltered: Mat? = null
    private var latestCleanPortrait: Mat? = null
    private var cartoonLut: Mat? = null

    private fun getOrCreateCartoonLut(): Mat {
        cartoonLut?.let { if (!it.empty()) return it }
        val table = ByteArray(256) { i ->
            // 柔和赛璐璐色阶量化：约 10 阶色块与原色 65/35 混合，保留过渡自然感
            val q = ((i / 24) * 24 + 12).coerceAtMost(255)
            val blended = (q * 0.65 + i * 0.35).toInt().coerceIn(0, 255)
            blended.toByte()
        }
        return Mat(1, 256, CvType.CV_8U).apply {
            put(0, 0, table)
            cartoonLut = this
        }
    }

    override fun onCameraViewStarted(width: Int, height: Int) {
        mRgba = Mat()
        mFiltered = Mat()
    }

    override fun onCameraViewStopped() {
        release()
    }

    override fun onCameraFrame(inputFrame: CameraBridgeViewBase.CvCameraViewFrame): Mat {
        val rgba = inputFrame.rgba()
        val portrait = mRgba ?: return rgba
        Core.rotate(rgba, portrait, Core.ROTATE_90_COUNTERCLOCKWISE)
        // 前置摄像头水平镜像，符合自拍直觉
        Core.flip(portrait, portrait, 1)

        synchronized(lock) {
            if (latestCleanPortrait == null) {
                latestCleanPortrait = portrait.clone()
            } else {
                portrait.copyTo(latestCleanPortrait!!)
            }
        }

        val filter = currentFilter
        if (filter == CameraFilterType.NONE) return portrait
        val dst = mFiltered ?: Mat().also { mFiltered = it }
        return applyFilter(portrait, dst, filter)
    }

    fun captureLatestPortraitBitmap(): Bitmap? {
        synchronized(lock) {
            val mat = latestCleanPortrait ?: return null
            if (mat.empty()) return null
            val bmp = Bitmap.createBitmap(mat.cols(), mat.rows(), Bitmap.Config.ARGB_8888)
            Utils.matToBitmap(mat, bmp)
            return bmp
        }
    }

    fun release() {
        synchronized(lock) {
            latestCleanPortrait?.release()
            latestCleanPortrait = null
        }
        mRgba?.release()
        mFiltered?.release()
        cartoonLut?.release()
        mRgba = null
        mFiltered = null
        cartoonLut = null
    }

    private fun applyFilter(src: Mat, dst: Mat, filter: CameraFilterType): Mat {
        when (filter) {
            CameraFilterType.CARTOON -> {
                // 1. 0.5x 降采样 + 3 次迭代双边滤波：兼顾 30fps 流畅度与强平面色块感
                val rgb = Mat()
                Imgproc.cvtColor(src, rgb, Imgproc.COLOR_RGBA2RGB)
                val smallSize = Size((src.cols() * 0.5).coerceAtLeast(1.0), (src.rows() * 0.5).coerceAtLeast(1.0))
                val smallA = Mat()
                Imgproc.resize(rgb, smallA, smallSize, 0.0, 0.0, Imgproc.INTER_AREA)
                rgb.release()

                val smallB = Mat()
                Imgproc.bilateralFilter(smallA, smallB, 7, 50.0, 50.0)
                Imgproc.bilateralFilter(smallB, smallA, 7, 50.0, 50.0)
                Imgproc.bilateralFilter(smallA, smallB, 7, 50.0, 50.0)
                smallA.release()

                // 2. LUT 快速色阶量化 + HSV 饱和度/明度增强（在半分辨率上处理，速度提升 4 倍）
                val quantized = Mat()
                Core.LUT(smallB, getOrCreateCartoonLut(), quantized)
                smallB.release()

                val hsv = Mat()
                Imgproc.cvtColor(quantized, hsv, Imgproc.COLOR_RGB2HSV)
                quantized.release()

                val channels = ArrayList<Mat>(3)
                Core.split(hsv, channels)
                Core.multiply(channels[1], org.opencv.core.Scalar(1.28), channels[1])
                Core.multiply(channels[2], org.opencv.core.Scalar(1.05), channels[2])
                Core.merge(channels, hsv)
                channels.forEach { it.release() }

                val vividSmall = Mat()
                Imgproc.cvtColor(hsv, vividSmall, Imgproc.COLOR_HSV2RGB)
                hsv.release()

                val colorFull = Mat()
                Imgproc.resize(vividSmall, colorFull, src.size(), 0.0, 0.0, Imgproc.INTER_LINEAR)
                vividSmall.release()

                // 3. 干净漫画描边：中值降噪 + 高阈值 C=7.0 去麻点 + 柔化深炭描边融合
                val gray = Mat()
                Imgproc.cvtColor(src, gray, Imgproc.COLOR_RGBA2GRAY)
                Imgproc.medianBlur(gray, gray, 7)

                val edges = Mat()
                Imgproc.adaptiveThreshold(
                    gray, edges, 255.0,
                    Imgproc.ADAPTIVE_THRESH_MEAN_C, Imgproc.THRESH_BINARY, 9, 7.0
                )
                gray.release()
                Imgproc.medianBlur(edges, edges, 3)

                val edgesRgb = Mat()
                Imgproc.cvtColor(edges, edgesRgb, Imgproc.COLOR_GRAY2RGB)
                edges.release()

                val maskedRgb = Mat()
                Core.bitwise_and(colorFull, edgesRgb, maskedRgb)
                edgesRgb.release()

                // 与色块图做 85/15 融合，线条呈柔和深炭色而非生硬纯黑
                val cartoonRgb = Mat()
                Core.addWeighted(maskedRgb, 0.85, colorFull, 0.15, 0.0, cartoonRgb)
                maskedRgb.release()
                colorFull.release()

                Imgproc.cvtColor(cartoonRgb, dst, Imgproc.COLOR_RGB2RGBA)
                cartoonRgb.release()
            }
            CameraFilterType.SKETCH -> {
                val gray = Mat()
                Imgproc.cvtColor(src, gray, Imgproc.COLOR_RGBA2GRAY)
                val inverted = Mat()
                Core.bitwise_not(gray, inverted)
                val blurred = Mat()
                Imgproc.GaussianBlur(inverted, blurred, Size(21.0, 21.0), 0.0)
                val invertedBlurred = Mat()
                Core.bitwise_not(blurred, invertedBlurred)
                val sketch = Mat()
                Core.divide(gray, invertedBlurred, sketch, 256.0)
                Imgproc.cvtColor(sketch, dst, Imgproc.COLOR_GRAY2RGBA)
                gray.release()
                inverted.release()
                blurred.release()
                invertedBlurred.release()
                sketch.release()
            }
            CameraFilterType.OIL -> {
                val rgb = Mat()
                Imgproc.cvtColor(src, rgb, Imgproc.COLOR_RGBA2RGB)
                val small = Mat()
                Imgproc.resize(rgb, small, Size(src.cols() * 0.25, src.rows() * 0.25))
                rgb.release()
                val filtered = Mat()
                Imgproc.pyrMeanShiftFiltering(small, filtered, 10.0, 20.0)
                small.release()
                val large = Mat()
                Imgproc.resize(filtered, large, src.size())
                filtered.release()
                Imgproc.cvtColor(large, dst, Imgproc.COLOR_RGB2RGBA)
                large.release()
            }
            CameraFilterType.SEPIA -> {
                val kernel = Mat(4, 4, CvType.CV_32F)
                kernel.put(0, 0, 0.189, 0.769, 0.393, 0.0)
                kernel.put(1, 0, 0.168, 0.686, 0.349, 0.0)
                kernel.put(2, 0, 0.131, 0.534, 0.272, 0.0)
                kernel.put(3, 0, 0.000, 0.000, 0.000, 1.0)
                Core.transform(src, dst, kernel)
                kernel.release()
            }
            CameraFilterType.NONE -> src.copyTo(dst)
        }
        return dst
    }
}
