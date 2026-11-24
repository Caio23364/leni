package com.libre.metabolic.data.remote

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.ByteArrayOutputStream
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.max
import kotlin.math.roundToInt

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
    companion object {
        private const val MAX_IMAGE_DIMENSION = 1024
        private const val JPEG_QUALITY = 75
    }

    private fun encodeCompressedImage(file: File): String {
        val boundsOptions = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, boundsOptions)

        var sampleSize = 1
        val origWidth = boundsOptions.outWidth
        val origHeight = boundsOptions.outHeight
        if (origWidth > MAX_IMAGE_DIMENSION || origHeight > MAX_IMAGE_DIMENSION) {
            val halfWidth = origWidth / 2
            val halfHeight = origHeight / 2
            while ((halfWidth / sampleSize) >= MAX_IMAGE_DIMENSION ||
                (halfHeight / sampleSize) >= MAX_IMAGE_DIMENSION
            ) {
                sampleSize *= 2
            }
        }

        val decodeOptions = BitmapFactory.Options().apply { inSampleSize = sampleSize }
        var decoded: Bitmap? = null
        var scaled: Bitmap? = null
        try {
            decoded = BitmapFactory.decodeFile(file.absolutePath, decodeOptions)
                ?: throw IllegalStateException("Não foi possível decodificar a imagem anexada.")

            val maxSide = max(decoded.width, decoded.height)
            val bitmapToCompress = if (maxSide > MAX_IMAGE_DIMENSION) {
                val scale = MAX_IMAGE_DIMENSION.toFloat() / maxSide.toFloat()
                val targetW = (decoded.width * scale).roundToInt().coerceAtLeast(1)
                val targetH = (decoded.height * scale).roundToInt().coerceAtLeast(1)
                scaled = Bitmap.createScaledBitmap(decoded, targetW, targetH, true)
                scaled
            } else {
                decoded
            }

            val out = ByteArrayOutputStream()
            bitmapToCompress.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out)
            return Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
        } finally {
            if (scaled != null && scaled !== decoded) {
                scaled.recycle()
            }
            decoded?.recycle()
        }
    }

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
            val b64 = encodeCompressedImage(attachment)
            parts += GeminiPart(inlineData = GeminiInlineData("image/jpeg", b64))
        }
        parts += GeminiPart(text = userPrompt)

        val requestBody = GeminiRequest(
            systemInstruction = GeminiContent(role = "system", parts = listOf(GeminiPart(text = systemPrompt))),
            contents = listOf(GeminiContent(role = "user", parts = parts))
        )

        val cleanModel = model.trim().ifBlank { "gemini-2.5-flash" }.removePrefix("models/")
        val url = "https://generativelanguage.googleapis.com/v1beta/models/$cleanModel:generateContent"
        val body = json.encodeToString(requestBody).toRequestBody("application/json".toMediaType())
        val request = Request.Builder()
            .url(url)
            .addHeader("x-goog-api-key", apiKey)
            .post(body)
            .build()

        client.newCall(request).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                val apiError = runCatching {
                    json.decodeFromString<GeminiResponse>(raw).error?.message
                }.getOrNull()
                throw IllegalStateException(
                    apiError ?: "Erro HTTP ${response.code} na API Gemini: ${raw.take(200).ifBlank { response.message }}"
                )
            }
            val parsed = runCatching {
                json.decodeFromString<GeminiResponse>(raw)
            }.getOrElse {
                throw IllegalStateException("Resposta inválida (não-JSON) da API Gemini.")
            }
            if (parsed.error != null) {
                throw IllegalStateException(parsed.error.message ?: "Erro na API Gemini")
            }
            parsed.candidates?.firstOrNull()?.content?.parts?.firstOrNull()?.text
                ?: "Sem resposta do assistente."
        }
    }
}
