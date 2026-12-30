package com.robin.facedemo.data.local

import android.content.Context
import com.robin.facedemo.domain.model.AppSettings
import com.robin.facedemo.domain.model.ThemeMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

class AppSettingsStore(context: Context) {

    companion object {
        private const val PREFS_NAME = "facedemo_settings"
        private const val KEY_THRESHOLD = "threshold"
        private const val KEY_THEME_MODE = "theme_mode"
        private const val KEY_DYNAMIC_COLOR = "dynamic_color"
        private const val KEY_BIOMETRIC_LOCK = "biometric_lock"
        private const val KEY_SCREEN_PROTECTION = "screen_protection"
    }

    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _settingsFlow = MutableStateFlow(loadInitial())
    val settingsFlow: StateFlow<AppSettings> = _settingsFlow.asStateFlow()

    val current: AppSettings get() = _settingsFlow.value

    private fun loadInitial(): AppSettings {
        val threshold = prefs.getFloat(KEY_THRESHOLD, 0.65f).coerceIn(0.45f, 0.85f)
        val themeName = prefs.getString(KEY_THEME_MODE, ThemeMode.SYSTEM.name)
        val themeMode = ThemeMode.entries.firstOrNull { it.name == themeName } ?: ThemeMode.SYSTEM
        val dynamicColor = prefs.getBoolean(KEY_DYNAMIC_COLOR, false)
        val biometricLock = prefs.getBoolean(KEY_BIOMETRIC_LOCK, false)
        val screenProtection = prefs.getBoolean(KEY_SCREEN_PROTECTION, false)
        return AppSettings(
            threshold = threshold,
            themeMode = themeMode,
            dynamicColor = dynamicColor,
            biometricLockEnabled = biometricLock,
            screenProtectionEnabled = screenProtection
        )
    }

    fun updateThreshold(threshold: Float) {
        val clamped = threshold.coerceIn(0.45f, 0.85f)
        prefs.edit().putFloat(KEY_THRESHOLD, clamped).apply()
        _settingsFlow.update { it.copy(threshold = clamped) }
    }

    fun updateThemeMode(mode: ThemeMode) {
        prefs.edit().putString(KEY_THEME_MODE, mode.name).apply()
        _settingsFlow.update { it.copy(themeMode = mode) }
    }

    fun updateDynamicColor(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_DYNAMIC_COLOR, enabled).apply()
        _settingsFlow.update { it.copy(dynamicColor = enabled) }
    }

    fun updateBiometricLock(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_BIOMETRIC_LOCK, enabled).apply()
        _settingsFlow.update { it.copy(biometricLockEnabled = enabled) }
    }

    fun updateScreenProtection(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_SCREEN_PROTECTION, enabled).apply()
        _settingsFlow.update { it.copy(screenProtectionEnabled = enabled) }
    }
}
