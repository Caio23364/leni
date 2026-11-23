package com.libre.metabolic.data.remote

import android.util.Base64
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

@Serializable
data class GeminiPart(
    val text: String? = null,
    val inlineData: GeminiInlineData? = null
)

@Serializable
data class GeminiInlineData(
    val mimeType: String,
    val data: String
)

@Serializable
data class GeminiContent(
    val role: String = "user",
    val parts: List<GeminiPart>
)

@Serializable
data class GeminiRequest(
    val systemInstruction: GeminiContent? = null,
    val contents: List<GeminiContent>
)

@Serializable
data class GeminiResponse(
    val candidates: List<GeminiCandidate>? = null,
    val error: GeminiError? = null
)

@Serializable
data class GeminiCandidate(
    val content: GeminiContent? = null
)

@Serializable
data class GeminiError(
    val message: String? = null
)

@Singleton
class GeminiDirectService @Inject constructor(
    private val client: OkHttpClient,
    private val json: Json
) {
    fun generateReply(
        apiKey: String,
        model: String = "gemini-2.5-flash",
        systemPrompt: String,
        userPrompt: String,
        attachment: File? = null
    ): Result<String> = runCatching {
        if (apiKey.isBlank()) {
            return@runCatching "⚠️ Configure sua GEMINI_API_KEY na aba Configs para conversar com o Copiloto."
        }

        val parts = mutableListOf<GeminiPart>()
        if (attachment != null && attachment.exists()) {
            val bytes = attachment.readBytes()
            val b64 = Base64.encodeToString(bytes, Base64.NO_WRAP)
            parts += GeminiPart(inlineData = GeminiInlineData("image/jpeg", b64))
        }
        parts += GeminiPart(text = userPrompt)

        val requestBody = GeminiRequest(
            systemInstruction = GeminiContent(role = "system", parts = listOf(GeminiPart(text = systemPrompt))),
            contents = listOf(GeminiContent(role = "user", parts = parts))
        )

        val cleanModel = model.trim().ifBlank { "gemini-2.5-flash" }.removePrefix("models/")
        val url = "https://generativelanguage.googleapis.com/v1beta/models/$cleanModel:generateContent?key=$apiKey"
        val body = json.encodeToString(requestBody).toRequestBody("application/json".toMediaType())
        val request = Request.Builder().url(url).post(body).build()

        client.newCall(request).execute().use { response ->
            val raw = response.body?.string() ?: ""
            val parsed = json.decodeFromString<GeminiResponse>(raw)
            if (parsed.error != null) {
                throw IllegalStateException(parsed.error.message ?: "Erro na API Gemini")
            }
            parsed.candidates?.firstOrNull()?.content?.parts?.firstOrNull()?.text
                ?: "Sem resposta do assistente."
        }
    }
}
