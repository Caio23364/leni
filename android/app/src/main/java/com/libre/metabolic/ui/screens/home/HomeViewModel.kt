package com.libre.metabolic.ui.screens.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.libre.metabolic.data.local.AlertAndCalcConfig
import com.libre.metabolic.data.local.InsulinRegimenConfig
import com.libre.metabolic.data.local.PreferencesManager
import com.libre.metabolic.data.local.UiCustomizationConfig
import com.libre.metabolic.data.remote.AppUpdateInfo
import com.libre.metabolic.data.remote.GithubUpdateChecker
import kotlinx.coroutines.flow.combine
import com.libre.metabolic.domain.model.ChartData
import com.libre.metabolic.domain.model.DashboardState
import com.libre.metabolic.domain.model.GlucoseReading
import com.libre.metabolic.domain.model.InsightActionReceipt
import com.libre.metabolic.domain.model.InsightDecision
import com.libre.metabolic.domain.model.InsightItem
import com.libre.metabolic.domain.model.TimeRangeFilter
import com.libre.metabolic.domain.model.TimelineEvent
import com.libre.metabolic.domain.repository.MetabolicRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.temporal.ChronoUnit
import javax.inject.Inject

data class HomeUiState(
    val isLoading: Boolean = false,
    val isSyncing: Boolean = false,
    val dashboard: DashboardState = DashboardState(),
    val chartData: ChartData = ChartData(),
    val selectedRange: TimeRangeFilter = TimeRangeFilter.TWENTY_FOUR_HOURS,
    val insights: List<InsightItem> = emptyList(),
    val timeline: List<TimelineEvent> = emptyList(),
    val availableUpdate: AppUpdateInfo? = null,
    val pendingUndoReceipt: InsightActionReceipt? = null,
    val pendingUndoDecision: InsightDecision? = null,
    val errorMessage: String? = null
)

@HiltViewModel
class HomeViewModel @Inject constructor(
    private val repository: MetabolicRepository,
    private val preferencesManager: PreferencesManager,
    private val githubUpdateChecker: GithubUpdateChecker
) : ViewModel() {

    private val _uiState = MutableStateFlow(HomeUiState())
    val uiState: StateFlow<HomeUiState> = _uiState.asStateFlow()
    private val locallyHandledPatternIds = mutableSetOf<Long>()
    private val locallyHandledStorageIds = mutableSetOf<Long>()

    val isSickDayActive: StateFlow<Boolean> = preferencesManager.sickDayExpiresFlow
        .map { expires -> expires > System.currentTimeMillis() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    val uiCustomization: StateFlow<UiCustomizationConfig> = preferencesManager.uiCustomizationFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), UiCustomizationConfig())

    val alertConfig: StateFlow<AlertAndCalcConfig> = preferencesManager.alertAndCalcConfigFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), AlertAndCalcConfig())

    val insulinRegimen: StateFlow<InsulinRegimenConfig> = preferencesManager.insulinRegimenFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), InsulinRegimenConfig())

    val hasRemoteSensorsEnabled: StateFlow<Boolean> = combine(
        preferencesManager.libreEnabledFlow,
        preferencesManager.nightscoutEnabledFlow,
        preferencesManager.healthConnectEnabledFlow
    ) { libre, ns, hc -> libre || ns || hc }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    val hasCgmSensorConnected: StateFlow<Boolean> = combine(
        preferencesManager.libreEnabledFlow,
        preferencesManager.nightscoutEnabledFlow
    ) { libre, ns -> libre || ns }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    init {
        refreshAll()
        syncIfStale()
        checkGithubUpdateIfEnabled()
        observeAiInsightUpdates()
    }

    private fun observeAiInsightUpdates() {
        viewModelScope.launch {
            var isFirst = true
            repository.observeActiveInsightsSignal().collectLatest {
                if (isFirst) {
                    isFirst = false
                } else {
                    repository.getInsights().onSuccess { list ->
                        _uiState.update { state ->
                            state.copy(insights = filterLocallyHandled(list))
                        }
                    }
                }
            }
        }
    }

    private fun filterLocallyHandled(list: List<InsightItem>): List<InsightItem> {
        return list.filterNot { item ->
            val storageHandled = item.storageId != null && item.storageId in locallyHandledStorageIds
            val patternHandled = item.storageId == null && item.id in locallyHandledPatternIds
            storageHandled || patternHandled
        }
    }

    private fun checkGithubUpdateIfEnabled() {
        viewModelScope.launch {
            val enabled = preferencesManager.updateCheckEnabledFlow.first()
            if (!enabled) return@launch
            githubUpdateChecker.checkForUpdate().onSuccess { info ->
                if (info != null) {
                    _uiState.update { it.copy(availableUpdate = info) }
                }
            }
        }
    }

    fun dismissUpdateBanner() {
        _uiState.update { it.copy(availableUpdate = null) }
    }

    /**
     * Syncs only when any source is connected and the last successful sync is stale (>= minAgeMs).
     * Called on app start and while Home is actively in the STARTED lifecycle state to save battery.
     */
    fun syncIfStale(minAgeMs: Long = 5 * 60_000L) {
        viewModelScope.launch {
            if (!preferencesManager.hasAnySyncSourceEnabled()) return@launch
            val lastSyncMs = preferencesManager.getLastSensorSyncAtMs()
            val nowMs = System.currentTimeMillis()
            if (lastSyncMs <= 0L || (nowMs - lastSyncMs) >= minAgeMs) {
                repository.syncLibre()
                repository.runPeriodicAiInsightIfDue()
                refreshAll()
            } else {
                val aiGenerated = repository.runPeriodicAiInsightIfDue().getOrDefault(false)
                if (aiGenerated) refreshAll()
            }
        }
    }

    private suspend fun loadAllInternal() {
        coroutineScope {
            val dashJob = launch {
                repository.getDashboard().onSuccess { dash ->
                    _uiState.update { it.copy(dashboard = dash) }
                }
            }
            val chartJob = launch {
                repository.getChartData().onSuccess { chart ->
                    _uiState.update { it.copy(chartData = chart) }
                }
            }
            val insightsJob = launch {
                repository.getInsights().onSuccess { list ->
                    _uiState.update {
                        it.copy(insights = filterLocallyHandled(list))
                    }
                }
            }
            val timelineJob = launch {
                repository.getTimeline().onSuccess { list ->
                    _uiState.update { it.copy(timeline = list) }
                }
            }
            dashJob.join()
            chartJob.join()
            insightsJob.join()
            timelineJob.join()
        }
    }

    fun refreshAll() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            loadAllInternal()
            _uiState.update { it.copy(isLoading = false) }
        }
    }

    fun performSync() {
        viewModelScope.launch {
            _uiState.update { it.copy(isSyncing = true, errorMessage = null) }
            repository.syncLibre()
                .onFailure { err ->
                    _uiState.update { it.copy(errorMessage = err.message) }
                }
            loadAllInternal()
            _uiState.update { it.copy(isSyncing = false) }
        }
    }

    fun selectTimeRange(range: TimeRangeFilter) {
        _uiState.update { it.copy(selectedRange = range) }
    }

    fun filteredHistory(): List<GlucoseReading> {
        val cutoff = Instant.now().minus(_uiState.value.selectedRange.hours, ChronoUnit.HOURS)
        return _uiState.value.chartData.history.filter { reading ->
            reading.timestamp.isAfter(cutoff)
        }
    }

    fun answerInsight(insight: InsightItem, option: String) {
        handleInsightDecision(insight, InsightDecision.ACCEPTED, chosenOption = option)
    }

    fun denyInsight(insight: InsightItem) {
        handleInsightDecision(insight, InsightDecision.DENIED)
    }

    fun vetoInsight(insight: InsightItem) {
        handleInsightDecision(insight, InsightDecision.VETOED)
    }

    fun cancelInsight(insight: InsightItem) {
        handleInsightDecision(insight, InsightDecision.CANCELLED)
    }

    private fun handleInsightDecision(
        insight: InsightItem,
        decision: InsightDecision,
        chosenOption: String? = null
    ) {
        viewModelScope.launch {
            if (insight.storageId != null) {
                locallyHandledStorageIds += insight.storageId
            } else {
                locallyHandledPatternIds += insight.id
            }
            _uiState.update { state ->
                state.copy(insights = state.insights.filterNot { it.id == insight.id && it.source == insight.source })
            }
            repository.respondToInsight(
                insight = insight,
                decision = decision,
                chosenOption = chosenOption
            ).onSuccess { receipt ->
                _uiState.update {
                    it.copy(
                        pendingUndoReceipt = if (decision != InsightDecision.ACCEPTED) receipt else null,
                        pendingUndoDecision = if (decision != InsightDecision.ACCEPTED) decision else null
                    )
                }
                repository.getTimeline().onSuccess { list ->
                    _uiState.update { it.copy(timeline = list) }
                }
                repository.getInsights().onSuccess { list ->
                    _uiState.update { it.copy(insights = filterLocallyHandled(list)) }
                }
            }
        }
    }

    fun undoLastInsightDecision() {
        val receipt = _uiState.value.pendingUndoReceipt ?: return
        _uiState.update { it.copy(pendingUndoReceipt = null, pendingUndoDecision = null) }
        viewModelScope.launch {
            receipt.patternInsightId?.let { locallyHandledPatternIds -= it }
            locallyHandledStorageIds -= receipt.insightEntityId
            repository.undoInsightResponse(receipt).onSuccess {
                refreshAll()
            }
        }
    }

    fun clearPendingInsightUndo() {
        _uiState.update { it.copy(pendingUndoReceipt = null, pendingUndoDecision = null) }
    }

    fun calibrate(value: Double) {
        viewModelScope.launch {
            repository.calibrateGlucose(value).onSuccess { refreshAll() }
        }
    }

    fun recordMeal(carbs: Double?, description: String?) {
        viewModelScope.launch {
            repository.recordMeal(carbs, description).onSuccess { refreshAll() }
        }
    }

    fun recordInsulin(units: Double?, type: String) {
        viewModelScope.launch {
            repository.recordInsulin(units, type).onSuccess { refreshAll() }
        }
    }

    fun deleteEvent(category: String, id: Long) {
        viewModelScope.launch {
            repository.deleteEvent(category, id).onSuccess {
                _uiState.update { state ->
                    state.copy(timeline = state.timeline.filterNot { it.id == id && it.category == category })
                }
                refreshAll()
            }
        }
    }
}
