package com.libre.metabolic.ui.navigation

import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Calculate
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.PieChart
import androidx.compose.material.icons.filled.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.navDeepLink
import com.libre.metabolic.R
import com.libre.metabolic.ui.screens.ai.AiChatScreen
import com.libre.metabolic.ui.screens.ai.AiChatViewModel
import com.libre.metabolic.ui.screens.home.HomeScreen
import com.libre.metabolic.ui.screens.home.HomeViewModel
import com.libre.metabolic.ui.screens.metrics.MetricsScreen
import com.libre.metabolic.ui.screens.metrics.MetricsViewModel
import com.libre.metabolic.ui.screens.settings.SettingsScreen
import com.libre.metabolic.ui.screens.settings.SettingsViewModel
import com.libre.metabolic.ui.screens.tools.ToolsScreen
import com.libre.metabolic.ui.screens.tools.ToolsViewModel

sealed class Screen(val route: String, val labelResId: Int, val icon: ImageVector) {
    data object Home : Screen("home", R.string.nav_home, Icons.Default.Home)
    data object Metrics : Screen("metrics", R.string.nav_metrics, Icons.Default.PieChart)
    data object Tools : Screen("tools", R.string.nav_tools, Icons.Default.Calculate)
    data object Ai : Screen("ai", R.string.nav_ai, Icons.Default.AutoAwesome)
    data object Settings : Screen("settings", R.string.nav_settings, Icons.Default.Settings)

    companion object {
        val bottomNavItems = listOf(Home, Metrics, Tools, Ai, Settings)
        fun fromRoute(route: String): Screen? = bottomNavItems.firstOrNull { it.route == route }
    }
}

@Composable
fun AppNavGraph(
    navController: NavHostController,
    modifier: Modifier = Modifier,
    onLeaveAiRoute: () -> Unit = {}
) {
    NavHost(
        navController = navController,
        startDestination = Screen.Home.route,
        modifier = modifier,
        enterTransition = {
            fadeIn(animationSpec = tween(220)) +
                slideInVertically(animationSpec = tween(220)) { it / 24 }
        },
        exitTransition = { fadeOut(animationSpec = tween(160)) },
        popEnterTransition = { fadeIn(animationSpec = tween(220)) },
        popExitTransition = { fadeOut(animationSpec = tween(160)) }
    ) {
        composable(
            route = Screen.Home.route,
            deepLinks = listOf(navDeepLink { uriPattern = "metabolic://home" })
        ) {
            val vm: HomeViewModel = hiltViewModel()
            HomeScreen(vm)
        }
        composable(
            route = Screen.Metrics.route,
            deepLinks = listOf(navDeepLink { uriPattern = "metabolic://metrics" })
        ) {
            val vm: MetricsViewModel = hiltViewModel()
            MetricsScreen(vm)
        }
        composable(
            route = Screen.Tools.route,
            deepLinks = listOf(navDeepLink { uriPattern = "metabolic://tools" })
        ) {
            val vm: ToolsViewModel = hiltViewModel()
            ToolsScreen(vm)
        }
        composable(
            route = Screen.Ai.route,
            deepLinks = listOf(navDeepLink { uriPattern = "metabolic://ai" })
        ) {
            DisposableEffect(Unit) {
                onDispose {
                    onLeaveAiRoute()
                }
            }
            val vm: AiChatViewModel = hiltViewModel()
            AiChatScreen(vm)
        }
        composable(
            route = Screen.Settings.route,
            deepLinks = listOf(navDeepLink { uriPattern = "metabolic://settings" })
        ) {
            val vm: SettingsViewModel = hiltViewModel()
            SettingsScreen(vm)
        }
    }
}
