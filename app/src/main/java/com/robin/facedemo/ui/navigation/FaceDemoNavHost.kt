package com.robin.facedemo.ui.navigation

import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Compare
import androidx.compose.material.icons.rounded.FaceRetouchingNatural
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.robin.facedemo.FaceDemoApplication
import com.robin.facedemo.ui.compare.CompareScreen
import com.robin.facedemo.ui.compare.CompareViewModel
import com.robin.facedemo.ui.list.FaceLibraryScreen
import com.robin.facedemo.ui.list.FaceListViewModel
import com.robin.facedemo.ui.scan.FaceScanViewModel
import com.robin.facedemo.ui.scan.ScanScreen
import com.robin.facedemo.ui.settings.SettingsScreen
import com.robin.facedemo.ui.settings.SettingsViewModel

enum class TopLevelDestination(
    val route: String,
    val label: String,
    val icon: ImageVector
) {
    COMPARE("compare", "照片比对", Icons.Rounded.Compare),
    SCAN("scan", "实时识别", Icons.Rounded.FaceRetouchingNatural),
    LIBRARY("library", "人脸库", Icons.Rounded.Groups),
    SETTINGS("settings", "设置", Icons.Rounded.Settings)
}

@Composable
fun FaceDemoApp() {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = backStackEntry?.destination
    val factory = (LocalContext.current.applicationContext as FaceDemoApplication).container.viewModelFactory

    Scaffold(
        bottomBar = {
            NavigationBar {
                TopLevelDestination.entries.forEach { dest ->
                    val selected = currentDestination?.hierarchy?.any { it.route == dest.route } == true
                    NavigationBarItem(
                        selected = selected,
                        onClick = {
                            navController.navigate(dest.route) {
                                popUpTo(navController.graph.findStartDestination().id) {
                                    saveState = true
                                }
                                launchSingleTop = true
                                restoreState = true
                            }
                        },
                        icon = { Icon(dest.icon, contentDescription = dest.label) },
                        label = { Text(dest.label) }
                    )
                }
            }
        }
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = TopLevelDestination.COMPARE.route,
            modifier = Modifier.padding(bottom = innerPadding.calculateBottomPadding())
        ) {
            composable(TopLevelDestination.COMPARE.route) {
                val vm: CompareViewModel = viewModel(factory = factory)
                CompareScreen(viewModel = vm)
            }
            composable(TopLevelDestination.SCAN.route) {
                val vm: FaceScanViewModel = viewModel(factory = factory)
                ScanScreen(viewModel = vm)
            }
            composable(TopLevelDestination.LIBRARY.route) {
                val vm: FaceListViewModel = viewModel(factory = factory)
                FaceLibraryScreen(viewModel = vm)
            }
            composable(TopLevelDestination.SETTINGS.route) {
                val vm: SettingsViewModel = viewModel(factory = factory)
                SettingsScreen(viewModel = vm)
            }
        }
    }
}
