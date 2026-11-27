package com.libre.metabolic.ui.screens.ai

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.libre.metabolic.data.local.AiProviderPreset
import com.libre.metabolic.data.local.PreferencesManager
import com.libre.metabolic.data.remote.GeminiAudioService
import com.libre.metabolic.data.remote.LiveSessionState
import com.libre.metabolic.domain.model.ChatMessage
import com.libre.metabolic.domain.model.ChatSession
import com.libre.metabolic.domain.repository.MetabolicRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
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

private fun createWelcomeMessage(): ChatMessage = ChatMessage(
    id = "welcome",
    role = "model",
    content = defaultWelcomeMessage()
)

data class AiChatUiState(
    val messages: List<ChatMessage> = listOf(createWelcomeMessage()),
    val sessions: List<ChatSession> = emptyList(),
    val activeSessionId: String? = null,
    val activeSessionTitle: String = "",
    val isSending: Boolean = false,
    val error: String? = null,
    val hasApiKey: Boolean = true,
    val hasGeminiApiKey: Boolean = false,
    val speakingMessageId: String? = null,
    val ttsAutoRead: Boolean = false
)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class AiChatViewModel @Inject constructor(
    private val repository: MetabolicRepository,
    private val preferencesManager: PreferencesManager,
    private val audioService: GeminiAudioService
) : ViewModel() {

    private val _uiState = MutableStateFlow(AiChatUiState())
    val uiState: StateFlow<AiChatUiState> = _uiState.asStateFlow()

    val liveState: StateFlow<LiveSessionState> = audioService.liveState

    private val activeSessionIdFlow = MutableStateFlow<String?>(null)
    private val sessionMutex = Mutex()
    private var hasInitializedSession = false

    init {
        viewModelScope.launch {
            kotlinx.coroutines.flow.combine(
                preferencesManager.geminiApiKeyFlow,
                preferencesManager.aiProviderPresetFlow
            ) { key, preset ->
                key.isNotBlank() || !preset.requiresApiKey
            }.collectLatest { ready ->
                _uiState.update { it.copy(hasApiKey = ready) }
            }
        }
        viewModelScope.launch {
            preferencesManager.providerApiKeysFlow.collectLatest { keys ->
                val hasGemini = !keys[AiProviderPreset.GEMINI].isNullOrBlank()
                _uiState.update { it.copy(hasGeminiApiKey = hasGemini) }
            }
        }
        viewModelScope.launch {
            preferencesManager.ttsAutoReadFlow.collectLatest { autoRead ->
                _uiState.update { it.copy(ttsAutoRead = autoRead) }
            }
        }
        viewModelScope.launch {
            repository.migrateLegacyChatSessions()
        }
        viewModelScope.launch {
            repository.observeChatSessions().collectLatest { sessionList ->
                if (!hasInitializedSession) {
                    hasInitializedSession = true
                    if (sessionList.isNotEmpty() && activeSessionIdFlow.value == null) {
                        val latest = sessionList.first()
                        activeSessionIdFlow.value = latest.id
                        _uiState.update {
                            it.copy(
                                sessions = sessionList,
                                activeSessionId = latest.id,
                                activeSessionTitle = latest.title
                            )
                        }
                        return@collectLatest
                    }
                }
                _uiState.update { state ->
                    val resolvedTitle = state.activeSessionId?.let { id ->
                        sessionList.firstOrNull { it.id == id }?.title ?: state.activeSessionTitle
                    }.orEmpty()
                    state.copy(
                        sessions = sessionList,
                        activeSessionTitle = resolvedTitle
                    )
                }
            }
        }
        viewModelScope.launch {
            activeSessionIdFlow
                .flatMapLatest { sessionId ->
                    if (sessionId == null) {
                        flowOf(emptyList())
                    } else {
                        repository.observeChatMessages(sessionId)
                    }
                }
                .collectLatest { savedMessages ->
                    _uiState.update { state ->
                        val displayMessages = when {
                            savedMessages.isNotEmpty() -> savedMessages
                            state.isSending -> state.messages
                            else -> listOf(createWelcomeMessage())
                        }
                        state.copy(messages = displayMessages, error = if (savedMessages.isEmpty()) null else state.error)
                    }
                }
        }
        viewModelScope.launch {
            audioService.liveTurnEvents.collect { event ->
                val trimmed = event.text.trim()
                if (trimmed.isBlank()) return@collect
                val liveMsg = ChatMessage(
                    id = UUID.randomUUID().toString(),
                    role = event.role,
                    content = trimmed,
                    isLiveTranscript = true
                )
                runCatching { ensureActiveSessionAndAppend(liveMsg) }
            }
        }
    }

    fun createNewChat() {
        val previousMessages = _uiState.value.messages
        triggerMemoryExtractionIfEligible(previousMessages)
        hasInitializedSession = true
        activeSessionIdFlow.value = null
        _uiState.update {
            it.copy(
                activeSessionId = null,
                activeSessionTitle = "",
                messages = listOf(createWelcomeMessage()),
                isSending = false,
                error = null
            )
        }
    }

    fun selectSession(sessionId: String) {
        val currentState = _uiState.value
        if (currentState.activeSessionId != sessionId) {
            triggerMemoryExtractionIfEligible(currentState.messages)
        }
        hasInitializedSession = true
        val title = currentState.sessions.firstOrNull { it.id == sessionId }?.title ?: ""
        activeSessionIdFlow.value = sessionId
        _uiState.update {
            it.copy(
                activeSessionId = sessionId,
                activeSessionTitle = title,
                isSending = false,
                error = null
            )
        }
    }

    fun deleteSession(sessionId: String) {
        viewModelScope.launch {
            val wasActive = _uiState.value.activeSessionId == sessionId
            if (wasActive) {
                triggerMemoryExtractionIfEligible(_uiState.value.messages)
            }
            repository.deleteChatSession(sessionId)
            if (wasActive) {
                val remaining = _uiState.value.sessions.filter { it.id != sessionId }
                if (remaining.isNotEmpty()) {
                    val next = remaining.first()
                    hasInitializedSession = true
                    activeSessionIdFlow.value = next.id
                    _uiState.update {
                        it.copy(
                            activeSessionId = next.id,
                            activeSessionTitle = next.title,
                            isSending = false,
                            error = null
                        )
                    }
                } else {
                    hasInitializedSession = true
                    activeSessionIdFlow.value = null
                    _uiState.update {
                        it.copy(
                            activeSessionId = null,
                            activeSessionTitle = "",
                            messages = listOf(createWelcomeMessage()),
                            isSending = false,
                            error = null
                        )
                    }
                }
            }
        }
    }

    fun clearChatHistory() {
        val previousMessages = _uiState.value.messages
        viewModelScope.launch {
            triggerMemoryExtractionIfEligible(previousMessages)
            repository.clearAllChatSessions()
            hasInitializedSession = true
            activeSessionIdFlow.value = null
            _uiState.update {
                it.copy(
                    activeSessionId = null,
                    activeSessionTitle = "",
                    messages = listOf(createWelcomeMessage()),
                    isSending = false,
                    error = null
                )
            }
        }
    }

    private fun triggerMemoryExtractionIfEligible(messages: List<ChatMessage>) {
        val relevant = messages.filter { it.id != "welcome" && it.content.isNotBlank() }
        if (relevant.size >= 2 && relevant.any { it.role.equals("user", ignoreCase = true) }) {
            viewModelScope.launch {
                repository.extractMemoriesFromChat(relevant)
            }
        }
    }

    private suspend fun ensureActiveSessionAndAppend(message: ChatMessage): String {
        return sessionMutex.withLock {
            val currentId = activeSessionIdFlow.value
            if (currentId != null) {
                repository.appendChatMessage(currentId, message).getOrThrow()
                currentId
            } else {
                hasInitializedSession = true
                val created = repository.createChatSession().getOrThrow()
                repository.appendChatMessage(created.id, message).getOrThrow()
                activeSessionIdFlow.value = created.id
                _uiState.update {
                    it.copy(
                        activeSessionId = created.id,
                        activeSessionTitle = if (message.role == "user") {
                            val normalized = message.content.replace(Regex("\\s+"), " ").trim()
                            if (normalized.length <= 42) normalized else "${normalized.take(39).trimEnd()}..."
                        } else {
                            created.title
                        }
                    )
                }
                created.id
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

    fun useKeylessPollinations() {
        viewModelScope.launch {
            val preset = com.libre.metabolic.data.local.AiProviderPreset.POLLINATIONS
            preferencesManager.setAiConfig(preset.id, preset.defaultBaseUrl, "", preset.defaultModel)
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
            val sessionId = runCatching { ensureActiveSessionAndAppend(userMsg) }.getOrNull()

            repository.sendChatMessage(historyToSend, attachmentFile)
                .onSuccess { reply ->
                    val botMsg = ChatMessage(
                        id = UUID.randomUUID().toString(),
                        role = "model",
                        content = reply.text,
                        executedTools = reply.executedTools
                    )
                    if (sessionId != null) {
                        repository.appendChatMessage(sessionId, botMsg)
                    }
                    _uiState.update { state ->
                        if (sessionId != null && state.activeSessionId != sessionId) {
                            state.copy(isSending = false)
                        } else {
                            val updatedMessages = if (state.messages.any { it.id == botMsg.id }) {
                                state.messages
                            } else {
                                state.messages + botMsg
                            }
                            state.copy(messages = updatedMessages, isSending = false)
                        }
                    }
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
            val apiKey = preferencesManager.getApiKeyForPreset(com.libre.metabolic.data.local.AiProviderPreset.GEMINI)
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
            val apiKey = preferencesManager.getApiKeyForPreset(com.libre.metabolic.data.local.AiProviderPreset.GEMINI)
            val liveModel = preferencesManager.liveModelFlow.first()
            val voice = preferencesManager.ttsVoiceFlow.first()
            val contextSummary = buildMetabolicContext()
            audioService.startLiveSession(
                apiKey = apiKey,
                model = liveModel,
                voice = voice,
                metabolicContext = contextSummary,
                toolExecutor = { name, args -> repository.executeAiTool(name, args) }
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
        val latestReading = runCatching { repository.observeLatestReadings().first().lastOrNull() }.getOrNull()
        val dashboard = runCatching { repository.getDashboard().getOrNull() }.getOrNull()
        val activeInsulin = runCatching { repository.getActiveInsulin().getOrNull() }.getOrNull()
        val insightGuidance = runCatching { repository.getInsightGuidanceForAiPrompt() }.getOrDefault("")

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
            if (insightGuidance.isNotBlank()) {
                appendLine()
                appendLine(insightGuidance)
            }
        }.trim()
    }

    override fun onCleared() {
        super.onCleared()
        audioService.stopSpeaking()
        audioService.stopLiveSession()
    }
}
