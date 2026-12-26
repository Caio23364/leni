package com.libre.metabolic.ui.screens.settings

import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.provider.OpenableColumns
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SecondaryScrollableTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.health.connect.client.PermissionController
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.libre.metabolic.R
import com.libre.metabolic.data.health.HealthConnectStatus
import com.libre.metabolic.data.local.AiProviderPreset
import com.libre.metabolic.domain.model.MetabolicProfile
import com.libre.metabolic.ui.theme.GlucoseInRange
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private data class SettingsTabEntry(val key: String, val title: String)

@Composable
private fun PasswordInputField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier
) {
    var passwordVisible by remember { mutableStateOf(false) }
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        trailingIcon = {
            IconButton(onClick = { passwordVisible = !passwordVisible }) {
                Icon(
                    imageVector = if (passwordVisible) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                    contentDescription = if (passwordVisible) {
                        stringResource(R.string.cd_hide_password)
                    } else {
                        stringResource(R.string.cd_show_password)
                    }
                )
            }
        },
        modifier = modifier,
        singleLine = true
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(viewModel: SettingsViewModel) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val uiCustom by viewModel.uiCustomization.collectAsStateWithLifecycle()
    val lifecycleOwner = LocalLifecycleOwner.current

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.checkHealthConnectStatus()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val tabs = buildList {
        add(SettingsTabEntry("sensors", stringResource(R.string.settings_tab_sensors)))
        add(SettingsTabEntry("targets", stringResource(R.string.settings_tab_targets)))
        add(SettingsTabEntry("customize", stringResource(R.string.settings_tab_customize)))
        if (uiCustom.carModuleEnabled) {
            add(SettingsTabEntry("car", stringResource(R.string.settings_tab_car)))
        }
        add(SettingsTabEntry("ai", stringResource(R.string.settings_tab_ai)))
    }
    val safeSelectedIdx = state.selectedTab.coerceIn(0, tabs.lastIndex)

    Column(modifier = Modifier.fillMaxSize()) {
        SecondaryScrollableTabRow(selectedTabIndex = safeSelectedIdx, edgePadding = 16.dp) {
            tabs.forEachIndexed { index, tab ->
                Tab(
                    selected = safeSelectedIdx == index,
                    onClick = { viewModel.selectTab(index) },
                    text = { Text(tab.title, maxLines = 1) }
                )
            }
        }

        AnimatedVisibility(
            visible = state.statusMessage != null,
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut()
        ) {
            state.statusMessage?.let { msg ->
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                ) {
                    Text(msg, modifier = Modifier.padding(12.dp), style = MaterialTheme.typography.bodyMedium)
                }
            }
        }

        when (tabs[safeSelectedIdx].key) {
            "sensors" -> SensorsSettingsTab(state = state, viewModel = viewModel)
            "targets" -> TargetsAndCalcSettingsTab(state = state, viewModel = viewModel)
            "customize" -> CustomizeAndModulesTab(viewModel = viewModel)
            "car" -> CarSettingsTab(viewModel = viewModel)
            "ai" -> AiAndSystemSettingsTab(viewModel = viewModel)
        }
    }

    val context = LocalContext.current
    state.availableUpdate?.let { update ->
        com.libre.metabolic.ui.components.UpdateChangelogDialog(
            update = update,
            onDownloadClick = {
                runCatching {
                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(update.releaseUrl)))
                }
                viewModel.dismissAvailableUpdate()
            },
            onDismiss = viewModel::dismissAvailableUpdate
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SensorsSettingsTab(state: SettingsUiState, viewModel: SettingsViewModel) {
    val libreEnabled by viewModel.libreEnabled.collectAsStateWithLifecycle()
    val savedEmail by viewModel.libreEmail.collectAsStateWithLifecycle()
    val savedPassword by viewModel.librePassword.collectAsStateWithLifecycle()
    val savedRegion by viewModel.libreRegion.collectAsStateWithLifecycle()

    val nsEnabled by viewModel.nightscoutEnabled.collectAsStateWithLifecycle()
    val savedNsUrl by viewModel.nightscoutUrl.collectAsStateWithLifecycle()
    val savedNsSecret by viewModel.nightscoutSecret.collectAsStateWithLifecycle()
    val hcEnabled by viewModel.healthConnectEnabled.collectAsStateWithLifecycle()

    var libreEmailText by remember(savedEmail) { mutableStateOf(savedEmail) }
    var librePasswordText by remember(savedPassword) { mutableStateOf(savedPassword) }
    var libreRegionText by remember(savedRegion) { mutableStateOf(savedRegion) }
    var nsUrlText by remember(savedNsUrl) { mutableStateOf(savedNsUrl) }
    var nsSecretText by remember(savedNsSecret) { mutableStateOf(savedNsSecret) }

    val hcPermissions = viewModel.healthConnectPermissions

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = PermissionController.createRequestPermissionResultContract()
    ) { granted ->
        viewModel.onHealthConnectPermissionsResult(granted)
    }

    val libreViewFileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        uri?.let { viewModel.importLibreViewFile(it) }
    }

    state.libreViewImportResult?.let { summary ->
        AlertDialog(
            onDismissRequest = viewModel::dismissLibreViewImportResult,
            title = { Text(stringResource(R.string.settings_libreview_dialog_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("${summary.fileName} (${summary.format})", style = MaterialTheme.typography.labelLarge)
                    summary.dateRange?.let {
                        Text(stringResource(R.string.settings_libreview_period, it))
                    }
                    if (summary.glucoseReadingsImported > 0) {
                        Text(stringResource(R.string.settings_libreview_glucose_count, summary.glucoseReadingsImported))
                    }
                    if (summary.calibrationReadingsImported > 0) {
                        Text(stringResource(R.string.settings_libreview_strip_count, summary.calibrationReadingsImported))
                    }
                    if (summary.mealsImported > 0) {
                        Text(stringResource(R.string.settings_libreview_meals_count, summary.mealsImported))
                    }
                    if (summary.insulinsImported > 0) {
                        Text(stringResource(R.string.settings_libreview_insulin_count, summary.insulinsImported))
                    }
                    if (summary.notesImported > 0) {
                        Text(stringResource(R.string.settings_libreview_notes_count, summary.notesImported))
                    }
                    summary.targetsUpdated?.let {
                        Text(stringResource(R.string.settings_libreview_targets_updated, it))
                    }
                    summary.reportSummary?.let {
                        Spacer(Modifier.height(4.dp))
                        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = viewModel::dismissLibreViewImportResult) {
                    Text(stringResource(android.R.string.ok))
                }
            }
        )
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // LibreLinkUp (Smooth minimize when disabled + Password eye toggle)
        item {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                modifier = Modifier
                    .fillMaxWidth()
                    .animateContentSize(animationSpec = spring(stiffness = Spring.StiffnessMediumLow))
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                            Text(
                                text = stringResource(R.string.settings_libre_title),
                                style = MaterialTheme.typography.titleMedium
                            )
                            if (!libreEnabled) {
                                Text(
                                    text = stringResource(R.string.settings_minimized_hint),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Switch(checked = libreEnabled, onCheckedChange = viewModel::setLibreEnabled)
                    }

                    AnimatedVisibility(
                        visible = libreEnabled,
                        enter = expandVertically(animationSpec = tween(260)) + fadeIn(animationSpec = tween(220)),
                        exit = shrinkVertically(animationSpec = tween(240)) + fadeOut(animationSpec = tween(180))
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = libreEmailText,
                                onValueChange = { libreEmailText = it },
                                label = { Text(stringResource(R.string.settings_libre_email)) },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                                modifier = Modifier.fillMaxWidth(),
                                singleLine = true
                            )
                            PasswordInputField(
                                value = librePasswordText,
                                onValueChange = { librePasswordText = it },
                                label = stringResource(R.string.settings_libre_password),
                                modifier = Modifier.fillMaxWidth()
                            )
                            OutlinedTextField(
                                value = libreRegionText,
                                onValueChange = { libreRegionText = it },
                                label = { Text(stringResource(R.string.settings_libre_region)) },
                                modifier = Modifier.fillMaxWidth(),
                                singleLine = true
                            )
                            Button(
                                onClick = { viewModel.saveAndSyncLibre(libreEmailText, librePasswordText, libreRegionText) },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(stringResource(R.string.settings_libre_save_sync))
                            }
                        }
                    }
                }
            }
        }

        // Nightscout (Smooth minimize when disabled + Password eye toggle)
        item {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                modifier = Modifier
                    .fillMaxWidth()
                    .animateContentSize(animationSpec = spring(stiffness = Spring.StiffnessMediumLow))
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                            Text(
                                text = stringResource(R.string.settings_ns_title),
                                style = MaterialTheme.typography.titleMedium
                            )
                            if (!nsEnabled) {
                                Text(
                                    text = stringResource(R.string.settings_minimized_hint),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Switch(checked = nsEnabled, onCheckedChange = viewModel::setNightscoutEnabled)
                    }

                    AnimatedVisibility(
                        visible = nsEnabled,
                        enter = expandVertically(animationSpec = tween(260)) + fadeIn(animationSpec = tween(220)),
                        exit = shrinkVertically(animationSpec = tween(240)) + fadeOut(animationSpec = tween(180))
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = nsUrlText,
                                onValueChange = { nsUrlText = it },
                                label = { Text(stringResource(R.string.settings_ns_url)) },
                                modifier = Modifier.fillMaxWidth(),
                                singleLine = true
                            )
                            PasswordInputField(
                                value = nsSecretText,
                                onValueChange = { nsSecretText = it },
                                label = stringResource(R.string.settings_ns_secret),
                                modifier = Modifier.fillMaxWidth()
                            )
                            Button(
                                onClick = { viewModel.saveAndSyncNightscout(nsUrlText, nsSecretText) },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(stringResource(R.string.settings_ns_save_sync))
                            }
                        }
                    }
                }
            }
        }

        // Health Connect (Smooth minimize when disabled + full status diagnostics)
        item {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                modifier = Modifier
                    .fillMaxWidth()
                    .animateContentSize(animationSpec = spring(stiffness = Spring.StiffnessMediumLow))
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                            Text(
                                text = stringResource(R.string.settings_hc_title),
                                style = MaterialTheme.typography.titleMedium
                            )
                            if (!hcEnabled) {
                                Text(
                                    text = stringResource(R.string.settings_minimized_hint),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Switch(checked = hcEnabled, onCheckedChange = viewModel::setHealthConnectEnabled)
                    }

                    AnimatedVisibility(
                        visible = hcEnabled,
                        enter = expandVertically(animationSpec = tween(260)) + fadeIn(animationSpec = tween(220)),
                        exit = shrinkVertically(animationSpec = tween(240)) + fadeOut(animationSpec = tween(180))
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text(
                                text = stringResource(R.string.settings_hc_enable),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )

                            val hcStatusLabel = when (state.healthConnectStatus) {
                                HealthConnectStatus.AVAILABLE -> stringResource(
                                    R.string.settings_hc_status_ready,
                                    state.grantedHealthConnectCount,
                                    state.totalHealthConnectCount
                                )
                                HealthConnectStatus.UPDATE_REQUIRED -> stringResource(R.string.settings_hc_status_update_needed)
                                HealthConnectStatus.UNAVAILABLE -> stringResource(R.string.settings_hc_status_unavailable)
                            }

                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    if (state.hasHealthConnectPermissions) {
                                        Icon(
                                            Icons.Default.CheckCircle,
                                            contentDescription = null,
                                            tint = GlucoseInRange,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                    Text(
                                        text = hcStatusLabel,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }

                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                when (state.healthConnectStatus) {
                                    HealthConnectStatus.AVAILABLE -> {
                                        if (!state.hasHealthConnectPermissions) {
                                            Button(onClick = {
                                                runCatching { permissionLauncher.launch(hcPermissions) }
                                                    .onFailure { viewModel.openHealthConnectSettingsOrStore() }
                                            }) {
                                                Text(stringResource(R.string.settings_hc_grant))
                                            }
                                        }
                                        OutlinedButton(onClick = viewModel::syncHealthConnectNow) {
                                            Text(stringResource(R.string.settings_hc_import_now))
                                        }
                                        OutlinedButton(onClick = viewModel::openHealthConnectSettingsOrStore) {
                                            Text(stringResource(R.string.settings_hc_manage))
                                        }
                                    }
                                    HealthConnectStatus.UPDATE_REQUIRED, HealthConnectStatus.UNAVAILABLE -> {
                                        Button(onClick = viewModel::openHealthConnectSettingsOrStore) {
                                            Text(stringResource(R.string.settings_hc_install_btn))
                                        }
                                    }
                                }
                            }

                            if (state.healthConnectPermissionDetails.isNotEmpty()) {
                                val permNames = mapOf(
                                    "glucose" to stringResource(R.string.hc_perm_glucose),
                                    "sleep" to stringResource(R.string.hc_perm_sleep),
                                    "steps" to stringResource(R.string.hc_perm_steps),
                                    "heart_rate" to stringResource(R.string.hc_perm_heart_rate),
                                    "exercise" to stringResource(R.string.hc_perm_exercise),
                                    "hrv" to stringResource(R.string.hc_perm_hrv),
                                    "weight" to stringResource(R.string.hc_perm_weight),
                                    "height" to stringResource(R.string.hc_perm_height),
                                    "background" to stringResource(R.string.hc_perm_background)
                                )
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    state.healthConnectPermissionDetails.forEach { detail ->
                                        Surface(
                                            shape = RoundedCornerShape(50),
                                            color = if (detail.granted) {
                                                GlucoseInRange.copy(alpha = 0.16f)
                                            } else {
                                                MaterialTheme.colorScheme.surfaceVariant
                                            }
                                        ) {
                                            Text(
                                                text = (if (detail.granted) "✓ " else "• ") + (permNames[detail.labelKey] ?: detail.labelKey),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = if (detail.granted) GlucoseInRange else MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // LibreView File Import (.csv / .pdf)
        item {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = stringResource(R.string.settings_libreview_import_title),
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        text = stringResource(R.string.settings_libreview_import_desc),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            enabled = !state.isImportingLibreView,
                            onClick = {
                                libreViewFileLauncher.launch(
                                    arrayOf(
                                        "text/csv",
                                        "text/comma-separated-values",
                                        "text/plain",
                                        "application/pdf",
                                        "*/*"
                                    )
                                )
                            }
                        ) {
                            if (state.isImportingLibreView) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(stringResource(R.string.settings_libreview_importing))
                            } else {
                                Text(stringResource(R.string.settings_libreview_import_btn))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TargetsAndCalcSettingsTab(state: SettingsUiState, viewModel: SettingsViewModel) {
    val alertConfig by viewModel.alertAndCalcConfig.collectAsStateWithLifecycle()
    val isSickDayActive by viewModel.isSickDayActive.collectAsStateWithLifecycle()

    var targetMinText by remember(state.targetMinInput) { mutableStateOf(state.targetMinInput) }
    var targetMaxText by remember(state.targetMaxInput) { mutableStateOf(state.targetMaxInput) }
    var hypoAlertText by remember(alertConfig.hypoAlertThreshold) {
        mutableStateOf(alertConfig.hypoAlertThreshold.toInt().toString())
    }
    var hyperAlertText by remember(alertConfig.hyperAlertThreshold) {
        mutableStateOf(alertConfig.hyperAlertThreshold.toInt().toString())
    }
    var alertsEnabled by remember(alertConfig.alertsEnabled) { mutableStateOf(alertConfig.alertsEnabled) }
    var icrText by remember(alertConfig.defaultIcr) {
        val v = alertConfig.defaultIcr
        mutableStateOf(if (v % 1.0 == 0.0) v.toInt().toString() else v.toString())
    }
    var fsiText by remember(alertConfig.defaultFsi) {
        val v = alertConfig.defaultFsi
        mutableStateOf(if (v % 1.0 == 0.0) v.toInt().toString() else v.toString())
    }
    var calcTargetText by remember(alertConfig.defaultTargetGlucose) {
        val v = alertConfig.defaultTargetGlucose
        mutableStateOf(if (v % 1.0 == 0.0) v.toInt().toString() else v.toString())
    }
    var ageText by remember(state.ageInput) { mutableStateOf(state.ageInput) }
    var weightText by remember(state.weightInput) { mutableStateOf(state.weightInput) }
    var heightText by remember(state.heightInput) { mutableStateOf(state.heightInput) }

    val previewBmi = remember(weightText, heightText) {
        val w = weightText.replace(',', '.').toDoubleOrNull()
        val rawH = heightText.replace(',', '.').toDoubleOrNull()
        val hCm = rawH?.let { if (it in 0.5..3.0) it * 100.0 else it }
        MetabolicProfile(weight = w, heightCm = hCm).bmi
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Glycemic Targets & Alerts (Smooth minimize of hyper alert field when alerts disabled)
        item {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                modifier = Modifier
                    .fillMaxWidth()
                    .animateContentSize(animationSpec = spring(stiffness = Spring.StiffnessMediumLow))
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(stringResource(R.string.settings_targets_title), style = MaterialTheme.typography.titleMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = targetMinText,
                            onValueChange = { targetMinText = it },
                            label = { Text(stringResource(R.string.settings_target_min)) },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f),
                            singleLine = true
                        )
                        OutlinedTextField(
                            value = targetMaxText,
                            onValueChange = { targetMaxText = it },
                            label = { Text(stringResource(R.string.settings_target_max)) },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f),
                            singleLine = true
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(R.string.settings_alerts_enable),
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f).padding(end = 12.dp)
                        )
                        Switch(checked = alertsEnabled, onCheckedChange = { alertsEnabled = it })
                    }
                    AnimatedVisibility(
                        visible = alertsEnabled,
                        enter = expandVertically(animationSpec = tween(240)) + fadeIn(),
                        exit = shrinkVertically(animationSpec = tween(220)) + fadeOut()
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = hypoAlertText,
                                onValueChange = { hypoAlertText = it },
                                label = { Text(stringResource(R.string.settings_hypo_alert)) },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier.weight(1f),
                                singleLine = true
                            )
                            OutlinedTextField(
                                value = hyperAlertText,
                                onValueChange = { hyperAlertText = it },
                                label = { Text(stringResource(R.string.settings_hyper_alert)) },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier.weight(1f),
                                singleLine = true
                            )
                        }
                    }
                }
            }
        }

        // Calculator Defaults
        item {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(stringResource(R.string.settings_calc_defaults_title), style = MaterialTheme.typography.titleMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = icrText,
                            onValueChange = { icrText = it },
                            label = { Text(stringResource(R.string.settings_calc_icr)) },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier.weight(1f),
                            singleLine = true
                        )
                        OutlinedTextField(
                            value = fsiText,
                            onValueChange = { fsiText = it },
                            label = { Text(stringResource(R.string.settings_calc_fsi)) },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier.weight(1f),
                            singleLine = true
                        )
                    }
                    OutlinedTextField(
                        value = calcTargetText,
                        onValueChange = { calcTargetText = it },
                        label = { Text(stringResource(R.string.settings_calc_target)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )
                }
            }
        }

        // Profile (Age, Weight, Height + Live BMI badge)
        item {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                modifier = Modifier.animateContentSize()
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(stringResource(R.string.settings_profile_title), style = MaterialTheme.typography.titleMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = ageText,
                            onValueChange = { ageText = it },
                            label = { Text(stringResource(R.string.settings_profile_age)) },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f),
                            singleLine = true
                        )
                        OutlinedTextField(
                            value = weightText,
                            onValueChange = { weightText = it },
                            label = { Text(stringResource(R.string.settings_profile_weight)) },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier.weight(1f),
                            singleLine = true
                        )
                        OutlinedTextField(
                            value = heightText,
                            onValueChange = { heightText = it },
                            label = { Text(stringResource(R.string.settings_profile_height)) },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier.weight(1f),
                            singleLine = true
                        )
                    }

                    AnimatedVisibility(visible = previewBmi != null) {
                        previewBmi?.let { bmi ->
                            val category = when {
                                bmi < 18.5 -> stringResource(R.string.bmi_underweight)
                                bmi < 25.0 -> stringResource(R.string.bmi_normal)
                                bmi < 30.0 -> stringResource(R.string.bmi_overweight)
                                else -> stringResource(R.string.bmi_obesity)
                            }
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.primaryContainer,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = stringResource(R.string.settings_bmi_label),
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer
                                    )
                                    Text(
                                        text = "$bmi kg/m² ($category)",
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer
                                    )
                                }
                            }
                        }
                    }

                    Button(
                        onClick = {
                            viewModel.saveTargetsAndCalcDefaults(
                                targetMinStr = targetMinText,
                                targetMaxStr = targetMaxText,
                                hypoAlertStr = hypoAlertText,
                                hyperAlertStr = hyperAlertText,
                                alertsEnabled = alertsEnabled,
                                icrStr = icrText,
                                fsiStr = fsiText,
                                calcTargetStr = calcTargetText,
                                ageStr = ageText,
                                weightStr = weightText,
                                heightStr = heightText
                            )
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(stringResource(R.string.settings_save_targets))
                    }
                }
            }
        }

        // Sick Day
        item {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(stringResource(R.string.settings_sick_day_title), style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        stringResource(R.string.settings_sick_day_desc),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(10.dp))
                    if (isSickDayActive) {
                        Button(onClick = { viewModel.toggleSickDay(true) }) {
                            Text(stringResource(R.string.settings_sick_day_disable))
                        }
                    } else {
                        OutlinedButton(onClick = { viewModel.toggleSickDay(false) }) {
                            Text(stringResource(R.string.settings_sick_day_enable))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CustomizeAndModulesTab(viewModel: SettingsViewModel) {
    val uiCustom by viewModel.uiCustomization.collectAsStateWithLifecycle()
    val vetoedInsights by viewModel.vetoedInsights.collectAsStateWithLifecycle()

    val navLabels = mapOf(
        "home" to stringResource(R.string.nav_home),
        "metrics" to stringResource(R.string.nav_metrics),
        "tools" to stringResource(R.string.nav_tools),
        "ai" to stringResource(R.string.nav_ai),
        "settings" to stringResource(R.string.nav_settings)
    )

    val homeSectionLabels = mapOf(
        "hero" to stringResource(R.string.custom_section_hero),
        "insights" to stringResource(R.string.custom_section_insights),
        "chart" to stringResource(R.string.custom_section_chart),
        "timeline" to stringResource(R.string.custom_section_timeline)
    )

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Modules On/Off Card
        item {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        stringResource(R.string.custom_modules_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        stringResource(R.string.custom_modules_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    ModuleToggleRow(
                        title = stringResource(R.string.custom_mod_car_title),
                        subtitle = stringResource(R.string.custom_mod_car_sub),
                        checked = uiCustom.carModuleEnabled,
                        onCheckedChange = { viewModel.updateModuleToggle("car", it) }
                    )
                    HorizontalDivider()
                    ModuleToggleRow(
                        title = stringResource(R.string.custom_mod_ai_title),
                        subtitle = stringResource(R.string.custom_mod_ai_sub),
                        checked = uiCustom.aiModuleEnabled,
                        onCheckedChange = { viewModel.updateModuleToggle("ai", it) }
                    )
                    HorizontalDivider()
                    ModuleToggleRow(
                        title = stringResource(R.string.custom_mod_patterns_title),
                        subtitle = stringResource(R.string.custom_mod_patterns_sub),
                        checked = uiCustom.patternInsightsModuleEnabled,
                        onCheckedChange = { viewModel.updateModuleToggle("patterns", it) }
                    )
                    HorizontalDivider()
                    ModuleToggleRow(
                        title = stringResource(R.string.custom_mod_barcode_title),
                        subtitle = stringResource(R.string.custom_mod_barcode_sub),
                        checked = uiCustom.barcodeModuleEnabled,
                        onCheckedChange = { viewModel.updateModuleToggle("barcode", it) }
                    )
                    HorizontalDivider()
                    ModuleToggleRow(
                        title = stringResource(R.string.custom_mod_food_search_title),
                        subtitle = stringResource(R.string.custom_mod_food_search_sub),
                        checked = uiCustom.foodSearchModuleEnabled,
                        onCheckedChange = { viewModel.updateModuleToggle("foodsearch", it) }
                    )
                    HorizontalDivider()
                    ModuleToggleRow(
                        title = stringResource(R.string.custom_mod_openfda_title),
                        subtitle = stringResource(R.string.custom_mod_openfda_sub),
                        checked = uiCustom.openFdaModuleEnabled,
                        onCheckedChange = { viewModel.updateModuleToggle("openfda", it) }
                    )
                }
            }
        }

        // Bottom Navigation Order & Visibility
        item {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        stringResource(R.string.custom_nav_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        stringResource(R.string.custom_nav_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    uiCustom.navOrder.forEachIndexed { idx, route ->
                        val isLocked = route == "home" || route == "settings"
                        val isVisible = route !in uiCustom.hiddenNavRoutes &&
                            !(route == "ai" && !uiCustom.aiModuleEnabled)
                        ReorderableToggleItem(
                            label = navLabels[route] ?: route,
                            isVisible = isVisible,
                            canToggleVisibility = !isLocked && !(route == "ai" && !uiCustom.aiModuleEnabled),
                            canMoveUp = idx > 0,
                            canMoveDown = idx < uiCustom.navOrder.lastIndex,
                            onMoveUp = { viewModel.moveNavRoute(route, -1) },
                            onMoveDown = { viewModel.moveNavRoute(route, 1) },
                            onToggleVisibility = { viewModel.toggleNavRouteVisibility(route, it) }
                        )
                    }
                }
            }
        }

        // Home Screen Sections Order & Visibility
        item {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        stringResource(R.string.custom_home_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        stringResource(R.string.custom_home_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    uiCustom.homeSectionsOrder.forEachIndexed { idx, sectionId ->
                        val isVisible = sectionId !in uiCustom.hiddenHomeSections
                        ReorderableToggleItem(
                            label = homeSectionLabels[sectionId] ?: sectionId,
                            isVisible = isVisible,
                            canToggleVisibility = true,
                            canMoveUp = idx > 0,
                            canMoveDown = idx < uiCustom.homeSectionsOrder.lastIndex,
                            onMoveUp = { viewModel.moveHomeSection(sectionId, -1) },
                            onMoveDown = { viewModel.moveHomeSection(sectionId, 1) },
                            onToggleVisibility = { viewModel.toggleHomeSectionVisibility(sectionId, it) }
                        )
                    }
                }
            }
        }

        // Vetoed Insights Management
        item {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = stringResource(R.string.custom_vetoed_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    if (vetoedInsights.isEmpty()) {
                        Text(
                            text = stringResource(R.string.custom_vetoed_empty),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        vetoedInsights.forEach { vetoed ->
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = vetoed.title?.takeIf { it.isNotBlank() } ?: vetoed.ruleKey,
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        Text(
                                            text = vetoed.text,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    TextButton(onClick = { viewModel.restoreVetoedInsight(vetoed.id) }) {
                                        Text(stringResource(R.string.custom_vetoed_restore))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Reset Button
        item {
            OutlinedButton(
                onClick = viewModel::resetCustomization,
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Default.Restore, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.size(8.dp))
                Text(stringResource(R.string.custom_reset_btn))
            }
        }
    }
}

@Composable
private fun ModuleToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun ReorderableToggleItem(
    label: String,
    isVisible: Boolean,
    canToggleVisibility: Boolean,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onToggleVisibility: (Boolean) -> Unit
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = if (isVisible) 0.7f else 0.35f),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (isVisible) FontWeight.SemiBold else FontWeight.Normal,
                color = if (isVisible) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f)
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onMoveUp, enabled = canMoveUp, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.Default.ArrowUpward, contentDescription = "Mover para cima", modifier = Modifier.size(20.dp))
                }
                IconButton(onClick = onMoveDown, enabled = canMoveDown, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.Default.ArrowDownward, contentDescription = "Mover para baixo", modifier = Modifier.size(20.dp))
                }
                if (canToggleVisibility) {
                    Switch(
                        checked = isVisible,
                        onCheckedChange = onToggleVisibility,
                        modifier = Modifier.padding(start = 6.dp)
                    )
                } else {
                    Text(
                        text = stringResource(R.string.custom_fixed_badge),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 8.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun CarSettingsTab(viewModel: SettingsViewModel) {
    val carConfig by viewModel.carConfig.collectAsStateWithLifecycle()

    var voiceAlerts by remember(carConfig.notificationsEnabled) { mutableStateOf(carConfig.notificationsEnabled) }
    var showIob by remember(carConfig.showIob) { mutableStateOf(carConfig.showIob) }
    var quickCarbText by remember(carConfig.quickCarbGrams) {
        mutableStateOf(carConfig.quickCarbGrams.toInt().toString())
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                modifier = Modifier
                    .fillMaxWidth()
                    .animateContentSize(animationSpec = spring(stiffness = Spring.StiffnessMediumLow))
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                            Text(stringResource(R.string.settings_car_title), style = MaterialTheme.typography.titleMedium)
                            if (!carConfig.moduleEnabled) {
                                Text(
                                    stringResource(R.string.settings_minimized_hint),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Switch(
                            checked = carConfig.moduleEnabled,
                            onCheckedChange = viewModel::setCarModuleEnabled
                        )
                    }

                    AnimatedVisibility(
                        visible = carConfig.moduleEnabled,
                        enter = expandVertically(animationSpec = tween(260)) + fadeIn(),
                        exit = shrinkVertically(animationSpec = tween(240)) + fadeOut()
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(stringResource(R.string.settings_car_voice_alerts), modifier = Modifier.weight(1f))
                                Switch(checked = voiceAlerts, onCheckedChange = { voiceAlerts = it })
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(stringResource(R.string.settings_car_show_iob), modifier = Modifier.weight(1f))
                                Switch(checked = showIob, onCheckedChange = { showIob = it })
                            }

                            OutlinedTextField(
                                value = quickCarbText,
                                onValueChange = { quickCarbText = it },
                                label = { Text(stringResource(R.string.settings_car_quick_carb)) },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier.fillMaxWidth(),
                                singleLine = true
                            )

                            Button(
                                onClick = { viewModel.saveCarConfig(voiceAlerts, quickCarbText, showIob) },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(stringResource(R.string.settings_car_save))
                            }
                        }
                    }
                }
            }
        }

        item {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(stringResource(R.string.settings_car_guide_title), style = MaterialTheme.typography.titleMedium)
                    Text(
                        stringResource(R.string.settings_car_guide_body),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AiAndSystemSettingsTab(viewModel: SettingsViewModel) {
    val savedPreset by viewModel.aiProviderPreset.collectAsStateWithLifecycle()
    val savedBaseUrl by viewModel.aiBaseUrl.collectAsStateWithLifecycle()
    val savedKey by viewModel.geminiApiKey.collectAsStateWithLifecycle()
    val providerKeys by viewModel.providerApiKeys.collectAsStateWithLifecycle()
    val aiAutoFallback by viewModel.aiAutoFallback.collectAsStateWithLifecycle()
    val savedModel by viewModel.geminiModel.collectAsStateWithLifecycle()
    val uiCustom by viewModel.uiCustomization.collectAsStateWithLifecycle()
    val updateCheckEnabled by viewModel.updateCheckEnabled.collectAsStateWithLifecycle()

    val ttsAutoRead by viewModel.ttsAutoRead.collectAsStateWithLifecycle()
    val ttsModel by viewModel.ttsModel.collectAsStateWithLifecycle()
    val ttsVoice by viewModel.ttsVoice.collectAsStateWithLifecycle()
    val liveModel by viewModel.liveModel.collectAsStateWithLifecycle()
    val settingsState by viewModel.uiState.collectAsStateWithLifecycle()
    val autoWeeklyBackup by viewModel.autoWeeklyBackupEnabled.collectAsStateWithLifecycle()
    val backupRetentionCount by viewModel.backupRetentionCount.collectAsStateWithLifecycle()
    val lastBackupMs by viewModel.lastBackupMs.collectAsStateWithLifecycle()
    val lastBackupSizeBytes by viewModel.lastBackupSizeBytes.collectAsStateWithLifecycle()
    val lastDbOptMs by viewModel.lastDbOptimizationMs.collectAsStateWithLifecycle()
    val lastDbSavedBytes by viewModel.lastDbSavedBytes.collectAsStateWithLifecycle()

    var selectedPreset by remember(savedPreset) { mutableStateOf(savedPreset) }
    var baseUrlText by remember(savedBaseUrl) { mutableStateOf(savedBaseUrl) }
    var apiKeyText by remember(savedKey) { mutableStateOf(savedKey) }
    var modelText by remember(savedModel) { mutableStateOf(savedModel) }
    var backupToRestore by remember { mutableStateOf<String?>(null) }
    var backupToDelete by remember { mutableStateOf<String?>(null) }

    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val backupTimeFormatter = remember {
        DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm").withZone(ZoneId.systemDefault())
    }
    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        uri?.let { fileUri ->
            scope.launch(Dispatchers.IO) {
                val maxBytes = 25 * 1024 * 1024
                val fileSize = runCatching {
                    context.contentResolver.query(fileUri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { cursor ->
                        if (cursor.moveToFirst()) {
                            val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                            if (sizeIdx >= 0) cursor.getLong(sizeIdx) else null
                        } else null
                    }
                }.getOrNull()

                if (fileSize != null && fileSize > maxBytes) {
                    withContext(Dispatchers.Main) {
                        viewModel.setStatusMessage("Arquivo de backup excede o limite máximo de 25 MB.")
                    }
                    return@launch
                }

                val bytes = context.contentResolver.openInputStream(fileUri)?.use { input ->
                    val buffer = java.io.ByteArrayOutputStream()
                    val chunk = ByteArray(8192)
                    var total = 0
                    var read: Int
                    while (input.read(chunk).also { read = it } != -1) {
                        total += read
                        if (total > maxBytes) return@use null
                        buffer.write(chunk, 0, read)
                    }
                    buffer.toByteArray()
                }
                if (bytes != null && bytes.isNotEmpty()) {
                    viewModel.importBackupBytes(bytes)
                } else if (bytes == null) {
                    withContext(Dispatchers.Main) {
                        viewModel.setStatusMessage("Arquivo de backup excede o limite máximo de 25 MB.")
                    }
                }
            }
        }
    }
    val powerManager = remember { context.getSystemService(PowerManager::class.java) }
    var isIgnoringBattery by remember {
        mutableStateOf(powerManager?.isIgnoringBatteryOptimizations(context.packageName) ?: false)
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                isIgnoringBattery = powerManager?.isIgnoringBatteryOptimizations(context.packageName) ?: false
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                modifier = Modifier
                    .fillMaxWidth()
                    .animateContentSize(animationSpec = spring(stiffness = Spring.StiffnessMediumLow))
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                            Text(stringResource(R.string.settings_ai_title), style = MaterialTheme.typography.titleMedium)
                            if (!uiCustom.aiModuleEnabled) {
                                Text(
                                    stringResource(R.string.settings_minimized_hint),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Switch(
                            checked = uiCustom.aiModuleEnabled,
                            onCheckedChange = { viewModel.updateModuleToggle("ai", it) }
                        )
                    }

                    AnimatedVisibility(
                        visible = uiCustom.aiModuleEnabled,
                        enter = expandVertically(animationSpec = tween(260)) + fadeIn(),
                        exit = shrinkVertically(animationSpec = tween(240)) + fadeOut()
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text(
                                text = stringResource(R.string.settings_ai_provider_label),
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary
                            )
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                AiProviderPreset.entries.forEach { preset ->
                                    FilterChip(
                                        selected = selectedPreset == preset,
                                        onClick = {
                                            selectedPreset = preset
                                            apiKeyText = providerKeys[preset].orEmpty()
                                            if (preset != AiProviderPreset.CUSTOM) {
                                                baseUrlText = preset.defaultBaseUrl
                                                modelText = preset.defaultModel
                                            }
                                        },
                                        label = { Text(preset.label) }
                                    )
                                }
                            }
                            OutlinedTextField(
                                value = baseUrlText,
                                onValueChange = {
                                    baseUrlText = it
                                    if (selectedPreset != AiProviderPreset.CUSTOM && it.trim() != selectedPreset.defaultBaseUrl) {
                                        selectedPreset = AiProviderPreset.CUSTOM
                                    }
                                },
                                label = { Text(stringResource(R.string.settings_ai_base_url)) },
                                placeholder = { Text("https://openrouter.ai/api/v1") },
                                modifier = Modifier.fillMaxWidth(),
                                singleLine = true
                            )
                            PasswordInputField(
                                value = apiKeyText,
                                onValueChange = { apiKeyText = it },
                                label = if (!selectedPreset.requiresApiKey) {
                                    "Chave de API (Opcional — Pollinations funciona grátis sem chave)"
                                } else {
                                    stringResource(R.string.settings_ai_key)
                                },
                                modifier = Modifier.fillMaxWidth()
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                                    Text(
                                        text = "Fallback automático entre provedores",
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium
                                    )
                                    val readyCount = AiProviderPreset.entries.count { p ->
                                        !p.requiresApiKey || !providerKeys[p].isNullOrBlank()
                                    }
                                    Text(
                                        text = "$readyCount provedor(es) pronto(s): tenta outro se o principal falhar.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Switch(
                                    checked = aiAutoFallback,
                                    onCheckedChange = viewModel::setAiAutoFallback
                                )
                            }
                            OutlinedTextField(
                                value = modelText,
                                onValueChange = { modelText = it },
                                label = { Text(stringResource(R.string.settings_ai_model)) },
                                modifier = Modifier.fillMaxWidth(),
                                singleLine = true
                            )
                            val modelSuggestions = when (selectedPreset) {
                                AiProviderPreset.OPENROUTER -> listOf(
                                    "openrouter/free",
                                    "google/gemma-4-31b-it:free",
                                    "nvidia/nemotron-3-ultra:free"
                                )
                                AiProviderPreset.GEMINI -> listOf(
                                    "gemini-3.8-flash",
                                    "gemini-3.8-flash-lite"
                                )
                                AiProviderPreset.POLLINATIONS -> listOf("openai")
                                AiProviderPreset.CUSTOM -> listOf("gpt-4o-mini", "llama-3.3-70b-versatile")
                            }
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                modelSuggestions.forEach { suggestion ->
                                    AssistChip(
                                        onClick = { modelText = suggestion },
                                        label = { Text(suggestion, style = MaterialTheme.typography.labelSmall) }
                                    )
                                }
                            }
                            Text(
                                text = stringResource(R.string.settings_ai_periodic_hint),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Button(
                                onClick = {
                                    viewModel.saveAiConfig(
                                        presetId = selectedPreset.id,
                                        baseUrl = baseUrlText,
                                        key = apiKeyText,
                                        model = modelText
                                    )
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(stringResource(R.string.settings_ai_save))
                            }
                        }
                    }
                }
            }
        }

        item {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = "Acessibilidade: Voz (TTS) & Modo Live",
                        style = MaterialTheme.typography.titleMedium
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                            Text(
                                text = "Leitura automática de respostas (TTS)",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "Lê em voz alta as respostas geradas pela Leni após a conclusão.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = ttsAutoRead,
                            onCheckedChange = { viewModel.setTtsAutoRead(it) }
                        )
                    }

                    HorizontalDivider()

                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "Modelo de Voz (TTS)",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary
                        )
                        val ttsModels = listOf(
                            "gemini-3.8-flash-lite-tts" to "Free / Rápido",
                            "gemini-3.8-flash-tts" to "Free / Estúdio",
                            "android-local" to "Offline (Nativo)"
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            ttsModels.forEach { (modelId, desc) ->
                                FilterChip(
                                    selected = ttsModel == modelId,
                                    onClick = { viewModel.setTtsModel(modelId) },
                                    label = { Text("$modelId ($desc)", style = MaterialTheme.typography.labelSmall) }
                                )
                            }
                        }
                    }

                    HorizontalDivider()

                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "Voz da Assistente",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary
                        )
                        val voices = listOf("Kore", "Aoede", "Charon", "Fenrir", "Puck")
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            voices.forEach { voice ->
                                FilterChip(
                                    selected = ttsVoice == voice,
                                    onClick = { viewModel.setTtsVoice(voice) },
                                    label = { Text(voice, style = MaterialTheme.typography.labelSmall) }
                                )
                            }
                        }
                    }

                    HorizontalDivider()

                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "Modo Live Bidirecional",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = "Modelo: $liveModel (Free Tier)",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        item {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(stringResource(R.string.settings_battery_title), style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = if (isIgnoringBattery) {
                            stringResource(R.string.settings_battery_ok)
                        } else {
                            stringResource(R.string.settings_battery_warn)
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (!isIgnoringBattery) {
                        Spacer(Modifier.height(10.dp))
                        OutlinedButton(onClick = {
                            runCatching {
                                val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                                    data = Uri.fromParts("package", context.packageName, null)
                                }
                                context.startActivity(intent)
                            }
                        }) {
                            Text(stringResource(R.string.settings_battery_btn))
                        }
                    }
                }
            }
        }

        item {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(stringResource(R.string.settings_backup_title), style = MaterialTheme.typography.titleMedium)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                            Text(
                                text = stringResource(R.string.settings_backup_auto_toggle),
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = stringResource(R.string.settings_backup_auto_sub),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = autoWeeklyBackup,
                            onCheckedChange = viewModel::setAutoWeeklyBackupEnabled
                        )
                    }

                    Text(
                        text = stringResource(R.string.settings_backup_retention_label),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        listOf(2, 4, 8).forEach { count ->
                            FilterChip(
                                selected = backupRetentionCount == count,
                                onClick = { viewModel.setBackupRetentionCount(count) },
                                label = { Text("$count") }
                            )
                        }
                    }

                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            val backupSummary = if (lastBackupMs > 0L) {
                                val kb = (lastBackupSizeBytes / 1024L).coerceAtLeast(1L)
                                stringResource(
                                    R.string.settings_backup_last_info,
                                    backupTimeFormatter.format(Instant.ofEpochMilli(lastBackupMs)),
                                    kb
                                )
                            } else {
                                stringResource(R.string.settings_backup_empty)
                            }
                            val dbSummary = if (lastDbOptMs > 0L) {
                                stringResource(
                                    R.string.settings_db_opt_last_info,
                                    backupTimeFormatter.format(Instant.ofEpochMilli(lastDbOptMs)),
                                    lastDbSavedBytes / 1024L
                                )
                            } else {
                                stringResource(R.string.settings_db_opt_pending)
                            }
                            Text(backupSummary, style = MaterialTheme.typography.bodySmall)
                            Text(
                                dbSummary,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    Button(
                        onClick = viewModel::runBackupAndOptimizeNow,
                        enabled = !settingsState.isRunningMaintenance,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        if (settingsState.isRunningMaintenance) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.width(8.dp))
                        }
                        Text(stringResource(R.string.settings_backup_run_now))
                    }

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        OutlinedButton(
                            onClick = viewModel::pruneOldBackupsNow,
                            enabled = settingsState.storedBackups.size > 1 && !settingsState.isRunningMaintenance
                        ) {
                            Text(stringResource(R.string.settings_backup_prune_old))
                        }
                        OutlinedButton(onClick = { importLauncher.launch("*/*") }) {
                            Text(stringResource(R.string.settings_backup_import))
                        }
                        OutlinedButton(onClick = viewModel::exportSettingsBackup) {
                            Text(stringResource(R.string.settings_backup_export))
                        }
                    }

                    if (settingsState.storedBackups.isNotEmpty()) {
                        HorizontalDivider()
                        settingsState.storedBackups.forEach { backup ->
                            val sizeKb = (backup.sizeBytes / 1024L).coerceAtLeast(1L)
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = backupTimeFormatter.format(Instant.ofEpochMilli(backup.createdAtMs)),
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        Text(
                                            text = "${backup.fileName} • ${sizeKb} KB",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    TextButton(onClick = { backupToRestore = backup.fileName }) {
                                        Text(stringResource(R.string.settings_backup_restore))
                                    }
                                    IconButton(onClick = { viewModel.shareStoredBackup(backup.fileName) }) {
                                        Icon(
                                            Icons.Default.Share,
                                            contentDescription = stringResource(R.string.settings_backup_share),
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                    IconButton(onClick = { backupToDelete = backup.fileName }) {
                                        Icon(
                                            Icons.Default.Delete,
                                            contentDescription = stringResource(R.string.action_delete),
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        item {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                            Text("Atualizações do Leni", style = MaterialTheme.typography.titleMedium)
                            Text(
                                "Buscar automaticamente novas versões do Leni no GitHub.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = updateCheckEnabled,
                            onCheckedChange = viewModel::setUpdateCheckEnabled
                        )
                    }
                    OutlinedButton(
                        onClick = viewModel::checkUpdateNow,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Verificar atualizações agora")
                    }
                }
            }
        }

        item {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(stringResource(R.string.settings_about_title), style = MaterialTheme.typography.titleMedium)
                    Text(
                        stringResource(R.string.brand_narrative),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(6.dp))
                    OutlinedButton(
                        onClick = viewModel::reopenOnboarding,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(stringResource(R.string.settings_reopen_onboarding))
                    }
                }
            }
        }
    }

    backupToRestore?.let { fileName ->
        AlertDialog(
            onDismissRequest = { backupToRestore = null },
            title = { Text("Restaurar backup?") },
            text = { Text("Os dados atuais do aplicativo serão substituídos pelas informações do backup \"$fileName\". Deseja continuar?") },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.restoreStoredBackup(fileName)
                        backupToRestore = null
                    }
                ) {
                    Text(stringResource(R.string.settings_backup_restore))
                }
            },
            dismissButton = {
                TextButton(onClick = { backupToRestore = null }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }

    backupToDelete?.let { fileName ->
        AlertDialog(
            onDismissRequest = { backupToDelete = null },
            title = { Text("Excluir backup?") },
            text = { Text("Deseja realmente excluir o arquivo de backup \"$fileName\"? Esta ação não pode ser desfeita.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.deleteStoredBackup(fileName)
                        backupToDelete = null
                    }
                ) {
                    Text(stringResource(R.string.action_delete))
                }
            },
            dismissButton = {
                TextButton(onClick = { backupToDelete = null }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }
}
