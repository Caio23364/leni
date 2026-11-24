package com.libre.metabolic.data.remote

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.round

@Serializable
private data class OffResponseDto(
    val status: Int = 0,
    val product: OffProductDto? = null
)

@Serializable
private data class OffProductDto(
    @SerialName("product_name") val productName: String? = null,
    @SerialName("product_name_pt") val productNamePt: String? = null,
    @SerialName("generic_name") val genericName: String? = null,
    @SerialName("brands") val brands: String? = null,
    @SerialName("quantity") val quantity: String? = null,
    @SerialName("serving_size") val servingSize: String? = null,
    @SerialName("nutriscore_grade") val nutriscoreGrade: String? = null,
    val nutriments: OffNutrimentsDto? = null
)

@Serializable
private data class OffNutrimentsDto(
    @SerialName("carbohydrates_100g") val carbs100g: Double? = null,
    @SerialName("carbohydrates") val carbsFallback: Double? = null,
    @SerialName("carbohydrates_serving") val carbsServing: Double? = null,
    @SerialName("sugars_100g") val sugars100g: Double? = null,
    @SerialName("fiber_100g") val fiber100g: Double? = null,
    @SerialName("proteins_100g") val proteins100g: Double? = null,
    @SerialName("fat_100g") val fat100g: Double? = null,
    @SerialName("energy-kcal_100g") val kcal100g: Double? = null
)

data class FoodProductInfo(
    val barcode: String,
    val name: String,
    val brand: String,
    val quantity: String? = null,
    val servingSize: String?,
    val nutriscoreGrade: String? = null,
    val kcalPer100g: Double = 0.0,
    val carbsPer100g: Double,
    val carbsPerServing: Double?,
    val sugarsPer100g: Double,
    val fiberPer100g: Double,
    val proteinsPer100g: Double,
    val fatPer100g: Double = 0.0
) {
    val netCarbsPer100g: Double
        get() = round(((carbsPer100g - fiberPer100g).coerceAtLeast(0.0)) * 10.0) / 10.0
}

@Singleton
class OpenFoodFactsClient @Inject constructor(
    private val client: OkHttpClient,
    private val json: Json
) {
    private val endpoints = listOf(
        "https://world.openfoodfacts.org/api/v2/product",
        "https://br.openfoodfacts.org/api/v2/product"
    )

    suspend fun fetchProduct(barcode: String): Result<FoodProductInfo> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanCode = barcode.trim().filter { it.isDigit() || it.isLetter() }
            if (cleanCode.length < 4) {
                throw IllegalArgumentException("Código de barras inválido ($barcode). Verifique os dígitos.")
            }

            var lastError: Throwable? = null
            for (baseUrl in endpoints) {
                val attempt = runCatching { queryEndpoint(baseUrl, cleanCode) }
                if (attempt.isSuccess) {
                    return@runCatching attempt.getOrThrow()
                }
                lastError = attempt.exceptionOrNull()
            }

            throw lastError
                ?: IllegalStateException("Produto ($cleanCode) não encontrado na base Open Food Facts.")
        }
    }

    private fun queryEndpoint(baseUrl: String, cleanCode: String): FoodProductInfo {
        val req = Request.Builder()
            .url("$baseUrl/$cleanCode.json")
            .addHeader("User-Agent", "LeniMetabolicIntelligence-Android/1.0 (https://github.com/Caio23364/libre)")
            .get()
            .build()

        client.newCall(req).execute().use { resp ->
            if (resp.code == 404) {
                throw IllegalStateException("Produto ($cleanCode) ainda não cadastrado na Open Food Facts.")
            }
            if (!resp.isSuccessful) {
                throw IllegalStateException("Erro HTTP ${resp.code} ao consultar Open Food Facts ($cleanCode).")
            }
            val raw = resp.body?.string().orEmpty()
            val dto = json.decodeFromString<OffResponseDto>(raw)
            val product = dto.product
            if (dto.status != 1 || product == null) {
                throw IllegalStateException("Produto ($cleanCode) ainda não cadastrado na Open Food Facts.")
            }
            val n = product.nutriments
            val resolvedName = listOfNotNull(
                product.productNamePt?.trim()?.takeIf { it.isNotBlank() },
                product.productName?.trim()?.takeIf { it.isNotBlank() },
                product.genericName?.trim()?.takeIf { it.isNotBlank() }
            ).firstOrNull() ?: "Produto $cleanCode"

            return FoodProductInfo(
                barcode = cleanCode,
                name = resolvedName,
                brand = product.brands?.trim().orEmpty(),
                quantity = product.quantity?.trim()?.takeIf { it.isNotBlank() },
                servingSize = product.servingSize?.trim()?.takeIf { it.isNotBlank() },
                nutriscoreGrade = product.nutriscoreGrade?.trim()?.uppercase()?.takeIf { it in setOf("A", "B", "C", "D", "E") },
                kcalPer100g = round1(n?.kcal100g ?: 0.0),
                carbsPer100g = round1(n?.carbs100g ?: n?.carbsFallback ?: 0.0),
                carbsPerServing = n?.carbsServing?.let(::round1),
                sugarsPer100g = round1(n?.sugars100g ?: 0.0),
                fiberPer100g = round1(n?.fiber100g ?: 0.0),
                proteinsPer100g = round1(n?.proteins100g ?: 0.0),
                fatPer100g = round1(n?.fat100g ?: 0.0)
            )
        }
    }

    private fun round1(v: Double): Double = round(v * 10.0) / 10.0
}
