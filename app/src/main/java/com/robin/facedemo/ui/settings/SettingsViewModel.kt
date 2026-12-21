package com.robin.facedemo.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.robin.facedemo.data.local.AppSettingsStore
import com.robin.facedemo.domain.model.AppSettings
import com.robin.facedemo.domain.model.ThemeMode
import com.robin.facedemo.domain.repository.FaceRepository
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

data class SettingsUiState(
    val settings: AppSettings = AppSettings(),
    val personCount: Int = 0,
    val sampleCount: Int = 0
)

class SettingsViewModel(
    private val settingsStore: AppSettingsStore,
    faceRepository: FaceRepository
) : ViewModel() {

    val uiState: StateFlow<SettingsUiState> = combine(
        settingsStore.settingsFlow,
        faceRepository.facesFlow
    ) { settings, faces ->
        SettingsUiState(
            settings = settings,
            personCount = faces.map { it.personId }.toSet().size,
            sampleCount = faces.size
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
}
