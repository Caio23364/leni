package com.libre.metabolic.ui.components

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.delay
import java.util.Locale
import kotlin.math.roundToInt

private fun tr(isPt: Boolean, pt: String, en: String): String = if (isPt) pt else en

/**
 * Controla uma captura de voz usando o [SpeechRecognizer] nativo do Android.
 * Todas as chamadas devem acontecer na Main Thread.
 */
@Stable
class VoiceRecorderController internal constructor(
    private val context: Context,
    private val languageTag: String,
    private val isPt: Boolean,
    private val onTranscript: (String) -> Unit,
    private val onMessage: (String) -> Unit
) {
    var isRecording by mutableStateOf(false)
        private set
    var isFinishing by mutableStateOf(false)
        private set
    var partialText by mutableStateOf("")
        private set
    var startedAtMs by mutableLongStateOf(0L)
        private set

    internal var requestPermission: () -> Unit = {}

    private val handler = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null
    private var session = 0
    private var lastPartial = ""
    private var fallback: Runnable? = null

    fun hasPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED

    internal fun showHoldHint() {
        onMessage(tr(isPt, "Segure para gravar", "Hold to record"))
    }

    fun start(): Boolean {
        if (isRecording || isFinishing) return false
        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            onMessage(
                tr(
                    isPt,
                    "Reconhecimento de voz indisponível neste aparelho.",
                    "Speech recognition is not available on this device."
                )
            )
            return false
        }
        releaseRecognizer()
        val id = ++session
        val rec = try {
            SpeechRecognizer.createSpeechRecognizer(context)
        } catch (e: Exception) {
            null
        }
        if (rec == null) {
            onMessage(tr(isPt, "Não foi possível iniciar o microfone.", "Could not start the microphone."))
            return false
        }
        rec.setRecognitionListener(buildListener(id))
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, languageTag)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.packageName)
        }
        recognizer = rec
        lastPartial = ""
        partialText = ""
        isFinishing = false
        startedAtMs = SystemClock.elapsedRealtime()
        isRecording = true
        return try {
            rec.startListening(intent)
            true
        } catch (e: Exception) {
            resetState()
            onMessage(tr(isPt, "Não foi possível iniciar o microfone.", "Could not start the microphone."))
            false
        }
    }

    /** Toque simples (acessibilidade / captura rápida): inicia ou finaliza. */
    fun toggleTap() {
        if (isRecording) stopAndDeliver() else if (hasPermission()) start() else requestPermission()
    }

    /** Finaliza a escuta e entrega o texto reconhecido. */
    fun stopAndDeliver() {
        if (!isRecording || isFinishing) return
        val rec = recognizer ?: return
        isFinishing = true
        val id = session
        try {
            rec.stopListening()
        } catch (e: Exception) {
            complete(lastPartial)
            return
        }
        val runnable = Runnable {
            if (id == session) complete(lastPartial)
        }
        fallback = runnable
        handler.postDelayed(runnable, 2500L)
    }

    /** Cancela e descarta qualquer texto. */
    fun cancel() {
        resetState()
    }

    fun release() {
        resetState()
    }

    private fun complete(text: String) {
        val clean = text.trim()
        resetState()
        if (clean.isNotEmpty()) {
            onTranscript(clean)
        } else {
            onMessage(tr(isPt, "Não entendi. Tente novamente.", "Couldn't catch that. Try again."))
        }
    }

    private fun resetState() {
        session++
        fallback?.let { handler.removeCallbacks(it) }
        fallback = null
        releaseRecognizer()
        isRecording = false
        isFinishing = false
        partialText = ""
        lastPartial = ""
    }

    private fun releaseRecognizer() {
        val rec = recognizer ?: return
        recognizer = null
        try {
            rec.setRecognitionListener(null)
            rec.cancel()
        } catch (_: Exception) {
        }
        handler.post {
            try {
                rec.destroy()
            } catch (_: Exception) {
            }
        }
    }

    private fun messageFor(error: Int): String = when (error) {
        SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT ->
            tr(isPt, "Não entendi. Tente novamente.", "Couldn't catch that. Try again.")
        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS ->
            tr(isPt, "Permissão de microfone necessária.", "Microphone permission is required.")
        SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT ->
            tr(isPt, "Sem conexão para reconhecer a voz.", "No connection for speech recognition.")
        SpeechRecognizer.ERROR_RECOGNIZER_BUSY ->
            tr(isPt, "Reconhecedor ocupado. Tente novamente.", "Recognizer busy. Try again.")
        SpeechRecognizer.ERROR_AUDIO ->
            tr(isPt, "Erro ao capturar o áudio.", "Audio capture error.")
        else -> tr(isPt, "Falha no reconhecimento de voz.", "Speech recognition failed.")
    }

    private fun buildListener(id: Int) = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {}
        override fun onBeginningOfSpeech() {}
        override fun onRmsChanged(rmsdB: Float) {}
        override fun onBufferReceived(buffer: ByteArray?) {}
        override fun onEndOfSpeech() {}
        override fun onEvent(eventType: Int, params: Bundle?) {}

        override fun onPartialResults(partialResults: Bundle?) {
            if (id != session) return
            val t = partialResults
                ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                ?.firstOrNull().orEmpty()
            if (t.isNotBlank()) {
                lastPartial = t
                partialText = t
            }
        }

        override fun onResults(results: Bundle?) {
            if (id != session) return
            val t = results
                ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                ?.firstOrNull().orEmpty()
            complete(t.ifBlank { lastPartial })
        }

        override fun onError(error: Int) {
            if (id != session) return
            val softError = error == SpeechRecognizer.ERROR_NO_MATCH ||
                error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT ||
                error == SpeechRecognizer.ERROR_CLIENT
            if (lastPartial.isNotBlank() && softError) {
                complete(lastPartial)
                return
            }
            resetState()
            if (error != SpeechRecognizer.ERROR_CLIENT) onMessage(messageFor(error))
        }
    }
}

/**
 * Cria e lembra um [VoiceRecorderController], tratando permissão de RECORD_AUDIO
 * e descartando o reconhecedor ao sair da composição.
 */
@Composable
fun rememberVoiceRecorder(onTranscript: (String) -> Unit): VoiceRecorderController {
    val context = LocalContext.current
    val locale = remember { Locale.getDefault() }
    val isPt = remember { locale.language.equals("pt", ignoreCase = true) }
    val currentOnTranscript by rememberUpdatedState(onTranscript)

    val controller = remember {
        VoiceRecorderController(
            context = context,
            languageTag = locale.toLanguageTag(),
            isPt = isPt,
            onTranscript = { currentOnTranscript(it) },
            onMessage = { Toast.makeText(context, it, Toast.LENGTH_SHORT).show() }
        )
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        val msg = if (granted) {
            tr(isPt, "Microfone liberado. Segure o botão para gravar.", "Microphone enabled. Hold the button to record.")
        } else {
            tr(isPt, "Permissão de microfone necessária para gravar.", "Microphone permission is required to record.")
        }
        Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
    }

    SideEffect {
        controller.requestPermission = { permissionLauncher.launch(Manifest.permission.RECORD_AUDIO) }
    }
    DisposableEffect(controller) {
        onDispose { controller.release() }
    }
    return controller
}

/**
 * Gesto estilo WhatsApp: segurar grava, deslizar à esquerda cancela, soltar finaliza.
 * Com [allowTapCapture], um toque rápido inicia uma captura que termina no silêncio
 * ou em novo toque; sem ele, um toque rápido apenas mostra a dica "Segure para gravar".
 */
private fun Modifier.voiceHoldGesture(
    enabled: Boolean,
    controller: VoiceRecorderController,
    cancelThresholdPx: Float,
    allowTapCapture: Boolean,
    onDrag: (Float) -> Unit,
    onHaptic: (cancelled: Boolean) -> Unit
): Modifier {
    if (!enabled) return this
    return pointerInput(controller, cancelThresholdPx, allowTapCapture) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            down.consume()

            if (controller.isRecording) {
                // Captura em modo toque em andamento: novo toque finaliza.
                waitForUpOrCancellation()
                controller.stopAndDeliver()
                return@awaitEachGesture
            }
            if (!controller.hasPermission()) {
                controller.requestPermission()
                waitForUpOrCancellation()
                return@awaitEachGesture
            }
            if (!controller.start()) {
                waitForUpOrCancellation()
                return@awaitEachGesture
            }
            onHaptic(false)

            var cancelled = false
            var upUptime = -1L
            while (true) {
                val event = awaitPointerEvent()
                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                if (!change.pressed) {
                    upUptime = change.uptimeMillis
                    break
                }
                change.consume()
                if (!cancelled) {
                    val dx = change.position.x - down.position.x
                    onDrag(dx.coerceAtMost(0f))
                    if (dx < -cancelThresholdPx) {
                        cancelled = true
                        controller.cancel()
                        onHaptic(true)
                        onDrag(0f)
                    }
                }
            }
            onDrag(0f)
            if (cancelled) return@awaitEachGesture
            if (upUptime < 0) {
                // Gesto interrompido pelo sistema.
                controller.cancel()
                return@awaitEachGesture
            }
            val heldMs = upUptime - down.uptimeMillis
            if (heldMs < 350L) {
                if (!allowTapCapture) {
                    controller.cancel()
                    controller.showHoldHint()
                }
                // allowTapCapture: segue gravando até silêncio ou novo toque.
            } else {
                controller.stopAndDeliver()
            }
        }
    }
}

@Composable
private fun PulsingDot(modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "voice_dot")
    val a by transition.animateFloat(
        initialValue = 1f,
        targetValue = 0.25f,
        animationSpec = infiniteRepeatable(tween(650), RepeatMode.Reverse),
        label = "voice_dot_alpha"
    )
    Box(
        modifier
            .size(10.dp)
            .graphicsLayer { alpha = a }
            .background(MaterialTheme.colorScheme.error, CircleShape)
    )
}

@Composable
private fun RecordingBar(
    controller: VoiceRecorderController,
    dragX: Float,
    isPt: Boolean,
    modifier: Modifier = Modifier
) {
    var elapsedMs by remember { mutableLongStateOf(0L) }
    LaunchedEffect(controller.startedAtMs) {
        while (true) {
            elapsedMs = SystemClock.elapsedRealtime() - controller.startedAtMs
            delay(250)
        }
    }
    val totalSec = (elapsedMs / 1000).coerceAtLeast(0)
    val timer = String.format(Locale.US, "%02d:%02d", totalSec / 60, totalSec % 60)

    Surface(
        shape = RoundedCornerShape(28.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = modifier
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (controller.isFinishing) {
                CircularProgressIndicator(modifier = Modifier.size(12.dp), strokeWidth = 2.dp)
            } else {
                PulsingDot()
            }
            Text(
                text = timer,
                style = MaterialTheme.typography.labelLarge,
                fontFamily = FontFamily.Monospace
            )
            Column(modifier = Modifier.weight(1f)) {
                val preview = controller.partialText
                Text(
                    text = when {
                        controller.isFinishing -> tr(isPt, "Transcrevendo...", "Transcribing...")
                        preview.isNotBlank() -> preview
                        else -> tr(isPt, "Ouvindo...", "Listening...")
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (!controller.isFinishing) {
                    Text(
                        text = tr(isPt, "← Deslize para cancelar", "← Slide to cancel"),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .offset { IntOffset(dragX.roundToInt(), 0) }
                            .alpha((1f + dragX / 400f).coerceIn(0.3f, 1f))
                    )
                }
            }
        }
    }
}

/**
 * Barra de entrada com envio de texto e gravação por voz estilo WhatsApp.
 * Texto vazio: botão de microfone (segurar / deslizar para cancelar / soltar para enviar).
 * Texto preenchido: botão Enviar.
 */
@Composable
fun VoiceInputBar(
    value: String,
    onValueChange: (String) -> Unit,
    onSend: () -> Unit,
    onVoiceTranscribedAndSend: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    sendEnabled: Boolean = enabled,
    maxLines: Int = 3,
    leadingContent: (@Composable () -> Unit)? = null
) {
    val isPt = remember { Locale.getDefault().language.equals("pt", ignoreCase = true) }
    val controller = rememberVoiceRecorder { onVoiceTranscribedAndSend(it) }
    val haptic = LocalHapticFeedback.current
    val thresholdPx = with(LocalDensity.current) { 100.dp.toPx() }
    var dragX by remember { mutableFloatStateOf(0f) }
    val recording = controller.isRecording
    val micScale by animateFloatAsState(if (recording) 1.35f else 1f, label = "mic_scale")
    val showSend = value.isNotBlank() && !recording
    val micLabel = tr(isPt, "Segure para gravar mensagem de voz", "Hold to record a voice message")

    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (recording) {
            RecordingBar(
                controller = controller,
                dragX = dragX,
                isPt = isPt,
                modifier = Modifier.weight(1f)
            )
        } else {
            leadingContent?.invoke()
            OutlinedTextField(
                value = value,
                onValueChange = onValueChange,
                modifier = Modifier.weight(1f),
                placeholder = { Text(placeholder) },
                enabled = enabled,
                maxLines = maxLines,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(
                    onSend = {
                        if (enabled && sendEnabled && value.isNotBlank()) onSend()
                    }
                )
            )
        }
        Spacer(Modifier.width(6.dp))
        if (showSend) {
            FilledIconButton(
                onClick = onSend,
                enabled = enabled && sendEnabled
            ) {
                Icon(
                    Icons.AutoMirrored.Filled.Send,
                    contentDescription = tr(isPt, "Enviar", "Send")
                )
            }
        } else {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .semantics(mergeDescendants = true) {
                        contentDescription = micLabel
                        onClick(label = micLabel) {
                            controller.toggleTap()
                            true
                        }
                    }
                    .voiceHoldGesture(
                        enabled = enabled && sendEnabled,
                        controller = controller,
                        cancelThresholdPx = thresholdPx,
                        allowTapCapture = false,
                        onDrag = { dragX = it },
                        onHaptic = { cancelled ->
                            haptic.performHapticFeedback(
                                if (cancelled) HapticFeedbackType.TextHandleMove else HapticFeedbackType.LongPress
                            )
                        }
                    ),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .graphicsLayer {
                            scaleX = micScale
                            scaleY = micScale
                        }
                        .background(
                            color = if (recording) MaterialTheme.colorScheme.error
                            else MaterialTheme.colorScheme.primary.copy(alpha = if (enabled && sendEnabled) 1f else 0.38f),
                            shape = CircleShape
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Mic,
                        contentDescription = null,
                        tint = if (recording) MaterialTheme.colorScheme.onError else MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
        }
    }
}

/**
 * Botão de microfone compacto para campos de texto pequenos (ex.: trailingIcon).
 * Segurar/soltar transcreve; deslizar à esquerda cancela; um toque rápido inicia uma
 * captura que termina no silêncio (ou em novo toque).
 */
@Composable
fun VoiceMicIconButton(
    onTranscribed: (String) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    val isPt = remember { Locale.getDefault().language.equals("pt", ignoreCase = true) }
    val controller = rememberVoiceRecorder(onTranscribed)
    val haptic = LocalHapticFeedback.current
    val thresholdPx = with(LocalDensity.current) { 100.dp.toPx() }
    val recording = controller.isRecording
    val label = tr(isPt, "Preencher por voz", "Fill by voice")

    Box(
        modifier = modifier
            .size(40.dp)
            .semantics(mergeDescendants = true) {
                contentDescription = label
                onClick(label = label) {
                    controller.toggleTap()
                    true
                }
            }
            .voiceHoldGesture(
                enabled = enabled,
                controller = controller,
                cancelThresholdPx = thresholdPx,
                allowTapCapture = true,
                onDrag = {},
                onHaptic = { cancelled ->
                    haptic.performHapticFeedback(
                        if (cancelled) HapticFeedbackType.TextHandleMove else HapticFeedbackType.LongPress
                    )
                }
            ),
        contentAlignment = Alignment.Center
    ) {
        if (recording) {
            val transition = rememberInfiniteTransition(label = "mic_halo")
            val haloScale by transition.animateFloat(
                initialValue = 0.85f,
                targetValue = 1.2f,
                animationSpec = infiniteRepeatable(tween(600), RepeatMode.Reverse),
                label = "mic_halo_scale"
            )
            Box(
                Modifier
                    .size(34.dp)
                    .graphicsLayer {
                        scaleX = haloScale
                        scaleY = haloScale
                    }
                    .background(MaterialTheme.colorScheme.error.copy(alpha = 0.2f), CircleShape)
            )
        }
        Icon(
            imageVector = if (recording && !controller.isFinishing) Icons.Default.Stop else Icons.Default.Mic,
            contentDescription = null,
            tint = when {
                recording -> MaterialTheme.colorScheme.error
                enabled -> MaterialTheme.colorScheme.primary
                else -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
            },
            modifier = Modifier.size(22.dp)
        )
    }
}
