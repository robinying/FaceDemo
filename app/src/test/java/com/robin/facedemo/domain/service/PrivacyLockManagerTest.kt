package com.robin.facedemo.domain.service

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PrivacyLockManagerTest {

    @Test
    fun `disabled lock stays unlocked across background transitions`() {
        var now = 0L
        val manager = PrivacyLockManager(initialLockEnabled = false, clockMs = { now })

        assertFalse(manager.isLibraryLocked.value)
        manager.onAppBackgrounded()
        now = 120_000L
        manager.onAppForegrounded()
        assertFalse(manager.isLibraryLocked.value)
    }

    @Test
    fun `enabled lock starts locked, stays unlocked under 60s, and relocks at or after 60s`() {
        var now = 1_000L
        val manager = PrivacyLockManager(initialLockEnabled = true, clockMs = { now })

        // Cold start locked
        assertTrue(manager.isLibraryLocked.value)

        // Unlock succeeds
        manager.markUnlocked()
        assertFalse(manager.isLibraryLocked.value)

        // Backgrounded for 59.999s -> remains unlocked
        manager.onAppBackgrounded()
        now += 59_999L
        manager.onAppForegrounded()
        assertFalse(manager.isLibraryLocked.value)

        // Backgrounded for 60s -> auto relocks
        manager.onAppBackgrounded()
        now += 60_000L
        manager.onAppForegrounded()
        assertTrue(manager.isLibraryLocked.value)
    }

    @Test
    fun `disabling lock immediately unlocks library`() {
        val manager = PrivacyLockManager(initialLockEnabled = true)
        assertTrue(manager.isLibraryLocked.value)

        manager.syncLockSetting(false)
        assertFalse(manager.isLibraryLocked.value)
    }
}
