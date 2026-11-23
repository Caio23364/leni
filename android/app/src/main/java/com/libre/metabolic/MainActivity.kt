package com.libre.metabolic

import android.Manifest
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Calculate
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.PieChart
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.window.DialogProperties
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.libre.metabolic.data.local.PreferencesManager
import com.libre.metabolic.ui.screens.ai.AiChatScreen
import com.libre.metabolic.ui.screens.ai.AiChatViewModel
import com.libre.metabolic.ui.screens.home.HomeScreen
import com.libre.metabolic.ui.screens.home.HomeViewModel
import com.libre.metabolic.ui.screens.metrics.MetricsScreen
import com.libre.metabolic.ui.screens.metrics.MetricsViewModel
import com.libre.metabolic.ui.screens.settings.SettingsScreen
import com.libre.metabolic.ui.screens.settings.SettingsViewModel
import com.libre.metabolic.ui.screens.tools.ToolsScreen
import com.libre.metabolic.ui.theme.MetabolicTheme
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch
import javax.inject.Inject

sealed class Screen(val route: String, val label: String, val icon: ImageVector) {
    data object Home : Screen("home", "Home", Icons.Default.Home)
    data object Metrics : Screen("metrics", "Métricas", Icons.Default.PieChart)
    data object Tools : Screen("tools", "Guia", Icons.Default.Calculate)
    data object Ai : Screen("ai", "Assistente", Icons.Default.AutoAwesome)
    data object Settings : Screen("settings", "Configs", Icons.Default.Settings)
}

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject
    lateinit var preferencesManager: PreferencesManager

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }

        setContent {
            MetabolicTheme {
                val disclaimerAccepted by preferencesManager.disclaimerAcceptedFlow
                    .collectAsStateWithLifecycle(initialValue = true)
                val scope = rememberCoroutineScope()

                MetabolicMainScaffold()

                if (!disclaimerAccepted) {
                    AlertDialog(
                        onDismissRequest = {},
                        properties = DialogProperties(
                            dismissOnBackPress = false,
                            dismissOnClickOutside = false
                        ),
                        title = { Text("Caráter Educacional e Responsabilidade Médica") },
                        text = {
                            Text(
                                "Os cálculos, estimativas de dose e informações exibidas neste aplicativo têm finalidade exclusivamente educacional. Eles não substituem a orientação da sua equipe de saúde. As doses de insulina devem seguir sempre a prescrição médica."
                            )
                        },
                        confirmButton = {
                            Button(onClick = { scope.launch { preferencesManager.acceptDisclaimer() } }) {
                                Text("Entendi e Concordo")
                            }
                        }
                    )
                }
            }
        }
    }
}

@Composable
fun MetabolicMainScaffold() {
    val navController = rememberNavController()
    val items = listOf(Screen.Home, Screen.Metrics, Screen.Tools, Screen.Ai, Screen.Settings)

    Scaffold(
        bottomBar = {
            NavigationBar {
                val navBackStackEntry by navController.currentBackStackEntryAsState()
                val currentDestination = navBackStackEntry?.destination
                items.forEach { screen ->
                    NavigationBarItem(
                        icon = { Icon(screen.icon, contentDescription = screen.label) },
                        label = { Text(screen.label) },
                        selected = currentDestination?.hierarchy?.any { it.route == screen.route } == true,
                        onClick = {
                            navController.navigate(screen.route) {
                                popUpTo(navController.graph.findStartDestination().id) {
                                    saveState = true
                                }
                                launchSingleTop = true
                                restoreState = true
                            }
                        }
                    )
                }
            }
        }
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = Screen.Home.route,
            modifier = Modifier.padding(innerPadding)
        ) {
            composable(Screen.Home.route) {
                val vm: HomeViewModel = hiltViewModel()
                HomeScreen(vm)
            }
            composable(Screen.Metrics.route) {
                val vm: MetricsViewModel = hiltViewModel()
                MetricsScreen(vm)
            }
            composable(Screen.Tools.route) {
                ToolsScreen()
            }
            composable(Screen.Ai.route) {
                val vm: AiChatViewModel = hiltViewModel()
                AiChatScreen(vm)
            }
            composable(Screen.Settings.route) {
                val vm: SettingsViewModel = hiltViewModel()
                SettingsScreen(vm)
            }
        }
    }
}
