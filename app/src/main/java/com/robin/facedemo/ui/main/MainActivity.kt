package com.robin.facedemo.ui.main

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.robin.facedemo.ui.navigation.FaceDemoApp
import com.robin.facedemo.ui.theme.FaceDemoTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            FaceDemoTheme {
                FaceDemoApp()
            }
        }
    }
}
