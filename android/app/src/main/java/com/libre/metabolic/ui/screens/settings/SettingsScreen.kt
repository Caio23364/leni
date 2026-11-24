package com.libre.metabolic.ui.screens.settings

import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SecondaryScrollableTabRow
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.PermissionController
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.BloodGlucoseRecord
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.HeartRateVariabilityRmssdRecord
import androidx.health.connect.client.records.SleepSessionRecord
import androidx.health.connect.client.records.WeightRecord
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.libre.metabolic.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(viewModel: SettingsViewModel) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val tabs = listOf(
        stringResource(R.string.settings_tab_sensors),
        stringResource(R.string.settings_tab_targets),
        stringResource(R.string.settings_tab_car),
        stringResource(R.string.settings_tab_ai)
    )

    LaunchedEffect(Unit) {
        viewModel.checkHealthConnectStatus()
    }

    Column(modifier = Modifier.fillMaxSize()) {
        SecondaryScrollableTabRow(selectedTabIndex = state.selectedTab, edgePadding = 16.dp) {
            tabs.forEachIndexed { index, title ->
                Tab(
                    selected = state.selectedTab == index,
                    onClick = { viewModel.selectTab(index) },
                    text = { Text(title, maxLines = 1) }
                )
            }
        }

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

        when (state.selectedTab) {
            0 -> SensorsSettingsTab(state = state, viewModel = viewModel)
            1 -> TargetsAndCalcSettingsTab(state = state, viewModel = viewModel)
            2 -> CarSettingsTab(viewModel = viewModel)
            3 -> AiAndSystemSettingsTab(viewModel = viewModel)
        }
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

    val context = LocalContext.current
    val hcPermissions = viewModel.healthConnectPermissions

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = PermissionController.createRequestPermissionResultContract()
    ) { granted ->
        viewModel.checkHealthConnectStatus()
        if (granted.isEmpty()) {
            runCatching {
                context.startActivity(Intent(HealthConnectClient.ACTION_HEALTH_CONNECT_SETTINGS))
            }
        }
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
        // LibreLinkUp
        item {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(R.string.settings_libre_title),
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.weight(1f).padding(end = 12.dp)
                        )
                        Switch(checked = libreEnabled, onCheckedChange = viewModel::setLibreEnabled)
                    }
                    OutlinedTextField(
                        value = libreEmailText,
                        onValueChange = { libreEmailText = it },
                        label = { Text(stringResource(R.string.settings_libre_email)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = librePasswordText,
                        onValueChange = { librePasswordText = it },
                        label = { Text(stringResource(R.string.settings_libre_password)) },
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = libreRegionText,
                        onValueChange = { libreRegionText = it },
                        label = { Text(stringResource(R.string.settings_libre_region)) },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )
                    Button(onClick = { viewModel.saveAndSyncLibre(libreEmailText, librePasswordText, libreRegionText) }) {
                        Text(stringResource(R.string.settings_libre_save_sync))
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
                                    modifier = Modifier.size(16.dp).padding(end = 4.dp),
                                    strokeWidth = 2.dp
                                )
                                Text(stringResource(R.string.settings_libreview_importing))
                            } else {
                                Text(stringResource(R.string.settings_libreview_import_btn))
                            }
                        }
                    }
                }
            }
        }

        // Nightscout
        item {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(R.string.settings_ns_title),
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.weight(1f).padding(end = 12.dp)
                        )
                        Switch(checked = nsEnabled, onCheckedChange = viewModel::setNightscoutEnabled)
                    }
                    OutlinedTextField(
                        value = nsUrlText,
                        onValueChange = { nsUrlText = it },
                        label = { Text(stringResource(R.string.settings_ns_url)) },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = nsSecretText,
                        onValueChange = { nsSecretText = it },
                        label = { Text(stringResource(R.string.settings_ns_secret)) },
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )
                    Button(onClick = { viewModel.saveAndSyncNightscout(nsUrlText, nsSecretText) }) {
                        Text(stringResource(R.string.settings_ns_save_sync))
                    }
                }
            }
        }

        // Health Connect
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
                        Text(
                            text = stringResource(R.string.settings_hc_title),
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.weight(1f).padding(end = 12.dp)
                        )
                        Switch(checked = hcEnabled, onCheckedChange = viewModel::setHealthConnectEnabled)
                    }
                    Text(
                        text = stringResource(R.string.settings_hc_enable),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (state.isHealthConnectAvailable && !state.hasHealthConnectPermissions) {
                            Button(onClick = {
                                runCatching { permissionLauncher.launch(hcPermissions) }
                                    .onFailure {
                                        runCatching {
                                            context.startActivity(Intent(HealthConnectClient.ACTION_HEALTH_CONNECT_SETTINGS))
                                        }
                                    }
                            }) {
                                Text(stringResource(R.string.settings_hc_grant))
                            }
                        }
                        OutlinedButton(onClick = viewModel::syncHealthConnectNow) {
                            Text(stringResource(R.string.settings_hc_import_now))
                        }
                        OutlinedButton(onClick = {
                            runCatching {
                                context.startActivity(Intent(HealthConnectClient.ACTION_HEALTH_CONNECT_SETTINGS))
                            }
                        }) {
                            Text(stringResource(R.string.settings_hc_manage))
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
                    Text(stringResource(R.string.settings_about_title), style = MaterialTheme.typography.titleMedium)
                    Text(
                        stringResource(R.string.brand_narrative),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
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
    var hyperAlertText by remember(alertConfig.hyperAlertThreshold) {
        mutableStateOf(alertConfig.hyperAlertThreshold.toInt().toString())
    }
    var alertsEnabled by remember(alertConfig.alertsEnabled) { mutableStateOf(alertConfig.alertsEnabled) }
    var icrText by remember(alertConfig.defaultIcr) { mutableStateOf(alertConfig.defaultIcr.toInt().toString()) }
    var fsiText by remember(alertConfig.defaultFsi) { mutableStateOf(alertConfig.defaultFsi.toInt().toString()) }
    var calcTargetText by remember(alertConfig.defaultTargetGlucose) {
        mutableStateOf(alertConfig.defaultTargetGlucose.toInt().toString())
    }
    var ageText by remember(state.ageInput) { mutableStateOf(state.ageInput) }
    var weightText by remember(state.weightInput) { mutableStateOf(state.weightInput) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Glycemic Targets & Alerts
        item {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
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
                    OutlinedTextField(
                        value = hyperAlertText,
                        onValueChange = { hyperAlertText = it },
                        label = { Text(stringResource(R.string.settings_hyper_alert)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )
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
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f),
                            singleLine = true
                        )
                        OutlinedTextField(
                            value = fsiText,
                            onValueChange = { fsiText = it },
                            label = { Text(stringResource(R.string.settings_calc_fsi)) },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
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

        // Profile & Save
        item {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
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
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f),
                            singleLine = true
                        )
                    }
                    Button(
                        onClick = {
                            viewModel.saveTargetsAndCalcDefaults(
                                targetMinStr = targetMinText,
                                targetMaxStr = targetMaxText,
                                hyperAlertStr = hyperAlertText,
                                alertsEnabled = alertsEnabled,
                                icrStr = icrText,
                                fsiStr = fsiText,
                                calcTargetStr = calcTargetText,
                                ageStr = ageText,
                                weightStr = weightText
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
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(stringResource(R.string.settings_car_title), style = MaterialTheme.typography.titleMedium)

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
                }
            }
        }
    }
}

@Composable
private fun AiAndSystemSettingsTab(viewModel: SettingsViewModel) {
    val savedKey by viewModel.geminiApiKey.collectAsStateWithLifecycle()
    val savedModel by viewModel.geminiModel.collectAsStateWithLifecycle()

    var apiKeyText by remember(savedKey) { mutableStateOf(savedKey) }
    var modelText by remember(savedModel) { mutableStateOf(savedModel) }

    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        uri?.let { fileUri ->
            scope.launch(Dispatchers.IO) {
                val content = context.contentResolver.openInputStream(fileUri)?.bufferedReader()?.use { r -> r.readText() }
                if (!content.isNullOrBlank()) {
                    viewModel.importSettingsBackup(content)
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
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(stringResource(R.string.settings_ai_title), style = MaterialTheme.typography.titleMedium)
                    OutlinedTextField(
                        value = apiKeyText,
                        onValueChange = { apiKeyText = it },
                        label = { Text(stringResource(R.string.settings_ai_key)) },
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = modelText,
                        onValueChange = { modelText = it },
                        label = { Text(stringResource(R.string.settings_ai_model)) },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )
                    Button(onClick = { viewModel.saveGeminiConfig(apiKeyText, modelText) }) {
                        Text(stringResource(R.string.settings_ai_save))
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
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.settings_backup_title), style = MaterialTheme.typography.titleMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = viewModel::exportSettingsBackup, modifier = Modifier.weight(1f)) {
                            Text(stringResource(R.string.settings_backup_export))
                        }
                        OutlinedButton(onClick = { importLauncher.launch("*/*") }, modifier = Modifier.weight(1f)) {
                            Text(stringResource(R.string.settings_backup_import))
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
                    Text(stringResource(R.string.settings_about_title), style = MaterialTheme.typography.titleMedium)
                    Text(
                        stringResource(R.string.brand_narrative),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}
