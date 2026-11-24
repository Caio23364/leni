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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.libre.metabolic.R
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
        metrics.totalReadings == 0 -> stringResource(R.string.metrics_narrative_empty)
        metrics.cv >= 36.0 -> stringResource(R.string.metrics_narrative_high_cv)
        metrics.tir >= 70.0 -> stringResource(R.string.metrics_narrative_good)
        else -> stringResource(R.string.metrics_narrative_low_tir)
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
                Text(
                    text = stringResource(R.string.metrics_title),
                    style = MaterialTheme.typography.headlineMedium,
                    modifier = Modifier.weight(1f).padding(end = 8.dp)
                )
                Button(onClick = viewModel::exportAgpPdf) {
                    Icon(Icons.Default.PictureAsPdf, contentDescription = null)
                    Text(" ${stringResource(R.string.metrics_export_pdf)}")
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
                    title = stringResource(R.string.metrics_tir_title),
                    value = "${metrics.tir}%",
                    subtitle = stringResource(R.string.metrics_tir_goal),
                    accentColor = if (metrics.tir >= 70) GlucoseInRange else GlucoseHyper,
                    modifier = Modifier.weight(1f)
                )
                MetricSummaryCard(
                    title = stringResource(R.string.metrics_cv_title),
                    value = "${metrics.cv}%",
                    subtitle = if (metrics.cv >= 36) stringResource(R.string.metrics_cv_unstable) else stringResource(R.string.metrics_cv_stable),
                    accentColor = if (metrics.cv >= 36) GlucoseHyper else GlucoseInRange,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                MetricSummaryCard(
                    title = stringResource(R.string.metrics_gmi_title),
                    value = "${metrics.gmi}%",
                    subtitle = stringResource(R.string.metrics_gmi_mean, metrics.mean.toInt()),
                    accentColor = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f)
                )
                MetricSummaryCard(
                    title = stringResource(R.string.metrics_highs_lows_title),
                    value = "${adv.highs24h} / ${adv.lows24h}",
                    subtitle = stringResource(R.string.metrics_tir_streak, adv.tirStreakFormatted),
                    accentColor = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                MetricSummaryCard(
                    title = stringResource(R.string.metrics_streak_title),
                    value = "${adv.daysTir70Streak}d",
                    subtitle = stringResource(R.string.metrics_streak_sub),
                    accentColor = GlucoseInRange,
                    modifier = Modifier.weight(1f)
                )
                MetricSummaryCard(
                    title = stringResource(R.string.metrics_today_title),
                    value = "${adv.totalCarbs.toInt()}g / ${adv.totalInsulin}U",
                    subtitle = stringResource(R.string.metrics_today_sub),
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
                    Text(stringResource(R.string.metrics_what_happened), style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(6.dp))
                    Text(narrative, style = MaterialTheme.typography.bodyLarge)
                }
            }
        }

        item { Text(stringResource(R.string.metrics_recent_history), style = MaterialTheme.typography.titleMedium) }

        if (state.recentReadings.isEmpty()) {
            item {
                EmptyStateView(
                    title = stringResource(R.string.metrics_empty_title),
                    subtitle = stringResource(R.string.metrics_empty_sub)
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
