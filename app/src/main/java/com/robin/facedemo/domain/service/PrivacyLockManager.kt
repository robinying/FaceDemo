package com.robin.facedemo.domain.service

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 纯 Kotlin 人脸库隐私锁状态管理器：
 * - 仅在开启生物识别锁时保护「人脸库」与「人物详情页」
 * - 冷启动默认锁定；验证解锁后在当前会话内有效
 * - App 退至后台达到或超过 60 秒后，回到前台自动重新锁定（使用单调时钟防篡改）
 */
class PrivacyLockManager(
    initialLockEnabled: Boolean = false,
    private val clockMs: () -> Long = { System.nanoTime() / 1_000_000L }
) {

    companion object {
        const val AUTO_RELOCK_TIMEOUT_MS = 60_000L
    }

    @Volatile
    private var lockEnabled: Boolean = initialLockEnabled

    @Volatile
    private var lastBackgroundAtMs: Long? = null

    private val _isLibraryLocked = MutableStateFlow(initialLockEnabled)
    val isLibraryLocked: StateFlow<Boolean> = _isLibraryLocked.asStateFlow()

    val isEnabled: Boolean get() = lockEnabled

    fun syncLockSetting(enabled: Boolean) {
        lockEnabled = enabled
        lastBackgroundAtMs = null
        if (!enabled) {
            _isLibraryLocked.value = false
        }
    }

    fun markUnlocked() {
        lastBackgroundAtMs = null
        _isLibraryLocked.value = false
    }

    fun lockNow() {
        if (lockEnabled) {
            lastBackgroundAtMs = null
            _isLibraryLocked.value = true
        }
    }

    fun onAppBackgrounded() {
        if (lockEnabled && !_isLibraryLocked.value) {
            lastBackgroundAtMs = clockMs()
        }
    }

    fun onAppForegrounded() {
        if (!lockEnabled) {
            lastBackgroundAtMs = null
            _isLibraryLocked.value = false
            return
        }
        val bgAt = lastBackgroundAtMs ?: return
        lastBackgroundAtMs = null
        val elapsed = (clockMs() - bgAt).coerceAtLeast(0L)
        if (elapsed >= AUTO_RELOCK_TIMEOUT_MS) {
            _isLibraryLocked.value = true
        }
    }
}
