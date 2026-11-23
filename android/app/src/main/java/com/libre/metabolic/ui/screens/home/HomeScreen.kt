package com.libre.metabolic.ui.screens.home

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Medication
import androidx.compose.material.icons.filled.Restaurant
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.libre.metabolic.domain.model.TimeRangeFilter
import com.libre.metabolic.ui.components.GlucoseChart
import com.libre.metabolic.ui.theme.GlucoseHyper
import com.libre.metabolic.ui.theme.GlucoseHypo
import com.libre.metabolic.ui.theme.GlucoseInRange
import com.libre.metabolic.ui.theme.InsulinAccent
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HomeScreen(viewModel: HomeViewModel) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val isSickDay by viewModel.isSickDayActive.collectAsStateWithLifecycle()

    var showCalibrateDialog by remember { mutableStateOf(false) }
    var showMealDialog by remember { mutableStateOf(false) }
    var showInsulinDialog by remember { mutableStateOf(false) }

    val latestReading = state.chartData.history.lastOrNull()
    val timeFormatter = remember {
        DateTimeFormatter.ofPattern("HH:mm").withZone(ZoneId.systemDefault())
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        if (isSickDay) {
            item {
                Surface(
                    color = GlucoseHyper.copy(alpha = 0.15f),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "🤒 Modo de Atenção: Hidrate-se e monitore cetonas periodicamente.",
                        modifier = Modifier.padding(12.dp),
                        style = MaterialTheme.typography.bodyMedium,
                        color = GlucoseHyper,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }

        if (state.dashboard.lagTime.warning) {
            item {
                Surface(
                    color = GlucoseHypo.copy(alpha = 0.15f),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.Warning, contentDescription = null, tint = GlucoseHypo)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "Variação rápida. O valor no sangue pode diferir do sensor.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = GlucoseHypo
                        )
                    }
                }
            }
        }

        // Main Glucose Card
        item {
            val value = latestReading?.value
            val glucoseColor = when {
                value == null -> MaterialTheme.colorScheme.onSurface
                value < state.dashboard.profile.targetMin -> GlucoseHypo
                value > state.dashboard.profile.targetMax -> GlucoseHyper
                else -> GlucoseInRange
            }
            val minsAgo = latestReading?.let {
                Duration.between(it.timestamp, Instant.now()).toMinutes().coerceAtLeast(0)
            }

            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { showCalibrateDialog = true },
                shape = RoundedCornerShape(24.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text(
                            text = value?.toInt()?.toString() ?: "--",
                            style = MaterialTheme.typography.displayLarge,
                            color = glucoseColor
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = "mg/dL",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(bottom = 10.dp)
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(
                            text = latestReading?.trend?.arrow ?: "→",
                            style = MaterialTheme.typography.headlineMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(bottom = 8.dp)
                        )
                    }

                    Text(
                        text = if (minsAgo != null) "Há $minsAgo min • Toque para calibrar" else "Toque para calibrar manualmente",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    AnimatedVisibility(visible = state.dashboard.activeInsulin.activeUnits > 0.0) {
                        Surface(
                            color = InsulinAccent.copy(alpha = 0.15f),
                            shape = RoundedCornerShape(20.dp),
                            modifier = Modifier.padding(top = 12.dp)
                        ) {
                            Text(
                                text = "💉 Insulina Ativa: ${state.dashboard.activeInsulin.activeUnits}U (${state.dashboard.activeInsulin.durationLeftMinutes} min)",
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                style = MaterialTheme.typography.labelMedium,
                                color = InsulinAccent
                            )
                        }
                    }

                    Spacer(Modifier.height(16.dp))

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Button(
                            onClick = { viewModel.performSync() },
                            enabled = !state.isSyncing
                        ) {
                            if (state.isSyncing) {
                                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                            } else {
                                Icon(Icons.Default.Sync, contentDescription = null, modifier = Modifier.size(18.dp))
                            }
                            Spacer(Modifier.width(6.dp))
                            Text(if (state.isSyncing) "Sincronizando..." else "Sincronizar")
                        }
                        OutlinedButton(onClick = { showMealDialog = true }) {
                            Icon(Icons.Default.Restaurant, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Refeição")
                        }
                        OutlinedButton(onClick = { showInsulinDialog = true }) {
                            Icon(Icons.Default.Medication, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Insulina")
                        }
                    }
                }
            }
        }

        // Insights Section
        if (state.insights.isNotEmpty()) {
            items(state.insights, key = { it.id }) { insight ->
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(
                            text = insight.text,
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.Medium
                        )
                        Spacer(Modifier.height(10.dp))
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            insight.options.forEach { option ->
                                AssistChip(
                                    onClick = { viewModel.answerInsight(insight.id, option) },
                                    label = { Text(option) }
                                )
                            }
                        }
                    }
                }
            }
        }

        // Chart Card
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Curva Glicêmica", style = MaterialTheme.typography.titleMedium)
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            TimeRangeFilter.entries.forEach { range ->
                                FilterChip(
                                    selected = state.selectedRange == range,
                                    onClick = { viewModel.selectTimeRange(range) },
                                    label = { Text(range.label) }
                                )
                            }
                        }
                    }

                    GlucoseChart(
                        readings = viewModel.filteredHistory(),
                        predictions = state.chartData.prediction,
                        meals = state.chartData.meals,
                        insulins = state.chartData.insulins,
                        targetMin = state.dashboard.profile.targetMin,
                        targetMax = state.dashboard.profile.targetMax
                    )
                }
            }
        }

        // Timeline Header
        item {
            Text(
                text = "Últimos Eventos",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(top = 4.dp)
            )
        }

        if (state.timeline.isEmpty()) {
            item {
                Text(
                    text = "Nenhum evento registrado ainda.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            items(state.timeline, key = { "${it.category}_${it.id}" }) { event ->
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "${event.type} às ${timeFormatter.format(event.timestamp)}",
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.SemiBold
                            )
                            if (event.description.isNotBlank()) {
                                Text(
                                    text = event.description,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        IconButton(onClick = { viewModel.deleteEvent(event.category, event.id) }) {
                            Icon(
                                Icons.Default.Delete,
                                contentDescription = "Remover evento",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }

    if (showCalibrateDialog) {
        SingleValueDialog(
            title = "Calibração Manual (mg/dL)",
            label = "Glicemia capilar",
            onDismiss = { showCalibrateDialog = false },
            onConfirm = { valStr ->
                valStr.toDoubleOrNull()?.let { viewModel.calibrate(it) }
                showCalibrateDialog = false
            }
        )
    }

    if (showMealDialog) {
        MealDialog(
            onDismiss = { showMealDialog = false },
            onConfirm = { carbs, desc ->
                viewModel.recordMeal(carbs, desc)
                showMealDialog = false
            }
        )
    }

    if (showInsulinDialog) {
        InsulinDialog(
            onDismiss = { showInsulinDialog = false },
            onConfirm = { units, type ->
                viewModel.recordInsulin(units, type)
                showInsulinDialog = false
            }
        )
    }
}

@Composable
private fun SingleValueDialog(
    title: String,
    label: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var text by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                label = { Text(label) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                singleLine = true
            )
        },
        confirmButton = {
            Button(onClick = { onConfirm(text) }) { Text("Salvar") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancelar") }
        }
    )
}

@Composable
private fun MealDialog(
    onDismiss: () -> Unit,
    onConfirm: (Double?, String?) -> Unit
) {
    var carbs by remember { mutableStateOf("") }
    var desc by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Registrar Refeição") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = carbs,
                    onValueChange = { carbs = it },
                    label = { Text("Carboidratos (g)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true
                )
                OutlinedTextField(
                    value = desc,
                    onValueChange = { desc = it },
                    label = { Text("Descrição (ex: Arroz e frango)") }
                )
            }
        },
        confirmButton = {
            Button(onClick = { onConfirm(carbs.toDoubleOrNull(), desc.ifBlank { null }) }) {
                Text("Salvar")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancelar") }
        }
    )
}

@Composable
private fun InsulinDialog(
    onDismiss: () -> Unit,
    onConfirm: (Double?, String) -> Unit
) {
    var units by remember { mutableStateOf("") }
    var type by remember { mutableStateOf("Rápida") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Registrar Insulina") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = units,
                    onValueChange = { units = it },
                    label = { Text("Unidades (U)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = type == "Rápida",
                        onClick = { type = "Rápida" },
                        label = { Text("Rápida") }
                    )
                    FilterChip(
                        selected = type == "Basal",
                        onClick = { type = "Basal" },
                        label = { Text("Basal") }
                    )
                }
            }
        },
        confirmButton = {
            Button(onClick = { onConfirm(units.toDoubleOrNull(), type) }) {
                Text("Salvar")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancelar") }
        }
    )
}
