package com.libre.metabolic.ui.screens.ai

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.libre.metabolic.domain.model.ChatMessage
import com.libre.metabolic.domain.repository.MetabolicRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import java.util.UUID
import javax.inject.Inject

data class AiChatUiState(
    val messages: List<ChatMessage> = listOf(
        ChatMessage(
            id = "welcome",
            role = "model",
            content = "Olá! Sou seu copiloto metabólico. Posso analisar sua glicemia das últimas 24h, estimar carboidratos pela tabela TACO ou registrar refeições e insulina para você."
        )
    ),
    val isSending: Boolean = false,
    val error: String? = null
)

@HiltViewModel
class AiChatViewModel @Inject constructor(
    private val repository: MetabolicRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(AiChatUiState())
    val uiState: StateFlow<AiChatUiState> = _uiState.asStateFlow()

    fun sendMessage(text: String, attachmentFile: File? = null) {
        if (text.isBlank() && attachmentFile == null) return

        val userMsg = ChatMessage(
            id = UUID.randomUUID().toString(),
            role = "user",
            content = text.ifBlank { "📷 Foto enviada para análise nutricional" },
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
                        content = reply
                    )
                    _uiState.update { it.copy(messages = it.messages + botMsg, isSending = false) }
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(
                            isSending = false,
                            error = "Erro ao conectar com o copiloto: ${err.message}"
                        )
                    }
                }
        }
    }
}
