package com.libre.metabolic.data.remote

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import com.libre.metabolic.domain.model.ChatMessage
import com.libre.metabolic.domain.model.ChatReply
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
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
data class GeminiFunctionCall(
    val name: String,
    val args: JsonObject? = null,
    val id: String? = null
)

@Serializable
data class GeminiFunctionResponse(
    val name: String,
    val response: JsonObject,
    val id: String? = null
)

@Serializable
data class GeminiPart(
    val text: String? = null,
    val inlineData: GeminiInlineData? = null,
    val functionCall: GeminiFunctionCall? = null,
    val functionResponse: GeminiFunctionResponse? = null,
    val thoughtSignature: String? = null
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
data class GeminiFunctionDeclaration(
    val name: String,
    val description: String,
    val parametersJsonSchema: JsonObject? = null
)

@Serializable
data class GeminiTool(
    val functionDeclarations: List<GeminiFunctionDeclaration>
)

@Serializable
data class GeminiGenerationConfig(
    val responseMimeType: String? = null
)

@Serializable
data class GeminiRequest(
    val systemInstruction: GeminiContent? = null,
    val contents: List<GeminiContent>,
    val tools: List<GeminiTool>? = null,
    val generationConfig: GeminiGenerationConfig? = null
)

@Serializable
data class LibreViewPdfObservation(
    val date: String? = null,
    val time: String? = null,
    val carbsGrams: Double? = null,
    val rapidInsulin: Double? = null,
    val longInsulin: Double? = null,
    val note: String? = null
)

@Serializable
data class LibreViewPdfExtractedReport(
    val patientName: String? = null,
    val reportPeriod: String? = null,
    val targetMin: Double? = null,
    val targetMax: Double? = null,
    val meanGlucoseMgDl: Double? = null,
    val gmiPercent: Double? = null,
    val cvPercent: Double? = null,
    val tirPercent: Double? = null,
    val tarPercent: Double? = null,
    val tbrPercent: Double? = null,
    val sensorActivePercent: Double? = null,
    val avgCarbsGramsPerDay: Double? = null,
    val avgTotalInsulinUnitsPerDay: Double? = null,
    val summary: String? = null,
    val observations: List<LibreViewPdfObservation> = emptyList()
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

data class ToolExecutionResult(
    val output: JsonObject,
    val label: String? = null
)

@Singleton
class GeminiDirectService @Inject constructor(
    private val client: OkHttpClient,
    private val json: Json
) {
    companion object {
        private const val MAX_IMAGE_DIMENSION = 1024
        private const val JPEG_QUALITY = 75
        private const val MAX_TOOL_ROUNDS = 4
    }

    private fun buildTools(): List<GeminiTool> {
        val declarations = listOf(
            GeminiFunctionDeclaration(
                name = "record_meal",
                description = "Logs a meal with carbohydrates (in grams) and food description in the user's diary.",
                parametersJsonSchema = buildJsonObject {
                    put("type", "object")
                    putJsonObject("properties") {
                        putJsonObject("carbs_grams") {
                            put("type", "number")
                            put("description", "Estimated or exact carbohydrates in grams.")
                        }
                        putJsonObject("description") {
                            put("type", "string")
                            put("description", "Short food description (e.g., 'Arroz branco e frango').")
                        }
                    }
                    putJsonArray("required") {
                        add(kotlinx.serialization.json.JsonPrimitive("carbs_grams"))
                        add(kotlinx.serialization.json.JsonPrimitive("description"))
                    }
                }
            ),
            GeminiFunctionDeclaration(
                name = "record_insulin",
                description = "Logs an insulin dose in units in the user's diary.",
                parametersJsonSchema = buildJsonObject {
                    put("type", "object")
                    putJsonObject("properties") {
                        putJsonObject("units") {
                            put("type", "number")
                            put("description", "Insulin dose in units (U).")
                        }
                        putJsonObject("type") {
                            put("type", "string")
                            put("description", "Insulin type: 'Rápida' (rapid/bolus) or 'Basal'.")
                            putJsonArray("enum") {
                                add(kotlinx.serialization.json.JsonPrimitive("Rápida"))
                                add(kotlinx.serialization.json.JsonPrimitive("Basal"))
                            }
                        }
                    }
                    putJsonArray("required") {
                        add(kotlinx.serialization.json.JsonPrimitive("units"))
                        add(kotlinx.serialization.json.JsonPrimitive("type"))
                    }
                }
            ),
            GeminiFunctionDeclaration(
                name = "calibrate_glucose",
                description = "Logs a manual fingerstick/capillary blood glucose calibration reading in mg/dL.",
                parametersJsonSchema = buildJsonObject {
                    put("type", "object")
                    putJsonObject("properties") {
                        putJsonObject("value_mg_dl") {
                            put("type", "number")
                            put("description", "Capillary glucose value in mg/dL.")
                        }
                    }
                    putJsonArray("required") {
                        add(kotlinx.serialization.json.JsonPrimitive("value_mg_dl"))
                    }
                }
            ),
            GeminiFunctionDeclaration(
                name = "record_context_event",
                description = "Logs a metabolic context note such as exercise, stress, illness, or symptom.",
                parametersJsonSchema = buildJsonObject {
                    put("type", "object")
                    putJsonObject("properties") {
                        putJsonObject("event_type") {
                            put("type", "string")
                            put("description", "Category label (e.g. 'Exercício', 'Estresse', 'Sintoma', 'Nota').")
                        }
                        putJsonObject("description") {
                            put("type", "string")
                            put("description", "Details about the event.")
                        }
                    }
                    putJsonArray("required") {
                        add(kotlinx.serialization.json.JsonPrimitive("event_type"))
                        add(kotlinx.serialization.json.JsonPrimitive("description"))
                    }
                }
            ),
            GeminiFunctionDeclaration(
                name = "search_taco",
                description = "Searches the local Brazilian TACO nutrition database for food carbohydrate, fiber, and calorie values.",
                parametersJsonSchema = buildJsonObject {
                    put("type", "object")
                    putJsonObject("properties") {
                        putJsonObject("query") {
                            put("type", "string")
                            put("description", "Food name or keywords in Portuguese (e.g., 'arroz integral', 'feijão', 'banana').")
                        }
                    }
                    putJsonArray("required") {
                        add(kotlinx.serialization.json.JsonPrimitive("query"))
                    }
                }
            ),
            GeminiFunctionDeclaration(
                name = "get_metabolic_summary",
                description = "Retrieves the user's latest glucose, active insulin (IOB), 24h & 14d TIR/CV/GMI metrics, target range, recent meals/insulins, and physiological context.",
                parametersJsonSchema = buildJsonObject {
                    put("type", "object")
                    putJsonObject("properties") {}
                }
            )
        )
        return listOf(GeminiTool(functionDeclarations = declarations))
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

    private fun executeRequest(
        url: String,
        apiKey: String,
        requestBody: GeminiRequest
    ): GeminiResponse {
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
            return parsed
        }
    }

    suspend fun generateReplyWithTools(
        apiKey: String,
        model: String = "gemini-2.5-flash",
        systemPrompt: String,
        history: List<ChatMessage>,
        attachment: File? = null,
        toolExecutor: suspend (name: String, args: JsonObject?) -> ToolExecutionResult
    ): Result<ChatReply> = runCatching {
        if (apiKey.isBlank()) {
            return@runCatching ChatReply(
                text = "⚠️ Configure sua GEMINI_API_KEY na aba Configs para conversar com o Copiloto."
            )
        }

        val cleanModel = model.trim().ifBlank { "gemini-2.5-flash" }.removePrefix("models/")
        val url = "https://generativelanguage.googleapis.com/v1beta/models/$cleanModel:generateContent"
        val tools = buildTools()

        val contents = history
            .filter { it.id != "welcome" }
            .takeLast(8)
            .mapIndexed { index, msg ->
                val isLast = index == (history.filter { it.id != "welcome" }.takeLast(8).lastIndex)
                val parts = mutableListOf<GeminiPart>()
                if (isLast && msg.role == "user" && attachment != null && attachment.exists()) {
                    val b64 = encodeCompressedImage(attachment)
                    parts += GeminiPart(inlineData = GeminiInlineData("image/jpeg", b64))
                }
                parts += GeminiPart(text = msg.content)
                GeminiContent(
                    role = if (msg.role == "model") "model" else "user",
                    parts = parts
                )
            }
            .toMutableList()

        if (contents.isEmpty()) {
            contents += GeminiContent(role = "user", parts = listOf(GeminiPart(text = "Olá")))
        }

        val executedLabels = mutableListOf<String>()
        val sysInstruction = GeminiContent(role = "system", parts = listOf(GeminiPart(text = systemPrompt)))

        repeat(MAX_TOOL_ROUNDS) {
            val response = executeRequest(
                url = url,
                apiKey = apiKey,
                requestBody = GeminiRequest(
                    systemInstruction = sysInstruction,
                    contents = contents,
                    tools = tools
                )
            )
            val modelContent = response.candidates?.firstOrNull()?.content
                ?: return@runCatching ChatReply("Sem resposta do assistente.", executedLabels.distinct())

            val functionCalls = modelContent.parts.mapNotNull { it.functionCall }
            if (functionCalls.isEmpty()) {
                val text = modelContent.parts.mapNotNull { it.text }.joinToString("\n").trim()
                return@runCatching ChatReply(
                    text = text.ifBlank { "Sem resposta do assistente." },
                    executedTools = executedLabels.distinct()
                )
            }

            contents += modelContent
            val responseParts = mutableListOf<GeminiPart>()
            for (fc in functionCalls) {
                val result = toolExecutor(fc.name, fc.args)
                result.label?.let { executedLabels += it }
                responseParts += GeminiPart(
                    functionResponse = GeminiFunctionResponse(
                        name = fc.name,
                        response = result.output,
                        id = fc.id
                    )
                )
            }
            contents += GeminiContent(role = "user", parts = responseParts)
        }

        val finalResp = executeRequest(
            url = url,
            apiKey = apiKey,
            requestBody = GeminiRequest(
                systemInstruction = sysInstruction,
                contents = contents,
                tools = tools
            )
        )
        val finalText = finalResp.candidates?.firstOrNull()?.content?.parts
            ?.mapNotNull { it.text }
            ?.joinToString("\n")
            ?.trim()
            .orEmpty()

        ChatReply(
            text = finalText.ifBlank { "Ações concluídas." },
            executedTools = executedLabels.distinct()
        )
    }

    suspend fun extractLibreViewPdfReport(
        apiKey: String,
        model: String = "gemini-2.5-flash",
        pdfBytes: ByteArray,
        isPortuguese: Boolean
    ): LibreViewPdfExtractedReport {
        if (apiKey.isBlank()) {
            throw IllegalStateException(
                if (isPortuguese) {
                    "Configure sua GEMINI_API_KEY na aba IA & Sistema para extrair relatórios PDF do LibreView (arquivos .csv funcionam 100% offline)."
                } else {
                    "Configure GEMINI_API_KEY in AI & System to extract LibreView PDF reports (.csv files work 100% offline)."
                }
            )
        }
        val cleanModel = model.trim().ifBlank { "gemini-2.5-flash" }.removePrefix("models/")
        val url = "https://generativelanguage.googleapis.com/v1beta/models/$cleanModel:generateContent"
        val pdfBase64 = Base64.encodeToString(pdfBytes, Base64.NO_WRAP)

        val prompt = buildString {
            appendLine("Analyze this LibreView diabetes/CGM PDF report and return ONLY a valid JSON object matching this exact schema:")
            appendLine("{")
            appendLine("  \"patientName\": string|null,")
            appendLine("  \"reportPeriod\": string|null,")
            appendLine("  \"targetMin\": number|null,")
            appendLine("  \"targetMax\": number|null,")
            appendLine("  \"meanGlucoseMgDl\": number|null,")
            appendLine("  \"gmiPercent\": number|null,")
            appendLine("  \"cvPercent\": number|null,")
            appendLine("  \"tirPercent\": number|null,")
            appendLine("  \"tarPercent\": number|null,")
            appendLine("  \"tbrPercent\": number|null,")
            appendLine("  \"sensorActivePercent\": number|null,")
            appendLine("  \"avgCarbsGramsPerDay\": number|null,")
            appendLine("  \"avgTotalInsulinUnitsPerDay\": number|null,")
            appendLine("  \"summary\": string|null,")
            appendLine("  \"observations\": [")
            appendLine("    {\"date\": \"YYYY-MM-DD\", \"time\": \"HH:MM\", \"carbsGrams\": number|null, \"rapidInsulin\": number|null, \"longInsulin\": number|null, \"note\": string|null}")
            appendLine("  ]")
            appendLine("}")
            appendLine("Extract targetMin/targetMax from Device Settings ('Intervalo-alvo' / 'Target Range'). Extract TIR/TAR/TBR/GMI/CV/meanGlucose from AGP/Monthly Summary. Extract daily logged notes/carbs/insulin entries from 'Registro Diário' / 'Daily Log' (up to 60 most recent distinct events).")
            appendLine(
                if (isPortuguese) {
                    "Write the \"summary\" field in concise Brazilian Portuguese summarizing period, TIR, GMI, CV, mean glucose, and key glycemic patterns."
                } else {
                    "Write the \"summary\" field in concise English summarizing period, TIR, GMI, CV, mean glucose, and key glycemic patterns."
                }
            )
        }

        val longTimeoutClient = client.newBuilder()
            .readTimeout(90, java.util.concurrent.TimeUnit.SECONDS)
            .writeTimeout(60, java.util.concurrent.TimeUnit.SECONDS)
            .build()

        val requestBody = GeminiRequest(
            contents = listOf(
                GeminiContent(
                    role = "user",
                    parts = listOf(
                        GeminiPart(inlineData = GeminiInlineData(mimeType = "application/pdf", data = pdfBase64)),
                        GeminiPart(text = prompt)
                    )
                )
            ),
            generationConfig = GeminiGenerationConfig(responseMimeType = "application/json")
        )

        val body = json.encodeToString(requestBody).toRequestBody("application/json".toMediaType())
        val request = Request.Builder()
            .url(url)
            .addHeader("x-goog-api-key", apiKey)
            .post(body)
            .build()

        longTimeoutClient.newCall(request).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                val apiError = runCatching {
                    json.decodeFromString<GeminiResponse>(raw).error?.message
                }.getOrNull()
                throw IllegalStateException(
                    apiError ?: "HTTP ${response.code} Gemini API: ${raw.take(200).ifBlank { response.message }}"
                )
            }
            val parsedResp = json.decodeFromString<GeminiResponse>(raw)
            if (parsedResp.error != null) {
                throw IllegalStateException(parsedResp.error.message ?: "Gemini API error")
            }
            val jsonText = parsedResp.candidates?.firstOrNull()?.content?.parts
                ?.mapNotNull { it.text }
                ?.joinToString("")
                ?.trim()
                ?.removePrefix("```json")
                ?.removePrefix("```")
                ?.removeSuffix("```")
                ?.trim()
                ?: throw IllegalStateException("Empty Gemini response for LibreView PDF.")

            return json.decodeFromString(jsonText)
        }
    }
}
