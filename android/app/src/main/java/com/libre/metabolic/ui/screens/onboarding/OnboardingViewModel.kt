package com.libre.metabolic.ui.screens.onboarding

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.libre.metabolic.data.local.AiProviderPreset
import com.libre.metabolic.data.local.InsulinRegimenConfig
import com.libre.metabolic.data.local.PreferencesManager
import com.libre.metabolic.domain.model.ChatMessage
import com.libre.metabolic.domain.model.InsulinCatalog
import com.libre.metabolic.domain.model.InsulinCategory
import com.libre.metabolic.domain.repository.MetabolicRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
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
    val isSaving: Boolean = false
)

@HiltViewModel
class OnboardingViewModel @Inject constructor(
    private val repository: MetabolicRepository,
    private val preferencesManager: PreferencesManager
) : ViewModel() {

    private val _uiState = MutableStateFlow(OnboardingUiState())
    val uiState: StateFlow<OnboardingUiState> = _uiState.asStateFlow()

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
                _uiState.update {
                    it.copy(
                        rapidName = regimen.rapidName,
                        basalName = regimen.basalName,
                        basalDailyUnitsInput = if (regimen.basalDailyScheduledUnits > 0.0) {
                            if (regimen.basalDailyScheduledUnits % 1.0 == 0.0) {
                                regimen.basalDailyScheduledUnits.toInt().toString()
                            } else {
                                regimen.basalDailyScheduledUnits.toString()
                            }
                        } else ""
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
                    isPremixed = entry.category == InsulinCategory.PREMIXED
                )
            )
        }
    }

    fun selectBasalPreset(catalogId: String?) {
        if (catalogId == null) {
            _uiState.update { it.copy(usesBasal = false, basalDailyUnitsInput = "") }
            return
        }
        val entry = InsulinCatalog.entries.firstOrNull { it.id == catalogId } ?: return
        _uiState.update { it.copy(usesBasal = true, basalName = entry.displayName) }
        viewModelScope.launch {
            val current = preferencesManager.getInsulinRegimen()
            preferencesManager.setInsulinRegimen(
                current.copy(
                    basalName = entry.displayName,
                    basalDurationHours = (entry.durationMinutes / 60).coerceIn(6, 168),
                    basalUnitsPerContainer = entry.defaultContainerUnits,
                    basalContainerType = entry.defaultContainerLabel,
                    basalClinicalNotes = entry.clinicalNotes
                )
            )
        }
    }

    fun updateBasalDailyUnitsInput(value: String) {
        _uiState.update { it.copy(basalDailyUnitsInput = value) }
    }

    fun saveApiConfig(preset: AiProviderPreset, apiKey: String) {
        val cleanKey = apiKey.trim()
        if (cleanKey.isBlank()) return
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
                val height = s.heightInput.trim().replace(',', '.').toDoubleOrNull()
                val tMin = s.targetMinInput.trim().replace(',', '.').toDoubleOrNull() ?: 70.0
                val tMax = s.targetMaxInput.trim().replace(',', '.').toDoubleOrNull() ?: 180.0
                if (age != null || weight != null || height != null || tMin != 70.0 || tMax != 180.0) {
                    repository.updateProfile(
                        age = age,
                        weight = weight,
                        heightCm = height,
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
