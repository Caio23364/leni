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

@Serializable
private data class OffResponseDto(
    val status: Int = 0,
    val product: OffProductDto? = null
)

@Serializable
private data class OffProductDto(
    @SerialName("product_name") val productName: String? = null,
    @SerialName("brands") val brands: String? = null,
    @SerialName("serving_size") val servingSize: String? = null,
    val nutriments: OffNutrimentsDto? = null
)

@Serializable
private data class OffNutrimentsDto(
    @SerialName("carbohydrates_100g") val carbs100g: Double? = null,
    @SerialName("carbohydrates_serving") val carbsServing: Double? = null,
    @SerialName("sugars_100g") val sugars100g: Double? = null,
    @SerialName("fiber_100g") val fiber100g: Double? = null,
    @SerialName("proteins_100g") val proteins100g: Double? = null,
    @SerialName("energy-kcal_100g") val kcal100g: Double? = null
)

data class FoodProductInfo(
    val barcode: String,
    val name: String,
    val brand: String,
    val servingSize: String?,
    val carbsPer100g: Double,
    val carbsPerServing: Double?,
    val sugarsPer100g: Double,
    val fiberPer100g: Double,
    val proteinsPer100g: Double
) {
    val netCarbsPer100g: Double get() = (carbsPer100g - fiberPer100g).coerceAtLeast(0.0)
}

@Singleton
class OpenFoodFactsClient @Inject constructor(
    private val client: OkHttpClient,
    private val json: Json
) {
    suspend fun fetchProduct(barcode: String): Result<FoodProductInfo> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanCode = barcode.trim()
            val req = Request.Builder()
                .url("https://br.openfoodfacts.org/api/v2/product/$cleanCode.json")
                .addHeader("User-Agent", "MetabolicIntelligence-Android/1.0")
                .get()
                .build()

            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    throw IllegalStateException("Erro HTTP ${resp.code} ao consultar Open Food Facts ($cleanCode).")
                }
                val raw = resp.body?.string().orEmpty()
                val dto = json.decodeFromString<OffResponseDto>(raw)
                val product = dto.product
                if (dto.status != 1 || product == null) {
                    throw IllegalStateException("Produto ($cleanCode) não encontrado na Open Food Facts.")
                }
                val n = product.nutriments
                FoodProductInfo(
                    barcode = cleanCode,
                    name = product.productName?.ifBlank { "Produto $cleanCode" } ?: "Produto $cleanCode",
                    brand = product.brands.orEmpty(),
                    servingSize = product.servingSize,
                    carbsPer100g = n?.carbs100g ?: 0.0,
                    carbsPerServing = n?.carbsServing,
                    sugarsPer100g = n?.sugars100g ?: 0.0,
                    fiberPer100g = n?.fiber100g ?: 0.0,
                    proteinsPer100g = n?.proteins100g ?: 0.0
                )
            }
        }
    }
}
