package com.libre.metabolic

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.draw.scale
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.hilt.navigation.compose.hiltViewModel
import com.libre.metabolic.data.local.PreferencesManager
import com.libre.metabolic.data.local.UiCustomizationConfig
import com.libre.metabolic.data.remote.GeminiAudioService
import com.libre.metabolic.ui.navigation.AppNavGraph
import com.libre.metabolic.ui.navigation.Screen
import com.libre.metabolic.ui.screens.onboarding.OnboardingScreen
import com.libre.metabolic.ui.screens.onboarding.OnboardingViewModel
import com.libre.metabolic.ui.theme.MetabolicTheme
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject
    lateinit var preferencesManager: PreferencesManager

    @Inject
    lateinit var geminiAudioService: GeminiAudioService

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }

        val action = intent?.action.orEmpty()
        val isHealthRationaleIntent = action == "androidx.health.ACTION_SHOW_PERMISSIONS_RATIONALE" ||
            action == "android.intent.action.VIEW_PERMISSION_USAGE"

        setContent {
            MetabolicTheme {
                val disclaimerAccepted by preferencesManager.disclaimerAcceptedFlow
                    .collectAsStateWithLifecycle(initialValue = null)
                val onboardingCompleted by preferencesManager.onboardingCompletedFlow
                    .collectAsStateWithLifecycle(initialValue = null)
                val uiConfig by preferencesManager.uiCustomizationFlow
                    .collectAsStateWithLifecycle(initialValue = UiCustomizationConfig())
                var showHealthPrivacyDialog by remember { mutableStateOf(isHealthRationaleIntent) }
                val scope = rememberCoroutineScope()

                when {
                    disclaimerAccepted == null || onboardingCompleted == null -> {
                        Box(modifier = Modifier.fillMaxSize())
                    }
                    disclaimerAccepted == false -> {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(MaterialTheme.colorScheme.background)
                        )
                    }
                    disclaimerAccepted == true && onboardingCompleted == false -> {
                        val onboardingVm: OnboardingViewModel = hiltViewModel()
                        OnboardingScreen(viewModel = onboardingVm)
                    }
                    else -> {
                        MetabolicMainScaffold(
                            uiConfig = uiConfig,
                            onLeaveAiRoute = {
                                if (::geminiAudioService.isInitialized) {
                                    geminiAudioService.stopLiveSession()
                                    geminiAudioService.stopSpeaking()
                                }
                            }
                        )
                    }
                }

                if (showHealthPrivacyDialog) {
                    AlertDialog(
                        onDismissRequest = { showHealthPrivacyDialog = false },
                        title = { Text(stringResource(R.string.hc_rationale_title)) },
                        text = { Text(stringResource(R.string.hc_rationale_body)) },
                        confirmButton = {
                            TextButton(onClick = { showHealthPrivacyDialog = false }) {
                                Text(stringResource(android.R.string.ok))
                            }
                        }
                    )
                }

                if (disclaimerAccepted == false) {
                    AlertDialog(
                        onDismissRequest = {},
                        properties = DialogProperties(
                            dismissOnBackPress = false,
                            dismissOnClickOutside = false
                        ),
                        title = { Text(stringResource(R.string.disclaimer_title)) },
                        text = {
                            Text(
                                "${stringResource(R.string.brand_narrative)}\n\n${stringResource(R.string.disclaimer_body)}"
                            )
                        },
                        confirmButton = {
                            Button(onClick = { scope.launch { preferencesManager.acceptDisclaimer() } }) {
                                Text(stringResource(R.string.disclaimer_confirm))
                            }
                        }
                    )
                }
            }
        }
    }
    override fun onStop() {
        super.onStop()
        if (::geminiAudioService.isInitialized) {
            geminiAudioService.stopLiveSession()
            geminiAudioService.stopSpeaking()
        }
    }

    override fun onDestroy() {
        if (::geminiAudioService.isInitialized) {
            if (isChangingConfigurations) {
                geminiAudioService.stopLiveSession()
                geminiAudioService.stopSpeaking()
            } else {
                geminiAudioService.shutdown()
            }
        }
        super.onDestroy()
    }
}

@Composable
fun MetabolicMainScaffold(
    uiConfig: UiCustomizationConfig,
    onLeaveAiRoute: () -> Unit = {}
) {
    val navController = rememberNavController()
    val visibleNavScreens = remember(uiConfig) {
        val ordered = uiConfig.navOrder.mapNotNull { Screen.fromRoute(it) }
        val filtered = ordered.filter { screen ->
            val hidden = screen.route in uiConfig.hiddenNavRoutes
            val moduleOff = (screen == Screen.Ai && !uiConfig.aiModuleEnabled)
            if (screen == Screen.Home || screen == Screen.Settings) true
            else !hidden && !moduleOff
        }
        filtered.ifEmpty { listOf(Screen.Home, Screen.Settings) }
    }

    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = navBackStackEntry?.destination
    val currentRoute = currentDestination?.route
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val imeInsets = WindowInsets.ime
    val isImeVisible by remember(density, imeInsets) {
        derivedStateOf { imeInsets.getBottom(density) > 0 }
    }
    var previousRoute by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(currentRoute) {
        if (previousRoute == Screen.Ai.route && currentRoute != Screen.Ai.route) {
            onLeaveAiRoute()
        }
        previousRoute = currentRoute
    }

    LaunchedEffect(visibleNavScreens, currentRoute) {
        if (currentRoute != null && visibleNavScreens.none { it.route == currentRoute }) {
            navController.navigate(Screen.Home.route) {
                popUpTo(navController.graph.findStartDestination().id) { inclusive = false }
                launchSingleTop = true
            }
        }
    }

    Scaffold(
        bottomBar = {
            AnimatedVisibility(visible = !(currentRoute == Screen.Ai.route && isImeVisible)) {
                NavigationBar {
                visibleNavScreens.forEach { screen ->
                    val label = stringResource(screen.labelResId)
                    val isSelected = currentDestination?.hierarchy?.any { it.route == screen.route } == true
                    val iconScale by animateFloatAsState(
                        targetValue = if (isSelected) 1.12f else 1.0f,
                        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
                        label = "nav_icon_scale"
                    )
                    NavigationBarItem(
                        icon = {
                            Icon(
                                screen.icon,
                                contentDescription = label,
                                modifier = Modifier.scale(iconScale)
                            )
                        },
                        label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        selected = isSelected,
                        onClick = {
                            if (!isSelected) {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            }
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
        }
    ) { innerPadding ->
        AppNavGraph(
            navController = navController,
            modifier = Modifier
                .padding(innerPadding)
                .consumeWindowInsets(innerPadding)
                .imePadding(),
            onLeaveAiRoute = onLeaveAiRoute
        )
    }
}
