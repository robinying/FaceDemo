package com.robin.facedemo.ui.navigation

import android.widget.Toast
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.robin.facedemo.FaceDemoApplication
import com.robin.facedemo.ui.compare.CompareScreen
import com.robin.facedemo.ui.compare.CompareViewModel
import com.robin.facedemo.ui.history.HistoryScreen
import com.robin.facedemo.ui.history.HistoryViewModel
import com.robin.facedemo.ui.list.FaceLibraryScreen
import com.robin.facedemo.ui.list.FaceListViewModel
import com.robin.facedemo.ui.list.PersonDetailScreen
import com.robin.facedemo.ui.scan.FaceScanViewModel
import com.robin.facedemo.ui.scan.ScanScreen
import com.robin.facedemo.ui.security.BiometricAuthHelper
import com.robin.facedemo.ui.security.findFragmentActivity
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

private const val ROUTE_PERSON_DETAIL = "library/person/{personId}"
private const val ROUTE_HISTORY = "history"

@Composable
fun FaceDemoApp() {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = backStackEntry?.destination
    val context = LocalContext.current
    val container = (context.applicationContext as FaceDemoApplication).container
    val factory = container.viewModelFactory
    val isLibraryLocked by container.privacyLockManager.isLibraryLocked.collectAsStateWithLifecycle()

    val libraryViewModel: FaceListViewModel = viewModel(factory = factory)

    val requestUnlock: () -> Unit = {
        val activity = context.findFragmentActivity()
        if (activity != null) {
            BiometricAuthHelper.authenticate(
                activity = activity,
                title = "解锁本地隐私数据",
                subtitle = "请验证指纹、人脸或系统锁屏密码以访问人脸库与历史记录",
                onSuccess = { container.privacyLockManager.markUnlocked() },
                onError = { msg ->
                    Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                }
            )
        }
    }

    val openHistory: () -> Unit = {
        navController.navigate(ROUTE_HISTORY) {
            launchSingleTop = true
        }
    }

    val currentRoute = currentDestination?.route
    val showBottomBar = currentRoute != ROUTE_HISTORY && currentRoute?.startsWith("library/person/") != true

    Scaffold(
        bottomBar = {
            if (showBottomBar) {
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
        }
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = TopLevelDestination.COMPARE.route,
            modifier = Modifier.padding(bottom = innerPadding.calculateBottomPadding())
        ) {
            composable(TopLevelDestination.COMPARE.route) {
                val vm: CompareViewModel = viewModel(factory = factory)
                CompareScreen(
                    viewModel = vm,
                    onOpenHistory = openHistory
                )
            }
            composable(TopLevelDestination.SCAN.route) {
                val vm: FaceScanViewModel = viewModel(factory = factory)
                ScanScreen(
                    viewModel = vm,
                    onOpenHistory = openHistory
                )
            }
            composable(TopLevelDestination.LIBRARY.route) {
                FaceLibraryScreen(
                    viewModel = libraryViewModel,
                    isLocked = isLibraryLocked,
                    onUnlockRequested = requestUnlock,
                    onPersonClick = { personId ->
                        navController.navigate("library/person/$personId")
                    }
                )
            }
            composable(
                route = ROUTE_PERSON_DETAIL,
                arguments = listOf(navArgument("personId") { type = NavType.LongType })
            ) { entry ->
                val personId = entry.arguments?.getLong("personId") ?: -1L
                PersonDetailScreen(
                    personId = personId,
                    viewModel = libraryViewModel,
                    isLocked = isLibraryLocked,
                    onUnlockRequested = requestUnlock,
                    onNavigateBack = { navController.popBackStack() }
                )
            }
            composable(TopLevelDestination.SETTINGS.route) {
                val vm: SettingsViewModel = viewModel(factory = factory)
                SettingsScreen(
                    viewModel = vm,
                    onOpenHistory = openHistory
                )
            }
            composable(ROUTE_HISTORY) {
                val vm: HistoryViewModel = viewModel(factory = factory)
                HistoryScreen(
                    viewModel = vm,
                    isLocked = isLibraryLocked,
                    onUnlockRequested = requestUnlock,
                    onNavigateBack = { navController.popBackStack() }
                )
            }
        }
    }
}
