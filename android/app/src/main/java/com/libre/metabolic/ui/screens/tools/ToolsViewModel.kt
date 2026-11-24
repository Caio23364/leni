package com.libre.metabolic.ui.screens.tools

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.libre.metabolic.data.local.PreferencesManager
import com.libre.metabolic.data.local.UiCustomizationConfig
import com.libre.metabolic.data.remote.FoodProductInfo
import com.libre.metabolic.data.remote.MedicationLabelInfo
import com.libre.metabolic.data.remote.OpenFdaClient
import com.libre.metabolic.data.remote.OpenFoodFactsClient
import com.libre.metabolic.domain.repository.MetabolicRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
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
    val activeInsulinDeducted: Double = 0.0,
    val totalBolus: Double = 0.0,
    val isHighDoseWarning: Boolean = false,
    val isScanningLookup: Boolean = false,
    val scannedProduct: FoodProductInfo? = null,
    val scannerError: String? = null,
    val medicationQuery: String = "",
    val isLookingUpMedication: Boolean = false,
    val medicationInfo: MedicationLabelInfo? = null,
    val medicationError: String? = null,
    val mealSavedMessage: String? = null
)

@HiltViewModel
class ToolsViewModel @Inject constructor(
    private val openFoodFactsClient: OpenFoodFactsClient,
    private val openFdaClient: OpenFdaClient,
    private val repository: MetabolicRepository,
    private val preferencesManager: PreferencesManager
) : ViewModel() {

    private val _uiState = MutableStateFlow(ToolsUiState())
    val uiState: StateFlow<ToolsUiState> = _uiState.asStateFlow()

    val uiCustomization: StateFlow<UiCustomizationConfig> = preferencesManager.uiCustomizationFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), UiCustomizationConfig())

    init {
        refreshDefaultsAndIob()
    }

    fun refreshDefaultsAndIob() {
        viewModelScope.launch {
            val defaults = preferencesManager.getAlertAndCalcConfig()
            val iob = repository.getActiveInsulin().getOrNull()?.activeUnits ?: 0.0
            updateAndRecalculate {
                copy(
                    icrInput = defaults.defaultIcr.roundToInt().toString(),
                    fsiInput = defaults.defaultFsi.roundToInt().toString(),
                    targetInput = defaults.defaultTargetGlucose.roundToInt().toString(),
                    activeInsulinDeducted = iob
                )
            }
        }
    }

    fun selectTab(index: Int) {
        _uiState.update { it.copy(selectedTab = index) }
    }

    fun updateCarbs(value: String) = updateAndRecalculate { copy(carbsInput = value) }
    fun updateIcr(value: String) = updateAndRecalculate { copy(icrInput = value) }
    fun updateGlucose(value: String) = updateAndRecalculate { copy(glucoseInput = value) }
    fun updateTarget(value: String) = updateAndRecalculate { copy(targetInput = value) }
    fun updateFsi(value: String) = updateAndRecalculate { copy(fsiInput = value) }
    fun updateMedicationQuery(value: String) = _uiState.update { it.copy(medicationQuery = value) }

    fun lookupBarcode(barcode: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(isScanningLookup = true, scannerError = null, mealSavedMessage = null) }
            openFoodFactsClient.fetchProduct(barcode)
                .onSuccess { product ->
                    val suggestedCarbs = product.carbsPerServing ?: product.netCarbsPer100g
                    updateAndRecalculate {
                        copy(
                            isScanningLookup = false,
                            scannedProduct = product,
                            carbsInput = suggestedCarbs.roundToInt().toString()
                        )
                    }
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(isScanningLookup = false, scannerError = err.message)
                    }
                }
        }
    }

    fun registerScannedProductAsMeal() {
        val product = _uiState.value.scannedProduct ?: return
        val carbs = _uiState.value.carbsInput.toDoubleOrNull() ?: product.carbsPer100g
        viewModelScope.launch {
            repository.recordMeal(carbs, "${product.name} (${product.barcode})")
                .onSuccess {
                    _uiState.update { it.copy(mealSavedMessage = "Refeição \"${product.name}\" registrada!") }
                }
        }
    }

    fun searchMedication() {
        val query = _uiState.value.medicationQuery.trim()
        if (query.isBlank()) return
        viewModelScope.launch {
            _uiState.update { it.copy(isLookingUpMedication = true, medicationError = null) }
            openFdaClient.lookupMedication(query)
                .onSuccess { info ->
                    _uiState.update { it.copy(isLookingUpMedication = false, medicationInfo = info) }
                }
                .onFailure { err ->
                    _uiState.update { it.copy(isLookingUpMedication = false, medicationError = err.message) }
                }
        }
    }

    private fun updateAndRecalculate(transform: ToolsUiState.() -> ToolsUiState) {
        _uiState.update { current ->
            val updated = current.transform()
            val (mealBolus, correctionBolus, totalBolus) = calculateBolusEstimate(
                carbs = updated.carbsInput.toDoubleOrNull() ?: 0.0,
                icr = updated.icrInput.toDoubleOrNull() ?: 15.0,
                glucose = updated.glucoseInput.toDoubleOrNull(),
                target = updated.targetInput.toDoubleOrNull() ?: 110.0,
                fsi = updated.fsiInput.toDoubleOrNull() ?: 50.0,
                activeInsulin = updated.activeInsulinDeducted
            )
            updated.copy(
                mealBolus = mealBolus,
                correctionBolus = correctionBolus,
                totalBolus = totalBolus,
                isHighDoseWarning = totalBolus >= 15.0
            )
        }
    }

    companion object {
        fun calculateBolusEstimate(
            carbs: Double,
            icr: Double,
            glucose: Double?,
            target: Double,
            fsi: Double,
            activeInsulin: Double = 0.0
        ): Triple<Double, Double, Double> {
            val safeIcr = icr.coerceAtLeast(1.0)
            val safeFsi = fsi.coerceAtLeast(1.0)
            val meal = carbs / safeIcr
            val rawCorr = if (glucose != null && glucose > target) {
                max(0.0, (glucose - target) / safeFsi)
            } else 0.0
            val corr = max(0.0, rawCorr - activeInsulin)
            return Triple(round1(meal), round1(corr), round1(meal + corr))
        }

        private fun round1(v: Double): Double = (v * 10.0).roundToInt() / 10.0
    }
}
