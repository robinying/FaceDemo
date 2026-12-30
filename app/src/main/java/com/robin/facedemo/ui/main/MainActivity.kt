package com.robin.facedemo.ui.main

import android.graphics.Color as AndroidColor
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.robin.facedemo.FaceDemoApplication
import com.robin.facedemo.domain.model.ThemeMode
import com.robin.facedemo.ui.navigation.FaceDemoApp
import com.robin.facedemo.ui.theme.FaceDemoTheme

class MainActivity : FragmentActivity() {

    private val appContainer
        get() = (application as FaceDemoApplication).container

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val settingsStore = appContainer.settingsStore
        applyScreenProtection(settingsStore.current.screenProtectionEnabled)

        setContent {
            val settings by settingsStore.settingsFlow.collectAsStateWithLifecycle()

            LaunchedEffect(settings.screenProtectionEnabled) {
                applyScreenProtection(settings.screenProtectionEnabled)
            }

            val darkTheme = when (settings.themeMode) {
                ThemeMode.SYSTEM -> isSystemInDarkTheme()
                ThemeMode.LIGHT -> false
                ThemeMode.DARK -> true
            }

            LaunchedEffect(darkTheme) {
                val barStyle = if (darkTheme) {
                    SystemBarStyle.dark(AndroidColor.TRANSPARENT)
                } else {
                    SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT)
                }
                enableEdgeToEdge(
                    statusBarStyle = barStyle,
                    navigationBarStyle = barStyle
                )
            }
            FaceDemoTheme(
                darkTheme = darkTheme,
                dynamicColor = settings.dynamicColor
            ) {
                FaceDemoApp()
            }
        }
    }

    override fun onStart() {
        super.onStart()
        appContainer.privacyLockManager.onAppForegrounded()
    }

    override fun onStop() {
        super.onStop()
        appContainer.privacyLockManager.onAppBackgrounded()
    }

    private fun applyScreenProtection(enabled: Boolean) {
        if (enabled) {
            window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
    }
}
