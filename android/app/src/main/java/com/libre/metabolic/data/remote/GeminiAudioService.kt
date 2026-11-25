package com.libre.metabolic.data.remote

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Base64
import androidx.core.content.ContextCompat
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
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
import javax.inject.Inject
import javax.inject.Singleton

data class LiveSessionState(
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
    private val json: Json
) {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mainHandler = Handler(Looper.getMainLooper())

    private val _liveState = MutableStateFlow(LiveSessionState())
    val liveState: StateFlow<LiveSessionState> = _liveState.asStateFlow()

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
    private var webSocket: WebSocket? = null
    private var micJob: Job? = null
    @Volatile
    private var audioRecord: AudioRecord? = null
    @Volatile
    private var liveAudioTrack: AudioTrack? = null
    private val liveAudioLock = Any()

    companion object {
        private const val TTS_SAMPLE_RATE = 24000
        private const val LIVE_INPUT_SAMPLE_RATE = 16000
        private const val LIVE_OUTPUT_SAMPLE_RATE = 24000
        private const val LIVE_CHUNK_BYTES = 3200 // 100ms @ 16kHz 16-bit mono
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

    private fun playPcmBlocking(pcm: ByteArray, sampleRate: Int) {
        val minBuf = AudioTrack.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(4096)

        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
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
        runCatching {
            track.play()
            var offset = 0
            while (offset < pcm.size && ttsJob?.isActive == true) {
                val toWrite = minOf(4096, pcm.size - offset)
                val written = track.write(pcm, offset, toWrite)
                if (written <= 0) break
                offset += written
            }
            if (ttsJob?.isActive == true) {
                track.stop()
            }
        }
        runCatching { track.release() }
        if (ttsAudioTrack === track) {
            ttsAudioTrack = null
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
        metabolicContext: String
    ) {
        stopSpeaking()
        stopLiveSession()

        val cleanKey = apiKey.trim()
        if (cleanKey.isBlank()) {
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
            _liveState.value = LiveSessionState(
                error = if (isPortuguese()) "Permissão de microfone necessária." else "Microphone permission required."
            )
            return
        }

        val normalizedModel = model.trim()
            .removePrefix("models/")
            .ifBlank { "gemini-2.5-flash-native-audio-preview-12-2025" }
        val normalizedVoice = voice.trim().ifBlank { "Kore" }

        val wsUrl = "wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent?key=$cleanKey"
        val request = Request.Builder().url(wsUrl).build()

        _liveState.value = LiveSessionState(isConnected = false, isListening = false)

        val systemInstructionText = buildString {
            appendLine("You are Leni, an accessible, empathetic metabolic & diabetes voice copilot.")
            appendLine("Respond concisely in the same language the user speaks (Portuguese or English). Avoid markdown formatting in voice responses.")
            if (metabolicContext.isNotBlank()) {
                appendLine()
                appendLine("Current metabolic context:")
                appendLine(metabolicContext)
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

        webSocket = client.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                webSocket.send(setupJson)
                _liveState.update { it.copy(isConnected = true, isListening = true, error = null) }
                startMicrophoneLoop(webSocket)
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                handleLiveMessage(text)
            }

            override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                handleLiveMessage(bytes.utf8())
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                val msg = t.message ?: response?.message ?: "WebSocket error"
                _liveState.update {
                    it.copy(
                        isConnected = false,
                        isListening = false,
                        isModelSpeaking = false,
                        error = msg
                    )
                }
                stopMicrophoneAndTrack()
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                _liveState.update {
                    it.copy(
                        isConnected = false,
                        isListening = false,
                        isModelSpeaking = false
                    )
                }
                stopMicrophoneAndTrack()
            }
        })
    }

    fun toggleMute() {
        _liveState.update { it.copy(isMuted = !it.isMuted) }
    }

    fun stopLiveSession() {
        runCatching { webSocket?.close(1000, "Session ended") }
        webSocket = null
        stopMicrophoneAndTrack()
        _liveState.value = LiveSessionState()
    }

    @SuppressLint("MissingPermission")
    private fun startMicrophoneLoop(ws: WebSocket) {
        micJob?.cancel()
        micJob = serviceScope.launch {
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
                _liveState.update {
                    it.copy(
                        isListening = false,
                        error = if (isPortuguese()) "Falha ao abrir microfone." else "Failed to open microphone."
                    )
                }
                return@launch
            }

            if (recorder.state != AudioRecord.STATE_INITIALIZED) {
                runCatching { recorder.release() }
                _liveState.update {
                    it.copy(
                        isListening = false,
                        error = if (isPortuguese()) "Microfone não inicializado." else "Microphone not initialized."
                    )
                }
                return@launch
            }

            audioRecord = recorder
            val buffer = ByteArray(LIVE_CHUNK_BYTES)
            runCatching {
                recorder.startRecording()
                while (isActive && _liveState.value.isConnected) {
                    val read = recorder.read(buffer, 0, buffer.size)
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
                        ws.send(chunkMsg)
                    }
                }
            }
        }
    }

    private fun handleLiveMessage(raw: String) {
        runCatching {
            val root = json.parseToJsonElement(raw).jsonObject
            root["error"]?.jsonObject?.let { errObj ->
                val errMsg = errObj["message"]?.jsonPrimitive?.contentOrNull ?: "Live API error"
                _liveState.update { it.copy(error = errMsg) }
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
                    val prefix = if (isPortuguese()) "Você: " else "You: "
                    _liveState.update { it.copy(lastTranscript = "$prefix$text") }
                }

            serverContent["outputTranscription"]?.jsonObject
                ?.get("text")?.jsonPrimitive?.contentOrNull
                ?.takeIf { it.isNotBlank() }
                ?.let { text ->
                    _liveState.update { it.copy(lastTranscript = "Leni: $text") }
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
                _liveState.update { it.copy(isModelSpeaking = false) }
            }
        }
    }

    private fun ensureLiveAudioTrack(): AudioTrack {
        synchronized(liveAudioLock) {
            liveAudioTrack?.let { existing ->
                if (existing.state == AudioTrack.STATE_INITIALIZED) {
                    if (existing.playState != AudioTrack.PLAYSTATE_PLAYING) {
                        runCatching { existing.play() }
                    }
                    return existing
                }
            }

            val minBuf = AudioTrack.getMinBufferSize(
                LIVE_OUTPUT_SAMPLE_RATE,
                AudioFormat.CHANNEL_OUT_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            ).coerceAtLeast(8192)

            val track = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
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

            track.play()
            liveAudioTrack = track
            return track
        }
    }

    private fun writeLiveOutputPcm(pcm: ByteArray) {
        val track = ensureLiveAudioTrack()
        var offset = 0
        while (offset < pcm.size) {
            val written = track.write(pcm, offset, pcm.size - offset)
            if (written <= 0) break
            offset += written
        }
    }

    private fun flushLiveAudioTrack() {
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
        micJob?.cancel()
        micJob = null

        runCatching {
            audioRecord?.let {
                if (it.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                    it.stop()
                }
                it.release()
            }
        }
        audioRecord = null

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
