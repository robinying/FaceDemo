package com.robin.facedemo.ui.settings

import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.robin.facedemo.domain.model.ThemeMode
import com.robin.facedemo.domain.model.ThresholdPreset
import com.robin.facedemo.ui.security.BiometricAuthHelper
import com.robin.facedemo.ui.security.findFragmentActivity
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.abs

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel,
    modifier: Modifier = Modifier
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val settings = state.settings
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    Scaffold(
        modifier = modifier.fillMaxSize(),
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            CenterAlignedTopAppBar(
                title = {
                    Text(
                        text = "应用设置",
                        style = MaterialTheme.typography.titleLarge
                    )
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // 1. 比对阈值设置
            ElevatedCard(
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "比对判定阈值（余弦距离）",
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            text = String.format(Locale.US, "%.2f", settings.threshold),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    Text(
                        text = "阈值越小越严格（防误识），越大越宽松（适合跨光线/侧脸场景）。默认 0.65 与 InsightFace 基准一致。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        ThresholdPreset.entries.forEach { preset ->
                            FilterChip(
                                selected = abs(settings.threshold - preset.threshold) < 0.015f,
                                onClick = { viewModel.setThreshold(preset.threshold) },
                                modifier = Modifier.weight(1f),
                                label = {
                                    Text(
                                        text = "${preset.label} ${String.format(Locale.US, "%.2f", preset.threshold)}",
                                        maxLines = 1,
                                        softWrap = false,
                                        style = MaterialTheme.typography.labelMedium
                                    )
                                }
                            )
                        }
                    }

                    Slider(
                        value = settings.threshold,
                        onValueChange = { viewModel.setThreshold(it) },
                        valueRange = 0.45f..0.80f,
                        steps = 34
                    )
                }
            }

            // 2. 隐私与安全
            ElevatedCard(
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = "隐私与安全",
                        style = MaterialTheme.typography.titleMedium
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = "人脸库生物识别锁",
                                style = MaterialTheme.typography.bodyLarge
                            )
                            Text(
                                text = "保护人脸库与人物详情页，支持指纹/锁屏密码验证，退后台超 60 秒自动重锁",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = settings.biometricLockEnabled,
                            onCheckedChange = { wantEnable ->
                                val activity = context.findFragmentActivity()
                                if (activity == null) {
                                    scope.launch {
                                        snackbarHostState.showSnackbar("当前页面暂不支持调用系统验证")
                                    }
                                    return@Switch
                                }
                                if (!BiometricAuthHelper.canAuthenticate(activity)) {
                                    scope.launch {
                                        snackbarHostState.showSnackbar("请先在系统设置中配置指纹、人脸或锁屏密码")
                                    }
                                    return@Switch
                                }
                                BiometricAuthHelper.authenticate(
                                    activity = activity,
                                    title = if (wantEnable) "开启人脸库生物识别锁" else "关闭人脸库生物识别锁",
                                    subtitle = if (wantEnable) "请验证身份以启用人脸库访问保护" else "请验证身份以解除人脸库保护",
                                    onSuccess = {
                                        viewModel.setBiometricLockEnabled(wantEnable)
                                        scope.launch {
                                            snackbarHostState.showSnackbar(
                                                if (wantEnable) "已开启人脸库生物识别锁" else "已关闭人脸库生物识别锁"
                                            )
                                        }
                                    },
                                    onError = { err ->
                                        scope.launch { snackbarHostState.showSnackbar(err) }
                                    }
                                )
                            }
                        )
                    }

                    HorizontalDivider()

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = "防截屏与后台隐私遮挡",
                                style = MaterialTheme.typography.bodyLarge
                            )
                            Text(
                                text = "开启后禁止系统截屏录屏并隐藏最近任务页预览（FLAG_SECURE）",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = settings.screenProtectionEnabled,
                            onCheckedChange = { viewModel.setScreenProtectionEnabled(it) }
                        )
                    }

                    HorizontalDivider()
                    InfoRow("云备份隔离", "已排除数据库与人脸图片")
                }
            }

            // 3. 外观与主题
            ElevatedCard(
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = "外观与主题",
                        style = MaterialTheme.typography.titleMedium
                    )

                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        ThemeMode.entries.forEachIndexed { idx, mode ->
                            SegmentedButton(
                                selected = settings.themeMode == mode,
                                onClick = { viewModel.setThemeMode(mode) },
                                shape = SegmentedButtonDefaults.itemShape(
                                    index = idx,
                                    count = ThemeMode.entries.size
                                ),
                                label = { Text(mode.label) }
                            )
                        }
                    }

                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        HorizontalDivider()
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(end = 12.dp)
                            ) {
                                Text(
                                    text = "Material You 动态取色",
                                    style = MaterialTheme.typography.bodyLarge
                                )
                                Text(
                                    text = "跟随系统壁纸自动生成配色方案",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(
                                checked = settings.dynamicColor,
                                onCheckedChange = { viewModel.setDynamicColor(it) }
                            )
                        }
                    }
                }
            }

            // 4. 端侧引擎与存储信息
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
                    Text(
                        text = "端侧推理与数据状态",
                        style = MaterialTheme.typography.titleMedium
                    )
                    InfoRow("识别模型", "InsightFace w600k_mbf (FP16 · 512D)")
                    InfoRow("属性模型", "InsightFace genderage (FP16 · 性别)")
                    InfoRow("推理引擎", "ONNX Runtime 1.24.3 + ML Kit")
                    InfoRow("本地人脸库", "Room SQLite v2 (${state.personCount} 人 · ${state.sampleCount} 样本)")
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
        }
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium
        )
    }
}
