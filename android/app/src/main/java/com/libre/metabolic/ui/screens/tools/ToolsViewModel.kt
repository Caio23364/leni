package com.libre.metabolic.ui.screens.tools

import android.graphics.BitmapFactory
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.libre.metabolic.data.local.InsulinRegimenConfig
import com.libre.metabolic.data.local.PreferencesManager
import com.libre.metabolic.data.local.TacoFoodItem
import com.libre.metabolic.data.local.TacoKnowledgeBase
import com.libre.metabolic.data.local.UiCustomizationConfig
import com.libre.metabolic.data.remote.FoodProductInfo
import com.libre.metabolic.data.remote.FoodQueryCorrector
import com.libre.metabolic.data.remote.MedicationLabelInfo
import com.libre.metabolic.data.remote.OpenFdaClient
import com.libre.metabolic.data.remote.OpenFoodFactsClient
import com.libre.metabolic.domain.model.InsulinCatalogEntry
import com.libre.metabolic.domain.model.InsulinCategory
import com.libre.metabolic.domain.model.InsulinConsumptionReport
import com.libre.metabolic.domain.repository.MetabolicRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import javax.inject.Inject
import kotlin.math.max
import kotlin.math.roundToInt

enum class PortionBasis {
    SERVING,
    PER_100G
}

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
    val foodSearchQuery: String = "",
    val liveDidYouMean: List<String> = emptyList(),
    val searchResults: List<FoodProductInfo> = emptyList(),
    val tacoItems: List<TacoFoodItem> = emptyList(),
    val hasSearchedFood: Boolean = false,
    val isScanningLookup: Boolean = false,
    val scannedProduct: FoodProductInfo? = null,
    val selectedProductImage: ImageBitmap? = null,
    val isLoadingProductImage: Boolean = false,
    val portionBasis: PortionBasis = PortionBasis.SERVING,
    val portionsInput: String = "1",
    val scannerError: String? = null,
    val medicationQuery: String = "",
    val isLookingUpMedication: Boolean = false,
    val medicationInfo: MedicationLabelInfo? = null,
    val medicationError: String? = null,
    val mealSavedMessage: String? = null,
    val bolusSavedMessage: String? = null,
    val consumptionReport: InsulinConsumptionReport? = null,
    val insulinSavedMessage: String? = null,
    val isSensorConnected: Boolean = false,
    val latestSensorGlucose: Double? = null,
    val latestSensorTrend: String? = null,
    val latestSensorTimestampMs: Long? = null,
    val isFetchingSensorGlucose: Boolean = false,
    val sensorFetchError: String? = null
)

@HiltViewModel
class ToolsViewModel @Inject constructor(
    private val openFoodFactsClient: OpenFoodFactsClient,
    private val openFdaClient: OpenFdaClient,
    private val tacoKnowledgeBase: TacoKnowledgeBase,
    private val repository: MetabolicRepository,
    private val preferencesManager: PreferencesManager,
    private val okHttpClient: OkHttpClient
) : ViewModel() {

    private val _uiState = MutableStateFlow(ToolsUiState())
    val uiState: StateFlow<ToolsUiState> = _uiState.asStateFlow()

    val uiCustomization: StateFlow<UiCustomizationConfig> = preferencesManager.uiCustomizationFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), UiCustomizationConfig())

    val insulinRegimen: StateFlow<InsulinRegimenConfig> = preferencesManager.insulinRegimenFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), InsulinRegimenConfig())

    private var imageLoadJob: Job? = null

    init {
        refreshDefaultsAndIob()
        refreshInsulinConsumption()
        observeSensorAndLatestGlucose()
    }

    private fun observeSensorAndLatestGlucose() {
        viewModelScope.launch {
            combine(
                preferencesManager.libreEnabledFlow,
                preferencesManager.libreEmailFlow,
                preferencesManager.nightscoutEnabledFlow,
                preferencesManager.nightscoutUrlFlow,
                preferencesManager.healthConnectEnabledFlow
            ) { libreOn, libreEmail, nsOn, nsUrl, hcOn ->
                (libreOn && libreEmail.isNotBlank()) || (nsOn && nsUrl.isNotBlank()) || hcOn
            }
                .distinctUntilChanged()
                .collect { connected ->
                    _uiState.update { it.copy(isSensorConnected = connected) }
                }
        }
        viewModelScope.launch {
            repository.getLatestGlucoseReading().onSuccess { latest ->
                _uiState.update {
                    it.copy(
                        latestSensorGlucose = latest?.value,
                        latestSensorTrend = latest?.trend?.arrow,
                        latestSensorTimestampMs = latest?.timestamp?.toEpochMilli()
                    )
                }
            }
            repository.observeLatestReadings()
                .map { readings -> readings.lastOrNull { !it.isError } }
                .distinctUntilChanged()
                .collect { latest ->
                    _uiState.update {
                        it.copy(
                            latestSensorGlucose = latest?.value,
                            latestSensorTrend = latest?.trend?.arrow,
                            latestSensorTimestampMs = latest?.timestamp?.toEpochMilli()
                        )
                    }
                }
        }
    }

    fun useLatestSensorGlucose() {
        val value = _uiState.value.latestSensorGlucose ?: return
        updateAndRecalculate {
            copy(
                glucoseInput = formatCleanDecimal(value),
                sensorFetchError = null
            )
        }
    }

    fun fetchCurrentGlucoseFromSensor() {
        viewModelScope.launch {
            _uiState.update { it.copy(isFetchingSensorGlucose = true, sensorFetchError = null) }
            val hasRemote = preferencesManager.hasAnySyncSourceEnabled()
            val syncError = if (hasRemote) {
                repository.syncLibre().exceptionOrNull()
            } else null

            val latest = repository.getLatestGlucoseReading().getOrNull()
            if (latest != null) {
                updateAndRecalculate {
                    copy(
                        isFetchingSensorGlucose = false,
                        latestSensorGlucose = latest.value,
                        latestSensorTrend = latest.trend.arrow,
                        latestSensorTimestampMs = latest.timestamp.toEpochMilli(),
                        glucoseInput = formatCleanDecimal(latest.value),
                        sensorFetchError = syncError?.message?.let { "Usando última leitura salva: $it" }
                    )
                }
            } else {
                _uiState.update {
                    it.copy(
                        isFetchingSensorGlucose = false,
                        sensorFetchError = syncError?.message ?: "Nenhuma leitura recente encontrada no sensor."
                    )
                }
            }
        }
    }

    fun refreshDefaultsAndIob() {
        viewModelScope.launch {
            val defaults = preferencesManager.getAlertAndCalcConfig()
            val iob = repository.getActiveInsulin().getOrNull()?.activeUnits ?: 0.0
            updateAndRecalculate {
                copy(
                    icrInput = formatCleanDecimal(defaults.defaultIcr),
                    fsiInput = formatCleanDecimal(defaults.defaultFsi),
                    targetInput = formatCleanDecimal(defaults.defaultTargetGlucose),
                    activeInsulinDeducted = iob
                )
            }
        }
    }

    fun refreshInsulinConsumption() {
        viewModelScope.launch {
            repository.getInsulinConsumption().onSuccess { report ->
                _uiState.update { it.copy(consumptionReport = report) }
            }
        }
    }

    fun saveInsulinRegimen(config: InsulinRegimenConfig) {
        viewModelScope.launch {
            preferencesManager.setInsulinRegimen(config)
            refreshDefaultsAndIob()
            refreshInsulinConsumption()
            _uiState.update { it.copy(insulinSavedMessage = "Insulinas e duração atualizadas (IA, gráfico e consumo)!") }
        }
    }

    fun applyCatalogEntry(entry: InsulinCatalogEntry) {
        val current = insulinRegimen.value
        val updated = when (entry.category) {
            InsulinCategory.BASAL -> current.copy(
                basalName = entry.displayName,
                basalDurationHours = (entry.durationMinutes / 60).coerceAtLeast(1),
                basalUnitsPerContainer = entry.defaultContainerUnits,
                basalContainerType = entry.defaultContainerLabel,
                basalClinicalNotes = entry.clinicalNotes
            )
            InsulinCategory.RAPID -> current.copy(
                rapidName = entry.displayName,
                rapidOnsetMinutes = entry.onsetMinutes,
                rapidPeakMinutes = entry.peakMinutes,
                rapidDurationMinutes = entry.durationMinutes,
                rapidUnitsPerContainer = entry.defaultContainerUnits,
                rapidContainerType = entry.defaultContainerLabel,
                rapidFraction = 1.0,
                isPremixed = false,
                rapidClinicalNotes = entry.clinicalNotes
            )
            InsulinCategory.PREMIXED -> current.copy(
                rapidName = entry.displayName,
                rapidOnsetMinutes = entry.onsetMinutes,
                rapidPeakMinutes = entry.peakMinutes,
                rapidDurationMinutes = entry.bolusDiaMinutes,
                rapidUnitsPerContainer = entry.defaultContainerUnits,
                rapidContainerType = entry.defaultContainerLabel,
                rapidFraction = entry.rapidFraction,
                isPremixed = true,
                rapidClinicalNotes = entry.clinicalNotes
            )
        }
        saveInsulinRegimen(updated)
    }

    fun markRapidContainerOpenedNow() {
        viewModelScope.launch {
            preferencesManager.markRapidContainerOpenedNow()
            refreshInsulinConsumption()
            _uiState.update { it.copy(insulinSavedMessage = "Nova caneta/ampola rápida iniciada agora!") }
        }
    }

    fun markBasalContainerOpenedNow() {
        viewModelScope.launch {
            preferencesManager.markBasalContainerOpenedNow()
            refreshInsulinConsumption()
            _uiState.update { it.copy(insulinSavedMessage = "Nova caneta/ampola basal iniciada agora!") }
        }
    }

    fun clearInsulinSavedMessage() {
        _uiState.update { it.copy(insulinSavedMessage = null) }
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

    fun updateFoodSearchQuery(value: String) {
        val suggestions = if (value.trim().any { !it.isDigit() }) {
            FoodQueryCorrector.suggestCorrections(value)
        } else emptyList()

        _uiState.update {
            it.copy(
                foodSearchQuery = value,
                liveDidYouMean = suggestions,
                scannerError = null
            )
        }
    }

    fun applyDidYouMeanAndSearch(suggestion: String) {
        _uiState.update {
            it.copy(
                foodSearchQuery = suggestion,
                liveDidYouMean = emptyList()
            )
        }
        searchFoodByName(suggestion)
    }

    fun searchFoodByName(overrideQuery: String? = null) {
        val query = (overrideQuery ?: _uiState.value.foodSearchQuery).trim()
        if (query.isBlank()) return

        // If user typed a pure numeric barcode (8..14 digits), use direct barcode lookup
        if (query.all { it.isDigit() } && query.length in 8..14) {
            lookupBarcode(query)
            return
        }

        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isScanningLookup = true,
                    scannerError = null,
                    mealSavedMessage = null,
                    hasSearchedFood = true
                )
            }
            val tacoList = runCatching { tacoKnowledgeBase.searchFormatted(query) }.getOrDefault(emptyList())
            openFoodFactsClient.searchProductsByName(query)
                .onSuccess { res ->
                    _uiState.update {
                        it.copy(
                            isScanningLookup = false,
                            searchResults = res.products,
                            liveDidYouMean = res.didYouMean,
                            tacoItems = tacoList,
                            scannerError = if (res.products.isEmpty() && tacoList.isEmpty()) {
                                "Nenhum produto encontrado para \"$query\"."
                            } else null
                        )
                    }
                }
                .onFailure { err ->
                    val suggestions = FoodQueryCorrector.suggestCorrections(query)
                    _uiState.update {
                        it.copy(
                            isScanningLookup = false,
                            searchResults = emptyList(),
                            liveDidYouMean = suggestions,
                            tacoItems = tacoList,
                            scannerError = if (tacoList.isEmpty()) err.message else null
                        )
                    }
                }
        }
    }

    fun selectSearchedProduct(product: FoodProductInfo) {
        applySelectedProduct(product, clearSearchList = true)
    }

    fun selectTacoItem(item: TacoFoodItem) {
        val carbsStr = item.carbsPer100g?.let { formatCleanDecimal(it) }.orEmpty()
        if (carbsStr.isNotEmpty()) {
            updateAndRecalculate {
                copy(
                    carbsInput = carbsStr,
                    tacoItems = emptyList(),
                    bolusSavedMessage = null
                )
            }
        }
    }

    fun recordCalculatedBolus() {
        val state = _uiState.value
        val units = state.totalBolus
        if (units <= 0.0) return
        val regimen = insulinRegimen.value
        val type = if (regimen.isPremixed) "Pré-mistura" else "Rápida"
        viewModelScope.launch {
            repository.recordInsulin(units, type).onSuccess {
                refreshDefaultsAndIob()
                _uiState.update {
                    it.copy(bolusSavedMessage = "Aplicação de ${units}U ($type) registrada no diário!")
                }
            }
        }
    }

    fun lookupBarcode(barcode: String) {
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isScanningLookup = true,
                    scannerError = null,
                    mealSavedMessage = null,
                    searchResults = emptyList()
                )
            }
            openFoodFactsClient.fetchProduct(barcode)
                .onSuccess { product ->
                    applySelectedProduct(product, clearSearchList = true)
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(isScanningLookup = false, scannerError = err.message)
                    }
                }
        }
    }

    private fun applySelectedProduct(product: FoodProductInfo, clearSearchList: Boolean) {
        val defaultBasis = if (product.carbsPerServing != null) PortionBasis.SERVING else PortionBasis.PER_100G
        val baseCarbs = baseCarbsFor(product, defaultBasis)
        updateAndRecalculate {
            copy(
                isScanningLookup = false,
                scannedProduct = product,
                selectedProductImage = null,
                isLoadingProductImage = !product.imageUrl.isNullOrBlank(),
                portionBasis = defaultBasis,
                portionsInput = "1",
                searchResults = if (clearSearchList) emptyList() else searchResults,
                tacoItems = if (clearSearchList) emptyList() else tacoItems,
                liveDidYouMean = if (clearSearchList) emptyList() else liveDidYouMean,
                mealSavedMessage = null,
                carbsInput = formatCleanDecimal(baseCarbs)
            )
        }
        loadEphemeralProductImage(product.imageUrl)
        viewModelScope.launch {
            preferencesManager.saveLastScannedFoodProduct(product)
        }
    }

    fun clearSelectedProduct() {
        imageLoadJob?.cancel()
        _uiState.update {
            it.copy(
                scannedProduct = null,
                selectedProductImage = null,
                isLoadingProductImage = false,
                mealSavedMessage = null
            )
        }
    }

    fun selectPortionBasis(basis: PortionBasis) {
        val product = _uiState.value.scannedProduct ?: return
        val portions = (_uiState.value.portionsInput.replace(',', '.').toDoubleOrNull() ?: 1.0).coerceAtLeast(0.0)
        val scaledCarbs = round1(baseCarbsFor(product, basis) * portions)
        updateAndRecalculate {
            copy(
                portionBasis = basis,
                carbsInput = formatCleanDecimal(scaledCarbs),
                mealSavedMessage = null
            )
        }
    }

    fun updatePortions(value: String) {
        val product = _uiState.value.scannedProduct ?: run {
            _uiState.update { it.copy(portionsInput = value) }
            return
        }
        val parsed = value.replace(',', '.').toDoubleOrNull()?.coerceIn(0.0, 50.0)
        val newCarbs = if (parsed != null) {
            formatCleanDecimal(baseCarbsFor(product, _uiState.value.portionBasis) * parsed)
        } else _uiState.value.carbsInput

        updateAndRecalculate {
            copy(
                portionsInput = value,
                carbsInput = newCarbs,
                mealSavedMessage = null
            )
        }
    }

    fun stepPortions(delta: Double) {
        val current = _uiState.value.portionsInput.replace(',', '.').toDoubleOrNull() ?: 1.0
        val next = ((current + delta).coerceIn(0.5, 20.0) * 10.0).roundToInt() / 10.0
        val formatted = if (next % 1.0 == 0.0) next.toInt().toString() else next.toString()
        updatePortions(formatted)
    }

    private fun loadEphemeralProductImage(url: String?) {
        imageLoadJob?.cancel()
        if (url.isNullOrBlank()) return
        imageLoadJob = viewModelScope.launch {
            val bitmap = withContext(Dispatchers.IO) {
                runCatching {
                    val req = Request.Builder()
                        .url(url)
                        .addHeader("User-Agent", "LeniMetabolicIntelligence-Android/1.0")
                        .get()
                        .build()
                    okHttpClient.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful) return@use null
                        val body = resp.body ?: return@use null
                        val maxBytes = 5 * 1024 * 1024
                        val length = body.contentLength()
                        if (length > maxBytes) return@use null

                        val bytes = body.byteStream().use { input ->
                            val buffer = java.io.ByteArrayOutputStream()
                            val chunk = ByteArray(8192)
                            var total = 0
                            var read: Int
                            while (input.read(chunk).also { read = it } != -1) {
                                total += read
                                if (total > maxBytes) return@use null
                                buffer.write(chunk, 0, read)
                            }
                            buffer.toByteArray()
                        } ?: return@use null
                        if (bytes.isEmpty()) return@use null

                        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                        var sample = 1
                        while ((bounds.outWidth / sample) > 256 || (bounds.outHeight / sample) > 256) {
                            sample *= 2
                        }
                        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
                        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)?.asImageBitmap()
                    }
                }.getOrNull()
            }
            if (_uiState.value.scannedProduct?.imageUrl == url) {
                _uiState.update { it.copy(selectedProductImage = bitmap, isLoadingProductImage = false) }
            }
        }
    }

    fun registerScannedProductAsMeal() {
        val state = _uiState.value
        val product = state.scannedProduct ?: return
        val portions = state.portionsInput.replace(',', '.').toDoubleOrNull()?.coerceAtLeast(0.1) ?: 1.0
        val unitLabel = when (state.portionBasis) {
            PortionBasis.SERVING -> product.servingSize?.let { "porção ($it)" } ?: "porção"
            PortionBasis.PER_100G -> "100g"
        }
        val portionFmt = if (portions % 1.0 == 0.0) "${portions.toInt()}" else "$portions"
        val carbs = state.carbsInput.replace(',', '.').trim().toDoubleOrNull()
            ?: round1(baseCarbsFor(product, state.portionBasis) * portions)
        viewModelScope.launch {
            repository.recordMeal(carbs, "${product.name} (${portionFmt}x $unitLabel)")
                .onSuccess {
                    _uiState.update { it.copy(mealSavedMessage = "Refeição \"${product.name}\" (${portionFmt}x $unitLabel) registrada!") }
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
                carbs = updated.carbsInput.replace(',', '.').trim().toDoubleOrNull() ?: 0.0,
                icr = updated.icrInput.replace(',', '.').trim().toDoubleOrNull() ?: 15.0,
                glucose = updated.glucoseInput.replace(',', '.').trim().toDoubleOrNull(),
                target = updated.targetInput.replace(',', '.').trim().toDoubleOrNull() ?: 110.0,
                fsi = updated.fsiInput.replace(',', '.').trim().toDoubleOrNull() ?: 50.0,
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
        fun baseCarbsFor(product: FoodProductInfo, basis: PortionBasis): Double {
            val raw = when (basis) {
                PortionBasis.SERVING -> product.carbsPerServing ?: product.netCarbsPer100g
                PortionBasis.PER_100G -> product.netCarbsPer100g
            }
            return if (raw.isFinite()) raw.coerceAtLeast(0.0) else 0.0
        }

        fun calculateScaledCarbs(product: FoodProductInfo, basis: PortionBasis, portions: Double): Double {
            val safePortions = if (portions.isFinite()) portions.coerceAtLeast(0.0) else 0.0
            return round1(baseCarbsFor(product, basis) * safePortions)
        }

        fun estimateGlycemicIndex(product: FoodProductInfo): Int {
            val carbs = product.carbsPer100g.takeIf { it.isFinite() }?.coerceAtLeast(0.0) ?: 0.0
            if (carbs <= 2.0) return 15
            val sugars = product.sugarsPer100g.takeIf { it.isFinite() }?.coerceAtLeast(0.0) ?: 0.0
            val fiber = product.fiberPer100g.takeIf { it.isFinite() }?.coerceAtLeast(0.0) ?: 0.0
            val proteins = product.proteinsPer100g.takeIf { it.isFinite() }?.coerceAtLeast(0.0) ?: 0.0
            val fat = product.fatPer100g.takeIf { it.isFinite() }?.coerceAtLeast(0.0) ?: 0.0
            val sugarRatio = (sugars / carbs.coerceAtLeast(1.0)).coerceIn(0.0, 1.0)
            if (carbs < 8.0) {
                val lowCarbGi = 25.0 + (sugarRatio * 15.0) - (fiber * 1.5) - (proteins * 0.6) - (fat * 0.4)
                return lowCarbGi.roundToInt().coerceIn(15, 45)
            }
            val rawGi = 52.0 +
                (sugarRatio * 30.0) -
                (fiber * 2.2) -
                (proteins * 0.55) -
                (fat * 0.35)
            return rawGi.roundToInt().coerceIn(15, 95)
        }

        fun calculateGlycemicLoad(gi: Int, netCarbsGrams: Double): Double {
            val safeGi = gi.coerceIn(0, 100)
            val safeCarbs = if (netCarbsGrams.isFinite()) netCarbsGrams.coerceAtLeast(0.0) else 0.0
            return round1((safeGi * safeCarbs) / 100.0)
        }

        fun calculateBolusEstimate(
            carbs: Double,
            icr: Double,
            glucose: Double?,
            target: Double,
            fsi: Double,
            activeInsulin: Double = 0.0
        ): Triple<Double, Double, Double> {
            val safeCarbs = if (carbs.isFinite()) carbs.coerceAtLeast(0.0) else 0.0
            val safeIcr = if (icr.isFinite()) icr.coerceAtLeast(1.0) else 15.0
            val safeFsi = if (fsi.isFinite()) fsi.coerceAtLeast(1.0) else 50.0
            val safeTarget = if (target.isFinite()) target.coerceAtLeast(40.0) else 110.0
            val safeIob = if (activeInsulin.isFinite()) activeInsulin.coerceAtLeast(0.0) else 0.0
            val safeGlucose = glucose?.takeIf { it.isFinite() && it > 0.0 }

            val meal = safeCarbs / safeIcr
            val rawCorr = if (safeGlucose != null && safeGlucose > safeTarget) {
                max(0.0, (safeGlucose - safeTarget) / safeFsi)
            } else 0.0
            val corr = max(0.0, rawCorr - safeIob)
            return Triple(round1(meal), round1(corr), round1(meal + corr))
        }

        internal fun formatCleanDecimal(v: Double): String {
            val rounded = round1(v)
            return if (rounded % 1.0 == 0.0) rounded.toLong().toString() else rounded.toString()
        }

        private fun round1(v: Double): Double =
            if (v.isFinite()) kotlin.math.round(v * 10.0) / 10.0 else 0.0
    }
}
