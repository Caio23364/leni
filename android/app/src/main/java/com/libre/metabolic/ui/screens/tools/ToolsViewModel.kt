package com.libre.metabolic.ui.screens.tools

import androidx.lifecycle.ViewModel
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import javax.inject.Inject
import kotlin.math.max
import kotlin.math.roundToInt

data class ToolsUiState(
    val selectedTab: Int = 0,
    val carbsInput: String = "",
    val icrInput: String = "15",
    val glucoseInput: String = "",
    val targetInput: String = "110",
    val fsiInput: String = "50",
    val mealBolus: Double = 0.0,
    val correctionBolus: Double = 0.0,
    val totalBolus: Double = 0.0
)

@HiltViewModel
class ToolsViewModel @Inject constructor() : ViewModel() {

    private val _uiState = MutableStateFlow(ToolsUiState())
    val uiState: StateFlow<ToolsUiState> = _uiState.asStateFlow()

    fun selectTab(index: Int) {
        _uiState.update { it.copy(selectedTab = index) }
    }

    fun updateCarbs(value: String) = updateAndRecalculate { copy(carbsInput = value) }
    fun updateIcr(value: String) = updateAndRecalculate { copy(icrInput = value) }
    fun updateGlucose(value: String) = updateAndRecalculate { copy(glucoseInput = value) }
    fun updateTarget(value: String) = updateAndRecalculate { copy(targetInput = value) }
    fun updateFsi(value: String) = updateAndRecalculate { copy(fsiInput = value) }

    private fun updateAndRecalculate(transform: ToolsUiState.() -> ToolsUiState) {
        _uiState.update { current ->
            val updated = current.transform()
            val carbs = updated.carbsInput.toDoubleOrNull() ?: 0.0
            val icr = (updated.icrInput.toDoubleOrNull() ?: 15.0).coerceAtLeast(1.0)
            val glucose = updated.glucoseInput.toDoubleOrNull()
            val target = updated.targetInput.toDoubleOrNull() ?: 110.0
            val fsi = (updated.fsiInput.toDoubleOrNull() ?: 50.0).coerceAtLeast(1.0)

            val mealBolus = carbs / icr
            val correctionBolus = if (glucose != null && glucose > target) {
                max(0.0, (glucose - target) / fsi)
            } else 0.0

            updated.copy(
                mealBolus = round1(mealBolus),
                correctionBolus = round1(correctionBolus),
                totalBolus = round1(mealBolus + correctionBolus)
            )
        }
    }

    private fun round1(v: Double): Double = (v * 10.0).roundToInt() / 10.0
}
