package com.libre.metabolic.ui.screens.onboarding

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.libre.metabolic.data.local.AiProviderPreset
import com.libre.metabolic.data.local.InsulinRegimenConfig
import com.libre.metabolic.data.local.PreferencesManager
import com.libre.metabolic.data.remote.OpenFdaClient
import com.libre.metabolic.domain.model.ChatMessage
import com.libre.metabolic.domain.model.InsulinCatalog
import com.libre.metabolic.domain.model.InsulinCategory
import com.libre.metabolic.domain.repository.MetabolicRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import java.util.Locale
import java.util.UUID
import javax.inject.Inject

data class OnboardingUiState(
    val ageInput: String = "",
    val weightInput: String = "",
    val heightInput: String = "",
    val targetMinInput: String = "70",
    val targetMaxInput: String = "180",
    val rapidName: String = "NovoRapid (Asparte)",
    val basalName: String = "Lantus / Basaglar (Glargina U100)",
    val basalDailyUnitsInput: String = "",
    val usesRapid: Boolean = true,
    val usesBasal: Boolean = true,
    val aiPreset: AiProviderPreset = AiProviderPreset.GEMINI,
    val aiApiKey: String = "",
    val aiModel: String = AiProviderPreset.GEMINI.defaultModel,
    val aiMessages: List<ChatMessage> = emptyList(),
    val isAiSending: Boolean = false,
    val aiError: String? = null,
    val isSaving: Boolean = false,
    val isInsulinScanning: Boolean = false,
    val insulinScanMessage: String? = null,
    val insulinScanError: String? = null
)

@HiltViewModel
class OnboardingViewModel @Inject constructor(
    private val repository: MetabolicRepository,
    private val preferencesManager: PreferencesManager,
    private val openFdaClient: OpenFdaClient
) : ViewModel() {

    private val _uiState = MutableStateFlow(OnboardingUiState())
    val uiState: StateFlow<OnboardingUiState> = _uiState.asStateFlow()

    private var basalSaveJob: Job? = null

    init {
        loadInitialData()
        observePreferences()
    }

    private fun loadInitialData() {
        viewModelScope.launch {
            repository.getProfile().onSuccess { p ->
                _uiState.update {
                    it.copy(
                        ageInput = p.age?.toString() ?: "",
                        weightInput = p.weight?.let { w -> if (w % 1.0 == 0.0) w.toInt().toString() else w.toString() } ?: "",
                        heightInput = p.heightCm?.let { h -> if (h % 1.0 == 0.0) h.toInt().toString() else h.toString() } ?: "",
                        targetMinInput = p.targetMin.toInt().toString(),
                        targetMaxInput = p.targetMax.toInt().toString()
                    )
                }
            }
        }
    }

    private fun observePreferences() {
        viewModelScope.launch {
            preferencesManager.insulinRegimenFlow.collectLatest { regimen ->
                _uiState.update { current ->
                    // Never clear user-typed basal input when preferences flow emits
                    val preservedBasalInput = if (current.basalDailyUnitsInput.isNotBlank()) {
                        current.basalDailyUnitsInput
                    } else if (regimen.basalDailyScheduledUnits > 0.0) {
                        if (regimen.basalDailyScheduledUnits % 1.0 == 0.0) {
                            regimen.basalDailyScheduledUnits.toInt().toString()
                        } else {
                            regimen.basalDailyScheduledUnits.toString()
                        }
                    } else {
                        ""
                    }
                    current.copy(
                        rapidName = regimen.rapidName,
                        basalName = regimen.basalName,
                        basalDailyUnitsInput = preservedBasalInput
                    )
                }
            }
        }
        viewModelScope.launch {
            preferencesManager.aiProviderPresetFlow.collectLatest { preset ->
                _uiState.update { it.copy(aiPreset = preset) }
            }
        }
        viewModelScope.launch {
            preferencesManager.geminiApiKeyFlow.collectLatest { key ->
                _uiState.update { it.copy(aiApiKey = key) }
            }
        }
        viewModelScope.launch {
            preferencesManager.geminiModelFlow.collectLatest { model ->
                _uiState.update { it.copy(aiModel = model) }
            }
        }
    }

    fun updateProfileInputs(
        age: String = _uiState.value.ageInput,
        weight: String = _uiState.value.weightInput,
        height: String = _uiState.value.heightInput,
        targetMin: String = _uiState.value.targetMinInput,
        targetMax: String = _uiState.value.targetMaxInput
    ) {
        _uiState.update {
            it.copy(
                ageInput = age,
                weightInput = weight,
                heightInput = height,
                targetMinInput = targetMin,
                targetMaxInput = targetMax
            )
        }
    }

    fun selectRapidPreset(catalogId: String?) {
        if (catalogId == null) {
            _uiState.update { it.copy(usesRapid = false) }
            return
        }
        val entry = InsulinCatalog.entries.firstOrNull { it.id == catalogId } ?: return
        _uiState.update { it.copy(usesRapid = true, rapidName = entry.displayName) }
        viewModelScope.launch {
            val current = preferencesManager.getInsulinRegimen()
            val userTypedUnits = _uiState.value.basalDailyUnitsInput.trim().replace(',', '.').toDoubleOrNull()
            preferencesManager.setInsulinRegimen(
                current.copy(
                    rapidName = entry.displayName,
                    rapidOnsetMinutes = entry.onsetMinutes,
                    rapidPeakMinutes = entry.peakMinutes,
                    rapidDurationMinutes = entry.bolusDiaMinutes,
                    rapidFraction = entry.rapidFraction,
                    rapidUnitsPerContainer = entry.defaultContainerUnits,
                    rapidContainerType = entry.defaultContainerLabel,
                    rapidClinicalNotes = entry.clinicalNotes,
                    isPremixed = entry.category == InsulinCategory.PREMIXED,
                    basalDailyScheduledUnits = userTypedUnits ?: current.basalDailyScheduledUnits
                )
            )
        }
    }

    fun selectBasalPreset(catalogId: String?) {
        if (catalogId == null) {
            _uiState.update { it.copy(usesBasal = false, basalDailyUnitsInput = "") }
            viewModelScope.launch {
                val current = preferencesManager.getInsulinRegimen()
                preferencesManager.setInsulinRegimen(current.copy(basalDailyScheduledUnits = 0.0))
            }
            return
        }
        val entry = InsulinCatalog.entries.firstOrNull { it.id == catalogId } ?: return
        _uiState.update { it.copy(usesBasal = true, basalName = entry.displayName) }
        viewModelScope.launch {
            val current = preferencesManager.getInsulinRegimen()
            val userTypedUnits = _uiState.value.basalDailyUnitsInput.trim().replace(',', '.').toDoubleOrNull()
            preferencesManager.setInsulinRegimen(
                current.copy(
                    basalName = entry.displayName,
                    basalDurationHours = (entry.durationMinutes / 60).coerceIn(6, 168),
                    basalUnitsPerContainer = entry.defaultContainerUnits,
                    basalContainerType = entry.defaultContainerLabel,
                    basalClinicalNotes = entry.clinicalNotes,
                    basalDailyScheduledUnits = userTypedUnits ?: current.basalDailyScheduledUnits
                )
            )
        }
    }

    fun updateBasalDailyUnitsInput(value: String) {
        _uiState.update { it.copy(basalDailyUnitsInput = value) }
        basalSaveJob?.cancel()
        val parsed = value.trim().replace(',', '.').toDoubleOrNull()
        if (parsed != null && parsed >= 0.0) {
            basalSaveJob = viewModelScope.launch {
                delay(400)
                val current = preferencesManager.getInsulinRegimen()
                preferencesManager.setInsulinRegimen(current.copy(basalDailyScheduledUnits = parsed))
            }
        }
    }

    fun saveCustomRapidInsulin(
        name: String,
        durationMinutes: Int,
        unitsPerContainer: Double
    ) {
        val cleanName = name.trim()
        if (cleanName.isBlank()) return
        _uiState.update { it.copy(usesRapid = true, rapidName = cleanName) }
        viewModelScope.launch {
            val current = preferencesManager.getInsulinRegimen()
            val userTypedUnits = _uiState.value.basalDailyUnitsInput.trim().replace(',', '.').toDoubleOrNull()
            preferencesManager.setInsulinRegimen(
                current.copy(
                    rapidName = cleanName,
                    rapidOnsetMinutes = 15,
                    rapidPeakMinutes = (durationMinutes / 4).coerceAtLeast(30),
                    rapidDurationMinutes = durationMinutes.coerceIn(60, 720),
                    rapidFraction = 1.0,
                    rapidUnitsPerContainer = unitsPerContainer.coerceAtLeast(10.0),
                    rapidContainerType = "Personalizada (${unitsPerContainer.toInt()}U)",
                    rapidClinicalNotes = "Insulina rápida/bolus personalizada",
                    isPremixed = false,
                    basalDailyScheduledUnits = userTypedUnits ?: current.basalDailyScheduledUnits
                )
            )
        }
    }

    fun saveCustomBasalInsulin(
        name: String,
        durationHours: Int,
        unitsPerContainer: Double
    ) {
        val cleanName = name.trim()
        if (cleanName.isBlank()) return
        _uiState.update { it.copy(usesBasal = true, basalName = cleanName) }
        viewModelScope.launch {
            val current = preferencesManager.getInsulinRegimen()
            val userTypedUnits = _uiState.value.basalDailyUnitsInput.trim().replace(',', '.').toDoubleOrNull()
            preferencesManager.setInsulinRegimen(
                current.copy(
                    basalName = cleanName,
                    basalDurationHours = durationHours.coerceIn(6, 168),
                    basalUnitsPerContainer = unitsPerContainer.coerceAtLeast(10.0),
                    basalContainerType = "Personalizada (${unitsPerContainer.toInt()}U)",
                    basalClinicalNotes = "Insulina basal personalizada",
                    basalDailyScheduledUnits = userTypedUnits ?: current.basalDailyScheduledUnits
                )
            )
        }
    }

    fun analyzeInsulinPhoto(photoFile: File) {
        _uiState.update {
            it.copy(
                isInsulinScanning = true,
                insulinScanError = null,
                insulinScanMessage = "Analisando foto da embalagem/caneta..."
            )
        }
        val prompt = "Por favor, examine atentamente esta foto de embalagem/frasco/caneta de insulina. Identifique a marca, tipo de insulina (se é rápida/ultrarrápida prandial ou basal longa), duração e unidades do frasco/caneta. Execute a ferramenta `configure_insulin_regimen` com os parâmetros apropriados (como `rapid_query`, `basal_query`, `rapid_units_per_container` ou `basal_units_per_container`) para registrar este medicamento no aplicativo."
        val userMsg = ChatMessage(
            id = UUID.randomUUID().toString(),
            role = "user",
            content = "📷 Foto da insulina para identificação: $prompt",
            imageUri = photoFile.absolutePath
        )
        viewModelScope.launch {
            repository.sendChatMessage(listOf(userMsg), photoFile)
                .onSuccess { reply ->
                    _uiState.update {
                        it.copy(
                            isInsulinScanning = false,
                            insulinScanMessage = reply.text.ifBlank { "Insulina identificada e configurada com sucesso!" }
                        )
                    }
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(
                            isInsulinScanning = false,
                            insulinScanError = "Erro ao identificar foto: ${err.message}"
                        )
                    }
                }
        }
    }

    fun lookupInsulinBarcode(barcode: String) {
        val cleanBarcode = barcode.trim()
        if (cleanBarcode.isBlank()) return

        _uiState.update {
            it.copy(
                isInsulinScanning = true,
                insulinScanError = null,
                insulinScanMessage = "Buscando código $cleanBarcode no catálogo..."
            )
        }

        // 1. Direct Catalog Match
        val catalogEntry = InsulinCatalog.findByBarcode(cleanBarcode)
        if (catalogEntry != null) {
            if (catalogEntry.category == InsulinCategory.BASAL) {
                selectBasalPreset(catalogEntry.id)
            } else {
                selectRapidPreset(catalogEntry.id)
            }
            _uiState.update {
                it.copy(
                    isInsulinScanning = false,
                    insulinScanMessage = "Insulina identificada no catálogo: ${catalogEntry.displayName}"
                )
            }
            return
        }

        // 2. OpenFDA / AI Fallback
        viewModelScope.launch {
            val fdaResult = runCatching { openFdaClient.lookupMedication(cleanBarcode) }.getOrNull()
            val fdaMedName = fdaResult?.getOrNull()?.name

            val prompt = buildString {
                append("O usuário leu o código de barras EAN/UPC $cleanBarcode de um medicamento/insulina.")
                if (!fdaMedName.isNullOrBlank()) {
                    append(" Pela base regulatória/bula, trata-se de: $fdaMedName.")
                }
                append(" Identifique se é insulina rápida, ultrarrápida ou basal, qual a marca e unidades por caneta/frasco, e chame a ferramenta `configure_insulin_regimen` para atualizar as configurações.")
            }

            val userMsg = ChatMessage(
                id = UUID.randomUUID().toString(),
                role = "user",
                content = prompt
            )
            repository.sendChatMessage(listOf(userMsg), null)
                .onSuccess { reply ->
                    _uiState.update {
                        it.copy(
                            isInsulinScanning = false,
                            insulinScanMessage = reply.text.ifBlank { "Código de barras processado com sucesso!" }
                        )
                    }
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(
                            isInsulinScanning = false,
                            insulinScanError = if (!fdaMedName.isNullOrBlank()) {
                                "Detectado \"$fdaMedName\", mas não foi possível configurar automaticamente via IA."
                            } else {
                                "Código $cleanBarcode não encontrado: ${err.message}"
                            }
                        )
                    }
                }
        }
    }

    fun dismissInsulinScanNotice() {
        _uiState.update { it.copy(insulinScanMessage = null, insulinScanError = null) }
    }

    fun saveApiConfig(preset: AiProviderPreset, apiKey: String) {
        val cleanKey = apiKey.trim()
        if (preset.requiresApiKey && cleanKey.isBlank()) return
        viewModelScope.launch {
            preferencesManager.setAiConfig(
                presetId = preset.id,
                baseUrl = preset.defaultBaseUrl,
                key = cleanKey,
                model = preset.defaultModel
            )
        }
    }

    fun sendAiMessage(text: String) {
        val trimmed = text.trim()
        if (trimmed.isBlank()) return
        val userMsg = ChatMessage(
            id = UUID.randomUUID().toString(),
            role = "user",
            content = trimmed
        )
        _uiState.update {
            it.copy(
                aiMessages = it.aiMessages + userMsg,
                isAiSending = true,
                aiError = null
            )
        }
        viewModelScope.launch {
            repository.sendChatMessage(_uiState.value.aiMessages, null)
                .onSuccess { reply ->
                    val botMsg = ChatMessage(
                        id = UUID.randomUUID().toString(),
                        role = "model",
                        content = reply.text,
                        executedTools = reply.executedTools
                    )
                    _uiState.update {
                        it.copy(
                            aiMessages = it.aiMessages + botMsg,
                            isAiSending = false
                        )
                    }
                    // Refresh profile so onboarding fields immediately reflect AI tool updates
                    loadInitialData()
                }
                .onFailure { err ->
                    val prefix = if (Locale.getDefault().language.equals("pt", ignoreCase = true)) {
                        "Erro ao falar com a IA"
                    } else {
                        "AI error"
                    }
                    _uiState.update {
                        it.copy(
                            isAiSending = false,
                            aiError = "$prefix: ${err.message}"
                        )
                    }
                }
        }
    }

    fun completeOnboarding(saveInputs: Boolean = true, onDone: () -> Unit = {}) {
        viewModelScope.launch {
            _uiState.update { it.copy(isSaving = true) }
            if (saveInputs) {
                val s = _uiState.value
                val age = s.ageInput.trim().toIntOrNull()
                val weight = s.weightInput.trim().replace(',', '.').toDoubleOrNull()
                val rawHeight = s.heightInput.trim().replace(',', '.').toDoubleOrNull()
                val heightCm = rawHeight?.let { if (it in 0.5..3.0) it * 100.0 else it }
                val tMin = s.targetMinInput.trim().replace(',', '.').toDoubleOrNull() ?: 70.0
                val tMax = s.targetMaxInput.trim().replace(',', '.').toDoubleOrNull() ?: 180.0
                if (age != null || weight != null || heightCm != null || tMin != 70.0 || tMax != 180.0) {
                    repository.updateProfile(
                        age = age,
                        weight = weight,
                        heightCm = heightCm,
                        targetMin = tMin,
                        targetMax = tMax
                    )
                }
                val basalDaily = s.basalDailyUnitsInput.trim().replace(',', '.').toDoubleOrNull()
                if (basalDaily != null) {
                    val regimen = preferencesManager.getInsulinRegimen()
                    preferencesManager.setInsulinRegimen(
                        regimen.copy(basalDailyScheduledUnits = basalDaily.coerceAtLeast(0.0))
                    )
                }
            }
            preferencesManager.setOnboardingCompleted(true)
            _uiState.update { it.copy(isSaving = false) }
            onDone()
        }
    }
}
