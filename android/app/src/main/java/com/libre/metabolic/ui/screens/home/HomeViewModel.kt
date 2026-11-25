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
import com.libre.metabolic.domain.model.InsightItem
import com.libre.metabolic.domain.model.TimeRangeFilter
import com.libre.metabolic.domain.model.TimelineEvent
import com.libre.metabolic.domain.repository.MetabolicRepository
import dagger.hilt.android.lifecycle.HiltViewModel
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
    private val dismissedInsightIds = mutableSetOf<Long>()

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
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), true)

    val hasCgmSensorConnected: StateFlow<Boolean> = combine(
        preferencesManager.libreEnabledFlow,
        preferencesManager.nightscoutEnabledFlow
    ) { libre, ns -> libre || ns }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), true)

    init {
        refreshAll()
        startSixMinuteSensorLoop()
        checkGithubUpdateIfEnabled()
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

    private fun startSixMinuteSensorLoop() {
        viewModelScope.launch {
            hasCgmSensorConnected.collectLatest { connected ->
                if (!connected) return@collectLatest
                // Initial check for 4h AI insight (no-op if < 48h observation or < 4h since last run)
                repository.runPeriodicAiInsightIfDue().onSuccess { generated ->
                    if (generated) refreshAll()
                }
                while (isActive) {
                    delay(6 * 60_000L)
                    repository.syncLibre()
                    repository.runPeriodicAiInsightIfDue()
                    refreshAll()
                }
            }
        }
    }

    fun refreshAll() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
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
                        it.copy(insights = list.filterNot { item -> item.id in dismissedInsightIds })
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
            refreshAll()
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
        viewModelScope.launch {
            dismissedInsightIds += insight.id
            _uiState.update { state ->
                state.copy(insights = state.insights.filterNot { it.id == insight.id })
            }
            if (insight.id != 0L) {
                repository.recordContextEvent(
                    insightId = insight.id,
                    answer = option,
                    description = insight.text,
                    alertPrompt = insight.text
                )
                repository.getTimeline().onSuccess { list ->
                    _uiState.update { it.copy(timeline = list) }
                }
            }
        }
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
            }
        }
    }
}
