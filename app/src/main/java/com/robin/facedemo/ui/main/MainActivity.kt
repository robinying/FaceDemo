package com.robin.facedemo.ui.main

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.robin.facedemo.FaceDemoApplication
import com.robin.facedemo.domain.model.ThemeMode
import com.robin.facedemo.ui.navigation.FaceDemoApp
import com.robin.facedemo.ui.theme.FaceDemoTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val settingsStore = (application as FaceDemoApplication).container.settingsStore

        setContent {
            val settings by settingsStore.settingsFlow.collectAsStateWithLifecycle()
            val darkTheme = when (settings.themeMode) {
                ThemeMode.SYSTEM -> isSystemInDarkTheme()
                ThemeMode.LIGHT -> false
                ThemeMode.DARK -> true
            }
            FaceDemoTheme(
                darkTheme = darkTheme,
                dynamicColor = settings.dynamicColor
            ) {
                FaceDemoApp()
            }
        }
    }
}
