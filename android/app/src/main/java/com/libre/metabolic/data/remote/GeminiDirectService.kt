package com.libre.metabolic.data.remote

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import com.libre.metabolic.data.local.AiProviderPreset
import com.libre.metabolic.data.local.LearnedMemoryEntry
import com.libre.metabolic.data.local.PreferencesManager
import com.libre.metabolic.domain.model.ChatMessage
import com.libre.metabolic.domain.model.ChatReply
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.max
import kotlin.math.roundToInt

// OpenAI /v1/chat/completions DTOs
@Serializable
data class OpenAiFunctionDef(
    val name: String,
    val description: String,
    val parameters: JsonObject
)

@Serializable
data class OpenAiTool(
    val type: String,
    val function: OpenAiFunctionDef
)

@Serializable
data class OpenAiToolCallFunction(
    val name: String,
    val arguments: String = "{}"
)

@Serializable
data class OpenAiToolCall(
    val id: String,
    val type: String,
    val function: OpenAiToolCallFunction
)

@Serializable
data class OpenAiMessage(
    val role: String,
    val content: JsonElement? = null,
    val tool_calls: List<OpenAiToolCall>? = null,
    val tool_call_id: String? = null,
    val name: String? = null
)

@Serializable
data class OpenAiResponseFormat(
    val type: String
)

@Serializable
data class OpenAiChatRequest(
    val model: String,
    val messages: List<OpenAiMessage>,
    val tools: List<OpenAiTool>? = null,
    val response_format: OpenAiResponseFormat? = null
)

@Serializable
data class OpenAiChoice(
    val message: OpenAiMessage? = null
)

@Serializable
data class OpenAiError(
    val message: String? = null
)

@Serializable
data class OpenAiChatResponse(
    val choices: List<OpenAiChoice>? = null,
    val error: OpenAiError? = null
)

// Native Gemini inline PDF extraction fallback DTOs (used only when Gemini endpoint handles raw PDF bytes)
@Serializable
data class GeminiPdfInlineData(
    val mimeType: String,
    val data: String
)

@Serializable
data class GeminiPdfPart(
    val text: String? = null,
    val inlineData: GeminiPdfInlineData? = null
)

@Serializable
data class GeminiPdfContent(
    val role: String = "user",
    val parts: List<GeminiPdfPart>
)

@Serializable
data class GeminiPdfGenerationConfig(
    val responseMimeType: String? = null
)

@Serializable
data class GeminiPdfRequest(
    val contents: List<GeminiPdfContent>,
    val generationConfig: GeminiPdfGenerationConfig? = null
)

@Serializable
data class GeminiPdfCandidate(
    val content: GeminiPdfContent? = null
)

@Serializable
data class GeminiPdfResponse(
    val candidates: List<GeminiPdfCandidate>? = null,
    val error: OpenAiError? = null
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

data class ToolExecutionResult(
    val output: JsonObject,
    val label: String? = null
)

@Serializable
private data class ExtractedMemoryItem(
    val fact: String = "",
    val category: String = "geral"
)

@Serializable
private data class ExtractedMemoriesPayload(
    val memories: List<ExtractedMemoryItem> = emptyList()
)

@Singleton
class GeminiDirectService @Inject constructor(
    private val client: OkHttpClient,
    private val json: Json,
    private val preferencesManager: PreferencesManager
) {
    companion object {
        private const val MAX_IMAGE_DIMENSION = 1024
        private const val JPEG_QUALITY = 75
        private const val MAX_TOOL_ROUNDS = 4

        fun resolveChatCompletionsUrl(baseUrl: String): String {
            val clean = baseUrl.trim().trimEnd('/').ifBlank { AiProviderPreset.OPENROUTER.defaultBaseUrl }
            return if (clean.endsWith("/chat/completions", ignoreCase = true)) {
                clean
            } else {
                "$clean/chat/completions"
            }
        }

        fun normalizeModelForEndpoint(model: String, baseUrl: String): String {
            val trimmed = model.trim().removePrefix("models/")
            val cleanBase = baseUrl.trim().lowercase()
            return if (cleanBase.contains("generativelanguage.googleapis.com")) {
                trimmed.removePrefix("google/").ifBlank { AiProviderPreset.GEMINI.defaultModel }
            } else {
                trimmed.ifBlank { AiProviderPreset.OPENROUTER.defaultModel }
            }
        }

        internal fun buildToolDefinitions(): List<OpenAiTool> {
            fun tool(name: String, description: String, parameters: JsonObject) = OpenAiTool(
                type = "function",
                function = OpenAiFunctionDef(name = name, description = description, parameters = parameters)
            )

            return listOf(
            tool(
                name = "record_meal",
                description = "Logs a meal with carbohydrates (in grams) and food description in the user's diary.",
                parameters = buildJsonObject {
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
                        add(JsonPrimitive("carbs_grams"))
                        add(JsonPrimitive("description"))
                    }
                }
            ),
            tool(
                name = "record_insulin",
                description = "Logs an insulin dose in units in the user's diary.",
                parameters = buildJsonObject {
                    put("type", "object")
                    putJsonObject("properties") {
                        putJsonObject("units") {
                            put("type", "number")
                            put("description", "Insulin dose in units (U).")
                        }
                        putJsonObject("type") {
                            put("type", "string")
                            put("description", "Insulin type: 'Rápida' (rapid/bolus), 'Basal', or 'Pré-mistura'.")
                            putJsonArray("enum") {
                                add(JsonPrimitive("Rápida"))
                                add(JsonPrimitive("Basal"))
                                add(JsonPrimitive("Pré-mistura"))
                            }
                        }
                    }
                    putJsonArray("required") {
                        add(JsonPrimitive("units"))
                        add(JsonPrimitive("type"))
                    }
                }
            ),
            tool(
                name = "calibrate_glucose",
                description = "Logs a manual fingerstick/capillary blood glucose calibration reading in mg/dL.",
                parameters = buildJsonObject {
                    put("type", "object")
                    putJsonObject("properties") {
                        putJsonObject("value_mg_dl") {
                            put("type", "number")
                            put("description", "Capillary glucose value in mg/dL.")
                        }
                    }
                    putJsonArray("required") {
                        add(JsonPrimitive("value_mg_dl"))
                    }
                }
            ),
            tool(
                name = "record_context_event",
                description = "Logs a metabolic context note such as exercise, stress, illness, or symptom.",
                parameters = buildJsonObject {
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
                        add(JsonPrimitive("event_type"))
                        add(JsonPrimitive("description"))
                    }
                }
            ),
            tool(
                name = "search_taco",
                description = "Searches the local Brazilian TACO nutrition database for food carbohydrate, fiber, and calorie values.",
                parameters = buildJsonObject {
                    put("type", "object")
                    putJsonObject("properties") {
                        putJsonObject("query") {
                            put("type", "string")
                            put("description", "Food name or keywords in Portuguese (e.g., 'arroz integral', 'feijão', 'banana').")
                        }
                    }
                    putJsonArray("required") {
                        add(JsonPrimitive("query"))
                    }
                }
            ),
            tool(
                name = "get_metabolic_summary",
                description = "Retrieves the user's latest glucose, active insulin (IOB), 24h & 14d TIR/CV/GMI metrics, target range, active insulins, monthly consumption, and physiological context.",
                parameters = buildJsonObject {
                    put("type", "object")
                    putJsonObject("properties") {}
                }
            ),
            tool(
                name = "get_insulin_consumption",
                description = "Retrieves detailed insulin stock and consumption metrics: active rapid/basal insulin names, container size, remaining units in current pen/vial, days left, days since opened (28-day expiry check), daily average units, and monthly containers needed.",
                parameters = buildJsonObject {
                    put("type", "object")
                    putJsonObject("properties") {}
                }
            ),
            tool(
                name = "list_insulin_catalog",
                description = "Lists available insulins from the built-in 18-insulin clinical catalog (Basal, Rapid, Premixed) with IDs, brands, active ingredients, and durations.",
                parameters = buildJsonObject {
                    put("type", "object")
                    putJsonObject("properties") {
                        putJsonObject("query") {
                            put("type", "string")
                            put("description", "Optional search filter by brand, ingredient, or category (e.g., 'lantus', 'tresiba', 'novorapid', 'basal', 'rapida').")
                        }
                    }
                }
            ),
            tool(
                name = "update_user_profile",
                description = "Updates the user's physical profile and target glucose range. Only provided fields are updated; omitted fields keep their current values.",
                parameters = buildJsonObject {
                    put("type", "object")
                    putJsonObject("properties") {
                        putJsonObject("age") {
                            put("type", "integer")
                            put("description", "User age in years.")
                        }
                        putJsonObject("weight_kg") {
                            put("type", "number")
                            put("description", "User weight in kilograms (kg).")
                        }
                        putJsonObject("height_cm") {
                            put("type", "number")
                            put("description", "User height in centimeters (cm).")
                        }
                        putJsonObject("target_min") {
                            put("type", "number")
                            put("description", "Target minimum glucose in mg/dL (e.g. 70).")
                        }
                        putJsonObject("target_max") {
                            put("type", "number")
                            put("description", "Target maximum glucose in mg/dL (e.g. 180).")
                        }
                    }
                }
            ),
            tool(
                name = "configure_insulin_regimen",
                description = "Configures the user's rapid/bolus or basal insulin from the catalog (by brand/name or ID), sets daily scheduled basal units, container units, or marks a pen/vial as opened today.",
                parameters = buildJsonObject {
                    put("type", "object")
                    putJsonObject("properties") {
                        putJsonObject("rapid_query") {
                            put("type", "string")
                            put("description", "Brand, ingredient, or catalog ID for rapid/bolus or premixed insulin (e.g., 'NovoRapid', 'Fiasp', 'Humalog', 'Apidra', 'Ryzodeg').")
                        }
                        putJsonObject("basal_query") {
                            put("type", "string")
                            put("description", "Brand, ingredient, or catalog ID for basal insulin (e.g., 'Lantus', 'Tresiba', 'Toujeo', 'NPH', 'Levemir').")
                        }
                        putJsonObject("basal_daily_units") {
                            put("type", "number")
                            put("description", "Fixed daily basal dose in units (U).")
                        }
                        putJsonObject("rapid_units_per_container") {
                            put("type", "number")
                            put("description", "Units per rapid pen/vial (e.g., 300 or 1000).")
                        }
                        putJsonObject("basal_units_per_container") {
                            put("type", "number")
                            put("description", "Units per basal pen/vial (e.g., 300 or 1000).")
                        }
                        putJsonObject("mark_rapid_opened_now") {
                            put("type", "boolean")
                            put("description", "Set true if the user just opened a new rapid insulin pen/vial today.")
                        }
                        putJsonObject("mark_basal_opened_now") {
                            put("type", "boolean")
                            put("description", "Set true if the user just opened a new basal insulin pen/vial today.")
                        }
                    }
                }
            ),
            tool(
                name = "update_alerts_and_calculator",
                description = "Updates glucose alert thresholds (hypo/hyper) and bolus calculator defaults (ICR, FSI, target glucose). Only provided fields are updated.",
                parameters = buildJsonObject {
                    put("type", "object")
                    putJsonObject("properties") {
                        putJsonObject("alerts_enabled") {
                            put("type", "boolean")
                            put("description", "Enable or disable hypo/hyper notifications.")
                        }
                        putJsonObject("hypo_threshold") {
                            put("type", "number")
                            put("description", "Hypoglycemia alert threshold in mg/dL (40-120).")
                        }
                        putJsonObject("hyper_threshold") {
                            put("type", "number")
                            put("description", "Hyperglycemia alert threshold in mg/dL (140-400).")
                        }
                        putJsonObject("default_icr") {
                            put("type", "number")
                            put("description", "Default Insulin-to-Carb Ratio (grams of carbs per 1U).")
                        }
                        putJsonObject("default_fsi") {
                            put("type", "number")
                            put("description", "Default Insulin Sensitivity / Correction Factor (mg/dL drop per 1U).")
                        }
                        putJsonObject("default_target_glucose") {
                            put("type", "number")
                            put("description", "Default calculator target glucose in mg/dL (70-180).")
                        }
                    }
                }
            ),
            tool(
                name = "get_metabolic_history",
                description = "Retrieves the user's chronological history (meals, insulin doses, glucose readings summary, and context events/notes) for the last N hours (default 24h, up to 720h / 30 days).",
                parameters = buildJsonObject {
                    put("type", "object")
                    putJsonObject("properties") {
                        putJsonObject("hours") {
                            put("type", "integer")
                            put("description", "Lookback window in hours (default 24, max 720).")
                        }
                        putJsonObject("category") {
                            put("type", "string")
                            put("description", "Filter: 'all', 'meals', 'insulins', 'glucose', or 'events'.")
                            putJsonArray("enum") {
                                add(JsonPrimitive("all"))
                                add(JsonPrimitive("meals"))
                                add(JsonPrimitive("insulins"))
                                add(JsonPrimitive("glucose"))
                                add(JsonPrimitive("events"))
                            }
                        }
                    }
                }
            ),
            tool(
                name = "get_last_scanned_product",
                description = "Retrieves the latest food product scanned with the barcode scanner or selected in the Tools nutrition search (name, brand, barcode, carbs, sugars, fiber, protein, fat, serving size, Nutri-Score).",
                parameters = buildJsonObject {
                    put("type", "object")
                    putJsonObject("properties") {}
                }
            ),
            tool(
                name = "lookup_food_product",
                description = "Searches Open Food Facts by barcode (EAN/UPC) or product name/brand to inspect nutritional info (carbs, sugars, fiber, protein, fat, serving size, Nutri-Score).",
                parameters = buildJsonObject {
                    put("type", "object")
                    putJsonObject("properties") {
                        putJsonObject("barcode") {
                            put("type", "string")
                            put("description", "Optional EAN/UPC barcode digits.")
                        }
                        putJsonObject("query") {
                            put("type", "string")
                            put("description", "Optional product name or brand to search.")
                        }
                    }
                }
            ),
            tool(
                name = "save_ai_memory",
                description = "Saves a persistent personal fact, preference, or pattern learned about the user (e.g., favorite meals, workout schedule, basal timing, insulin sensitivity notes) so Leni remembers it in future chats and Live voice sessions.",
                parameters = buildJsonObject {
                    put("type", "object")
                    putJsonObject("properties") {
                        putJsonObject("fact") {
                            put("type", "string")
                            put("description", "Concise, self-contained fact learned about the user.")
                        }
                    }
                    putJsonArray("required") {
                        add(JsonPrimitive("fact"))
                    }
                }
            ),
            tool(
                name = "create_insight",
                description = "Creates a persistent metabolic insight card on the user's Home screen after analyzing their glucose, meals, insulin, or physiological patterns. The user can later confirm, deny, veto, or cancel this insight.",
                parameters = buildJsonObject {
                    put("type", "object")
                    putJsonObject("properties") {
                        putJsonObject("title") {
                            put("type", "string")
                            put("description", "Short 2-5 word headline for the insight (e.g., 'Pico pós-almoço', 'Tendência noturna').")
                        }
                        putJsonObject("text") {
                            put("type", "string")
                            put("description", "Clear, concise insight message (1-3 sentences) in the user's language, without prescribing medical doses.")
                        }
                        putJsonObject("type") {
                            put("type", "string")
                            put("description", "Insight category: 'info', 'warning', or 'question'.")
                            putJsonArray("enum") {
                                add(JsonPrimitive("info"))
                                add(JsonPrimitive("warning"))
                                add(JsonPrimitive("question"))
                            }
                        }
                        putJsonObject("topic_key") {
                            put("type", "string")
                            put("description", "Short snake_case topic identifier (e.g., 'post_lunch_spike', 'nocturnal_drop') used to avoid duplicates and honor user vetoes.")
                        }
                        putJsonObject("options") {
                            put("type", "array")
                            putJsonObject("items") {
                                put("type", "string")
                            }
                            put("description", "Optional 1-3 short action chip labels (e.g., ['👍 Entendi', '📝 Anotar detalhe']). Defaults to ['👍 Ok'].")
                        }
                    }
                    putJsonArray("required") {
                        add(JsonPrimitive("text"))
                    }
                }
            )
        )
        }
    }

    fun getLiveFunctionDeclarations(): JsonArray = buildJsonArray {
        buildTools().forEach { tool ->
            add(buildJsonObject {
                put("name", tool.function.name)
                put("description", tool.function.description)
                put("parameters", tool.function.parameters)
            })
        }
    }

    private fun buildTools(): List<OpenAiTool> = buildToolDefinitions()

    private fun buildCompactTools(): List<OpenAiTool> {
        fun tool(name: String, description: String, parameters: JsonObject) = OpenAiTool(
            type = "function",
            function = OpenAiFunctionDef(name = name, description = description, parameters = parameters)
        )

        return listOf(
            tool(
                name = "get_metabolic_history",
                description = "Get recent meals, insulin, glucose and events.",
                parameters = buildJsonObject {
                    put("type", "object")
                    putJsonObject("properties") {
                        putJsonObject("hours") { put("type", "integer") }
                        putJsonObject("category") { put("type", "string") }
                    }
                }
            ),
            tool(
                name = "get_metabolic_summary",
                description = "Get 14d TIR/CV/GMI, IOB and insulins.",
                parameters = buildJsonObject { put("type", "object"); putJsonObject("properties") {} }
            ),
            tool(
                name = "get_insulin_consumption",
                description = "Get remaining pen units and days left.",
                parameters = buildJsonObject { put("type", "object"); putJsonObject("properties") {} }
            ),
            tool(
                name = "get_last_scanned_product",
                description = "Get last scanned barcode food product.",
                parameters = buildJsonObject { put("type", "object"); putJsonObject("properties") {} }
            ),
            tool(
                name = "record_meal",
                description = "Log meal carbs and description.",
                parameters = buildJsonObject {
                    put("type", "object")
                    putJsonObject("properties") {
                        putJsonObject("carbs_grams") { put("type", "number") }
                        putJsonObject("description") { put("type", "string") }
                    }
                    putJsonArray("required") { add(JsonPrimitive("carbs_grams")); add(JsonPrimitive("description")) }
                }
            ),
            tool(
                name = "record_insulin",
                description = "Log insulin dose in units.",
                parameters = buildJsonObject {
                    put("type", "object")
                    putJsonObject("properties") {
                        putJsonObject("units") { put("type", "number") }
                        putJsonObject("type") { put("type", "string") }
                    }
                    putJsonArray("required") { add(JsonPrimitive("units")); add(JsonPrimitive("type")) }
                }
            ),
            tool(
                name = "search_taco",
                description = "Search Brazilian TACO food table.",
                parameters = buildJsonObject {
                    put("type", "object")
                    putJsonObject("properties") { putJsonObject("query") { put("type", "string") } }
                    putJsonArray("required") { add(JsonPrimitive("query")) }
                }
            ),
            tool(
                name = "update_user_profile",
                description = "Update age, weight_kg, height_cm, targets.",
                parameters = buildJsonObject {
                    put("type", "object")
                    putJsonObject("properties") {
                        putJsonObject("age") { put("type", "integer") }
                        putJsonObject("weight_kg") { put("type", "number") }
                        putJsonObject("height_cm") { put("type", "number") }
                        putJsonObject("target_min") { put("type", "number") }
                        putJsonObject("target_max") { put("type", "number") }
                    }
                }
            ),
            tool(
                name = "create_insight",
                description = "Publish an insight card to Home screen after analysis.",
                parameters = buildJsonObject {
                    put("type", "object")
                    putJsonObject("properties") {
                        putJsonObject("title") { put("type", "string") }
                        putJsonObject("text") { put("type", "string") }
                        putJsonObject("type") { put("type", "string") }
                        putJsonObject("topic_key") { put("type", "string") }
                    }
                    putJsonArray("required") { add(JsonPrimitive("text")) }
                }
            )
        )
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

    private suspend fun executeOpenAiRequest(
        httpClient: OkHttpClient = client,
        baseUrl: String,
        apiKey: String,
        requestBody: OpenAiChatRequest
    ): OpenAiChatResponse {
        val url = resolveChatCompletionsUrl(baseUrl)
        val body = json.encodeToString(requestBody).toRequestBody("application/json".toMediaType())
        val isPollinations = baseUrl.contains("text.pollinations.ai", ignoreCase = true)
        val bearerToken = apiKey.trim().ifBlank { if (isPollinations) "dummy" else "" }
        val reqBuilder = Request.Builder()
            .url(url)
            .addHeader("Content-Type", "application/json")
        if (bearerToken.isNotBlank()) {
            reqBuilder.addHeader("Authorization", "Bearer $bearerToken")
        }

        if (baseUrl.contains("openrouter.ai", ignoreCase = true)) {
            reqBuilder.addHeader("HTTP-Referer", "https://github.com/Caio23364/libre")
            reqBuilder.addHeader("X-Title", "Leni Metabolic Intelligence")
        }

        val backoffMs = longArrayOf(1500L, 3000L)
        var lastError: IllegalStateException? = null
        for (attempt in 0..backoffMs.size) {
            httpClient.newCall(reqBuilder.post(body).build()).execute().use { response ->
                val raw = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    if ((response.code == 503 || response.code == 429) && attempt < backoffMs.size) {
                        delay(backoffMs[attempt])
                        return@use
                    }
                    val apiError = runCatching {
                        json.decodeFromString<OpenAiChatResponse>(raw).error?.message
                    }.getOrNull()
                    throw IllegalStateException(
                        apiError ?: "Erro HTTP ${response.code} na API IA (/v1): ${raw.take(200).ifBlank { response.message }}"
                    )
                }
                val parsed = runCatching {
                    json.decodeFromString<OpenAiChatResponse>(raw)
                }.getOrElse {
                    throw IllegalStateException("Resposta inválida (não-JSON) da API IA.")
                }
                if (parsed.error != null) {
                    throw IllegalStateException(parsed.error.message ?: "Erro na API IA")
                }
                return parsed
            }
            lastError = IllegalStateException("Erro HTTP 503/429 temporário na API IA (/v1). Tente novamente.")
        }
        throw lastError ?: IllegalStateException("Falha na requisição à API IA.")
    }

    private fun extractMessageText(message: OpenAiMessage?): String {
        val el = message?.content ?: return ""
        return when (el) {
            is JsonPrimitive -> el.content
            is JsonArray -> el.mapNotNull { item ->
                when (item) {
                    is JsonPrimitive -> item.contentOrNull
                    is JsonObject -> item["text"]?.jsonPrimitive?.contentOrNull
                    else -> null
                }
            }.joinToString("")
            else -> ""
        }.trim()
    }

    suspend fun generateReplyWithTools(
        apiKey: String,
        model: String = AiProviderPreset.OPENROUTER.defaultModel,
        baseUrl: String = AiProviderPreset.OPENROUTER.defaultBaseUrl,
        systemPrompt: String,
        history: List<ChatMessage>,
        attachment: File? = null,
        enableTools: Boolean = true,
        toolExecutor: suspend (name: String, args: JsonObject?) -> ToolExecutionResult = { _, _ ->
            ToolExecutionResult(buildJsonObject { put("status", "ignored") })
        }
    ): Result<ChatReply> = runCatching {
        val isKeylessPollinations = baseUrl.contains("text.pollinations.ai", ignoreCase = true)
        if (apiKey.isBlank() && !isKeylessPollinations) {
            return@runCatching ChatReply(
                text = "⚠️ Configure sua chave de API na aba IA & Sistema (OpenRouter, Gemini /v1, Pollinations ou Custom) para conversar com o Copiloto."
            )
        }
        if (attachment != null && attachment.exists() && isKeylessPollinations) {
            throw IllegalStateException("Provedor atual (Pollinations sem chave) não suporta análise de imagens.")
        }

        val resolvedModel = normalizeModelForEndpoint(model, baseUrl)
        val isCompactMode = isKeylessPollinations && apiKey.isBlank()
        var tools = when {
            !enableTools -> null
            isCompactMode -> buildCompactTools()
            else -> buildTools()
        }

        val rawFiltered = history
            .filter { it.id != "welcome" }
            .takeLast(if (isCompactMode) 4 else 8)
            .map { msg ->
                if (isCompactMode && msg.content.length > 700) {
                    msg.copy(content = "${msg.content.take(697)}...")
                } else {
                    msg
                }
            }

        val rawSystemPrompt = if (!systemPrompt.contains("Memória aprendida", ignoreCase = true)) {
            val learnedBlock = runCatching { preferencesManager.formatMemoriesForPrompt() }.getOrDefault("")
            if (learnedBlock.isNotBlank()) {
                if (systemPrompt.isBlank()) learnedBlock else "$systemPrompt\n\n$learnedBlock"
            } else {
                systemPrompt
            }
        } else {
            systemPrompt
        }

        val effectiveSystemPrompt = if (isCompactMode && rawSystemPrompt.length > 2200) {
            val stateIdx = rawSystemPrompt.indexOf("Estado atual (24h):")
            if (stateIdx > 0) {
                val statePart = rawSystemPrompt.substring(stateIdx).take(1400)
                "Você é Leni, copiloto metabólico. Seja conciso e use as tools disponíveis.\n\n$statePart"
            } else {
                rawSystemPrompt.take(2200)
            }
        } else {
            rawSystemPrompt
        }

        val messages = mutableListOf<OpenAiMessage>()
        messages += OpenAiMessage(role = "system", content = JsonPrimitive(effectiveSystemPrompt))

        rawFiltered.forEachIndexed { index, msg ->
            val isLast = index == rawFiltered.lastIndex
            val role = if (msg.role == "model" || msg.role == "assistant") "assistant" else "user"
            val contentElement: JsonElement = if (isLast && role == "user" && attachment != null && attachment.exists() && !isKeylessPollinations) {
                val b64 = encodeCompressedImage(attachment)
                buildJsonArray {
                    add(buildJsonObject {
                        put("type", "text")
                        put("text", msg.content.ifBlank { "Analise esta foto de refeição." })
                    })
                    add(buildJsonObject {
                        put("type", "image_url")
                        putJsonObject("image_url") {
                            put("url", "data:image/jpeg;base64,$b64")
                        }
                    })
                }
            } else {
                JsonPrimitive(msg.content)
            }
            messages += OpenAiMessage(role = role, content = contentElement)
        }

        if (rawFiltered.isEmpty()) {
            messages += OpenAiMessage(role = "user", content = JsonPrimitive("Olá"))
        }

        if (isCompactMode && tools != null) {
            val estimated = json.encodeToString(
                OpenAiChatRequest(model = resolvedModel, messages = messages, tools = tools)
            ).length
            if (estimated > 14_800) {
                tools = null
            }
        }

        val executedLabels = mutableListOf<String>()

        repeat(MAX_TOOL_ROUNDS) {
            val response = executeOpenAiRequest(
                baseUrl = baseUrl,
                apiKey = apiKey,
                requestBody = OpenAiChatRequest(
                    model = resolvedModel,
                    messages = messages,
                    tools = tools
                )
            )
            val assistantMsg = response.choices?.firstOrNull()?.message
                ?: return@runCatching ChatReply("Sem resposta do assistente.", executedLabels.distinct())

            val toolCalls = assistantMsg.tool_calls.orEmpty()
            if (!enableTools || toolCalls.isEmpty()) {
                val text = extractMessageText(assistantMsg)
                return@runCatching ChatReply(
                    text = text.ifBlank { "Sem resposta do assistente." },
                    executedTools = executedLabels.distinct()
                )
            }

            messages += OpenAiMessage(
                role = "assistant",
                content = assistantMsg.content,
                tool_calls = toolCalls
            )

            for (tc in toolCalls) {
                val parsedArgs = runCatching {
                    if (tc.function.arguments.isBlank()) null
                    else json.parseToJsonElement(tc.function.arguments).jsonObject
                }.getOrNull()

                val result = toolExecutor(tc.function.name, parsedArgs)
                result.label?.let { executedLabels += it }

                messages += OpenAiMessage(
                    role = "tool",
                    tool_call_id = tc.id,
                    name = tc.function.name,
                    content = JsonPrimitive(result.output.toString())
                )
            }
        }

        val finalResp = executeOpenAiRequest(
            baseUrl = baseUrl,
            apiKey = apiKey,
            requestBody = OpenAiChatRequest(
                model = resolvedModel,
                messages = messages,
                tools = null
            )
        )
        val finalText = extractMessageText(finalResp.choices?.firstOrNull()?.message)
        ChatReply(
            text = finalText.ifBlank { "Ações concluídas." },
            executedTools = executedLabels.distinct()
        )
    }

    suspend fun extractAndSaveLearnedMemories(
        messages: List<ChatMessage>,
        apiKey: String? = null,
        model: String? = null,
        baseUrl: String? = null
    ): List<LearnedMemoryEntry> = withContext(Dispatchers.IO) {
        runCatching {
            val resolvedKey = apiKey?.trim()?.takeIf { it.isNotBlank() }
                ?: preferencesManager.getGeminiApiKey().trim()
            if (resolvedKey.isBlank()) return@runCatching emptyList()

            val relevant = messages
                .filter { it.id != "welcome" && it.content.isNotBlank() }
                .takeLast(20)
            if (relevant.size < 2 || relevant.none { it.role.equals("user", ignoreCase = true) }) {
                return@runCatching emptyList()
            }

            val resolvedBaseUrl = baseUrl?.trim()?.takeIf { it.isNotBlank() }
                ?: preferencesManager.getAiBaseUrl()
            val resolvedModel = normalizeModelForEndpoint(
                model = model?.trim()?.takeIf { it.isNotBlank() }
                    ?: preferencesManager.getGeminiModel(),
                baseUrl = resolvedBaseUrl
            )

            val existingMemoriesBlock = runCatching {
                preferencesManager.formatMemoriesForPrompt()
            }.getOrDefault("")

            val conversationTranscript = relevant.joinToString("\n") { msg ->
                val speaker = if (msg.role.equals("user", ignoreCase = true)) "Usuário" else "Leni"
                "$speaker: ${msg.content.trim().take(600)}"
            }

            val extractionSystemPrompt = """
                Você extrai fatos persistentes e úteis para memória contínua de um aplicativo de saúde metabólica e diabetes (Leni).
                Analise o diálogo e extraia ATÉ 5 fatos NOVOS, concretos e duradouros sobre o usuário (padrões glicêmicos/metabólicos, horários de insulina/rotina, hábitos alimentares ou de treino, preferências pessoais).
                NÃO inclua leituras pontuais passageiras de um único momento (ex: "agora está em 120"), saudações, nem repita fatos que já constam na memória existente.
                Responda APENAS com um objeto JSON válido neste formato exato:
                {"memories":[{"fact":"texto curto e autossuficiente","category":"padrao_metabolico|habito|preferencia|geral"}]}
                Se não houver nada novo e duradouro a aprender, retorne {"memories":[]}.
            """.trimIndent()

            val extractionUserPrompt = buildString {
                if (existingMemoriesBlock.isNotBlank()) {
                    appendLine("Memória já salva (não duplicar):")
                    appendLine(existingMemoriesBlock)
                    appendLine()
                }
                appendLine("Conversa recente:")
                appendLine(conversationTranscript)
            }

            val extractionMessages = listOf(
                OpenAiMessage(role = "system", content = JsonPrimitive(extractionSystemPrompt)),
                OpenAiMessage(role = "user", content = JsonPrimitive(extractionUserPrompt))
            )

            val response = runCatching {
                executeOpenAiRequest(
                    baseUrl = resolvedBaseUrl,
                    apiKey = resolvedKey,
                    requestBody = OpenAiChatRequest(
                        model = resolvedModel,
                        messages = extractionMessages,
                        response_format = OpenAiResponseFormat(type = "json_object")
                    )
                )
            }.getOrElse {
                executeOpenAiRequest(
                    baseUrl = resolvedBaseUrl,
                    apiKey = resolvedKey,
                    requestBody = OpenAiChatRequest(
                        model = resolvedModel,
                        messages = extractionMessages
                    )
                )
            }

            val rawText = stripMarkdownJsonFences(
                extractMessageText(response.choices?.firstOrNull()?.message)
            )
            if (rawText.isBlank()) return@runCatching emptyList()

            val payload = json.decodeFromString<ExtractedMemoriesPayload>(rawText)
            val nowMs = System.currentTimeMillis()
            val extracted = payload.memories
                .asSequence()
                .mapNotNull { item ->
                    val cleanFact = item.fact.trim()
                    if (cleanFact.isBlank()) {
                        null
                    } else {
                        LearnedMemoryEntry(
                            fact = cleanFact,
                            category = PreferencesManager.normalizeMemoryCategory(item.category),
                            updatedAtMs = nowMs
                        )
                    }
                }
                .take(5)
                .toList()

            if (extracted.isNotEmpty()) {
                preferencesManager.mergeLearnedMemories(extracted)
            }
            extracted
        }.getOrDefault(emptyList())
    }

    suspend fun extractLibreViewPdfReport(
        apiKey: String,
        model: String = AiProviderPreset.OPENROUTER.defaultModel,
        baseUrl: String = AiProviderPreset.OPENROUTER.defaultBaseUrl,
        pdfBytes: ByteArray,
        isPortuguese: Boolean
    ): LibreViewPdfExtractedReport {
        if (apiKey.isBlank()) {
            throw IllegalStateException(
                if (isPortuguese) {
                    "Configure sua chave de API na aba IA & Sistema para extrair relatórios PDF do LibreView (arquivos .csv funcionam 100% offline)."
                } else {
                    "Configure an API key in AI & System to extract LibreView PDF reports (.csv files work 100% offline)."
                }
            )
        }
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
            .readTimeout(90, TimeUnit.SECONDS)
            .writeTimeout(60, TimeUnit.SECONDS)
            .build()

        // If user selected Google Gemini endpoint, native generateContent accepts inline PDF directly
        if (baseUrl.contains("generativelanguage.googleapis.com", ignoreCase = true)) {
            val geminiModel = normalizeModelForEndpoint(model, baseUrl)
            val url = "https://generativelanguage.googleapis.com/v1beta/models/$geminiModel:generateContent"
            val requestBody = GeminiPdfRequest(
                contents = listOf(
                    GeminiPdfContent(
                        role = "user",
                        parts = listOf(
                            GeminiPdfPart(inlineData = GeminiPdfInlineData(mimeType = "application/pdf", data = pdfBase64)),
                            GeminiPdfPart(text = prompt)
                        )
                    )
                ),
                generationConfig = GeminiPdfGenerationConfig(responseMimeType = "application/json")
            )
            val body = json.encodeToString(requestBody).toRequestBody("application/json".toMediaType())
            val request = Request.Builder()
                .url(url)
                .addHeader("x-goog-api-key", apiKey.trim())
                .post(body)
                .build()

            longTimeoutClient.newCall(request).execute().use { response ->
                val raw = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    val apiError = runCatching {
                        json.decodeFromString<GeminiPdfResponse>(raw).error?.message
                    }.getOrNull()
                    throw IllegalStateException(
                        apiError ?: "HTTP ${response.code} Gemini API: ${raw.take(200).ifBlank { response.message }}"
                    )
                }
                val parsedResp = json.decodeFromString<GeminiPdfResponse>(raw)
                if (parsedResp.error != null) {
                    throw IllegalStateException(parsedResp.error.message ?: "Gemini API error")
                }
                val jsonText = parsedResp.candidates?.firstOrNull()?.content?.parts
                    ?.mapNotNull { it.text }
                    ?.joinToString("")
                    ?.let(::stripMarkdownJsonFences)
                    ?: throw IllegalStateException("Empty Gemini response for LibreView PDF.")
                return json.decodeFromString(jsonText)
            }
        }

        // OpenRouter / OpenAI-compatible file attachment flow (/v1/chat/completions)
        val openAiModel = normalizeModelForEndpoint(model, baseUrl)
        val contentArray = buildJsonArray {
            add(buildJsonObject {
                put("type", "text")
                put("text", prompt)
            })
            add(buildJsonObject {
                put("type", "file")
                putJsonObject("file") {
                    put("filename", "libreview_report.pdf")
                    put("file_data", "data:application/pdf;base64,$pdfBase64")
                }
            })
        }

        val resp = executeOpenAiRequest(
            httpClient = longTimeoutClient,
            baseUrl = baseUrl,
            apiKey = apiKey,
            requestBody = OpenAiChatRequest(
                model = openAiModel,
                messages = listOf(OpenAiMessage(role = "user", content = contentArray)),
                response_format = OpenAiResponseFormat(type = "json_object")
            )
        )
        val jsonText = stripMarkdownJsonFences(extractMessageText(resp.choices?.firstOrNull()?.message))
        if (jsonText.isBlank()) {
            throw IllegalStateException("Empty AI response for LibreView PDF.")
        }
        return json.decodeFromString(jsonText)
    }

    private fun stripMarkdownJsonFences(raw: String): String {
        return raw.trim()
            .removePrefix("```json")
            .removePrefix("```")
            .removeSuffix("```")
            .trim()
    }
}
