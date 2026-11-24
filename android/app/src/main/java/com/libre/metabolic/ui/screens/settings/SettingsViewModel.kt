package com.libre.metabolic.ui.screens.settings

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.libre.metabolic.data.health.HealthConnectManager
import com.libre.metabolic.data.local.AlertAndCalcConfig
import com.libre.metabolic.data.local.CarConfig
import com.libre.metabolic.data.local.LibreViewImportResult
import com.libre.metabolic.data.local.LibreViewImporter
import com.libre.metabolic.data.local.PreferencesManager
import com.libre.metabolic.data.local.SettingsBackupManager
import com.libre.metabolic.domain.repository.MetabolicRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.Locale
import javax.inject.Inject

data class SettingsUiState(
    val selectedTab: Int = 0,
    val isHealthConnectAvailable: Boolean = false,
    val hasHealthConnectPermissions: Boolean = false,
    val targetMinInput: String = "70",
    val targetMaxInput: String = "180",
    val ageInput: String = "",
    val weightInput: String = "",
    val statusMessage: String? = null,
    val isImportingLibreView: Boolean = false,
    val libreViewImportResult: LibreViewImportResult? = null
)

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val preferencesManager: PreferencesManager,
    private val healthConnectManager: HealthConnectManager,
    private val repository: MetabolicRepository,
    private val backupManager: SettingsBackupManager,
    private val libreViewImporter: LibreViewImporter
) : ViewModel() {

    private val _uiState = MutableStateFlow(SettingsUiState())
    val uiState: StateFlow<SettingsUiState> = _uiState.asStateFlow()

    val geminiApiKey: StateFlow<String> = preferencesManager.geminiApiKeyFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), "")

    val geminiModel: StateFlow<String> = preferencesManager.geminiModelFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), "gemini-2.5-flash")

    val libreEnabled: StateFlow<Boolean> = preferencesManager.libreEnabledFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), true)

    val libreEmail: StateFlow<String> = preferencesManager.libreEmailFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), "")

    val librePassword: StateFlow<String> = preferencesManager.librePasswordFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), "")

    val libreRegion: StateFlow<String> = preferencesManager.libreRegionFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), "la")

    val nightscoutEnabled: StateFlow<Boolean> = preferencesManager.nightscoutEnabledFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    val nightscoutUrl: StateFlow<String> = preferencesManager.nightscoutUrlFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), "")

    val nightscoutSecret: StateFlow<String> = preferencesManager.nightscoutSecretFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), "")

    val healthConnectPermissions: Set<String> = healthConnectManager.permissions

    val healthConnectEnabled: StateFlow<Boolean> = preferencesManager.healthConnectEnabledFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), true)

    val carConfig: StateFlow<CarConfig> = preferencesManager.carConfigFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), CarConfig())

    val alertAndCalcConfig: StateFlow<AlertAndCalcConfig> = preferencesManager.alertAndCalcConfigFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), AlertAndCalcConfig())

    val isSickDayActive: StateFlow<Boolean> = preferencesManager.sickDayExpiresFlow
        .map { it > System.currentTimeMillis() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    init {
        checkHealthConnectStatus()
        loadProfile()
    }

    fun selectTab(index: Int) {
        _uiState.update { it.copy(selectedTab = index, statusMessage = null) }
    }

    fun checkHealthConnectStatus() {
        viewModelScope.launch {
            val available = healthConnectManager.isAvailable()
            val granted = if (available) healthConnectManager.hasAllPermissions() else false
            _uiState.update {
                it.copy(
                    isHealthConnectAvailable = available,
                    hasHealthConnectPermissions = granted
                )
            }
        }
    }

    private fun loadProfile() {
        viewModelScope.launch {
            repository.getProfile().onSuccess { profile ->
                _uiState.update {
                    it.copy(
                        targetMinInput = profile.targetMin.toInt().toString(),
                        targetMaxInput = profile.targetMax.toInt().toString(),
                        ageInput = profile.age?.toString() ?: "",
                        weightInput = profile.weight?.toString() ?: ""
                    )
                }
            }
        }
    }

    fun saveGeminiConfig(key: String, model: String) {
        viewModelScope.launch {
            preferencesManager.setGeminiConfig(key, model)
            _uiState.update { it.copy(statusMessage = "Configurações de IA salvas!") }
        }
    }

    fun setLibreEnabled(enabled: Boolean) {
        viewModelScope.launch { preferencesManager.setLibreEnabled(enabled) }
    }

    fun saveAndSyncLibre(email: String, password: String, region: String) {
        viewModelScope.launch {
            preferencesManager.setLibreCredentials(email, password, region)
            _uiState.update { it.copy(statusMessage = "Sincronizando com LibreLinkUp...") }
            repository.syncLibre()
                .onSuccess {
                    _uiState.update { it.copy(statusMessage = "LibreLinkUp sincronizado com sucesso!") }
                }
                .onFailure { err ->
                    _uiState.update { it.copy(statusMessage = "Erro LibreLinkUp: ${err.message}") }
                }
        }
    }

    fun setNightscoutEnabled(enabled: Boolean) {
        viewModelScope.launch { preferencesManager.setNightscoutEnabled(enabled) }
    }

    fun saveAndSyncNightscout(url: String, secret: String) {
        viewModelScope.launch {
            preferencesManager.setNightscoutCredentials(url, secret)
            _uiState.update { it.copy(statusMessage = "Sincronizando com Nightscout...") }
            repository.syncLibre()
                .onSuccess {
                    _uiState.update { it.copy(statusMessage = "Nightscout sincronizado com sucesso!") }
                }
                .onFailure { err ->
                    _uiState.update { it.copy(statusMessage = "Erro Nightscout: ${err.message}") }
                }
        }
    }

    fun setHealthConnectEnabled(enabled: Boolean) {
        viewModelScope.launch { preferencesManager.setHealthConnectEnabled(enabled) }
    }

    fun syncHealthConnectNow() {
        viewModelScope.launch {
            repository.syncHealthConnectToBackend()
                .onSuccess { count ->
                    _uiState.update { it.copy(statusMessage = "$count leituras importadas do Health Connect.") }
                }
                .onFailure { err ->
                    _uiState.update { it.copy(statusMessage = "Erro Health Connect: ${err.message}") }
                }
        }
    }

    fun saveTargetsAndCalcDefaults(
        targetMinStr: String,
        targetMaxStr: String,
        hyperAlertStr: String,
        alertsEnabled: Boolean,
        icrStr: String,
        fsiStr: String,
        calcTargetStr: String,
        ageStr: String,
        weightStr: String
    ) {
        viewModelScope.launch {
            val rawMin = targetMinStr.toDoubleOrNull() ?: 70.0
            val rawMax = targetMaxStr.toDoubleOrNull() ?: 180.0
            val safeMin = rawMin.coerceIn(50.0, 140.0)
            val safeMax = rawMax.coerceIn(safeMin + 20.0, 300.0)
            val hyper = hyperAlertStr.toDoubleOrNull() ?: 250.0
            val icr = icrStr.toDoubleOrNull() ?: 15.0
            val fsi = fsiStr.toDoubleOrNull() ?: 50.0
            val cTarget = calcTargetStr.toDoubleOrNull() ?: 110.0
            val age = ageStr.toIntOrNull()
            val weight = weightStr.toDoubleOrNull()

            preferencesManager.setAlertAndCalcConfig(
                alertsEnabled = alertsEnabled,
                hyperThreshold = hyper,
                defaultIcr = icr,
                defaultFsi = fsi,
                defaultTargetGlucose = cTarget
            )
            repository.updateProfile(age, weight, safeMin, safeMax)
            _uiState.update {
                it.copy(
                    targetMinInput = safeMin.toInt().toString(),
                    targetMaxInput = safeMax.toInt().toString(),
                    statusMessage = "Metas, Calculadora e Perfil atualizados!"
                )
            }
        }
    }

    fun saveCarConfig(notificationsEnabled: Boolean, quickCarbStr: String, showIob: Boolean) {
        viewModelScope.launch {
            val grams = quickCarbStr.toDoubleOrNull() ?: 15.0
            preferencesManager.setCarConfig(notificationsEnabled, grams, showIob)
            _uiState.update { it.copy(statusMessage = "Configurações do Android Auto salvas!") }
        }
    }

    fun toggleSickDay(currentlyActive: Boolean) {
        viewModelScope.launch {
            if (currentlyActive) {
                preferencesManager.clearSickDay()
                _uiState.update { it.copy(statusMessage = "Modo Atenção desativado.") }
            } else {
                preferencesManager.activateSickDay24h()
                _uiState.update { it.copy(statusMessage = "Modo Atenção (24h) ativado.") }
            }
        }
    }

    fun exportSettingsBackup() {
        viewModelScope.launch {
            backupManager.exportAndShare()
                .onSuccess { _uiState.update { it.copy(statusMessage = "Backup JSON gerado!") } }
                .onFailure { err -> _uiState.update { it.copy(statusMessage = "Erro ao exportar: ${err.message}") } }
        }
    }

    fun importSettingsBackup(rawJson: String) {
        viewModelScope.launch {
            backupManager.importFromJson(rawJson)
                .onSuccess {
                    loadProfile()
                    _uiState.update { it.copy(statusMessage = "Configurações importadas com sucesso!") }
                }
                .onFailure { err ->
                    _uiState.update { it.copy(statusMessage = "Erro ao importar: ${err.message}") }
                }
        }
    }

    fun importLibreViewFile(uri: Uri) {
        val isPt = Locale.getDefault().language.startsWith("pt", ignoreCase = true)
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isImportingLibreView = true,
                    libreViewImportResult = null,
                    statusMessage = if (isPt) "Processando arquivo LibreView..." else "Processing LibreView file..."
                )
            }
            libreViewImporter.importFromUri(uri)
                .onSuccess { result ->
                    if (result.targetsUpdated != null) {
                        loadProfile()
                    }
                    _uiState.update {
                        it.copy(
                            isImportingLibreView = false,
                            libreViewImportResult = result,
                            statusMessage = if (isPt) {
                                "Importação LibreView (${result.format}) concluída: ${result.fileName}"
                            } else {
                                "LibreView (${result.format}) import complete: ${result.fileName}"
                            }
                        )
                    }
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(
                            isImportingLibreView = false,
                            statusMessage = if (isPt) {
                                "Erro ao importar LibreView: ${err.message}"
                            } else {
                                "LibreView import error: ${err.message}"
                            }
                        )
                    }
                }
        }
    }

    fun dismissLibreViewImportResult() {
        _uiState.update { it.copy(libreViewImportResult = null) }
    }
}
