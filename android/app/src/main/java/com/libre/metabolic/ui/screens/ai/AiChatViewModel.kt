package com.libre.metabolic.ui.screens.ai

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.libre.metabolic.data.local.PreferencesManager
import com.libre.metabolic.data.remote.GeminiAudioService
import com.libre.metabolic.data.remote.LiveSessionState
import com.libre.metabolic.domain.model.ChatMessage
import com.libre.metabolic.domain.repository.MetabolicRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import java.util.Locale
import java.util.UUID
import javax.inject.Inject

private fun isPortugueseLocale(): Boolean =
    Locale.getDefault().language.equals("pt", ignoreCase = true)

private fun defaultWelcomeMessage(): String = if (isPortugueseLocale()) {
    "Olá! Sou o **Leni**, seu copiloto metabólico.\n- Analiso sua glicemia, insulina ativa (IOB) e **consumo de canetas**\n- Consulto a **Tabela TACO** e fotos de pratos\n- **Configuro seu app por conversa**: peça para alterar altura, peso, idade, metas, insulinas ou alertas\n- Registro refeições, insulina, calibrações e notas"
} else {
    "Hi! I'm **Leni**, your metabolic copilot.\n- I analyze your glucose, active insulin (IOB), and **insulin stock/consumption**\n- I look up nutrition values and meal photos\n- **Configure your app by chat**: ask me to update height, weight, age, targets, insulins, or alerts\n- I log meals, insulin, calibrations, and notes"
}

data class AiChatUiState(
    val messages: List<ChatMessage> = listOf(
        ChatMessage(
            id = "welcome",
            role = "model",
            content = defaultWelcomeMessage()
        )
    ),
    val isSending: Boolean = false,
    val error: String? = null,
    val hasApiKey: Boolean = true,
    val speakingMessageId: String? = null,
    val ttsAutoRead: Boolean = false
)

@HiltViewModel
class AiChatViewModel @Inject constructor(
    private val repository: MetabolicRepository,
    private val preferencesManager: PreferencesManager,
    private val audioService: GeminiAudioService
) : ViewModel() {

    private val _uiState = MutableStateFlow(AiChatUiState())
    val uiState: StateFlow<AiChatUiState> = _uiState.asStateFlow()

    val liveState: StateFlow<LiveSessionState> = audioService.liveState

    init {
        viewModelScope.launch {
            preferencesManager.geminiApiKeyFlow.collectLatest { key ->
                _uiState.update { it.copy(hasApiKey = key.isNotBlank()) }
            }
        }
        viewModelScope.launch {
            preferencesManager.ttsAutoReadFlow.collectLatest { autoRead ->
                _uiState.update { it.copy(ttsAutoRead = autoRead) }
            }
        }
    }

    fun saveQuickApiKey(key: String) {
        val trimmed = key.trim()
        if (trimmed.isBlank()) return
        viewModelScope.launch {
            val preset = preferencesManager.getAiProviderPreset()
            val baseUrl = preset.defaultBaseUrl
            val model = preferencesManager.getGeminiModel()
            preferencesManager.setAiConfig(preset.id, baseUrl, trimmed, model)
        }
    }

    fun sendMessage(text: String, attachmentFile: File? = null) {
        if (text.isBlank() && attachmentFile == null) return

        val photoLabel = if (isPortugueseLocale()) {
            "📷 Foto enviada para análise nutricional"
        } else {
            "📷 Meal photo sent for nutrition analysis"
        }

        val userMsg = ChatMessage(
            id = UUID.randomUUID().toString(),
            role = "user",
            content = text.ifBlank { photoLabel },
            imageUri = attachmentFile?.absolutePath
        )

        _uiState.update { it.copy(messages = it.messages + userMsg, isSending = true, error = null) }

        viewModelScope.launch {
            val historyToSend = _uiState.value.messages
            repository.sendChatMessage(historyToSend, attachmentFile)
                .onSuccess { reply ->
                    val botMsg = ChatMessage(
                        id = UUID.randomUUID().toString(),
                        role = "model",
                        content = reply.text,
                        executedTools = reply.executedTools
                    )
                    _uiState.update { it.copy(messages = it.messages + botMsg, isSending = false) }
                    if (_uiState.value.ttsAutoRead) {
                        toggleSpeakMessage(botMsg.id, botMsg.content)
                    }
                }
                .onFailure { err ->
                    val prefix = if (isPortugueseLocale()) {
                        "Erro ao conectar com o copiloto"
                    } else {
                        "Copilot connection error"
                    }
                    _uiState.update {
                        it.copy(
                            isSending = false,
                            error = "$prefix: ${err.message}"
                        )
                    }
                }
        }
    }

    fun toggleSpeakMessage(messageId: String, text: String) {
        if (_uiState.value.speakingMessageId == messageId) {
            stopSpeaking()
            return
        }
        _uiState.update { it.copy(speakingMessageId = messageId) }
        viewModelScope.launch {
            val apiKey = preferencesManager.geminiApiKeyFlow.first()
            val model = preferencesManager.ttsModelFlow.first()
            val voice = preferencesManager.ttsVoiceFlow.first()
            audioService.speak(
                text = text,
                apiKey = apiKey,
                model = model,
                voice = voice,
                onFinished = {
                    _uiState.update { state ->
                        if (state.speakingMessageId == messageId) {
                            state.copy(speakingMessageId = null)
                        } else {
                            state
                        }
                    }
                }
            )
        }
    }

    fun stopSpeaking() {
        audioService.stopSpeaking()
        _uiState.update { it.copy(speakingMessageId = null) }
    }

    fun startLiveMode() {
        stopSpeaking()
        viewModelScope.launch {
            val apiKey = preferencesManager.geminiApiKeyFlow.first()
            val liveModel = preferencesManager.liveModelFlow.first()
            val voice = preferencesManager.ttsVoiceFlow.first()
            val contextSummary = buildMetabolicContext()
            audioService.startLiveSession(
                apiKey = apiKey,
                model = liveModel,
                voice = voice,
                metabolicContext = contextSummary
            )
        }
    }

    fun toggleLiveMute() {
        audioService.toggleMute()
    }

    fun stopLiveMode() {
        audioService.stopLiveSession()
    }

    private suspend fun buildMetabolicContext(): String {
        val latestReading = runCatching { repository.observeLatestReadings().first().firstOrNull() }.getOrNull()
        val dashboard = runCatching { repository.getDashboard().getOrNull() }.getOrNull()
        val activeInsulin = runCatching { repository.getActiveInsulin().getOrNull() }.getOrNull()

        return buildString {
            latestReading?.let {
                appendLine("- Latest glucose: ${it.value.toInt()} mg/dL (${it.trend.arrow} ${it.trend.label})")
            }
            dashboard?.let {
                appendLine("- 24h Mean: ${it.metrics.mean.toInt()} mg/dL, TIR: ${it.metrics.tir.toInt()}%, CV: ${it.metrics.cv.toInt()}%, GRI Zone: ${it.metrics.griZone}")
                appendLine("- Target range: ${it.profile.targetMin.toInt()}-${it.profile.targetMax.toInt()} mg/dL")
            }
            activeInsulin?.let {
                appendLine("- Active insulin (IOB): ${"%.2f".format(Locale.US, it.activeUnits)} U (${it.insulinName})")
            }
        }.trim()
    }

    override fun onCleared() {
        super.onCleared()
        audioService.stopSpeaking()
        audioService.stopLiveSession()
    }
}
