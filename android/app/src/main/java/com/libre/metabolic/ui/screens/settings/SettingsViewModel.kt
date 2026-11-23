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

    val serverUrl: StateFlow<String> = preferencesManager.serverUrlFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), PreferencesManager.DEFAULT_SERVER_URL)

    val healthConnectEnabled: StateFlow<Boolean> = preferencesManager.healthConnectEnabledFlow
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

    fun saveServerUrl(url: String) {
        viewModelScope.launch {
            preferencesManager.setServerUrl(url.trim())
            _uiState.update { it.copy(statusMessage = "URL do servidor salva!") }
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
                    _uiState.update { it.copy(statusMessage = "$count leituras enviadas do Health Connect.") }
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

    fun activateSickDay() {
        viewModelScope.launch {
            preferencesManager.activateSickDay24h()
            _uiState.update { it.copy(statusMessage = "Modo Atenção (24h) ativado.") }
        }
    }

    fun clearMessage() {
        _uiState.update { it.copy(statusMessage = null) }
    }
}
