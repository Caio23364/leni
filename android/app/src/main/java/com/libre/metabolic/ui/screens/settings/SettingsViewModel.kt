package com.libre.metabolic.ui.screens.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.libre.metabolic.data.health.HealthConnectManager
import com.libre.metabolic.data.local.PreferencesManager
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
import javax.inject.Inject

data class SettingsUiState(
    val isHealthConnectAvailable: Boolean = false,
    val hasHealthConnectPermissions: Boolean = false,
    val ageInput: String = "",
    val weightInput: String = "",
    val statusMessage: String? = null
)

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val preferencesManager: PreferencesManager,
    private val healthConnectManager: HealthConnectManager,
    private val repository: MetabolicRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(SettingsUiState())
    val uiState: StateFlow<SettingsUiState> = _uiState.asStateFlow()

    val geminiApiKey: StateFlow<String> = preferencesManager.geminiApiKeyFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), "")

    val libreEmail: StateFlow<String> = preferencesManager.libreEmailFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), "")

    val librePassword: StateFlow<String> = preferencesManager.librePasswordFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), "")

    val libreRegion: StateFlow<String> = preferencesManager.libreRegionFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), "la")

    val nightscoutUrl: StateFlow<String> = preferencesManager.nightscoutUrlFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), "")

    val nightscoutSecret: StateFlow<String> = preferencesManager.nightscoutSecretFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), "")

    val healthConnectEnabled: StateFlow<Boolean> = preferencesManager.healthConnectEnabledFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), true)

    val isSickDayActive: StateFlow<Boolean> = preferencesManager.sickDayExpiresFlow
        .map { it > System.currentTimeMillis() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    init {
        checkHealthConnectStatus()
        loadProfile()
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
                        ageInput = profile.age?.toString() ?: "",
                        weightInput = profile.weight?.toString() ?: ""
                    )
                }
            }
        }
    }

    fun saveGeminiApiKey(key: String) {
        viewModelScope.launch {
            preferencesManager.setGeminiApiKey(key)
            _uiState.update { it.copy(statusMessage = "Chave Gemini salva localmente!") }
        }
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
        viewModelScope.launch {
            preferencesManager.setHealthConnectEnabled(enabled)
        }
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

    fun saveProfile(ageStr: String, weightStr: String) {
        viewModelScope.launch {
            val age = ageStr.toIntOrNull()
            val weight = weightStr.toDoubleOrNull()
            repository.updateProfile(age, weight)
                .onSuccess {
                    _uiState.update { it.copy(statusMessage = "Perfil metabólico atualizado!") }
                }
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
}
