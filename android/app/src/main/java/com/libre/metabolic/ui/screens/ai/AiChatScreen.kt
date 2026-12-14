package com.libre.metabolic.ui.screens.ai

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.History
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.foundation.clickable
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.platform.LocalDensity
import com.libre.metabolic.domain.model.ChatSession
import com.libre.metabolic.ui.components.VoiceInputBar
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.libre.metabolic.R
import com.libre.metabolic.data.remote.LiveSessionState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

private val HEADING_REGEX = Regex("^#{1,4}\\s+(.*)$")

private fun formatMarkdownToAnnotatedString(raw: String, codeBg: Color): AnnotatedString {
    return buildAnnotatedString {
        val lines = raw.replace("\r\n", "\n").split('\n')
        lines.forEachIndexed { lineIdx, rawLine ->
            val trimmed = rawLine.trimStart()
            val headingMatch = HEADING_REGEX.matchEntire(trimmed)
            when {
                trimmed == "---" || trimmed == "***" -> {
                    withStyle(SpanStyle(color = Color.Gray.copy(alpha = 0.5f))) {
                        append("──────────")
                    }
                }
                headingMatch != null -> {
                    withStyle(SpanStyle(fontWeight = FontWeight.Bold)) {
                        appendInlineMarkdown(headingMatch.groupValues[1], codeBg)
                    }
                }
                trimmed.startsWith("- ") || trimmed.startsWith("* ") -> {
                    append("• ")
                    appendInlineMarkdown(trimmed.drop(2), codeBg)
                }
                else -> appendInlineMarkdown(rawLine, codeBg)
            }
            if (lineIdx < lines.lastIndex) append('\n')
        }
    }
}

private fun AnnotatedString.Builder.appendInlineMarkdown(text: String, codeBg: Color) {
    var i = 0
    while (i < text.length) {
        when {
            text.startsWith("**", i) -> {
                val end = text.indexOf("**", i + 2)
                if (end != -1) {
                    withStyle(SpanStyle(fontWeight = FontWeight.Bold)) {
                        appendInlineMarkdown(text.substring(i + 2, end), codeBg)
                    }
                    i = end + 2
                } else {
                    append("**")
                    i += 2
                }
            }
            text.startsWith("`", i) -> {
                val end = text.indexOf('`', i + 1)
                if (end != -1) {
                    withStyle(SpanStyle(fontFamily = FontFamily.Monospace, background = codeBg)) {
                        append(text.substring(i + 1, end))
                    }
                    i = end + 1
                } else {
                    append('`')
                    i += 1
                }
            }
            text.startsWith("*", i) && !text.startsWith("**", i) -> {
                val end = text.indexOf('*', i + 1)
                if (end != -1 && end > i + 1) {
                    withStyle(SpanStyle(fontStyle = FontStyle.Italic)) {
                        append(text.substring(i + 1, end))
                    }
                    i = end + 1
                } else {
                    append('*')
                    i += 1
                }
            }
            else -> {
                append(text[i])
                i += 1
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun AiChatScreen(viewModel: AiChatViewModel) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val liveState by viewModel.liveState.collectAsStateWithLifecycle()
    var inputText by remember { mutableStateOf("") }
    var showLiveSheet by remember { mutableStateOf(false) }
    var showHistorySheet by remember { mutableStateOf(false) }
    var showClearConfirm by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val codeBg = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f)
    val isPt = remember { Locale.getDefault().language.equals("pt", ignoreCase = true) }
    val density = LocalDensity.current
    val imeInsets = WindowInsets.ime
    val isImeVisible by remember(density, imeInsets) {
        derivedStateOf { imeInsets.getBottom(density) > 0 }
    }

    val audioPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            showLiveSheet = true
            viewModel.startLiveMode()
        } else {
            Toast.makeText(
                context,
                if (isPt) "Permissão de microfone necessária para o Modo Live." else "Microphone permission is required for Live Mode.",
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    fun launchLiveMode() {
        val granted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (granted) {
            showLiveSheet = true
            viewModel.startLiveMode()
        } else {
            audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    LaunchedEffect(state.messages.size, isImeVisible, state.activeSessionId) {
        if (state.messages.isNotEmpty()) {
            listState.animateScrollToItem(state.messages.size - 1)
        }
    }

    val imagePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        uri?.let { selectedUri ->
            val currentPrompt = inputText
            inputText = ""
            scope.launch {
                val tempFile = withContext(Dispatchers.IO) {
                    val now = System.currentTimeMillis()
                    val oneHourMs = 60 * 60 * 1000L
                    context.cacheDir.listFiles { _, name -> name.startsWith("meal_") && name.endsWith(".jpg") }
                        ?.filter { now - it.lastModified() > oneHourMs }
                        ?.forEach { it.delete() }

                    val targetFile = File(context.cacheDir, "meal_$now.jpg")
                    val copied = runCatching {
                        context.contentResolver.openInputStream(selectedUri)?.use { input ->
                            targetFile.outputStream().use { output -> input.copyTo(output) }
                        } != null
                    }.getOrDefault(false)
                    if (!copied || targetFile.length() <= 0L) {
                        targetFile.delete()
                        null
                    } else {
                        targetFile
                    }
                }
                if (tempFile != null) {
                    viewModel.sendMessage(currentPrompt, tempFile)
                } else {
                    if (inputText.isEmpty()) inputText = currentPrompt
                    Toast.makeText(
                        context,
                        if (isPt) "Não foi possível carregar a imagem selecionada." else "Could not load the selected image.",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Surface(
            tonalElevation = 2.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (isPt) "Copiloto Leni" else "Leni Copilot",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (state.activeSessionTitle.isNotBlank()) {
                        Text(
                            text = state.activeSessionTitle,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                val newChatDesc = if (isPt) "Novo chat" else "New chat"
                IconButton(
                    onClick = { viewModel.createNewChat() },
                    modifier = Modifier.semantics { contentDescription = newChatDesc }
                ) {
                    Icon(Icons.Default.Add, contentDescription = newChatDesc)
                }
                val historyDesc = if (isPt) "Histórico de conversas" else "Chat history"
                IconButton(
                    onClick = { showHistorySheet = true },
                    modifier = Modifier.semantics { contentDescription = historyDesc }
                ) {
                    Icon(Icons.Default.History, contentDescription = historyDesc)
                }
                val liveDesc = if (isPt) "Iniciar conversa por voz em tempo real (Modo Live)" else "Start real-time voice conversation (Live Mode)"
                FilledTonalButton(
                    onClick = { launchLiveMode() },
                    enabled = state.hasGeminiApiKey,
                    modifier = Modifier.semantics { contentDescription = liveDesc },
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.GraphicEq,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = if (isPt) "Modo Live" else "Live Mode",
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            }
        }

        if (!state.hasApiKey) {
            var quickKey by remember { mutableStateOf("") }
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Default.Key, contentDescription = null, tint = MaterialTheme.colorScheme.onSecondaryContainer)
                        Text(
                            text = stringResource(R.string.ai_no_key_title),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    Text(
                        text = stringResource(R.string.ai_no_key_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = quickKey,
                            onValueChange = { quickKey = it },
                            modifier = Modifier.weight(1f),
                            placeholder = { Text(stringResource(R.string.ai_no_key_placeholder)) },
                            singleLine = true
                        )
                        Button(
                            onClick = { viewModel.saveQuickApiKey(quickKey) },
                            enabled = quickKey.isNotBlank()
                        ) {
                            Text(stringResource(R.string.action_save))
                        }
                    }
                    TextButton(
                        onClick = { viewModel.useKeylessPollinations() },
                        modifier = Modifier.align(Alignment.End)
                    ) {
                        Text(
                            if (isPt) "Usar Pollinations Grátis (Sem chave)"
                            else "Use Free Pollinations (No key)"
                        )
                    }
                }
            }
        }

        LazyColumn(
            state = listState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            items(state.messages, key = { it.id }) { msg ->
                val isUser = msg.role == "user"
                val formattedText = remember(msg.content, isUser, codeBg) {
                    if (isUser) AnnotatedString(msg.content)
                    else formatMarkdownToAnnotatedString(msg.content, codeBg)
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .animateItem(),
                    contentAlignment = if (isUser) Alignment.CenterEnd else Alignment.CenterStart
                ) {
                    Column(
                        horizontalAlignment = if (isUser) Alignment.End else Alignment.Start,
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        if (!isUser && msg.executedTools.isNotEmpty()) {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                                modifier = Modifier.widthIn(max = 310.dp)
                            ) {
                                msg.executedTools.forEach { toolLabel ->
                                    Surface(
                                        shape = RoundedCornerShape(12.dp),
                                        color = MaterialTheme.colorScheme.primaryContainer
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.CheckCircle,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                                modifier = Modifier.size(14.dp)
                                            )
                                            Text(
                                                text = toolLabel,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        Surface(
                            shape = RoundedCornerShape(
                                topStart = 18.dp,
                                topEnd = 18.dp,
                                bottomStart = if (isUser) 18.dp else 4.dp,
                                bottomEnd = if (isUser) 4.dp else 18.dp
                            ),
                            color = if (isUser) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier.widthIn(max = 310.dp)
                        ) {
                            Column {
                                if (msg.isLiveTranscript) {
                                    Row(
                                        modifier = Modifier.padding(start = 12.dp, end = 12.dp, top = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        val badgeTint = (if (isUser) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant).copy(alpha = 0.75f)
                                        Icon(
                                            imageVector = Icons.Default.GraphicEq,
                                            contentDescription = null,
                                            tint = badgeTint,
                                            modifier = Modifier.size(12.dp)
                                        )
                                        Text(
                                            text = if (isPt) "Modo Live" else "Live Mode",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = badgeTint
                                        )
                                    }
                                }
                                Text(
                                    text = formattedText,
                                    modifier = Modifier.padding(
                                        start = 12.dp,
                                        end = 12.dp,
                                        top = 12.dp,
                                        bottom = if (isUser) 12.dp else 4.dp
                                    ),
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = if (isUser) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                                )
                                if (!isUser) {
                                    val isSpeakingThis = state.speakingMessageId == msg.id
                                    val speakLabel = when {
                                        isSpeakingThis && isPt -> "Parar leitura"
                                        isSpeakingThis -> "Stop reading"
                                        isPt -> "Ouvir mensagem"
                                        else -> "Read aloud"
                                    }
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 4.dp, vertical = 2.dp),
                                        horizontalArrangement = Arrangement.End,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        IconButton(
                                            onClick = { viewModel.toggleSpeakMessage(msg.id, msg.content) },
                                            modifier = Modifier
                                                .size(48.dp)
                                                .semantics { contentDescription = speakLabel }
                                        ) {
                                            Icon(
                                                imageVector = if (isSpeakingThis) Icons.Default.Stop else Icons.AutoMirrored.Filled.VolumeUp,
                                                contentDescription = speakLabel,
                                                tint = if (isSpeakingThis) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (state.isSending) {
                item {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            TypingDotsIndicator()
                            Spacer(Modifier.width(4.dp))
                            Text(
                                stringResource(R.string.ai_analyzing),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            state.error?.let { err ->
                item {
                    Text(err, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }

        if (state.hasApiKey && !isImeVisible) {
            val quickPrompts = listOf(
                stringResource(R.string.ai_chip_configure_label) to stringResource(R.string.ai_chip_configure_prompt),
                stringResource(R.string.ai_chip_consumption_label) to stringResource(R.string.ai_chip_consumption_prompt),
                stringResource(R.string.ai_chip_summary_label) to stringResource(R.string.ai_chip_summary_prompt),
                stringResource(R.string.ai_chip_meal_label) to stringResource(R.string.ai_chip_meal_prompt)
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                quickPrompts.forEach { (chipLabel, promptText) ->
                    AssistChip(
                        onClick = {
                            if (promptText.endsWith(" ")) {
                                inputText = promptText
                            } else {
                                viewModel.sendMessage(promptText)
                            }
                        },
                        label = { Text(chipLabel, style = MaterialTheme.typography.labelMedium) }
                    )
                }
            }
        }

        Surface(
            tonalElevation = 1.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            VoiceInputBar(
                value = inputText,
                onValueChange = { inputText = it },
                onSend = {
                    viewModel.sendMessage(inputText)
                    inputText = ""
                },
                onVoiceTranscribedAndSend = { transcript ->
                    viewModel.sendMessage(transcript)
                },
                placeholder = stringResource(R.string.ai_placeholder),
                sendEnabled = !state.isSending,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(10.dp),
                leadingContent = {
                    IconButton(onClick = { imagePicker.launch("image/*") }) {
                        Icon(Icons.Default.AddPhotoAlternate, contentDescription = stringResource(R.string.ai_cd_photo))
                    }
                }
            )
        }
    }

    if (showHistorySheet) {
        ChatHistorySheet(
            sessions = state.sessions,
            activeSessionId = state.activeSessionId,
            isPt = isPt,
            onSelect = { id ->
                viewModel.selectSession(id)
                showHistorySheet = false
            },
            onDelete = { id -> viewModel.deleteSession(id) },
            onClearAll = { showClearConfirm = true },
            onDismiss = { showHistorySheet = false }
        )
    }

    if (showClearConfirm) {
        AlertDialog(
            onDismissRequest = { showClearConfirm = false },
            title = { Text(if (isPt) "Limpar histórico?" else "Clear history?") },
            text = {
                Text(
                    if (isPt) "Todas as conversas salvas serão apagadas. Esta ação não pode ser desfeita."
                    else "All saved conversations will be deleted. This cannot be undone."
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.clearChatHistory()
                        showClearConfirm = false
                        showHistorySheet = false
                    }
                ) {
                    Text(
                        text = if (isPt) "Limpar tudo" else "Clear all",
                        color = MaterialTheme.colorScheme.error
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearConfirm = false }) {
                    Text(if (isPt) "Cancelar" else "Cancel")
                }
            }
        )
    }

    if (showLiveSheet) {
        LiveModeBottomSheet(
            liveState = liveState,
            isPt = isPt,
            onToggleMute = { viewModel.toggleLiveMute() },
            onEndSession = {
                viewModel.stopLiveMode()
                showLiveSheet = false
            }
        )
    }
}

private val historyDateFormatter: DateTimeFormatter =
    DateTimeFormatter.ofPattern("dd/MM HH:mm").withZone(ZoneId.systemDefault())

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ChatHistorySheet(
    sessions: List<ChatSession>,
    activeSessionId: String?,
    isPt: Boolean,
    onSelect: (String) -> Unit,
    onDelete: (String) -> Unit,
    onClearAll: () -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = if (isPt) "Histórico de conversas" else "Chat history",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                TextButton(onClick = onClearAll, enabled = sessions.isNotEmpty()) {
                    Icon(Icons.Default.DeleteSweep, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (isPt) "Limpar Histórico" else "Clear History")
                }
            }

            if (sessions.isEmpty()) {
                Text(
                    text = if (isPt) "Nenhuma conversa salva ainda." else "No saved conversations yet.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 24.dp)
                )
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 460.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(sessions, key = { it.id }) { session ->
                        val isActive = session.id == activeSessionId
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = if (isActive) MaterialTheme.colorScheme.primaryContainer
                            else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onSelect(session.id) }
                        ) {
                            Row(
                                modifier = Modifier.padding(start = 14.dp, top = 6.dp, bottom = 6.dp, end = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = session.title.ifBlank { if (isPt) "Nova conversa" else "New chat" },
                                        style = MaterialTheme.typography.bodyLarge,
                                        fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Normal,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = historyDateFormatter.format(session.updatedAt),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                val deleteDesc = if (isPt) "Excluir conversa" else "Delete chat"
                                IconButton(onClick = { onDelete(session.id) }) {
                                    Icon(Icons.Default.Delete, contentDescription = deleteDesc)
                                }
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LiveModeBottomSheet(
    liveState: LiveSessionState,
    isPt: Boolean,
    onToggleMute: () -> Unit,
    onEndSession: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val pulseTransition = rememberInfiniteTransition(label = "live_voice_pulse")
    val pulseScale by pulseTransition.animateFloat(
        initialValue = 0.95f,
        targetValue = 1.18f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 700),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulse_scale"
    )

    val isActiveVoice = liveState.isModelSpeaking || (liveState.isListening && !liveState.isMuted)

    val statusText = when {
        liveState.error != null -> if (isPt) "Erro na conexão" else "Connection error"
        !liveState.isConnected -> if (isPt) "Conectando ao Gemini Live..." else "Connecting to Gemini Live..."
        liveState.isModelSpeaking -> if (isPt) "Leni falando..." else "Leni speaking..."
        liveState.isMuted -> if (isPt) "Microfone silenciado" else "Microphone muted"
        else -> if (isPt) "Ouvindo você..." else "Listening..."
    }

    ModalBottomSheet(
        onDismissRequest = onEndSession,
        sheetState = sheetState
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = when {
                    liveState.error != null -> MaterialTheme.colorScheme.errorContainer
                    liveState.isConnected -> MaterialTheme.colorScheme.primaryContainer
                    else -> MaterialTheme.colorScheme.surfaceVariant
                }
            ) {
                Text(
                    text = statusText,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                    style = MaterialTheme.typography.labelLarge,
                    color = when {
                        liveState.error != null -> MaterialTheme.colorScheme.onErrorContainer
                        liveState.isConnected -> MaterialTheme.colorScheme.onPrimaryContainer
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    }
                )
            }

            Box(
                modifier = Modifier
                    .size(104.dp)
                    .graphicsLayer {
                        val s = if (isActiveVoice) pulseScale else 1f
                        scaleX = s
                        scaleY = s
                    }
                    .background(
                        color = if (liveState.isModelSpeaking) {
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.20f)
                        } else {
                            MaterialTheme.colorScheme.secondary.copy(alpha = 0.16f)
                        },
                        shape = CircleShape
                    ),
                contentAlignment = Alignment.Center
            ) {
                if (!liveState.isConnected && liveState.error == null) {
                    CircularProgressIndicator(modifier = Modifier.size(40.dp))
                } else {
                    Icon(
                        imageVector = if (liveState.isMuted && !liveState.isModelSpeaking) {
                            Icons.Default.MicOff
                        } else {
                            Icons.Default.GraphicEq
                        },
                        contentDescription = statusText,
                        tint = if (liveState.isModelSpeaking) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.secondary
                        },
                        modifier = Modifier.size(48.dp)
                    )
                }
            }

            Text(
                text = liveState.lastTranscript.ifBlank {
                    if (isPt) {
                        "Fale naturalmente com o Leni sobre sua glicemia, refeições ou insulina."
                    } else {
                        "Speak naturally with Leni about your glucose, meals, or insulin."
                    }
                },
                style = MaterialTheme.typography.bodyMedium,
                textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 8.dp)
            )

            liveState.error?.let { err ->
                Text(
                    text = err,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    textAlign = TextAlign.Center
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally)
            ) {
                FilledTonalButton(
                    onClick = onToggleMute,
                    enabled = liveState.isConnected
                ) {
                    Icon(
                        imageVector = if (liveState.isMuted) Icons.Default.Mic else Icons.Default.MicOff,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = when {
                            liveState.isMuted && isPt -> "Ativar mic"
                            liveState.isMuted -> "Unmute"
                            isPt -> "Silenciar"
                            else -> "Mute"
                        }
                    )
                }

                Button(
                    onClick = onEndSession,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    )
                ) {
                    Icon(
                        imageVector = Icons.Default.CallEnd,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(if (isPt) "Encerrar" else "End Session")
                }
            }

            Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
private fun TypingDotsIndicator() {
    val pulse = rememberInfiniteTransition(label = "ai_typing")
    val dot1 by pulse.animateFloat(
        initialValue = 0.3f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(500), RepeatMode.Reverse),
        label = "d1"
    )
    val dot2 by pulse.animateFloat(
        initialValue = 0.3f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(500, delayMillis = 150), RepeatMode.Reverse),
        label = "d2"
    )
    val dot3 by pulse.animateFloat(
        initialValue = 0.3f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(500, delayMillis = 300), RepeatMode.Reverse),
        label = "d3"
    )
    val dotColor = MaterialTheme.colorScheme.primary
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        listOf({ dot1 }, { dot2 }, { dot3 }).forEach { alphaProvider ->
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .graphicsLayer { alpha = alphaProvider() }
                    .background(dotColor, CircleShape)
            )
        }
    }
}
