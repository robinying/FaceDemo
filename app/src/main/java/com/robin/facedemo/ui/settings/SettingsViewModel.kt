package com.robin.facedemo.ui.settings

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.robin.facedemo.data.backup.FaceLibraryBackupManager
import com.robin.facedemo.data.backup.RestoreMode
import com.robin.facedemo.data.local.AppSettingsStore
import com.robin.facedemo.domain.model.AppSettings
import com.robin.facedemo.domain.model.ThemeMode
import com.robin.facedemo.domain.repository.FaceRepository
import com.robin.facedemo.domain.service.PrivacyLockManager
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class SettingsUiState(
    val settings: AppSettings = AppSettings(),
    val personCount: Int = 0,
    val sampleCount: Int = 0,
    val isBackupBusy: Boolean = false
)

class SettingsViewModel(
    private val settingsStore: AppSettingsStore,
    faceRepository: FaceRepository,
    private val privacyLockManager: PrivacyLockManager,
    private val backupManager: FaceLibraryBackupManager
) : ViewModel() {

    private val _isBackupBusy = MutableStateFlow(false)
    private val _events = Channel<String>(Channel.BUFFERED)
    val events: Flow<String> = _events.receiveAsFlow()

    val uiState: StateFlow<SettingsUiState> = combine(
        settingsStore.settingsFlow,
        faceRepository.facesFlow,
        _isBackupBusy
    ) { settings, faces, busy ->
        SettingsUiState(
            settings = settings,
            personCount = faces.map { it.personId }.toSet().size,
            sampleCount = faces.size,
            isBackupBusy = busy
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = SettingsUiState(settings = settingsStore.current)
    )

    fun setThreshold(threshold: Float) {
        settingsStore.updateThreshold(threshold)
    }

    fun setThemeMode(mode: ThemeMode) {
        settingsStore.updateThemeMode(mode)
    }

    fun setDynamicColor(enabled: Boolean) {
        settingsStore.updateDynamicColor(enabled)
    }

    fun setBiometricLockEnabled(enabled: Boolean) {
        settingsStore.updateBiometricLock(enabled)
        privacyLockManager.syncLockSetting(enabled)
        if (enabled) {
            privacyLockManager.markUnlocked()
        }
    }

    fun setScreenProtectionEnabled(enabled: Boolean) {
        settingsStore.updateScreenProtection(enabled)
    }

    fun exportBackup(targetUri: Uri, password: String) {
        if (_isBackupBusy.value) return
        viewModelScope.launch {
            _isBackupBusy.value = true
            try {
                val summary = backupManager.exportEncryptedBackup(targetUri, password)
                _events.trySend("已导出加密备份：${summary.personCount} 人 · ${summary.sampleCount} 样本")
            } catch (e: Exception) {
                _events.trySend("备份导出失败：${e.message}")
            } finally {
                _isBackupBusy.value = false
            }
        }
    }

    fun importBackup(sourceUri: Uri, password: String, mode: RestoreMode) {
        if (_isBackupBusy.value) return
        viewModelScope.launch {
            _isBackupBusy.value = true
            try {
                val summary = backupManager.importEncryptedBackup(sourceUri, password, mode)
                val dupSuffix = if (summary.skippedDuplicates > 0) "，跳过重复 ${summary.skippedDuplicates} 条" else ""
                _events.trySend("恢复完成：导入 ${summary.importedSamples} 条样本（涉及 ${summary.personCount} 人$dupSuffix）")
            } catch (e: Exception) {
                _events.trySend("备份恢复失败：${e.message}")
            } finally {
                _isBackupBusy.value = false
            }
        }
    }
}
