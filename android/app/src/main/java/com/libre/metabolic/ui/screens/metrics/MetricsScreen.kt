package com.libre.metabolic.ui.screens.metrics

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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.libre.metabolic.ui.components.EmptyStateView
import com.libre.metabolic.ui.components.LoadingStateView
import com.libre.metabolic.ui.components.MetricSummaryCard
import com.libre.metabolic.ui.theme.GlucoseHyper
import com.libre.metabolic.ui.theme.GlucoseHypo
import com.libre.metabolic.ui.theme.GlucoseInRange
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Composable
fun MetricsScreen(viewModel: MetricsViewModel) {
    LaunchedEffect(Unit) {
        viewModel.loadMetrics()
    }

    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val metrics = state.dashboard.metrics
    val adv = state.dashboard.advancedMetrics

    val timeFormatter = remember {
        DateTimeFormatter.ofPattern("HH:mm").withZone(ZoneId.systemDefault())
    }

    val narrative = when {
        metrics.totalReadings == 0 -> "Aguardando leituras de glicose para gerar sua análise metabólica."
        metrics.cv >= 36.0 -> "Sua variabilidade glicêmica está alta (>36%). Isso indica oscilações bruscas. Atenção ao registro de refeições e insulina."
        metrics.tir >= 70.0 -> "Ótimo trabalho! Você tem mantido sua glicose a maior parte do tempo na faixa saudável, demonstrando estabilidade."
        else -> "Seu tempo no alvo está abaixo de 70%. Pequenos ajustes na alimentação ou na insulina, com acompanhamento médico, podem ajudar."
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Métricas Clínicas (14d)", style = MaterialTheme.typography.headlineMedium)
                Button(onClick = viewModel::exportAgpPdf) {
                    Icon(Icons.Default.PictureAsPdf, contentDescription = null)
                    Text(" AGP PDF")
                }
            }
            state.exportMessage?.let { msg ->
                Text(msg, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
            }
        }

        if (state.isLoading && metrics.totalReadings == 0) {
            item { LoadingStateView() }
        }

        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                MetricSummaryCard(
                    title = "TIR (Alvo)",
                    value = "${metrics.tir}%",
                    subtitle = "Meta > 70%",
                    accentColor = if (metrics.tir >= 70) GlucoseInRange else GlucoseHyper,
                    modifier = Modifier.weight(1f)
                )
                MetricSummaryCard(
                    title = "Variabilidade (CV)",
                    value = "${metrics.cv}%",
                    subtitle = if (metrics.cv >= 36) "Instável" else "Estável",
                    accentColor = if (metrics.cv >= 36) GlucoseHyper else GlucoseInRange,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                MetricSummaryCard(
                    title = "GMI (HbA1c est.)",
                    value = "${metrics.gmi}%",
                    subtitle = "Média ${metrics.mean.toInt()} mg/dL",
                    accentColor = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f)
                )
                MetricSummaryCard(
                    title = "Altos / Baixos (24h)",
                    value = "${adv.highs24h} / ${adv.lows24h}",
                    subtitle = "Raia TIR: ${adv.tirStreakFormatted}",
                    accentColor = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                MetricSummaryCard(
                    title = ">70% De Raia",
                    value = "${adv.daysTir70Streak}d",
                    subtitle = "Dias seguidos",
                    accentColor = GlucoseInRange,
                    modifier = Modifier.weight(1f)
                )
                MetricSummaryCard(
                    title = "Hoje (Carb / Bolo)",
                    value = "${adv.totalCarbs.toInt()}g / ${adv.totalInsulin}U",
                    subtitle = "Totais do dia",
                    accentColor = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text("O que aconteceu?", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(6.dp))
                    Text(narrative, style = MaterialTheme.typography.bodyLarge)
                }
            }
        }

        item { Text("Histórico Recente", style = MaterialTheme.typography.titleMedium) }

        if (state.recentReadings.isEmpty()) {
            item {
                EmptyStateView(
                    title = "Sem leituras recentes",
                    subtitle = "Sincronize o LibreLinkUp ou Health Connect para acompanhar seu histórico."
                )
            }
        } else {
            val targetMin = state.dashboard.profile.targetMin
            val targetMax = state.dashboard.profile.targetMax
            items(state.recentReadings, key = { "${it.id}_${it.timestamp.toEpochMilli()}" }) { reading ->
                val pillColor = when {
                    reading.value < targetMin -> GlucoseHypo
                    reading.value > targetMax -> GlucoseHyper
                    else -> GlucoseInRange
                }
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surface
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = timeFormatter.format(reading.timestamp),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = "${reading.value.toInt()} mg/dL ${reading.trend.arrow}",
                            style = MaterialTheme.typography.titleMedium,
                            color = pillColor,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
    }
}
