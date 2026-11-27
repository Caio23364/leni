package com.libre.metabolic.ui.screens.home

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.libre.metabolic.R
import com.libre.metabolic.domain.model.InsightDecision
import com.libre.metabolic.domain.model.TimeRangeFilter
import com.libre.metabolic.domain.model.TimelineEvent
import com.libre.metabolic.ui.components.BannerAlert
import com.libre.metabolic.ui.components.EmptyStateView
import com.libre.metabolic.ui.components.ErrorStateView
import com.libre.metabolic.ui.components.GlucoseChart
import com.libre.metabolic.ui.components.GlucoseHeroCard
import com.libre.metabolic.ui.components.InsightCardItem
import com.libre.metabolic.ui.components.InsulinDialog
import com.libre.metabolic.ui.components.LoadingStateView
import com.libre.metabolic.ui.components.MealDialog
import com.libre.metabolic.ui.components.SingleValueDialog
import com.libre.metabolic.ui.components.TimelineEventCard
import com.libre.metabolic.ui.theme.GlucoseHyper
import com.libre.metabolic.ui.theme.GlucoseHypo
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(viewModel: HomeViewModel) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val isSickDay by viewModel.isSickDayActive.collectAsStateWithLifecycle()
    val uiConfig by viewModel.uiCustomization.collectAsStateWithLifecycle()
    val alertConfig by viewModel.alertConfig.collectAsStateWithLifecycle()
    val insulinRegimen by viewModel.insulinRegimen.collectAsStateWithLifecycle()
    val hasRemoteSensorsEnabled by viewModel.hasRemoteSensorsEnabled.collectAsStateWithLifecycle()
    val context = LocalContext.current

    var showCalibrateDialog by remember { mutableStateOf(false) }
    var showMealDialog by remember { mutableStateOf(false) }
    var showInsulinDialog by remember { mutableStateOf(false) }
    var pendingDeleteEvent by remember { mutableStateOf<Pair<String, Long>?>(null) }
    var selectedTimelineEvent by remember { mutableStateOf<TimelineEvent?>(null) }

    val latestReading = state.chartData.history.lastOrNull()
    val timeFormatter = remember {
        DateTimeFormatter.ofPattern("HH:mm").withZone(ZoneId.systemDefault())
    }
    val dateTimeFormatter = remember {
        DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm").withZone(ZoneId.systemDefault())
    }

    val filteredReadings = remember(state.chartData.history, state.selectedRange) {
        viewModel.filteredHistory()
    }

    val visibleSections = remember(uiConfig.homeSectionsOrder, uiConfig.hiddenHomeSections) {
        uiConfig.homeSectionsOrder.filter { it !in uiConfig.hiddenHomeSections }
    }

    val snackbarHostState = remember { SnackbarHostState() }
    val denyMsg = stringResource(R.string.insight_feedback_denied)
    val vetoMsg = stringResource(R.string.insight_feedback_vetoed)
    val cancelMsg = stringResource(R.string.insight_feedback_cancelled)
    val undoLabel = stringResource(R.string.action_undo)

    LaunchedEffect(state.pendingUndoReceipt, state.pendingUndoDecision) {
        val decision = state.pendingUndoDecision ?: return@LaunchedEffect
        if (state.pendingUndoReceipt == null) return@LaunchedEffect
        val message = when (decision) {
            InsightDecision.DENIED -> denyMsg
            InsightDecision.VETOED -> vetoMsg
            InsightDecision.CANCELLED -> cancelMsg
            InsightDecision.ACCEPTED -> return@LaunchedEffect
        }
        val result = snackbarHostState.showSnackbar(
            message = message,
            actionLabel = undoLabel,
            duration = SnackbarDuration.Short
        )
        if (result == SnackbarResult.ActionPerformed) {
            viewModel.undoLastInsightDecision()
        } else {
            viewModel.clearPendingInsightUndo()
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        PullToRefreshBox(
            isRefreshing = state.isSyncing,
            onRefresh = viewModel::performSync,
            modifier = Modifier.fillMaxSize()
        ) {
        Column(modifier = Modifier.fillMaxSize()) {
            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
            state.availableUpdate?.let { update ->
                item(key = "github_update_banner") {
                    Card(
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "🚀 Nova versão disponível: ${update.latestVersion}",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                            if (update.releaseNotes.isNotBlank()) {
                                Text(
                                    text = update.releaseNotes,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(onClick = {
                                    runCatching {
                                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(update.releaseUrl)))
                                    }
                                }) {
                                    Text("Baixar no GitHub")
                                }
                                TextButton(onClick = viewModel::dismissUpdateBanner) {
                                    Text("Depois")
                                }
                            }
                        }
                    }
                }
            }

            state.errorMessage?.let { err ->
                item(key = "error_banner") {
                    ErrorStateView(message = err, onRetry = viewModel::performSync)
                }
            }

            if (isSickDay) {
                item(key = "sick_day_banner") {
                    BannerAlert(
                        text = stringResource(R.string.sick_day_banner),
                        accentColor = GlucoseHyper,
                        showIcon = true
                    )
                }
            }

            if (state.dashboard.lagTime.warning) {
                item(key = "lag_time_banner") {
                    BannerAlert(
                        text = stringResource(R.string.lag_time_banner),
                        accentColor = GlucoseHyper,
                        showIcon = true
                    )
                }
            }

            if (alertConfig.alertsEnabled && latestReading != null) {
                if (latestReading.value < alertConfig.hypoAlertThreshold) {
                    item(key = "hypo_alert_banner") {
                        BannerAlert(
                            text = stringResource(
                                R.string.home_hypo_banner,
                                latestReading.value.toInt(),
                                alertConfig.hypoAlertThreshold.toInt()
                            ),
                            accentColor = GlucoseHypo,
                            showIcon = true
                        )
                    }
                } else if (latestReading.value > alertConfig.hyperAlertThreshold) {
                    item(key = "hyper_alert_banner") {
                        BannerAlert(
                            text = stringResource(
                                R.string.home_hyper_banner,
                                latestReading.value.toInt(),
                                alertConfig.hyperAlertThreshold.toInt()
                            ),
                            accentColor = GlucoseHyper,
                            showIcon = true
                        )
                    }
                }
            }

            if (state.isLoading && state.chartData.history.isEmpty()) {
                item(key = "loading_state") {
                    LoadingStateView()
                }
            }

            if (visibleSections.isEmpty()) {
                item(key = "all_sections_hidden") {
                    EmptyStateView(
                        title = stringResource(R.string.home_hidden_all_title),
                        subtitle = stringResource(R.string.home_hidden_all_sub)
                    )
                }
            }

            visibleSections.forEach { sectionId ->
                when (sectionId) {
                    "hero" -> {
                        item(key = "hero_card") {
                            GlucoseHeroCard(
                                latestReading = latestReading,
                                activeInsulin = state.dashboard.activeInsulin,
                                targetMin = state.dashboard.profile.targetMin,
                                targetMax = state.dashboard.profile.targetMax,
                                isSyncing = state.isSyncing,
                                hasRemoteSensorsEnabled = hasRemoteSensorsEnabled,
                                onCardClick = { showCalibrateDialog = true },
                                onSyncClick = viewModel::performSync,
                                onMealClick = { showMealDialog = true },
                                onInsulinClick = { showInsulinDialog = true }
                            )
                        }
                    }

                    "insights" -> {
                        if (uiConfig.patternInsightsModuleEnabled && state.insights.isNotEmpty()) {
                            items(state.insights, key = { "insight_${it.source}_${it.id}" }) { insight ->
                                InsightCardItem(
                                    insight = insight,
                                    onOptionClick = { opt -> viewModel.answerInsight(insight, opt) },
                                    onDenyClick = { viewModel.denyInsight(insight) },
                                    onVetoClick = { viewModel.vetoInsight(insight) },
                                    onCancelClick = { viewModel.cancelInsight(insight) }
                                )
                            }
                        }
                    }

                    "chart" -> {
                        item(key = "chart_card") {
                            Card(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(20.dp),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                            ) {
                                Column(modifier = Modifier.padding(16.dp)) {
                                    Text(
                                        stringResource(R.string.home_chart_title),
                                        style = MaterialTheme.typography.titleMedium
                                    )
                                    Spacer(Modifier.height(8.dp))
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .horizontalScroll(rememberScrollState()),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        TimeRangeFilter.entries.forEach { range ->
                                            FilterChip(
                                                selected = state.selectedRange == range,
                                                onClick = { viewModel.selectTimeRange(range) },
                                                label = { Text(range.label) }
                                            )
                                        }
                                    }

                                    GlucoseChart(
                                        readings = filteredReadings,
                                        predictions = state.chartData.prediction,
                                        meals = state.chartData.meals,
                                        insulins = state.chartData.insulins,
                                        targetMin = state.dashboard.profile.targetMin,
                                        targetMax = state.dashboard.profile.targetMax,
                                        rapidDurationMinutes = state.chartData.rapidDurationMinutes,
                                        basalDurationHours = state.chartData.basalDurationHours,
                                        rapidInsulinName = state.chartData.rapidInsulinName,
                                        basalInsulinName = state.chartData.basalInsulinName
                                    )
                                }
                            }
                        }
                    }

                    "timeline" -> {
                        item(key = "timeline_header") {
                            Text(
                                text = stringResource(R.string.home_timeline_title),
                                style = MaterialTheme.typography.titleMedium,
                                modifier = Modifier.padding(top = 4.dp)
                            )
                        }

                        if (state.timeline.isEmpty()) {
                            item(key = "timeline_empty") {
                                EmptyStateView(
                                    title = stringResource(R.string.home_timeline_empty_title),
                                    subtitle = stringResource(R.string.home_timeline_empty_subtitle)
                                )
                            }
                        } else {
                            items(state.timeline, key = { "${it.category}_${it.id}" }) { event ->
                                TimelineEventCard(
                                    event = event,
                                    formattedTime = timeFormatter.format(event.timestamp),
                                    onDelete = { pendingDeleteEvent = event.category to event.id },
                                    onViewDetails = { selectedTimelineEvent = event },
                                    modifier = Modifier.animateItem()
                                )
                            }
                        }
                    }
                }
            }
        }
        }
        }
        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(12.dp)
        )
    }

    selectedTimelineEvent?.let { ev ->
        AlertDialog(
            onDismissRequest = { selectedTimelineEvent = null },
            title = { Text(ev.type) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = stringResource(R.string.event_detail_timestamp, dateTimeFormatter.format(ev.timestamp)),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (!ev.alertPrompt.isNullOrBlank()) {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.primaryContainer,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(
                                    text = stringResource(R.string.event_detail_original_alert),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                                Text(
                                    text = ev.alertPrompt,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                            }
                        }
                    }
                    if (ev.description.isNotBlank()) {
                        Text(
                            text = ev.description,
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                    Text(
                        text = stringResource(R.string.event_detail_source, ev.source),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { selectedTimelineEvent = null }) {
                    Text(stringResource(R.string.action_close))
                }
            }
        )
    }

    pendingDeleteEvent?.let { (category, id) ->
        AlertDialog(
            onDismissRequest = { pendingDeleteEvent = null },
            title = { Text(stringResource(R.string.home_delete_title)) },
            text = { Text(stringResource(R.string.home_delete_body)) },
            confirmButton = {
                Button(onClick = {
                    viewModel.deleteEvent(category, id)
                    pendingDeleteEvent = null
                }) { Text(stringResource(R.string.action_delete)) }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteEvent = null }) { Text(stringResource(R.string.action_cancel)) }
            }
        )
    }

    if (showCalibrateDialog) {
        SingleValueDialog(
            title = stringResource(R.string.home_calibrate_title),
            label = stringResource(R.string.home_calibrate_label),
            onDismiss = { showCalibrateDialog = false },
            onConfirm = { valStr ->
                valStr.replace(',', '.').trim().toDoubleOrNull()?.let { viewModel.calibrate(it) }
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
            rapidLabel = insulinRegimen.rapidName.substringBefore(" —").substringBefore(" (").ifBlank { "Rápida" },
            basalLabel = insulinRegimen.basalName.substringBefore(" —").substringBefore(" (").ifBlank { "Basal" },
            isPremixed = insulinRegimen.isPremixed,
            rapidHint = insulinRegimen.rapidClinicalNotes,
            basalHint = insulinRegimen.basalClinicalNotes,
            onDismiss = { showInsulinDialog = false },
            onConfirm = { units, type ->
                viewModel.recordInsulin(units, type)
                showInsulinDialog = false
            }
        )
    }
}
