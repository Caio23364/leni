package com.libre.metabolic.ui.screens.onboarding

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Calculate
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Insights
import androidx.compose.material.icons.filled.Medication
import androidx.compose.material.icons.filled.PieChart
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Sensors
import androidx.compose.material.icons.filled.WaterDrop
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.libre.metabolic.R
import com.libre.metabolic.data.local.AiProviderPreset
import com.libre.metabolic.ui.components.BarcodeScannerDialog
import com.libre.metabolic.ui.components.VoiceInputBar
import com.libre.metabolic.ui.components.VoiceMicIconButton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.pow
import kotlin.math.roundToInt

@Composable
fun OnboardingScreen(viewModel: OnboardingViewModel) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var step by remember { mutableIntStateOf(0) }
    val totalSteps = 4

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding()
        ) {
            // Top bar with progress and Skip
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = stringResource(R.string.onboarding_step_label, step + 1, totalSteps),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.SemiBold
                )
                TextButton(onClick = { viewModel.completeOnboarding(saveInputs = true) }) {
                    Text(stringResource(R.string.onboarding_skip))
                }
            }

            LinearProgressIndicator(
                progress = { (step + 1).toFloat() / totalSteps.toFloat() },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .height(6.dp)
                    .clip(RoundedCornerShape(3.dp))
            )

            // Main step content
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                AnimatedContent(
                    targetState = step,
                    label = "onboarding_step_anim"
                ) { currentStep ->
                    when (currentStep) {
                        0 -> OnboardingWelcomeStep()
                        1 -> OnboardingProfileStep(state = state, viewModel = viewModel)
                        2 -> OnboardingInsulinStep(state = state, viewModel = viewModel)
                        else -> OnboardingAiAndTourStep(state = state, viewModel = viewModel)
                    }
                }
            }

            // Bottom navigation buttons
            Surface(
                tonalElevation = 2.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (step > 0) {
                        OutlinedButton(
                            onClick = { step -= 1 },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.onboarding_back))
                        }
                    } else {
                        Spacer(Modifier.weight(1f))
                    }

                    Button(
                        onClick = {
                            if (step < totalSteps - 1) {
                                step += 1
                            } else {
                                viewModel.completeOnboarding(saveInputs = true)
                            }
                        },
                        enabled = !state.isSaving,
                        modifier = Modifier.weight(1.4f)
                    ) {
                        Text(
                            if (step < totalSteps - 1) stringResource(R.string.onboarding_next)
                            else stringResource(R.string.onboarding_finish)
                        )
                        if (step < totalSteps - 1) {
                            Spacer(Modifier.width(6.dp))
                            Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = null, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun OnboardingWelcomeStep() {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .background(MaterialTheme.colorScheme.primaryContainer, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.WaterDrop,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(30.dp)
                )
            }
            Column {
                Text(
                    text = stringResource(R.string.onboarding_welcome_title),
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = stringResource(R.string.onboarding_welcome_subtitle),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        OnboardingGuideCard(
            icon = Icons.Default.Sensors,
            title = stringResource(R.string.onboarding_guide1_title),
            body = stringResource(R.string.onboarding_guide1_body)
        )
        OnboardingGuideCard(
            icon = Icons.Default.Insights,
            title = stringResource(R.string.onboarding_guide2_title),
            body = stringResource(R.string.onboarding_guide2_body)
        )
        OnboardingGuideCard(
            icon = Icons.Default.AutoAwesome,
            title = stringResource(R.string.onboarding_guide3_title),
            body = stringResource(R.string.onboarding_guide3_body)
        )
    }
}

@Composable
private fun OnboardingGuideCard(
    icon: ImageVector,
    title: String,
    body: String
) {
    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.Top
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f), RoundedCornerShape(12.dp)),
                contentAlignment = Alignment.Center
            ) {
                Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            }
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OnboardingProfileStep(
    state: OnboardingUiState,
    viewModel: OnboardingViewModel
) {
    val weight = state.weightInput.replace(',', '.').toDoubleOrNull()
    val rawHeight = state.heightInput.replace(',', '.').toDoubleOrNull()
    val heightCm = rawHeight?.let { if (it in 0.5..3.0) it * 100.0 else it }
    val liveBmi = if (weight != null && heightCm != null && weight > 0 && heightCm > 50) {
        ((weight / (heightCm / 100.0).pow(2)) * 10.0).roundToInt() / 10.0
    } else null

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text(
            text = stringResource(R.string.onboarding_profile_title),
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold
        )
        Text(
            text = stringResource(R.string.onboarding_profile_subtitle),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Card(
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = state.ageInput,
                        onValueChange = { viewModel.updateProfileInputs(age = it) },
                        label = { Text(stringResource(R.string.settings_profile_age)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = state.weightInput,
                        onValueChange = { viewModel.updateProfileInputs(weight = it) },
                        label = { Text(stringResource(R.string.settings_profile_weight)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = state.heightInput,
                        onValueChange = { viewModel.updateProfileInputs(height = it) },
                        label = { Text(stringResource(R.string.settings_profile_height)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }

                liveBmi?.let { bmi ->
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Default.Favorite, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                            Text(
                                text = stringResource(R.string.onboarding_live_bmi, bmi.toString()),
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }
        }

        Card(
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(stringResource(R.string.onboarding_targets_title), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    val presets = listOf(
                        Triple(stringResource(R.string.onboarding_target_standard), "70", "180"),
                        Triple(stringResource(R.string.onboarding_target_tight), "70", "140"),
                        Triple(stringResource(R.string.onboarding_target_gentle), "80", "200")
                    )
                    presets.forEach { (label, minVal, maxVal) ->
                        val selected = state.targetMinInput == minVal && state.targetMaxInput == maxVal
                        FilterChip(
                            selected = selected,
                            onClick = { viewModel.updateProfileInputs(targetMin = minVal, targetMax = maxVal) },
                            label = { Text(label) }
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = state.targetMinInput,
                        onValueChange = { viewModel.updateProfileInputs(targetMin = it) },
                        label = { Text(stringResource(R.string.settings_target_min)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = state.targetMaxInput,
                        onValueChange = { viewModel.updateProfileInputs(targetMax = it) },
                        label = { Text(stringResource(R.string.settings_target_max)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OnboardingInsulinStep(
    state: OnboardingUiState,
    viewModel: OnboardingViewModel
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var showBarcodeScanner by remember { mutableStateOf(false) }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        uri?.let { selectedUri ->
            scope.launch {
                val tempFile = withContext(Dispatchers.IO) {
                    val now = System.currentTimeMillis()
                    val targetFile = File(context.cacheDir, "insulin_$now.jpg")
                    context.contentResolver.openInputStream(selectedUri)?.use { input ->
                        targetFile.outputStream().use { output -> input.copyTo(output) }
                    }
                    targetFile
                }
                viewModel.analyzeInsulinPhoto(tempFile)
            }
        }
    }

    val rapidPresets = listOf(
        "NovoRapid" to "rapid_asparte",
        "Fiasp" to "rapid_fiasp",
        "Humalog" to "rapid_lispro",
        "Lyumjev" to "rapid_lyumjev",
        "Apidra" to "rapid_glulisina",
        "Regular (SUS)" to "rapid_regular"
    )
    val basalPresets = listOf(
        "Lantus / Basaglar" to "basal_glargina_u100",
        "Tresiba" to "basal_degludeca",
        "Toujeo" to "basal_glargina_u300",
        "NPH (SUS)" to "basal_nph",
        "Levemir" to "basal_detemir",
        "Soliqua" to "basal_soliqua",
        "Xultophy" to "basal_xultophy"
    )

    val isStandardRapid = rapidPresets.any { state.rapidName.contains(it.first.substringBefore(" "), ignoreCase = true) }
    var showCustomRapidForm by remember { mutableStateOf(!isStandardRapid && state.usesRapid) }
    var customRapidName by remember(state.rapidName) {
        mutableStateOf(if (!isStandardRapid && state.usesRapid) state.rapidName else "")
    }
    var customRapidDuration by remember { mutableStateOf("240") }
    var customRapidUnits by remember { mutableStateOf("300") }

    val isStandardBasal = basalPresets.any { state.basalName.contains(it.first.substringBefore(" "), ignoreCase = true) }
    var showCustomBasalForm by remember { mutableStateOf(!isStandardBasal && state.usesBasal) }
    var customBasalName by remember(state.basalName) {
        mutableStateOf(if (!isStandardBasal && state.usesBasal) state.basalName else "")
    }
    var customBasalDuration by remember { mutableStateOf("24") }
    var customBasalUnits by remember { mutableStateOf("300") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text(
            text = stringResource(R.string.onboarding_insulin_title),
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold
        )
        Text(
            text = stringResource(R.string.onboarding_insulin_subtitle),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        // Photo & Barcode Actions Card
        Card(
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f))
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "Identificação Rápida de Insulina",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onPrimaryContainer
                )
                Text(
                    text = "Tire uma foto ou leia o código de barras da embalagem para preencher o tipo, marca e dosagem automaticamente via IA.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f)
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Button(
                        onClick = { photoPickerLauncher.launch("image/*") },
                        modifier = Modifier.weight(1f),
                        enabled = !state.isInsulinScanning
                    ) {
                        Icon(Icons.Default.AddPhotoAlternate, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Fotografar caixa", style = MaterialTheme.typography.labelMedium)
                    }
                    OutlinedButton(
                        onClick = { showBarcodeScanner = true },
                        modifier = Modifier.weight(1f),
                        enabled = !state.isInsulinScanning
                    ) {
                        Icon(Icons.Default.QrCodeScanner, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Ler código", style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }

        // Scanning / Result Feedback Card
        if (state.isInsulinScanning) {
            Card(
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.5.dp)
                    Text(
                        text = state.insulinScanMessage ?: "Identificando insulina com IA...",
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }
        } else if (state.insulinScanMessage != null) {
            Card(
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f))
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(Icons.Default.CheckCircle, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                    Text(
                        text = state.insulinScanMessage,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(
                        onClick = viewModel::dismissInsulinScanNotice,
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(Icons.Default.Close, contentDescription = "Fechar", modifier = Modifier.size(16.dp))
                    }
                }
            }
        } else if (state.insulinScanError != null) {
            Card(
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.7f))
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(Icons.Default.ErrorOutline, contentDescription = null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(20.dp))
                    Text(
                        text = state.insulinScanError,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(
                        onClick = viewModel::dismissInsulinScanNotice,
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(Icons.Default.Close, contentDescription = "Fechar", modifier = Modifier.size(16.dp))
                    }
                }
            }
        }

        // Rapid Insulin Card
        Card(
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Default.Medication, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Text(stringResource(R.string.onboarding_rapid_label), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                }
                if (state.usesRapid) {
                    Text(
                        text = "Selecionada: ${state.rapidName}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    rapidPresets.forEach { (label, id) ->
                        val selected = state.usesRapid && !showCustomRapidForm && state.rapidName.contains(label.substringBefore(" "), ignoreCase = true)
                        FilterChip(
                            selected = selected,
                            onClick = {
                                showCustomRapidForm = false
                                viewModel.selectRapidPreset(id)
                            },
                            label = { Text(label) }
                        )
                    }
                    FilterChip(
                        selected = state.usesRapid && showCustomRapidForm,
                        onClick = {
                            showCustomRapidForm = true
                            if (!state.usesRapid) {
                                viewModel.saveCustomRapidInsulin(
                                    customRapidName.ifBlank { "Insulina Rápida Personalizada" },
                                    customRapidDuration.toIntOrNull() ?: 240,
                                    customRapidUnits.toDoubleOrNull() ?: 300.0
                                )
                            }
                        },
                        label = { Text("Outra / Personalizada") }
                    )
                    FilterChip(
                        selected = !state.usesRapid,
                        onClick = {
                            showCustomRapidForm = false
                            viewModel.selectRapidPreset(null)
                        },
                        label = { Text(stringResource(R.string.onboarding_none_insulin)) }
                    )
                }

                // Custom Rapid Insulin Entry Form
                if (state.usesRapid && showCustomRapidForm) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "Configurar Insulina Rápida/Prandial Personalizada",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold
                            )
                            OutlinedTextField(
                                value = customRapidName,
                                onValueChange = { customRapidName = it },
                                trailingIcon = {
                                    VoiceMicIconButton(
                                        onTranscribed = { spoken ->
                                            customRapidName = "$customRapidName $spoken".trim()
                                        }
                                    )
                                },
                                label = { Text("Nome da Insulina Rápida") },
                                placeholder = { Text("Ex: Humalog Mix / FiAsp Cartucho") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(
                                    value = customRapidDuration,
                                    onValueChange = { customRapidDuration = it },
                                    label = { Text("Duração (min)") },
                                    placeholder = { Text("240 (4h)") },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                                OutlinedTextField(
                                    value = customRapidUnits,
                                    onValueChange = { customRapidUnits = it },
                                    label = { Text("Unidades/Caneta") },
                                    placeholder = { Text("300") },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            Button(
                                onClick = {
                                    viewModel.saveCustomRapidInsulin(
                                        name = customRapidName.ifBlank { "Insulina Rápida Personalizada" },
                                        durationMinutes = customRapidDuration.toIntOrNull() ?: 240,
                                        unitsPerContainer = customRapidUnits.toDoubleOrNull() ?: 300.0
                                    )
                                },
                                enabled = customRapidName.isNotBlank(),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("Salvar Insulina Rápida Personalizada")
                            }
                        }
                    }
                }
            }
        }

        // Basal Insulin Card
        Card(
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(stringResource(R.string.onboarding_basal_label), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                if (state.usesBasal) {
                    Text(
                        text = "Selecionada: ${state.basalName}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    basalPresets.forEach { (label, id) ->
                        val selected = state.usesBasal && !showCustomBasalForm && state.basalName.contains(label.substringBefore(" "), ignoreCase = true)
                        FilterChip(
                            selected = selected,
                            onClick = {
                                showCustomBasalForm = false
                                viewModel.selectBasalPreset(id)
                            },
                            label = { Text(label) }
                        )
                    }
                    FilterChip(
                        selected = state.usesBasal && showCustomBasalForm,
                        onClick = {
                            showCustomBasalForm = true
                            if (!state.usesBasal) {
                                viewModel.saveCustomBasalInsulin(
                                    customBasalName.ifBlank { "Insulina Basal Personalizada" },
                                    customBasalDuration.toIntOrNull() ?: 24,
                                    customBasalUnits.toDoubleOrNull() ?: 300.0
                                )
                            }
                        },
                        label = { Text("Outra / Personalizada") }
                    )
                    FilterChip(
                        selected = !state.usesBasal,
                        onClick = {
                            showCustomBasalForm = false
                            viewModel.selectBasalPreset(null)
                        },
                        label = { Text(stringResource(R.string.onboarding_none_insulin)) }
                    )
                }

                // Custom Basal Insulin Entry Form
                if (state.usesBasal && showCustomBasalForm) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "Configurar Insulina Basal Personalizada",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold
                            )
                            OutlinedTextField(
                                value = customBasalName,
                                onValueChange = { customBasalName = it },
                                trailingIcon = {
                                    VoiceMicIconButton(
                                        onTranscribed = { spoken ->
                                            customBasalName = "$customBasalName $spoken".trim()
                                        }
                                    )
                                },
                                label = { Text("Nome da Insulina Basal") },
                                placeholder = { Text("Ex: Glargina Biossimilar") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(
                                    value = customBasalDuration,
                                    onValueChange = { customBasalDuration = it },
                                    label = { Text("Duração (horas)") },
                                    placeholder = { Text("24") },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                                OutlinedTextField(
                                    value = customBasalUnits,
                                    onValueChange = { customBasalUnits = it },
                                    label = { Text("Unidades/Caneta") },
                                    placeholder = { Text("300") },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            Button(
                                onClick = {
                                    viewModel.saveCustomBasalInsulin(
                                        name = customBasalName.ifBlank { "Insulina Basal Personalizada" },
                                        durationHours = customBasalDuration.toIntOrNull() ?: 24,
                                        unitsPerContainer = customBasalUnits.toDoubleOrNull() ?: 300.0
                                    )
                                },
                                enabled = customBasalName.isNotBlank(),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("Salvar Insulina Basal Personalizada")
                            }
                        }
                    }
                }

                if (state.usesBasal) {
                    OutlinedTextField(
                        value = state.basalDailyUnitsInput,
                        onValueChange = viewModel::updateBasalDailyUnitsInput,
                        label = { Text(stringResource(R.string.onboarding_basal_daily_label)) },
                        placeholder = { Text("Ex: 18") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
    }

    if (showBarcodeScanner) {
        BarcodeScannerDialog(
            onBarcodeDetected = { code ->
                showBarcodeScanner = false
                viewModel.lookupInsulinBarcode(code)
            },
            onDismiss = { showBarcodeScanner = false }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OnboardingAiAndTourStep(
    state: OnboardingUiState,
    viewModel: OnboardingViewModel
) {
    var apiKeyDraft by remember(state.aiApiKey) { mutableStateOf(state.aiApiKey) }
    var selectedPreset by remember(state.aiPreset) { mutableStateOf(state.aiPreset) }
    var chatInput by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text(
            text = stringResource(R.string.onboarding_ai_title),
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold
        )
        Text(
            text = stringResource(R.string.onboarding_ai_subtitle),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        if (state.aiApiKey.isBlank() && state.aiPreset.requiresApiKey) {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(stringResource(R.string.onboarding_ai_connect_title), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(AiProviderPreset.GEMINI, AiProviderPreset.OPENROUTER, AiProviderPreset.POLLINATIONS).forEach { preset ->
                            FilterChip(
                                selected = selectedPreset == preset,
                                onClick = { selectedPreset = preset },
                                label = { Text(preset.label) }
                            )
                        }
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = apiKeyDraft,
                            onValueChange = { apiKeyDraft = it },
                            placeholder = { Text(stringResource(R.string.ai_no_key_placeholder)) },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        Button(
                            onClick = { viewModel.saveApiConfig(selectedPreset, apiKeyDraft) },
                            enabled = apiKeyDraft.isNotBlank() || !selectedPreset.requiresApiKey
                        ) {
                            Text(stringResource(R.string.action_save))
                        }
                    }
                }
            }
        } else {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Default.AutoAwesome, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Text(
                            text = stringResource(R.string.onboarding_ai_ready),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                    }

                    val promptChips = listOf(
                        stringResource(R.string.onboarding_chip_profile_label) to stringResource(R.string.onboarding_chip_profile_prompt),
                        stringResource(R.string.onboarding_chip_stock_label) to stringResource(R.string.onboarding_chip_stock_prompt),
                        stringResource(R.string.onboarding_chip_alerts_label) to stringResource(R.string.onboarding_chip_alerts_prompt)
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        promptChips.forEach { (label, prompt) ->
                            AssistChip(
                                onClick = {
                                    if (prompt.endsWith(" ")) {
                                        chatInput = prompt
                                    } else {
                                        viewModel.sendAiMessage(prompt)
                                    }
                                },
                                label = { Text(label, style = MaterialTheme.typography.labelMedium) }
                            )
                        }
                    }

                    state.aiMessages.forEach { msg ->
                        val isUser = msg.role == "user"
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = if (isUser) Alignment.End else Alignment.Start,
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            if (!isUser && msg.executedTools.isNotEmpty()) {
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    msg.executedTools.forEach { toolLabel ->
                                        Surface(
                                            shape = RoundedCornerShape(10.dp),
                                            color = MaterialTheme.colorScheme.primaryContainer
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                                            ) {
                                                Icon(Icons.Default.CheckCircle, contentDescription = null, modifier = Modifier.size(12.dp))
                                                Text(toolLabel, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold)
                                            }
                                        }
                                    }
                                }
                            }
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = if (isUser) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant
                            ) {
                                Text(
                                    text = msg.content,
                                    modifier = Modifier.padding(10.dp),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = if (isUser) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }

                    if (state.isAiSending) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                            Text(stringResource(R.string.ai_analyzing), style = MaterialTheme.typography.bodySmall)
                        }
                    }

                    state.aiError?.let { err ->
                        Text(err, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    }

                    VoiceInputBar(
                        value = chatInput,
                        onValueChange = { chatInput = it },
                        onSend = {
                            viewModel.sendAiMessage(chatInput)
                            chatInput = ""
                        },
                        onVoiceTranscribedAndSend = { transcript ->
                            viewModel.sendAiMessage(transcript)
                        },
                        placeholder = stringResource(R.string.onboarding_ai_input_hint),
                        sendEnabled = !state.isAiSending,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }

        // Quick Tour of the 4 tabs
        Card(
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f))
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.onboarding_tour_title), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                TourRow(Icons.Default.Home, stringResource(R.string.nav_home), stringResource(R.string.onboarding_tour_home))
                TourRow(Icons.Default.PieChart, stringResource(R.string.nav_metrics), stringResource(R.string.onboarding_tour_metrics))
                TourRow(Icons.Default.Calculate, stringResource(R.string.nav_tools), stringResource(R.string.onboarding_tour_tools))
                TourRow(Icons.Default.AutoAwesome, stringResource(R.string.nav_ai), stringResource(R.string.onboarding_tour_ai))
            }
        }
    }
}

@Composable
private fun TourRow(icon: ImageVector, title: String, desc: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
        Column {
            Text(title, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
            Text(desc, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
