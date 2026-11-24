package com.libre.metabolic.ui.screens.tools

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SecondaryScrollableTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.libre.metabolic.ui.components.BarcodeScannerDialog

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ToolsScreen(viewModel: ToolsViewModel) {
    LaunchedEffect(Unit) {
        viewModel.refreshDefaultsAndIob()
    }
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val tabs = listOf("Calculadora", "Insulinas", "Sensores", "Bulas")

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

        when (state.selectedTab) {
            0 -> MealCalculatorTab(state = state, viewModel = viewModel)
            1 -> InsulinsInfoTab()
            2 -> SensorsInfoTab()
            3 -> MedicationsInfoTab(state = state, viewModel = viewModel)
        }
    }
}

@Composable
private fun MealCalculatorTab(state: ToolsUiState, viewModel: ToolsViewModel) {
    var showScanner by remember { mutableStateOf(false) }
    val focusManager = LocalFocusManager.current

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Text("Calculadora de Insulina para Refeições", style = MaterialTheme.typography.titleLarge)
        }

        item {
            OutlinedButton(
                onClick = { showScanner = true },
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Default.QrCodeScanner, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Escanear Código de Barras (Open Food Facts)")
            }
        }

        if (state.isScanningLookup) {
            item { CircularProgressIndicator(modifier = Modifier.size(24.dp)) }
        }

        state.scannerError?.let { err ->
            item { Text(err, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
        }

        state.scannedProduct?.let { prod ->
            item {
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(prod.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        if (prod.brand.isNotBlank()) {
                            Text(prod.brand, style = MaterialTheme.typography.bodySmall)
                        }
                        Text(
                            text = "Por 100g: ${prod.carbsPer100g}g carbs (${prod.netCarbsPer100g}g líq.) • Açúcar: ${prod.sugarsPer100g}g • Fibra: ${prod.fiberPer100g}g • Prot: ${prod.proteinsPer100g}g",
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Spacer(Modifier.height(6.dp))
                        Button(onClick = viewModel::registerScannedProductAsMeal) {
                            Text("Registrar Refeição no Diário")
                        }
                        state.mealSavedMessage?.let { msg ->
                            Text(msg, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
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
                    OutlinedTextField(
                        value = state.carbsInput,
                        onValueChange = viewModel::updateCarbs,
                        label = { Text("Carboidratos da refeição (g)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = state.icrInput,
                        onValueChange = viewModel::updateIcr,
                        label = { Text("Razão Insulina/Carb (g por 1U)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = state.glucoseInput,
                        onValueChange = viewModel::updateGlucose,
                        label = { Text("Glicemia Atual (mg/dL) - Opcional") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = state.targetInput,
                            onValueChange = viewModel::updateTarget,
                            label = { Text("Alvo (mg/dL)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f),
                            singleLine = true
                        )
                        OutlinedTextField(
                            value = state.fsiInput,
                            onValueChange = viewModel::updateFsi,
                            label = { Text("Fator Sensib.") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f),
                            singleLine = true
                        )
                    }
                    Button(
                        onClick = { focusManager.clearFocus() },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Calcular Dose")
                    }
                }
            }
        }

        item {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.primaryContainer,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text("Dose Estimada (Educacional)", style = MaterialTheme.typography.labelMedium)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "${state.totalBolus} U",
                        style = MaterialTheme.typography.displaySmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "Refeição: ${state.mealBolus}U • Correção: ${state.correctionBolus}U (IOB descontado: ${state.activeInsulinDeducted}U)",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    if (state.isHighDoseWarning) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "⚠️ Dose estimada elevada (≥15U). Confira os valores e siga sua prescrição médica.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "⚠️ Estimativa exclusivamente educacional. Siga sempre a prescrição médica.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }

    if (showScanner) {
        BarcodeScannerDialog(
            onBarcodeDetected = { code ->
                showScanner = false
                viewModel.lookupBarcode(code)
            },
            onDismiss = { showScanner = false }
        )
    }
}

@Composable
private fun MedicationsInfoTab(state: ToolsUiState, viewModel: ToolsViewModel) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text("Consulta de Medicamentos (OpenFDA)", style = MaterialTheme.typography.titleLarge)
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = state.medicationQuery,
                    onValueChange = viewModel::updateMedicationQuery,
                    label = { Text("Ex: metformin, prednisone") },
                    modifier = Modifier.weight(1f),
                    singleLine = true
                )
                Button(onClick = viewModel::searchMedication) {
                    Icon(Icons.Default.Search, contentDescription = "Buscar")
                }
            }
        }
        if (state.isLookingUpMedication) {
            item { CircularProgressIndicator(modifier = Modifier.size(24.dp)) }
        }
        state.medicationError?.let { err ->
            item { Text(err, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
        }
        state.medicationInfo?.let { info ->
            item {
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(info.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Text(info.glycemicNote, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
                        Text(info.summary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

@Composable
private fun InsulinsInfoTab() {
    val insulins = listOf(
        Triple("Ultrarrápida (Lispro, Asparte, Glulisina)", "Início: 10–15 min • Pico: 1–2h • Duração: 3–5h", "Indicada para cobertura imediata de refeições e correções rápidas de hiperglicemia."),
        Triple("Rápida (Regular)", "Início: 30 min • Pico: 2–3h • Duração: 5–8h", "Requer aplicação cerca de 30 minutos antes das refeições."),
        Triple("Intermediária (NPH)", "Início: 1–2h • Pico: 4–8h • Duração: 12–18h", "Insulina basal com pico de ação pronunciado; atenção ao risco de hipoglicemia no pico."),
        Triple("Basal Longa / Ultralonga (Glargina, Detemir, Degludeca)", "Início: 1–2h • Sem pico • Duração: 24–42h", "Mantém a glicemia estável nos períodos de jejum e entre refeições.")
    )

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item { Text("Guia de Insulinas", style = MaterialTheme.typography.titleLarge) }
        items(insulins.size) { idx ->
            val (title, timing, desc) = insulins[idx]
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(timing, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                    Text(desc, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun SensorsInfoTab() {
    val sensors = listOf(
        Triple("FreeStyle Libre 2 / 3", "Duração: 14 dias • Leituras contínuas", "Mede a glicose no líquido intersticial. Pode haver atraso fisiológico (lag time) de 5–10 min em variações rápidas."),
        Triple("Dexcom G6 / G7", "Duração: 10 dias • Leituras a cada 5 min", "Integração nativa com alertas preditivos e Health Connect."),
        Triple("Nightscout / xDrip+ / Juggluco", "REST API Aberta", "Compatível com quase qualquer sensor CGM via integração Nightscout nas Configurações."),
        Triple("Boas Práticas de Uso (CGM)", "Calibração & Ponta de Dedo", "Sempre confirme com glicemia capilar quando os sintomas não corresponderem ao valor exibido pelo sensor.")
    )

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item { Text("Sensores de Glicose (CGM)", style = MaterialTheme.typography.titleLarge) }
        items(sensors.size) { idx ->
            val (title, sub, desc) = sensors[idx]
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(sub, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                    Text(desc, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}
