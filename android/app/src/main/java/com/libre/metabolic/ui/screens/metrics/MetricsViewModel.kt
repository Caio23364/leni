package com.libre.metabolic.ui.screens.metrics

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.libre.metabolic.data.local.AgpPdfExporter
import com.libre.metabolic.domain.model.DashboardState
import com.libre.metabolic.domain.model.GlucoseReading
import com.libre.metabolic.domain.repository.MetabolicRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class MetricsUiState(
    val isLoading: Boolean = false,
    val dashboard: DashboardState = DashboardState(),
    val recentReadings: List<GlucoseReading> = emptyList(),
    val exportMessage: String? = null,
    val isExportingPdf: Boolean = false
)

@HiltViewModel
class MetricsViewModel @Inject constructor(
    private val repository: MetabolicRepository,
    private val agpPdfExporter: AgpPdfExporter
) : ViewModel() {

    private val _uiState = MutableStateFlow(MetricsUiState())
    val uiState: StateFlow<MetricsUiState> = _uiState.asStateFlow()

    init {
        loadMetrics()
    }

    fun loadMetrics() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }
            repository.getDashboard().onSuccess { dash ->
                _uiState.update { it.copy(dashboard = dash) }
            }
            repository.getChartData().onSuccess { chart ->
                _uiState.update { it.copy(recentReadings = chart.history.reversed().take(40)) }
            }
            _uiState.update { it.copy(isLoading = false) }
        }
    }

    fun exportAgpPdf() {
        if (_uiState.value.isExportingPdf) return
        viewModelScope.launch {
            _uiState.update { it.copy(isExportingPdf = true) }
            try {
                agpPdfExporter.exportAndShare(_uiState.value.dashboard)
                    .onSuccess {
                        _uiState.update { it.copy(exportMessage = "Relatório AGP (PDF) gerado!") }
                    }
                    .onFailure { err ->
                        _uiState.update { it.copy(exportMessage = "Erro ao gerar PDF: ${err.message}") }
                    }
            } finally {
                _uiState.update { it.copy(isExportingPdf = false) }
            }
        }
    }
}
