package com.robin.facedemo.ui.settings

import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.robin.facedemo.data.backup.RestoreMode
import com.robin.facedemo.domain.model.ThemeMode
import com.robin.facedemo.domain.model.ThresholdPreset
import com.robin.facedemo.domain.service.BackupCrypto
import com.robin.facedemo.ui.security.BiometricAuthHelper
import com.robin.facedemo.ui.security.findFragmentActivity
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel,
    onOpenHistory: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val settings = state.settings
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    var pendingExportUri by remember { mutableStateOf<Uri?>(null) }
    var pendingImportUri by remember { mutableStateOf<Uri?>(null) }

    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri -> if (uri != null) pendingExportUri = uri }

    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri -> if (uri != null) pendingImportUri = uri }

    LaunchedEffect(viewModel) {
        viewModel.events.collect { msg ->
            snackbarHostState.showSnackbar(msg)
        }
    }

    fun guardBiometricAction(title: String, subtitle: String, onAllowed: () -> Unit) {
        if (!settings.biometricLockEnabled) {
            onAllowed()
            return
        }
        val activity = context.findFragmentActivity()
        if (activity == null) {
            scope.launch { snackbarHostState.showSnackbar("当前页面暂不支持生物识别验证") }
            return
        }
        BiometricAuthHelper.authenticate(
            activity = activity,
            title = title,
            subtitle = subtitle,
            onSuccess = onAllowed,
            onError = { err -> scope.launch { snackbarHostState.showSnackbar(err) } }
        )
    }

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

            // 2. 数据备份、迁移与历史记录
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
                        text = "数据备份与记录",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        text = "使用口令派生 AES-256-GCM 加密打包本地人脸库（.facedemo.bak），支持离线换机迁移与增量合并恢复。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilledTonalButton(
                            onClick = {
                                guardBiometricAction(
                                    title = "验证身份以导出备份",
                                    subtitle = "导出加密人脸库备份前需确认操作者身份"
                                ) {
                                    val ts = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())
                                    exportLauncher.launch("FaceDemo_Backup_$ts.facedemo.bak")
                                }
                            },
                            enabled = !state.isBackupBusy && state.sampleCount > 0,
                            contentPadding = PaddingValues(horizontal = 12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            if (state.isBackupBusy) {
                                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                            } else {
                                Icon(Icons.Rounded.Backup, contentDescription = null, modifier = Modifier.size(18.dp))
                            }
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("导出备份", maxLines = 1)
                        }

                        OutlinedButton(
                            onClick = {
                                guardBiometricAction(
                                    title = "验证身份以恢复备份",
                                    subtitle = "导入加密人脸库备份前需确认操作者身份"
                                ) {
                                    importLauncher.launch(arrayOf("*/*"))
                                }
                            },
                            enabled = !state.isBackupBusy,
                            contentPadding = PaddingValues(horizontal = 12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(Icons.Rounded.Restore, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("恢复备份", maxLines = 1)
                        }
                    }

                    HorizontalDivider()

                    OutlinedButton(
                        onClick = onOpenHistory,
                        contentPadding = PaddingValues(horizontal = 12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Rounded.History, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("查看识别与打卡历史（CSV）", maxLines = 1)
                    }
                }
            }

            // 3. 隐私与安全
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
                                text = "人脸库与历史生物识别锁",
                                style = MaterialTheme.typography.bodyLarge
                            )
                            Text(
                                text = "保护人脸库、人物详情、历史记录及加密备份，退后台超 60 秒自动重锁",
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
                                    title = if (wantEnable) "开启隐私生物识别锁" else "关闭隐私生物识别锁",
                                    subtitle = if (wantEnable) "请验证身份以启用人脸库与历史访问保护" else "请验证身份以解除隐私访问保护",
                                    onSuccess = {
                                        viewModel.setBiometricLockEnabled(wantEnable)
                                        scope.launch {
                                            snackbarHostState.showSnackbar(
                                                if (wantEnable) "已开启生物识别锁" else "已关闭生物识别锁"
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

            // 4. 外观与主题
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

            // 5. 端侧引擎与存储信息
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
                    InfoRow("本地人脸库", "Room SQLite v3 (${state.personCount} 人 · ${state.sampleCount} 样本)")
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
        }
    }

    pendingExportUri?.let { uri ->
        var password by remember(uri) { mutableStateOf("") }
        var confirmPassword by remember(uri) { mutableStateOf("") }
        val isLengthOk = password.length >= BackupCrypto.MIN_PASSWORD_LENGTH
        val isMatch = password == confirmPassword

        AlertDialog(
            onDismissRequest = { pendingExportUri = null },
            title = { Text("设置备份加密密码") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "备份文件将使用 AES-256-GCM 强制加密，请妥善牢记密码（无法找回）。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = password,
                        onValueChange = { password = it },
                        label = { Text("加密密码（至少 ${BackupCrypto.MIN_PASSWORD_LENGTH} 位）") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = confirmPassword,
                        onValueChange = { confirmPassword = it },
                        label = { Text("再次确认密码") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        isError = confirmPassword.isNotEmpty() && !isMatch,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.exportBackup(uri, password)
                        pendingExportUri = null
                    },
                    enabled = isLengthOk && isMatch
                ) {
                    Text("开始加密导出")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingExportUri = null }) {
                    Text("取消")
                }
            }
        )
    }

    pendingImportUri?.let { uri ->
        var password by remember(uri) { mutableStateOf("") }
        var mode by remember(uri) { mutableStateOf(RestoreMode.MERGE) }

        AlertDialog(
            onDismissRequest = { pendingImportUri = null },
            title = { Text("解密并恢复人脸库") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = password,
                        onValueChange = { password = it },
                        label = { Text("备份密码（至少 ${BackupCrypto.MIN_PASSWORD_LENGTH} 位）") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth()
                    )
                    RestoreMode.entries.forEach { option ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = mode == option,
                                onClick = { mode = option }
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(option.label, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                                Text(
                                    text = option.description,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.importBackup(uri, password, mode)
                        pendingImportUri = null
                    },
                    enabled = password.length >= BackupCrypto.MIN_PASSWORD_LENGTH
                ) {
                    Text(if (mode == RestoreMode.REPLACE) "覆盖恢复" else "合并恢复")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingImportUri = null }) {
                    Text("取消")
                }
            }
        )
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
