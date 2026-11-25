package com.libre.metabolic.ui.screens.settings

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.libre.metabolic.data.health.HealthConnectManager
import com.libre.metabolic.data.health.HealthConnectPermissionDetail
import com.libre.metabolic.data.health.HealthConnectStatus
import com.libre.metabolic.data.local.AiProviderPreset
import com.libre.metabolic.data.local.AlertAndCalcConfig
import com.libre.metabolic.data.local.CarConfig
import com.libre.metabolic.data.local.LibreViewImportResult
import com.libre.metabolic.data.local.LibreViewImporter
import com.libre.metabolic.data.local.PreferencesManager
import com.libre.metabolic.data.local.SettingsBackupManager
import com.libre.metabolic.data.local.UiCustomizationConfig
import com.libre.metabolic.data.remote.GithubUpdateChecker
import com.libre.metabolic.domain.repository.MetabolicRepository
import com.libre.metabolic.worker.GlucoseSyncWorker
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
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
    val healthConnectStatus: HealthConnectStatus = HealthConnectStatus.UNAVAILABLE,
    val hasHealthConnectPermissions: Boolean = false,
    val grantedHealthConnectCount: Int = 0,
    val totalHealthConnectCount: Int = 8,
    val healthConnectPermissionDetails: List<HealthConnectPermissionDetail> = emptyList(),
    val targetMinInput: String = "70",
    val targetMaxInput: String = "180",
    val ageInput: String = "",
    val weightInput: String = "",
    val heightInput: String = "",
    val statusMessage: String? = null,
    val isImportingLibreView: Boolean = false,
    val libreViewImportResult: LibreViewImportResult? = null
)

@HiltViewModel
class SettingsViewModel @Inject constructor(
    @ApplicationContext private val appContext: Context,
    private val preferencesManager: PreferencesManager,
    private val healthConnectManager: HealthConnectManager,
    private val repository: MetabolicRepository,
    private val backupManager: SettingsBackupManager,
    private val libreViewImporter: LibreViewImporter,
    private val githubUpdateChecker: GithubUpdateChecker
) : ViewModel() {

    private val _uiState = MutableStateFlow(SettingsUiState())
    val uiState: StateFlow<SettingsUiState> = _uiState.asStateFlow()

    val updateCheckEnabled: StateFlow<Boolean> = preferencesManager.updateCheckEnabledFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), true)

    fun setUpdateCheckEnabled(enabled: Boolean) {
        viewModelScope.launch {
            preferencesManager.setUpdateCheckEnabled(enabled)
        }
    }

    fun checkUpdateNow() {
        viewModelScope.launch {
            _uiState.update { it.copy(statusMessage = "Verificando atualizações no GitHub...") }
            githubUpdateChecker.checkForUpdate()
                .onSuccess { info ->
                    val msg = if (info != null) {
                        "🚀 Nova versão disponível: ${info.latestVersion} (abra a Home para baixar)"
                    } else {
                        "✓ Você já está na versão mais recente."
                    }
                    _uiState.update { it.copy(statusMessage = msg) }
                }
                .onFailure {
                    _uiState.update { it.copy(statusMessage = "Não foi possível verificar atualizações agora.") }
                }
        }
    }

    val aiProviderPreset: StateFlow<AiProviderPreset> = preferencesManager.aiProviderPresetFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), AiProviderPreset.GEMINI)

    val aiBaseUrl: StateFlow<String> = preferencesManager.aiBaseUrlFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), AiProviderPreset.GEMINI.defaultBaseUrl)

    val geminiApiKey: StateFlow<String> = preferencesManager.geminiApiKeyFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), "")

    val geminiModel: StateFlow<String> = preferencesManager.geminiModelFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), AiProviderPreset.GEMINI.defaultModel)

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

    val uiCustomization: StateFlow<UiCustomizationConfig> = preferencesManager.uiCustomizationFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), UiCustomizationConfig())

    val alertAndCalcConfig: StateFlow<AlertAndCalcConfig> = preferencesManager.alertAndCalcConfigFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), AlertAndCalcConfig())

    val isSickDayActive: StateFlow<Boolean> = preferencesManager.sickDayExpiresFlow
        .map { it > System.currentTimeMillis() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    val ttsAutoRead: StateFlow<Boolean> = preferencesManager.ttsAutoReadFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    val ttsModel: StateFlow<String> = preferencesManager.ttsModelFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), "gemini-3.8-flash-lite-tts")

    val ttsVoice: StateFlow<String> = preferencesManager.ttsVoiceFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), "Kore")

    val liveModel: StateFlow<String> = preferencesManager.liveModelFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), "gemini-2.5-flash-native-audio-preview-12-2025")

    fun setTtsAutoRead(enabled: Boolean) {
        viewModelScope.launch {
            preferencesManager.setTtsAutoRead(enabled)
        }
    }

    fun setTtsModel(model: String) {
        viewModelScope.launch {
            preferencesManager.setTtsModel(model)
        }
    }

    fun setTtsVoice(voice: String) {
        viewModelScope.launch {
            preferencesManager.setTtsVoice(voice)
        }
    }

    fun setLiveModel(model: String) {
        viewModelScope.launch {
            preferencesManager.setLiveModel(model)
        }
    }

    init {
        checkHealthConnectStatus()
        loadProfile()
    }

    fun selectTab(index: Int) {
        _uiState.update { it.copy(selectedTab = index, statusMessage = null) }
    }

    fun checkHealthConnectStatus() {
        viewModelScope.launch {
            val status = healthConnectManager.getAvailabilityStatus()
            val details = if (status == HealthConnectStatus.AVAILABLE) {
                healthConnectManager.getPermissionDetails()
            } else emptyList()
            val grantedCount = details.count { it.granted }
            val allGranted = details.isNotEmpty() && grantedCount == details.size
            _uiState.update {
                it.copy(
                    healthConnectStatus = status,
                    hasHealthConnectPermissions = allGranted,
                    grantedHealthConnectCount = grantedCount,
                    totalHealthConnectCount = healthConnectPermissions.size,
                    healthConnectPermissionDetails = details
                )
            }
        }
    }

    fun onHealthConnectPermissionsResult(granted: Set<String>) {
        checkHealthConnectStatus()
        if (granted.isEmpty()) {
            _uiState.update {
                it.copy(
                    statusMessage = "Se o diálogo do Health Connect não abriu ou foi bloqueado, habilite as permissões manualmente na tela que abrimos."
                )
            }
            openHealthConnectSettingsOrStore()
        } else {
            syncHealthConnectNow()
        }
    }

    fun openHealthConnectSettingsOrStore() {
        healthConnectManager.openHealthConnectSettingsOrStore()
    }

    private fun loadProfile() {
        viewModelScope.launch {
            repository.getProfile().onSuccess { profile ->
                _uiState.update {
                    it.copy(
                        targetMinInput = profile.targetMin.toInt().toString(),
                        targetMaxInput = profile.targetMax.toInt().toString(),
                        ageInput = profile.age?.toString() ?: "",
                        weightInput = profile.weight?.toString() ?: "",
                        heightInput = profile.heightCm?.let { h ->
                            if (h % 1.0 == 0.0) h.toInt().toString() else h.toString()
                        } ?: ""
                    )
                }
            }
        }
    }

    fun saveAiConfig(presetId: String, baseUrl: String, key: String, model: String) {
        viewModelScope.launch {
            preferencesManager.setAiConfig(presetId, baseUrl, key, model)
            _uiState.update { it.copy(statusMessage = "Configurações de IA (/v1) salvas!") }
        }
    }

    fun setLibreEnabled(enabled: Boolean) {
        viewModelScope.launch {
            preferencesManager.setLibreEnabled(enabled)
            val nsOn = preferencesManager.isNightscoutEnabled()
            GlucoseSyncWorker.scheduleNextSixMinuteSync(appContext, enabled || nsOn)
        }
    }

    fun saveAndSyncLibre(email: String, password: String, region: String) {
        viewModelScope.launch {
            preferencesManager.setLibreCredentials(email, password, region)
            val hasSensor = preferencesManager.isLibreEnabled() || preferencesManager.isNightscoutEnabled()
            GlucoseSyncWorker.scheduleNextSixMinuteSync(appContext, hasSensor)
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
        viewModelScope.launch {
            preferencesManager.setNightscoutEnabled(enabled)
            val libreOn = preferencesManager.isLibreEnabled()
            GlucoseSyncWorker.scheduleNextSixMinuteSync(appContext, libreOn || enabled)
        }
    }

    fun saveAndSyncNightscout(url: String, secret: String) {
        viewModelScope.launch {
            preferencesManager.setNightscoutCredentials(url, secret)
            val hasSensor = preferencesManager.isLibreEnabled() || preferencesManager.isNightscoutEnabled()
            GlucoseSyncWorker.scheduleNextSixMinuteSync(appContext, hasSensor)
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
            repository.syncHealthConnectDetailed()
                .onSuccess { summary ->
                    loadProfile()
                    checkHealthConnectStatus()
                    val extras = buildList {
                        summary.latestWeightKg?.let { add("Peso ${it}kg") }
                        summary.latestHeightCm?.let { add("Altura ${it.toInt()}cm") }
                        summary.sleepHours?.let { add("Sono ${"%.1f".format(it)}h") }
                        if (summary.stepsCount > 0) add("${summary.stepsCount} passos")
                        summary.avgHeartRateBpm?.let { add("FC ${it.toInt()} bpm") }
                        if (summary.exerciseMinutes > 0) add("Treino ${summary.exerciseMinutes}min")
                        summary.avgHrvMs?.let { add("HRV ${it.toInt()}ms") }
                    }
                    val extraText = if (extras.isNotEmpty()) " • ${extras.joinToString(", ")}" else ""
                    val glucoseCount = summary.glucoseReadings.size
                    val hint = if (glucoseCount == 0) {
                        " (Nenhuma glicemia gravada no Health Connect ainda; verifique se o app do sensor escreve nele)"
                    } else ""
                    _uiState.update {
                        it.copy(statusMessage = "Health Connect: $glucoseCount glicemias$extraText$hint")
                    }
                }
                .onFailure { err ->
                    _uiState.update { it.copy(statusMessage = "Health Connect: ${err.message}") }
                }
        }
    }

    fun saveTargetsAndCalcDefaults(
        targetMinStr: String,
        targetMaxStr: String,
        hypoAlertStr: String,
        hyperAlertStr: String,
        alertsEnabled: Boolean,
        icrStr: String,
        fsiStr: String,
        calcTargetStr: String,
        ageStr: String,
        weightStr: String,
        heightStr: String
    ) {
        viewModelScope.launch {
            val rawMin = targetMinStr.toDoubleOrNull() ?: 70.0
            val rawMax = targetMaxStr.toDoubleOrNull() ?: 180.0
            val safeMin = rawMin.coerceIn(50.0, 140.0)
            val safeMax = rawMax.coerceIn(safeMin + 20.0, 300.0)
            val hypo = hypoAlertStr.toDoubleOrNull() ?: safeMin
            val hyper = hyperAlertStr.toDoubleOrNull() ?: 250.0
            val icr = icrStr.toDoubleOrNull() ?: 15.0
            val fsi = fsiStr.toDoubleOrNull() ?: 50.0
            val cTarget = calcTargetStr.toDoubleOrNull() ?: 110.0
            val age = ageStr.toIntOrNull()
            val weight = weightStr.replace(',', '.').toDoubleOrNull()
            val rawHeight = heightStr.replace(',', '.').toDoubleOrNull()
            // Auto-normalize if user typed height in meters (e.g. 1.75 -> 175 cm)
            val heightCm = rawHeight?.let { if (it in 0.5..3.0) it * 100.0 else it }

            preferencesManager.setAlertAndCalcConfig(
                alertsEnabled = alertsEnabled,
                hypoThreshold = hypo,
                hyperThreshold = hyper,
                defaultIcr = icr,
                defaultFsi = fsi,
                defaultTargetGlucose = cTarget
            )
            repository.updateProfile(age, weight, heightCm, safeMin, safeMax)
            loadProfile()
            _uiState.update {
                it.copy(
                    targetMinInput = safeMin.toInt().toString(),
                    targetMaxInput = safeMax.toInt().toString(),
                    statusMessage = "Metas, Alertas Hipo/Hiper, Altura/IMC e Perfil atualizados!"
                )
            }
        }
    }

    fun setCarModuleEnabled(enabled: Boolean) {
        viewModelScope.launch {
            preferencesManager.setCarModuleEnabled(enabled)
        }
    }

    fun saveCarConfig(notificationsEnabled: Boolean, quickCarbStr: String, showIob: Boolean) {
        viewModelScope.launch {
            val grams = quickCarbStr.toDoubleOrNull() ?: 15.0
            preferencesManager.setCarConfig(notificationsEnabled, grams, showIob)
            _uiState.update { it.copy(statusMessage = "Configurações do Android Auto salvas!") }
        }
    }

    fun moveNavRoute(route: String, direction: Int) {
        viewModelScope.launch {
            val current = uiCustomization.value
            val list = current.navOrder.toMutableList()
            val idx = list.indexOf(route)
            val targetIdx = idx + direction
            if (idx >= 0 && targetIdx in list.indices) {
                val item = list.removeAt(idx)
                list.add(targetIdx, item)
                preferencesManager.updateUiCustomization(current.copy(navOrder = list))
            }
        }
    }

    fun toggleNavRouteVisibility(route: String, visible: Boolean) {
        if (route == "home" || route == "settings") return
        viewModelScope.launch {
            val current = uiCustomization.value
            val nextHidden = if (visible) current.hiddenNavRoutes - route else current.hiddenNavRoutes + route
            preferencesManager.updateUiCustomization(current.copy(hiddenNavRoutes = nextHidden))
        }
    }

    fun moveHomeSection(sectionId: String, direction: Int) {
        viewModelScope.launch {
            val current = uiCustomization.value
            val list = current.homeSectionsOrder.toMutableList()
            val idx = list.indexOf(sectionId)
            val targetIdx = idx + direction
            if (idx >= 0 && targetIdx in list.indices) {
                val item = list.removeAt(idx)
                list.add(targetIdx, item)
                preferencesManager.updateUiCustomization(current.copy(homeSectionsOrder = list))
            }
        }
    }

    fun toggleHomeSectionVisibility(sectionId: String, visible: Boolean) {
        viewModelScope.launch {
            val current = uiCustomization.value
            val nextHidden = if (visible) current.hiddenHomeSections - sectionId else current.hiddenHomeSections + sectionId
            preferencesManager.updateUiCustomization(current.copy(hiddenHomeSections = nextHidden))
        }
    }

    fun updateModuleToggle(moduleKey: String, enabled: Boolean) {
        viewModelScope.launch {
            val current = uiCustomization.value
            val updated = when (moduleKey) {
                "ai" -> current.copy(aiModuleEnabled = enabled)
                "patterns" -> current.copy(patternInsightsModuleEnabled = enabled)
                "barcode" -> current.copy(barcodeModuleEnabled = enabled)
                "foodsearch" -> current.copy(foodSearchModuleEnabled = enabled)
                "openfda" -> current.copy(openFdaModuleEnabled = enabled)
                "car" -> current.copy(carModuleEnabled = enabled)
                else -> current
            }
            preferencesManager.updateUiCustomization(updated)
        }
    }

    fun resetCustomization() {
        viewModelScope.launch {
            preferencesManager.resetUiCustomization()
            _uiState.update { it.copy(statusMessage = "Menus e módulos restaurados para o padrão!") }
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

    fun reopenOnboarding() {
        viewModelScope.launch {
            preferencesManager.setOnboardingCompleted(false)
        }
    }
}
