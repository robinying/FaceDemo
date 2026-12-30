package com.robin.facedemo.domain.model

enum class ThemeMode(val label: String) {
    SYSTEM("跟随系统"),
    LIGHT("浅色"),
    DARK("深色")
}

enum class ThresholdPreset(val label: String, val threshold: Float) {
    STRICT("严格", 0.55f),
    BALANCED("标准", 0.65f),
    LENIENT("宽松", 0.72f)
}

data class AppSettings(
    val threshold: Float = 0.65f,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val dynamicColor: Boolean = false,
    val biometricLockEnabled: Boolean = false,
    val screenProtectionEnabled: Boolean = false
) {
    fun toCompareConfig(): CompareConfig = CompareConfig(threshold = threshold)
}
