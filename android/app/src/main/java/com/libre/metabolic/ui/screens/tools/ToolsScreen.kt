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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlin.math.max
import kotlin.math.roundToInt

@Composable
fun ToolsScreen() {
    var selectedTab by remember { mutableIntStateOf(0) }
    val tabs = listOf("Calculadora", "Insulinas", "Sensores")

    Column(modifier = Modifier.fillMaxSize()) {
        PrimaryTabRow(selectedTabIndex = selectedTab) {
            tabs.forEachIndexed { index, title ->
                Tab(
                    selected = selectedTab == index,
                    onClick = { selectedTab = index },
                    text = { Text(title) }
                )
            }
        }

        when (selectedTab) {
            0 -> MealCalculatorTab()
            1 -> InsulinsInfoTab()
            2 -> SensorsInfoTab()
        }
    }
}

@Composable
private fun MealCalculatorTab() {
    var carbsText by remember { mutableStateOf("") }
    var icrText by remember { mutableStateOf("15") }
    var glucoseText by remember { mutableStateOf("") }
    var targetText by remember { mutableStateOf("110") }
    var fsiText by remember { mutableStateOf("50") }

    val carbs = carbsText.toDoubleOrNull() ?: 0.0
    val icr = (icrText.toDoubleOrNull() ?: 15.0).coerceAtLeast(1.0)
    val glucose = glucoseText.toDoubleOrNull()
    val target = targetText.toDoubleOrNull() ?: 110.0
    val fsi = (fsiText.toDoubleOrNull() ?: 50.0).coerceAtLeast(1.0)

    val mealBolus = carbs / icr
    val correctionBolus = if (glucose != null && glucose > target) {
        max(0.0, (glucose - target) / fsi)
    } else 0.0
    val totalBolus = ((mealBolus + correctionBolus) * 10.0).roundToInt() / 10.0

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Text("Calculadora de Insulina para Refeições", style = MaterialTheme.typography.titleLarge)
        }

        item {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = carbsText,
                        onValueChange = { carbsText = it },
                        label = { Text("Carboidratos da refeição (g)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = icrText,
                        onValueChange = { icrText = it },
                        label = { Text("Razão Insulina/Carb (g por 1U)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = glucoseText,
                        onValueChange = { glucoseText = it },
                        label = { Text("Glicemia Atual (mg/dL) - Opcional") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = targetText,
                            onValueChange = { targetText = it },
                            label = { Text("Alvo (mg/dL)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f),
                            singleLine = true
                        )
                        OutlinedTextField(
                            value = fsiText,
                            onValueChange = { fsiText = it },
                            label = { Text("Fator Sensib.") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f),
                            singleLine = true
                        )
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
                        text = "$totalBolus U",
                        style = MaterialTheme.typography.displaySmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "Refeição: ${(mealBolus * 10).roundToInt() / 10.0}U • Correção: ${(correctionBolus * 10).roundToInt() / 10.0}U",
                        style = MaterialTheme.typography.bodyMedium
                    )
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
        item {
            Text("Guia de Insulinas", style = MaterialTheme.typography.titleLarge)
        }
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
        Triple("Boas Práticas de Uso (CGM)", "Calibração & Ponta de Dedo", "Sempre confirme com glicemia capilar quando os sintomas não corresponderem ao valor exibido pelo sensor.")
    )

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text("Sensores de Glicose (CGM)", style = MaterialTheme.typography.titleLarge)
        }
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
