package com.libre.metabolic.data.remote

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.LoudnessEnhancer
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Base64
import androidx.core.content.ContextCompat
import com.libre.metabolic.data.local.PreferencesManager
import com.libre.metabolic.domain.model.ChatMessage
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import java.util.Locale
import java.util.UUID
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import javax.inject.Singleton

data class LiveTurnEvent(
    val role: String, // "user" or "model"
    val text: String
)

data class LiveSessionState(
    val isConnecting: Boolean = false,
    val isConnected: Boolean = false,
    val isListening: Boolean = false,
    val isModelSpeaking: Boolean = false,
    val isMuted: Boolean = false,
    val lastTranscript: String = "",
    val error: String? = null
)

@Singleton
class GeminiAudioService @Inject constructor(
    @ApplicationContext private val context: Context,
    private val client: OkHttpClient,
    private val json: Json,
    private val preferencesManager: PreferencesManager,
    private val geminiDirectService: GeminiDirectService
) {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mainHandler = Handler(Looper.getMainLooper())

    private val _liveState = MutableStateFlow(LiveSessionState())
    val liveState: StateFlow<LiveSessionState> = _liveState.asStateFlow()

    private val _liveTurnEvents = MutableSharedFlow<LiveTurnEvent>(extraBufferCapacity = 32)
    val liveTurnEvents: SharedFlow<LiveTurnEvent> = _liveTurnEvents.asSharedFlow()

    // --- TTS state ---
    private var ttsJob: Job? = null
    @Volatile
    private var ttsAudioTrack: AudioTrack? = null
    @Volatile
    private var androidTts: TextToSpeech? = null
    @Volatile
    private var androidTtsReady = false
    private var pendingAndroidTtsCallback: (() -> Unit)? = null

    // --- Live API state ---
    private val liveSessionCounter = AtomicLong(0L)
    private val liveLifecycleLock = Any()
    private var connectJob: Job? = null
    private var connectTimeoutJob: Job? = null
    private var webSocket: WebSocket? = null
    private var liveToolExecutor: (suspend (name: String, args: JsonObject?) -> ToolExecutionResult)? = null
    private var micJob: Job? = null
    private var playbackJob: Job? = null
    @Volatile
    private var liveAudioChannel: Channel<ByteArray>? = null
    @Volatile
    private var audioRecord: AudioRecord? = null
    @Volatile
    private var echoCanceler: AcousticEchoCanceler? = null
    @Volatile
    private var liveAudioTrack: AudioTrack? = null
    @Volatile
    private var loudnessEnhancer: LoudnessEnhancer? = null
    private var audioFocusRequest: AudioFocusRequest? = null
    private val liveAudioLock = Any()
    private val transcriptLock = Any()
    private var hasSavedAudioState = false
    private var previousAudioMode: Int = AudioManager.MODE_NORMAL
    private var previousSpeakerphoneOn: Boolean = false
    private var previousCommunicationDevice: AudioDeviceInfo? = null
    private val pendingUserTranscript = StringBuilder()
    private val pendingModelTranscript = StringBuilder()
    private val liveSessionTranscript = mutableListOf<ChatMessage>()

    companion object {
        private const val TTS_SAMPLE_RATE = 24000
        private const val LIVE_INPUT_SAMPLE_RATE = 16000
        private const val LIVE_OUTPUT_SAMPLE_RATE = 24000
        private const val LIVE_CHUNK_BYTES = 3200 // 100ms @ 16kHz 16-bit mono
        private const val LIVE_PCM_GAIN = 1.65f
        private const val LIVE_LOUDNESS_GAIN_MB = 800
    }

    fun speak(
        text: String,
        apiKey: String,
        model: String,
        voice: String,
        onFinished: () -> Unit = {}
    ) {
        stopSpeaking()
        val cleanText = stripMarkdownForSpeech(text)
        if (cleanText.isBlank()) {
            mainHandler.post(onFinished)
            return
        }

        if (model == "android-local" || apiKey.isBlank()) {
            speakWithAndroidTts(cleanText, onFinished)
            return
        }

        ttsJob = serviceScope.launch {
            val pcmBytes = runCatching {
                fetchGeminiTtsPcm(cleanText, apiKey, model, voice)
            }.getOrNull()

            if (!isActive) return@launch

            if (pcmBytes != null && pcmBytes.isNotEmpty()) {
                playPcmBlocking(pcmBytes, TTS_SAMPLE_RATE)
                withContext(Dispatchers.Main) { onFinished() }
            } else {
                speakWithAndroidTts(cleanText, onFinished)
            }
        }
    }

    fun stopSpeaking() {
        ttsJob?.cancel()
        ttsJob = null

        runCatching {
            ttsAudioTrack?.let { track ->
                if (track.playState == AudioTrack.PLAYSTATE_PLAYING) {
                    track.pause()
                    track.flush()
                }
                track.stop()
                track.release()
            }
        }
        ttsAudioTrack = null

        runCatching {
            androidTts?.stop()
        }
        pendingAndroidTtsCallback = null
    }

    fun shutdown() {
        stopLiveSession()
        stopSpeaking()
        mainHandler.post {
            runCatching {
                androidTts?.stop()
                androidTts?.shutdown()
            }
            androidTts = null
            androidTtsReady = false
        }
    }

    private fun fetchGeminiTtsPcm(
        text: String,
        apiKey: String,
        model: String,
        voice: String
    ): ByteArray? {
        val normalizedModel = model.trim().removePrefix("models/").ifBlank { "gemini-3.8-flash-lite-tts" }
        val normalizedVoice = voice.trim().ifBlank { "Kore" }
        val url = "https://generativelanguage.googleapis.com/v1beta/models/$normalizedModel:generateContent"

        val bodyJson = buildJsonObject {
            put(
                "contents",
                buildJsonArray {
                    add(
                        buildJsonObject {
                            put("role", "user")
                            put(
                                "parts",
                                buildJsonArray {
                                    add(
                                        buildJsonObject {
                                            put("text", text)
                                            putJsonObject("speech_metadata") {
                                                put("style", "calm, clear, and accessible")
                                            }
                                        }
                                    )
                                }
                            )
                        }
                    )
                }
            )
            putJsonObject("generationConfig") {
                put(
                    "responseModalities",
                    buildJsonArray { add(kotlinx.serialization.json.JsonPrimitive("AUDIO")) }
                )
                putJsonObject("responseFormat") {
                    putJsonObject("audio") {
                        put("mimeType", "AUDIO_L16")
                        put("sampleRate", TTS_SAMPLE_RATE)
                    }
                }
                putJsonObject("speechConfig") {
                    putJsonObject("voiceConfig") {
                        put("voice", normalizedVoice)
                    }
                }
            }
        }

        val request = Request.Builder()
            .url(url)
            .addHeader("x-goog-api-key", apiKey.trim())
            .addHeader("Content-Type", "application/json")
            .post(bodyJson.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()

        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return null
            val raw = response.body?.string().orEmpty()
            if (raw.isBlank()) return null

            val root = json.parseToJsonElement(raw).jsonObject
            val b64 = root["candidates"]?.jsonArray
                ?.firstOrNull()?.jsonObject
                ?.get("content")?.jsonObject
                ?.get("parts")?.jsonArray
                ?.firstOrNull()?.jsonObject
                ?.get("inlineData")?.jsonObject
                ?.get("data")?.jsonPrimitive?.contentOrNull
                ?: return null

            return Base64.decode(b64, Base64.DEFAULT)
        }
    }

    private suspend fun playPcmBlocking(pcm: ByteArray, sampleRate: Int) {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        val ttsFocusAttrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()
        val ttsFocusReq = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            .setAudioAttributes(ttsFocusAttrs)
            .build()
        runCatching { am?.requestAudioFocus(ttsFocusReq) }

        val minBuf = AudioTrack.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(4096)

        val track = AudioTrack.Builder()
            .setAudioAttributes(ttsFocusAttrs)
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(sampleRate)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setBufferSizeInBytes(maxOf(minBuf, pcm.size.coerceAtMost(65536)))
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()

        ttsAudioTrack = track
        try {
            val active = currentCoroutineContext().isActive
            runCatching {
                track.setVolume(AudioTrack.getMaxVolume())
                track.play()
                var offset = 0
                while (offset < pcm.size && currentCoroutineContext().isActive) {
                    val toWrite = minOf(4096, pcm.size - offset)
                    val written = track.write(pcm, offset, toWrite)
                    if (written <= 0) break
                    offset += written
                }
                if (active && currentCoroutineContext().isActive) {
                    track.stop()
                }
            }
        } finally {
            runCatching { track.release() }
            if (ttsAudioTrack === track) {
                ttsAudioTrack = null
            }
            runCatching { am?.abandonAudioFocusRequest(ttsFocusReq) }
        }
    }

    private fun speakWithAndroidTts(text: String, onFinished: () -> Unit) {
        mainHandler.post {
            pendingAndroidTtsCallback = onFinished
            val existing = androidTts
            if (existing != null && androidTtsReady) {
                val utteranceId = UUID.randomUUID().toString()
                existing.speak(text, TextToSpeech.QUEUE_FLUSH, null, utteranceId)
                return@post
            }

            var created: TextToSpeech? = null
            created = TextToSpeech(context) { status ->
                if (status == TextToSpeech.SUCCESS) {
                    val tts = created ?: return@TextToSpeech
                    runCatching {
                        tts.setAudioAttributes(
                            AudioAttributes.Builder()
                                .setUsage(AudioAttributes.USAGE_MEDIA)
                                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                                .build()
                        )
                    }
                    val locale = Locale.getDefault()
                    val langRes = tts.setLanguage(locale)
                    if (langRes == TextToSpeech.LANG_MISSING_DATA || langRes == TextToSpeech.LANG_NOT_SUPPORTED) {
                        tts.setLanguage(Locale.Builder().setLanguage("pt").setRegion("BR").build())
                    }
                    tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                        override fun onStart(utteranceId: String?) = Unit
                        override fun onDone(utteranceId: String?) {
                            mainHandler.post {
                                pendingAndroidTtsCallback?.invoke()
                                pendingAndroidTtsCallback = null
                            }
                        }

                        @Deprecated("Deprecated in Java")
                        override fun onError(utteranceId: String?) {
                            mainHandler.post {
                                pendingAndroidTtsCallback?.invoke()
                                pendingAndroidTtsCallback = null
                            }
                        }

                        override fun onError(utteranceId: String?, errorCode: Int) {
                            mainHandler.post {
                                pendingAndroidTtsCallback?.invoke()
                                pendingAndroidTtsCallback = null
                            }
                        }
                    })
                    androidTtsReady = true
                    val utteranceId = UUID.randomUUID().toString()
                    tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, utteranceId)
                } else {
                    androidTtsReady = false
                    pendingAndroidTtsCallback?.invoke()
                    pendingAndroidTtsCallback = null
                }
            }
            androidTts = created
        }
    }

    // --- Gemini Live API WebSocket ---

    fun startLiveSession(
        apiKey: String,
        model: String,
        voice: String,
        metabolicContext: String,
        toolExecutor: (suspend (name: String, args: JsonObject?) -> ToolExecutionResult)? = null
    ) {
        stopSpeaking()

        val cleanKey = apiKey.trim()
        if (cleanKey.isBlank()) {
            stopLiveSession()
            _liveState.value = LiveSessionState(
                error = if (isPortuguese()) "Configure sua chave Gemini nas Configurações." else "Configure your Gemini API key in Settings."
            )
            return
        }

        val hasAudioPerm = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasAudioPerm) {
            stopLiveSession()
            _liveState.value = LiveSessionState(
                error = if (isPortuguese()) "Permissão de microfone necessária." else "Microphone permission required."
            )
            return
        }

        val normalizedModel = model.trim()
            .removePrefix("models/")
            .ifBlank { "gemini-2.5-flash-native-audio-preview-12-2025" }
        val normalizedVoice = voice.trim().ifBlank { "Kore" }

        val wsUrl = "wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent"
        val request = Request.Builder()
            .url(wsUrl)
            .addHeader("x-goog-api-key", cleanKey)
            .build()

        val sessionId: Long
        val audioChannel: Channel<ByteArray>
        synchronized(liveLifecycleLock) {
            tearDownLiveSessionLocked(resetState = false)
            liveToolExecutor = toolExecutor
            synchronized(transcriptLock) {
                liveSessionTranscript.clear()
            }
            sessionId = liveSessionCounter.incrementAndGet()
            audioChannel = Channel(capacity = 64, onBufferOverflow = BufferOverflow.DROP_OLDEST)
            liveAudioChannel = audioChannel
            playbackJob = serviceScope.launch {
                for (chunk in audioChannel) {
                    if (!isActive || sessionId != liveSessionCounter.get()) break
                    val boosted = applyPcmGain(chunk, LIVE_PCM_GAIN)
                    val track = runCatching { ensureLiveAudioTrack() }.getOrNull() ?: continue
                    var offset = 0
                    while (offset < boosted.size && isActive && sessionId == liveSessionCounter.get()) {
                        val written = runCatching {
                            track.write(boosted, offset, boosted.size - offset)
                        }.getOrDefault(-1)
                        if (written <= 0) break
                        offset += written
                    }
                }
            }
            configureLiveAudioRouting()
            requestLiveAudioFocus()
            _liveState.value = LiveSessionState(
                isConnecting = true,
                isConnected = false,
                isListening = false,
                isModelSpeaking = false,
                isMuted = false,
                lastTranscript = "",
                error = null
            )

            connectTimeoutJob = serviceScope.launch {
                delay(15_000L)
                synchronized(liveLifecycleLock) {
                    if (liveSessionCounter.get() == sessionId && _liveState.value.isConnecting) {
                        val timeoutMsg = if (isPortuguese()) {
                            "Tempo esgotado ao conectar. Tente novamente."
                        } else {
                            "Connection timed out. Please try again."
                        }
                        tearDownLiveSessionLocked(resetState = true, errorMessage = timeoutMsg)
                    }
                }
            }

            connectJob = serviceScope.launch {
                val learnedMemoriesBlock = runCatching {
                    preferencesManager.formatMemoriesForPrompt()
                }.getOrDefault("")

                val systemInstructionText = buildString {
                    appendLine("You are Leni, an accessible, empathetic metabolic & diabetes voice copilot.")
                    if (isPortuguese()) {
                        appendLine("O idioma padrão do aplicativo é Português do Brasil. Inicie e responda em Português do Brasil, a menos que o usuário fale em outro idioma.")
                    } else {
                        appendLine("The app language is English. Start and respond in English unless the user speaks another language.")
                    }
                    appendLine("Respond concisely and avoid markdown formatting in voice responses. You have access to tools to log meals, insulin, calibrations, context events, query TACO/Open Food Facts, update user settings, and create_insight to publish key metabolic insights to the Home screen (always honor user vetoes).")
                    if (metabolicContext.isNotBlank()) {
                        appendLine()
                        appendLine("Current metabolic context:")
                        appendLine(metabolicContext)
                    }
                    if (learnedMemoriesBlock.isNotBlank()) {
                        appendLine()
                        appendLine(learnedMemoriesBlock)
                    }
                }

                val setupJson = buildJsonObject {
                    putJsonObject("setup") {
                        put("model", "models/$normalizedModel")
                        putJsonObject("systemInstruction") {
                            put(
                                "parts",
                                buildJsonArray {
                                    add(buildJsonObject { put("text", systemInstructionText) })
                                }
                            )
                        }
                        putJsonObject("inputAudioTranscription") {}
                        putJsonObject("outputAudioTranscription") {}
                        val declarations = geminiDirectService.getLiveFunctionDeclarations()
                        if (declarations.isNotEmpty()) {
                            put(
                                "tools",
                                buildJsonArray {
                                    add(buildJsonObject {
                                        put("functionDeclarations", declarations)
                                    })
                                }
                            )
                        }
                        putJsonObject("generationConfig") {
                            put(
                                "responseModalities",
                                buildJsonArray { add(kotlinx.serialization.json.JsonPrimitive("AUDIO")) }
                            )
                            putJsonObject("speechConfig") {
                                putJsonObject("voiceConfig") {
                                    putJsonObject("prebuiltVoiceConfig") {
                                        put("voiceName", normalizedVoice)
                                    }
                                }
                            }
                        }
                    }
                }.toString()

                synchronized(liveLifecycleLock) {
                    if (!isActive || sessionId != liveSessionCounter.get()) return@launch
                    webSocket = client.newWebSocket(request, object : WebSocketListener() {
                        override fun onOpen(webSocket: WebSocket, response: Response) {
                            val shouldSendSetup = synchronized(liveLifecycleLock) {
                                if (sessionId != liveSessionCounter.get() || this@GeminiAudioService.webSocket !== webSocket) {
                                    false
                                } else {
                                    connectTimeoutJob?.cancel()
                                    connectTimeoutJob = null
                                    true
                                }
                            }
                            if (!shouldSendSetup) {
                                runCatching { webSocket.close(1000, "Stale session") }
                                return
                            }

                            val setupSent = runCatching { webSocket.send(setupJson) }.getOrDefault(false)
                            if (!setupSent) {
                                synchronized(liveLifecycleLock) {
                                    if (sessionId == liveSessionCounter.get() && this@GeminiAudioService.webSocket === webSocket) {
                                        val msg = if (isPortuguese()) {
                                            "Falha ao enviar configuração da sessão Live."
                                        } else {
                                            "Failed to send Live session setup."
                                        }
                                        tearDownLiveSessionLocked(resetState = true, errorMessage = msg)
                                    }
                                }
                                return
                            }

                            synchronized(liveLifecycleLock) {
                                if (sessionId != liveSessionCounter.get() || this@GeminiAudioService.webSocket !== webSocket) {
                                    return
                                }
                                _liveState.update {
                                    it.copy(
                                        isConnecting = false,
                                        isConnected = true,
                                        isListening = true,
                                        error = null
                                    )
                                }
                                startMicrophoneLoop(webSocket, sessionId)
                            }
                        }

                        override fun onMessage(webSocket: WebSocket, text: String) {
                            if (sessionId != liveSessionCounter.get()) return
                            handleLiveMessage(text, webSocket, sessionId)
                        }

                        override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                            if (sessionId != liveSessionCounter.get()) return
                            handleLiveMessage(bytes.utf8(), webSocket, sessionId)
                        }

                        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                            runCatching { webSocket.close(1000, "Closing") }
                        }

                        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                            synchronized(liveLifecycleLock) {
                                if (sessionId != liveSessionCounter.get() || this@GeminiAudioService.webSocket !== webSocket) {
                                    return
                                }
                                val msg = t.message ?: response?.message ?: "WebSocket error"
                                tearDownLiveSessionLocked(
                                    resetState = true,
                                    errorMessage = msg,
                                    preserveLastTranscript = true
                                )
                            }
                        }

                        override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                            synchronized(liveLifecycleLock) {
                                if (sessionId != liveSessionCounter.get() || this@GeminiAudioService.webSocket !== webSocket) {
                                    return
                                }
                                tearDownLiveSessionLocked(
                                    resetState = true,
                                    errorMessage = null,
                                    preserveLastTranscript = true
                                )
                            }
                        }
                    })
                }
            }
        }
    }

    fun toggleMute() {
        _liveState.update { it.copy(isMuted = !it.isMuted) }
    }

    fun stopLiveSession() {
        synchronized(liveLifecycleLock) {
            tearDownLiveSessionLocked(resetState = true)
        }
    }

    private fun tearDownLiveSessionLocked(
        resetState: Boolean,
        errorMessage: String? = null,
        preserveLastTranscript: Boolean = false
    ) {
        liveSessionCounter.incrementAndGet()
        connectJob?.cancel()
        connectJob = null
        connectTimeoutJob?.cancel()
        connectTimeoutJob = null
        playbackJob?.cancel()
        playbackJob = null
        liveAudioChannel?.close()
        liveAudioChannel = null
        micJob?.cancel()
        micJob = null
        flushPendingTranscripts()
        val transcriptSnapshot = synchronized(transcriptLock) {
            val copy = liveSessionTranscript.toList()
            liveSessionTranscript.clear()
            copy
        }
        if (transcriptSnapshot.size >= 2 && transcriptSnapshot.any { it.role == "user" }) {
            serviceScope.launch {
                runCatching {
                    geminiDirectService.extractAndSaveLearnedMemories(transcriptSnapshot)
                }
            }
        }
        val ws = webSocket
        webSocket = null
        liveToolExecutor = null
        runCatching { ws?.close(1000, "Session ended") }
        runCatching { ws?.cancel() }
        stopMicrophoneAndTrack()
        abandonLiveAudioFocus()
        restoreLiveAudioRouting()
        if (resetState) {
            val preservedTranscript = if (preserveLastTranscript) _liveState.value.lastTranscript else ""
            _liveState.value = LiveSessionState(
                isConnecting = false,
                isConnected = false,
                isListening = false,
                isModelSpeaking = false,
                isMuted = false,
                lastTranscript = preservedTranscript,
                error = errorMessage
            )
        }
    }

    private fun appendLiveTranscriptTurnLocked(role: String, text: String) {
        if (text.isBlank()) return
        liveSessionTranscript += ChatMessage(
            id = UUID.randomUUID().toString(),
            role = role,
            content = text
        )
    }

    private fun flushPendingTranscripts() {
        val (u, m) = synchronized(transcriptLock) {
            val userText = pendingUserTranscript.toString().trim()
            pendingUserTranscript.clear()
            if (userText.isNotBlank()) {
                appendLiveTranscriptTurnLocked("user", userText)
            }
            val modelText = pendingModelTranscript.toString().trim()
            pendingModelTranscript.clear()
            if (modelText.isNotBlank()) {
                appendLiveTranscriptTurnLocked("model", modelText)
            }
            userText to modelText
        }
        if (u.isNotBlank()) _liveTurnEvents.tryEmit(LiveTurnEvent("user", u))
        if (m.isNotBlank()) _liveTurnEvents.tryEmit(LiveTurnEvent("model", m))
    }

    @SuppressLint("MissingPermission")
    private fun startMicrophoneLoop(ws: WebSocket, sessionId: Long) {
        micJob?.cancel()
        micJob = serviceScope.launch {
            if (!isActive || sessionId != liveSessionCounter.get() || !_liveState.value.isConnected) {
                return@launch
            }

            val minBuf = AudioRecord.getMinBufferSize(
                LIVE_INPUT_SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            ).coerceAtLeast(LIVE_CHUNK_BYTES * 2)

            val recorder = runCatching {
                AudioRecord(
                    MediaRecorder.AudioSource.VOICE_COMMUNICATION,
                    LIVE_INPUT_SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    minBuf
                )
            }.getOrNull() ?: run {
                if (sessionId == liveSessionCounter.get()) {
                    _liveState.update {
                        it.copy(
                            isListening = false,
                            error = if (isPortuguese()) "Falha ao abrir microfone." else "Failed to open microphone."
                        )
                    }
                }
                return@launch
            }

            if (recorder.state != AudioRecord.STATE_INITIALIZED) {
                runCatching { recorder.release() }
                if (sessionId == liveSessionCounter.get()) {
                    _liveState.update {
                        it.copy(
                            isListening = false,
                            error = if (isPortuguese()) "Microfone não inicializado." else "Microphone not initialized."
                        )
                    }
                }
                return@launch
            }

            val canStartRecording = synchronized(liveLifecycleLock) {
                if (!isActive || sessionId != liveSessionCounter.get() || !_liveState.value.isConnected) {
                    false
                } else {
                    audioRecord = recorder
                    true
                }
            }
            if (!canStartRecording) {
                runCatching { recorder.release() }
                return@launch
            }
            var localAec: AcousticEchoCanceler? = null
            if (AcousticEchoCanceler.isAvailable()) {
                runCatching {
                    localAec = AcousticEchoCanceler.create(recorder.audioSessionId)?.apply {
                        enabled = true
                    }
                    echoCanceler = localAec
                }
            }

            val buffer = ByteArray(LIVE_CHUNK_BYTES)
            try {
                recorder.startRecording()
                while (isActive && sessionId == liveSessionCounter.get() && _liveState.value.isConnected) {
                    val read = runCatching { recorder.read(buffer, 0, buffer.size) }.getOrDefault(-1)
                    if (read < 0) break
                    if (!isActive || sessionId != liveSessionCounter.get() || !_liveState.value.isConnected) {
                        break
                    }
                    if (read > 0 && !_liveState.value.isMuted) {
                        val b64 = Base64.encodeToString(buffer, 0, read, Base64.NO_WRAP)
                        val chunkMsg = buildJsonObject {
                            putJsonObject("realtimeInput") {
                                putJsonObject("audio") {
                                    put("data", b64)
                                    put("mimeType", "audio/pcm;rate=$LIVE_INPUT_SAMPLE_RATE")
                                }
                            }
                        }.toString()
                        val sent = runCatching { ws.send(chunkMsg) }.getOrDefault(false)
                        if (!sent || sessionId != liveSessionCounter.get() || !_liveState.value.isConnected) {
                            break
                        }
                    }
                }
            } catch (_: Throwable) {
                // Exit cleanly on audio read / WebSocket send failure
            } finally {
                runCatching {
                    if (recorder.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                        recorder.stop()
                    }
                }
                runCatching { recorder.release() }
                if (audioRecord === recorder) {
                    audioRecord = null
                }
                runCatching { localAec?.release() }
                if (echoCanceler === localAec) {
                    echoCanceler = null
                }
                if (sessionId == liveSessionCounter.get()) {
                    _liveState.update { it.copy(isListening = false) }
                }
            }
        }
    }

    private fun handleLiveMessage(raw: String, ws: WebSocket, sessionId: Long) {
        runCatching {
            val root = json.parseToJsonElement(raw).jsonObject
            root["error"]?.jsonObject?.let { errObj ->
                val errMsg = errObj["message"]?.jsonPrimitive?.contentOrNull ?: "Live API error"
                _liveState.update { it.copy(error = errMsg) }
                return
            }

            root["toolCall"]?.jsonObject?.get("functionCalls")?.jsonArray?.let { calls ->
                val executor = synchronized(liveLifecycleLock) {
                    if (sessionId == liveSessionCounter.get() && webSocket === ws) liveToolExecutor else null
                }
                if (executor != null && calls.isNotEmpty()) {
                    serviceScope.launch {
                        val responses = buildJsonArray {
                            for (callEl in calls) {
                                if (sessionId != liveSessionCounter.get()) return@launch
                                val callObj = callEl as? JsonObject ?: continue
                                val callId = callObj["id"]?.jsonPrimitive?.contentOrNull.orEmpty()
                                val callName = callObj["name"]?.jsonPrimitive?.contentOrNull.orEmpty()
                                val callArgs = callObj["args"] as? JsonObject
                                if (callName.isBlank()) continue
                                val result = runCatching { executor(callName, callArgs) }
                                    .getOrElse { err ->
                                        ToolExecutionResult(buildJsonObject { put("error", err.message ?: "Tool error") })
                                    }
                                add(buildJsonObject {
                                    if (callId.isNotBlank()) put("id", callId)
                                    put("name", callName)
                                    put("response", result.output)
                                })
                            }
                        }
                        if (responses.isNotEmpty()) {
                            val activeWs = synchronized(liveLifecycleLock) {
                                if (sessionId == liveSessionCounter.get() && webSocket === ws) ws else null
                            }
                            if (activeWs != null) {
                                val toolRespJson = buildJsonObject {
                                    putJsonObject("toolResponse") {
                                        put("functionResponses", responses)
                                    }
                                }.toString()
                                runCatching { activeWs.send(toolRespJson) }
                            }
                        }
                    }
                }
                return
            }

            val serverContent = root["serverContent"]?.jsonObject ?: return

            if (serverContent["interrupted"]?.jsonPrimitive?.booleanOrNull == true) {
                flushLiveAudioTrack()
                _liveState.update { it.copy(isModelSpeaking = false) }
            }

            serverContent["inputTranscription"]?.jsonObject
                ?.get("text")?.jsonPrimitive?.contentOrNull
                ?.takeIf { it.isNotBlank() }
                ?.let { text ->
                    var completedModelTurn: String? = null
                    val currentUserText = synchronized(transcriptLock) {
                        if (pendingModelTranscript.isNotEmpty()) {
                            completedModelTurn = pendingModelTranscript.toString().trim()
                            pendingModelTranscript.clear()
                            completedModelTurn?.let { appendLiveTranscriptTurnLocked("model", it) }
                        }
                        pendingUserTranscript.append(text)
                        pendingUserTranscript.toString().trim()
                    }
                    completedModelTurn?.takeIf { it.isNotBlank() }?.let {
                        _liveTurnEvents.tryEmit(LiveTurnEvent("model", it))
                    }
                    val prefix = if (isPortuguese()) "Você: " else "You: "
                    _liveState.update { it.copy(lastTranscript = "$prefix$currentUserText") }
                }

            serverContent["outputTranscription"]?.jsonObject
                ?.get("text")?.jsonPrimitive?.contentOrNull
                ?.takeIf { it.isNotBlank() }
                ?.let { text ->
                    var completedUserTurn: String? = null
                    val currentModelText = synchronized(transcriptLock) {
                        if (pendingUserTranscript.isNotEmpty()) {
                            completedUserTurn = pendingUserTranscript.toString().trim()
                            pendingUserTranscript.clear()
                            completedUserTurn?.let { appendLiveTranscriptTurnLocked("user", it) }
                        }
                        pendingModelTranscript.append(text)
                        pendingModelTranscript.toString().trim()
                    }
                    completedUserTurn?.takeIf { it.isNotBlank() }?.let {
                        _liveTurnEvents.tryEmit(LiveTurnEvent("user", it))
                    }
                    _liveState.update { it.copy(lastTranscript = "Leni: $currentModelText") }
                }

            val parts = serverContent["modelTurn"]?.jsonObject
                ?.get("parts")?.jsonArray
            if (parts != null) {
                for (partEl in parts) {
                    val partObj = partEl as? JsonObject ?: continue
                    val b64 = partObj["inlineData"]?.jsonObject
                        ?.get("data")?.jsonPrimitive?.contentOrNull
                        ?: continue
                    val pcm = Base64.decode(b64, Base64.DEFAULT)
                    if (pcm.isNotEmpty()) {
                        _liveState.update { it.copy(isModelSpeaking = true) }
                        writeLiveOutputPcm(pcm)
                    }
                }
            }

            if (serverContent["turnComplete"]?.jsonPrimitive?.booleanOrNull == true) {
                flushPendingTranscripts()
                _liveState.update { it.copy(isModelSpeaking = false) }
            }
        }
    }

    private fun ensureLiveAudioTrack(): AudioTrack {
        synchronized(liveAudioLock) {
            liveAudioTrack?.let { existing ->
                if (existing.state == AudioTrack.STATE_INITIALIZED) {
                    runCatching { existing.setVolume(AudioTrack.getMaxVolume()) }
                    runCatching { loudnessEnhancer?.enabled = true }
                    if (existing.playState != AudioTrack.PLAYSTATE_PLAYING) {
                        runCatching { existing.play() }
                    }
                    return existing
                }
                runCatching { existing.release() }
                liveAudioTrack = null
            }

            val minBuf = AudioTrack.getMinBufferSize(
                LIVE_OUTPUT_SAMPLE_RATE,
                AudioFormat.CHANNEL_OUT_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            ).coerceAtLeast(8192)

            val track = AudioTrack.Builder()
                .setAudioAttributes(liveAudioAttributes())
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(LIVE_OUTPUT_SAMPLE_RATE)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setBufferSizeInBytes(minBuf * 2)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()

            runCatching { track.setVolume(AudioTrack.getMaxVolume()) }
            runCatching {
                loudnessEnhancer?.release()
                loudnessEnhancer = LoudnessEnhancer(track.audioSessionId).apply {
                    setTargetGain(LIVE_LOUDNESS_GAIN_MB)
                    enabled = true
                }
            }
            track.play()
            liveAudioTrack = track
            return track
        }
    }

    private fun writeLiveOutputPcm(pcm: ByteArray) {
        liveAudioChannel?.trySend(pcm)
    }

    private fun applyPcmGain(pcm: ByteArray, gain: Float): ByteArray {
        if (gain == 1.0f || pcm.size < 2) return pcm
        val out = ByteArray(pcm.size)
        var i = 0
        while (i + 1 < pcm.size) {
            val low = pcm[i].toInt() and 0xFF
            val high = pcm[i + 1].toInt()
            val sample = (high shl 8) or low
            val amplified = (sample * gain).toInt().coerceIn(-32768, 32767)
            out[i] = (amplified and 0xFF).toByte()
            out[i + 1] = ((amplified shr 8) and 0xFF).toByte()
            i += 2
        }
        return out
    }

    private fun hasModifyAudioSettingsPermission(): Boolean =
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.MODIFY_AUDIO_SETTINGS
        ) == PackageManager.PERMISSION_GRANTED

    private fun liveAudioAttributes(): AudioAttributes {
        val usage = if (hasModifyAudioSettingsPermission()) {
            AudioAttributes.USAGE_VOICE_COMMUNICATION
        } else {
            AudioAttributes.USAGE_MEDIA
        }
        return AudioAttributes.Builder()
            .setUsage(usage)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()
    }

    private fun hasExternalAudioOutput(am: AudioManager): Boolean {
        val outputs = am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        return outputs.any { device ->
            when (device.type) {
                AudioDeviceInfo.TYPE_WIRED_HEADSET,
                AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
                AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
                AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
                AudioDeviceInfo.TYPE_USB_HEADSET,
                AudioDeviceInfo.TYPE_USB_DEVICE -> true
                else -> {
                    (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P &&
                        device.type == AudioDeviceInfo.TYPE_HEARING_AID) ||
                        (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                            (device.type == AudioDeviceInfo.TYPE_BLE_HEADSET ||
                                device.type == AudioDeviceInfo.TYPE_BLE_SPEAKER))
                }
            }
        }
    }

    private fun configureLiveAudioRouting() {
        runCatching {
            val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
            if (!hasSavedAudioState) {
                previousAudioMode = am.mode
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    previousCommunicationDevice = am.communicationDevice
                } else {
                    @Suppress("DEPRECATION")
                    previousSpeakerphoneOn = am.isSpeakerphoneOn
                }
                hasSavedAudioState = true
            }

            am.mode = AudioManager.MODE_IN_COMMUNICATION

            if (!hasExternalAudioOutput(am)) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    val speaker = am.availableCommunicationDevices.firstOrNull {
                        it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
                    }
                    if (speaker != null) {
                        am.setCommunicationDevice(speaker)
                    }
                } else {
                    @Suppress("DEPRECATION")
                    am.isSpeakerphoneOn = true
                }
            }

            if (hasModifyAudioSettingsPermission()) {
                val maxVoiceVol = am.getStreamMaxVolume(AudioManager.STREAM_VOICE_CALL)
                if (maxVoiceVol > 0 && am.getStreamVolume(AudioManager.STREAM_VOICE_CALL) == 0) {
                    am.setStreamVolume(
                        AudioManager.STREAM_VOICE_CALL,
                        (maxVoiceVol * 0.7f).toInt().coerceAtLeast(1),
                        0
                    )
                }
            }
        }
    }

    private fun restoreLiveAudioRouting() {
        runCatching {
            if (!hasSavedAudioState) return
            val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            if (am != null) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    val prev = previousCommunicationDevice
                    if (prev != null && am.availableCommunicationDevices.any { it.id == prev.id }) {
                        am.setCommunicationDevice(prev)
                    } else {
                        am.clearCommunicationDevice()
                    }
                } else {
                    @Suppress("DEPRECATION")
                    am.isSpeakerphoneOn = previousSpeakerphoneOn
                }
                am.mode = previousAudioMode
            }
        }
        hasSavedAudioState = false
        previousCommunicationDevice = null
    }

    private fun requestLiveAudioFocus() {
        runCatching {
            val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
            audioFocusRequest?.let { am.abandonAudioFocusRequest(it) }
            val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                .setAudioAttributes(liveAudioAttributes())
                .build()
            audioFocusRequest = req
            am.requestAudioFocus(req)
        }
    }

    private fun abandonLiveAudioFocus() {
        runCatching {
            val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
            audioFocusRequest?.let { am.abandonAudioFocusRequest(it) }
            audioFocusRequest = null
        }
    }

    private fun flushLiveAudioTrack() {
        val ch = liveAudioChannel
        while (ch != null && ch.tryReceive().isSuccess) {
            // Drain queued audio chunks on barge-in / interruption
        }
        synchronized(liveAudioLock) {
            runCatching {
                liveAudioTrack?.let {
                    it.pause()
                    it.flush()
                    it.play()
                }
            }
        }
    }

    private fun stopMicrophoneAndTrack() {
        val recorderToStop = audioRecord
        audioRecord = null
        runCatching {
            recorderToStop?.let {
                if (it.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                    it.stop()
                }
                it.release()
            }
        }

        micJob?.cancel()
        micJob = null

        runCatching {
            echoCanceler?.release()
        }
        echoCanceler = null

        runCatching {
            loudnessEnhancer?.release()
        }
        loudnessEnhancer = null

        synchronized(liveAudioLock) {
            runCatching {
                liveAudioTrack?.let {
                    it.pause()
                    it.flush()
                    it.stop()
                    it.release()
                }
            }
            liveAudioTrack = null
        }
    }

    private fun stripMarkdownForSpeech(raw: String): String = raw
        .replace(Regex("```[\\s\\S]*?```"), " ")
        .replace("**", "")
        .replace("*", "")
        .replace("`", "")
        .replace(Regex("^#{1,6}\\s+", RegexOption.MULTILINE), "")
        .replace(Regex("^[-*]\\s+", RegexOption.MULTILINE), "")
        .replace(Regex("\\s+"), " ")
        .trim()

    private fun isPortuguese(): Boolean =
        Locale.getDefault().language.equals("pt", ignoreCase = true)
}
