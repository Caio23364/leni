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
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.libre.metabolic.ui.theme.GlucoseHyper
import com.libre.metabolic.ui.theme.GlucoseHypo
import com.libre.metabolic.ui.theme.GlucoseInRange
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Composable
fun MetricsScreen(viewModel: MetricsViewModel) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val metrics = state.dashboard.metrics
    val adv = state.dashboard.advancedMetrics

    val timeFormatter = remember {
        DateTimeFormatter.ofPattern("HH:mm").withZone(ZoneId.systemDefault())
    }

    val narrative = when {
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
            Text("Métricas Clínicas (14 dias)", style = MaterialTheme.typography.headlineMedium)
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                MetricCard(
                    title = "TIR (Alvo)",
                    value = "${metrics.tir}%",
                    subtitle = "Meta > 70%",
                    accentColor = if (metrics.tir >= 70) GlucoseInRange else GlucoseHyper,
                    modifier = Modifier.weight(1f)
                )
                MetricCard(
                    title = "Variabilidade (CV)",
                    value = "${metrics.cv}%",
                    subtitle = if (metrics.cv >= 36) "Instável" else "Estável",
                    accentColor = if (metrics.cv >= 36) GlucoseHyper else GlucoseInRange,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                MetricCard(
                    title = "GMI (HbA1c est.)",
                    value = "${metrics.gmi}%",
                    subtitle = "Média ${metrics.mean.toInt()} mg/dL",
                    accentColor = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f)
                )
                MetricCard(
                    title = "Altos / Baixos (24h)",
                    value = "${adv.highs24h} / ${adv.lows24h}",
                    subtitle = "Raia TIR: ${adv.tirStreakFormatted}",
                    accentColor = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                MetricCard(
                    title = ">70% De Raia",
                    value = "${adv.daysTir70Streak}d",
                    subtitle = "Dias seguidos",
                    accentColor = GlucoseInRange,
                    modifier = Modifier.weight(1f)
                )
                MetricCard(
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

        item {
            Text("Histórico Recente", style = MaterialTheme.typography.titleMedium)
        }

        items(state.recentReadings, key = { "${it.id}_${it.timestamp.toEpochMilli()}" }) { reading ->
            val pillColor = when {
                reading.value < 70.0 -> GlucoseHypo
                reading.value > 180.0 -> GlucoseHyper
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

@Composable
private fun MetricCard(
    title: String,
    value: String,
    subtitle: String,
    accentColor: Color,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier,
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Text(title, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(4.dp))
            Text(value, style = MaterialTheme.typography.headlineMedium, color = accentColor, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(2.dp))
            Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
