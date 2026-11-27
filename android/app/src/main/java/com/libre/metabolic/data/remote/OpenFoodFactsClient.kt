package com.libre.metabolic.data.remote

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder
import java.text.Normalizer
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.min
import kotlin.math.round

@Serializable
private data class OffResponseDto(
    val status: Int = 0,
    val product: OffProductDto? = null
)

@Serializable
private data class OffSearchResponseDto(
    val count: Int = 0,
    val products: List<OffProductDto> = emptyList()
)

@Serializable
private data class OffProductDto(
    @SerialName("code") val code: String? = null,
    @SerialName("product_name") val productName: String? = null,
    @SerialName("product_name_pt") val productNamePt: String? = null,
    @SerialName("generic_name") val genericName: String? = null,
    @SerialName("brands") val brands: String? = null,
    @SerialName("quantity") val quantity: String? = null,
    @SerialName("serving_size") val servingSize: String? = null,
    @SerialName("nutriscore_grade") val nutriscoreGrade: String? = null,
    @SerialName("image_front_small_url") val imageFrontSmallUrl: String? = null,
    @SerialName("image_front_url") val imageFrontUrl: String? = null,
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

@Serializable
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
    val fatPer100g: Double = 0.0,
    val imageUrl: String? = null
) {
    val netCarbsPer100g: Double
        get() = round(((carbsPer100g - fiberPer100g).coerceAtLeast(0.0)) * 10.0) / 10.0
}

data class FoodSearchResult(
    val query: String,
    val products: List<FoodProductInfo>,
    val didYouMean: List<String>
)

/**
 * Lightweight on-device Portuguese/English food spell-corrector and "Did you mean" generator.
 */
object FoodQueryCorrector {

    private val commonOverrides = mapOf(
        "arros" to "arroz",
        "aroz" to "arroz",
        "fejao" to "feijão",
        "feijao" to "feijão",
        "macarao" to "macarrão",
        "macarrao" to "macarrão",
        "pao" to "pão",
        "paes" to "pães",
        "iorgute" to "iogurte",
        "iogurt" to "iogurte",
        "yogurte" to "iogurte",
        "yogurt" to "iogurte",
        "acucar" to "açúcar",
        "assucar" to "açúcar",
        "asucar" to "açúcar",
        "chocolati" to "chocolate",
        "chocolat" to "chocolate",
        "xocolate" to "chocolate",
        "biscoitu" to "biscoito",
        "biscoto" to "biscoito",
        "bolaxa" to "bolacha",
        "requejao" to "requeijão",
        "requeijao" to "requeijão",
        "maca" to "maçã",
        "masã" to "maçã",
        "guarana" to "guaraná",
        "tapioka" to "tapioca",
        "yakut" to "yakult",
        "yacult" to "yakult",
        "hamburguer" to "hambúrguer",
        "hanburguer" to "hambúrguer",
        "amendoin" to "amendoim",
        "pasoca" to "paçoca",
        "pacoca" to "paçoca",
        "manteja" to "manteiga",
        "mantega" to "manteiga",
        "quejo" to "queijo",
        "keijo" to "queijo",
        "leiti" to "leite",
        "cuscus" to "cuscuz",
        "cuzcuz" to "cuscuz",
        "granuola" to "granola",
        "avea" to "aveia",
        "whei" to "whey",
        "uey" to "whey",
        "nescal" to "nescau",
        "nuttela" to "nutella",
        "nutela" to "nutella",
        "doritus" to "doritos",
        "musarela" to "mussarela",
        "mussarela" to "muçarela",
        "lactia" to "lacta",
        "nestle" to "nestlé",
        "mamao" to "mamão",
        "melansia" to "melancia",
        "morangu" to "morango",
        "abacati" to "abacate",
        "cafe" to "café",
        "cha" to "chá",
        "geleia" to "geleia",
        "gelea" to "geleia",
        "salsixa" to "salsicha",
        "linguica" to "linguiça",
        "presuntu" to "presunto",
        "refri" to "refrigerante",
        "refrigeranti" to "refrigerante",
        "batata" to "batata",
        "mandioka" to "mandioca",
        "aipim" to "aipim",
        "farofa" to "farofa",
        "fuba" to "fubá",
        "polenta" to "polenta",
        "integrau" to "integral"
    )

    private val vocabulary = listOf(
        "arroz", "feijão", "macarrão", "pão", "francês", "forma", "integral", "leite",
        "desnatado", "condensado", "iogurte", "natural", "grego", "queijo", "requeijão",
        "muçarela", "prato", "minas", "biscoito", "bolacha", "água", "sal", "chocolate",
        "amargo", "achocolatado", "nescau", "toddy", "refrigerante", "coca-cola", "guaraná",
        "suco", "laranja", "uva", "maçã", "banana", "mamão", "melancia", "morango",
        "abacate", "batata", "doce", "mandioca", "tapioca", "cuscuz", "aveia", "granola",
        "cereal", "barra", "proteína", "whey", "sorvete", "pizza", "hambúrguer", "frango",
        "carne", "peixe", "atum", "ovo", "manteiga", "margarina", "azeite", "açúcar",
        "adoçante", "café", "chá", "mel", "geleia", "amendoim", "pasta", "paçoca",
        "brigadeiro", "bolo", "torta", "salgadinho", "pipoca", "nutella", "yakult",
        "danone", "lacta", "nestlé", "bauducco", "sadia", "perdigão", "zero", "diet",
        "light", "lactose", "glúten", "milho", "fubá", "farinha", "trigo", "panetone",
        "torrada", "croissant", "açaí", "creme", "ricota", "cottage", "presunto", "peito"
    )

    private val DIACRITICS_REGEX = Regex("\\p{InCombiningDiacriticalMarks}+")
    private val WHITESPACE_REGEX = Regex("\\s+")

    private fun stripAccents(input: String): String {
        val norm = Normalizer.normalize(input, Normalizer.Form.NFD)
        return norm.replace(DIACRITICS_REGEX, "").lowercase(Locale.ROOT)
    }

    private val normalizedVocabulary: List<Pair<String, String>> = vocabulary.map { it to stripAccents(it) }

    private fun levenshtein(a: String, b: String): Int {
        if (a == b) return 0
        if (a.isEmpty()) return b.length
        if (b.isEmpty()) return a.length
        val dp = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            var prev = dp[0]
            dp[0] = i
            for (j in 1..b.length) {
                val temp = dp[j]
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                dp[j] = min(min(dp[j] + 1, dp[j - 1] + 1), prev + cost)
                prev = temp
            }
        }
        return dp[b.length]
    }

    fun suggestCorrections(rawQuery: String, maxSuggestions: Int = 3): List<String> {
        val clean = rawQuery.trim()
        if (clean.length < 2) return emptyList()

        val tokens = clean.split(WHITESPACE_REGEX).filter { it.isNotBlank() }
        if (tokens.isEmpty()) return emptyList()

        val perTokenCandidates = tokens.map { token ->
            val lower = token.lowercase(Locale.ROOT)
            val ascii = stripAccents(lower)

            val candidates = linkedSetOf<String>()
            commonOverrides[lower]?.let { candidates += it }
            commonOverrides[ascii]?.let { candidates += it }

            val maxDist = if (ascii.length <= 4) 1 else 2
            val fuzzy = normalizedVocabulary
                .map { (vocab, normVocab) -> vocab to levenshtein(ascii, normVocab) }
                .filter { (vocab, dist) -> dist in 0..maxDist && vocab.lowercase(Locale.ROOT) != lower }
                .sortedWith(compareBy<Pair<String, Int>> { it.second }.thenBy { it.first.length })
                .take(3)
                .map { it.first }
            candidates.addAll(fuzzy)

            if (candidates.isEmpty()) listOf(token) else candidates.toList()
        }

        val suggestions = linkedSetOf<String>()
        // Primary full correction combining top candidate for each token
        val primary = perTokenCandidates.joinToString(" ") { it.first() }
        if (!primary.equals(clean, ignoreCase = true)) {
            suggestions += primary
        }

        // Secondary combinations for multi-candidate tokens
        for (idx in perTokenCandidates.indices) {
            val tokenOpts = perTokenCandidates[idx]
            for (alt in tokenOpts.drop(1)) {
                val built = perTokenCandidates.mapIndexed { j, opts ->
                    if (j == idx) alt else opts.first()
                }.joinToString(" ")
                if (!built.equals(clean, ignoreCase = true)) {
                    suggestions += built
                }
                if (suggestions.size >= maxSuggestions) break
            }
            if (suggestions.size >= maxSuggestions) break
        }

        return suggestions.take(maxSuggestions)
    }
}

@Singleton
class OpenFoodFactsClient @Inject constructor(
    private val client: OkHttpClient,
    private val json: Json
) {
    private val productEndpoints = listOf(
        "https://world.openfoodfacts.org/api/v2/product",
        "https://br.openfoodfacts.org/api/v2/product"
    )

    private val searchEndpoints = listOf(
        "https://br.openfoodfacts.org/cgi/search.pl",
        "https://world.openfoodfacts.org/cgi/search.pl"
    )

    suspend fun fetchProduct(barcode: String): Result<FoodProductInfo> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanCode = barcode.trim().filter { it.isDigit() || it.isLetter() }
            if (cleanCode.length < 4) {
                throw IllegalArgumentException("Código de barras inválido ($barcode). Verifique os dígitos.")
            }

            var lastError: Throwable? = null
            for (baseUrl in productEndpoints) {
                val attempt = runCatching { queryBarcodeEndpoint(baseUrl, cleanCode) }
                if (attempt.isSuccess) {
                    return@runCatching attempt.getOrThrow()
                }
                lastError = attempt.exceptionOrNull()
            }

            throw lastError
                ?: IllegalStateException("Produto ($cleanCode) não encontrado na base Open Food Facts.")
        }
    }

    suspend fun searchProductsByName(query: String): Result<FoodSearchResult> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanQuery = query.trim()
            if (cleanQuery.length < 2) {
                throw IllegalArgumentException("Digite pelo menos 2 letras para buscar um alimento ou produto.")
            }

            val suggestions = FoodQueryCorrector.suggestCorrections(cleanQuery)
            var foundProducts: List<FoodProductInfo> = emptyList()
            var lastError: Throwable? = null

            for (baseUrl in searchEndpoints) {
                val attempt = runCatching { querySearchEndpoint(baseUrl, cleanQuery) }
                if (attempt.isSuccess) {
                    val list = attempt.getOrThrow()
                    if (list.isNotEmpty()) {
                        foundProducts = list
                        break
                    }
                } else {
                    lastError = attempt.exceptionOrNull()
                }
            }

            if (foundProducts.isEmpty() && lastError != null) {
                throw lastError
            }

            FoodSearchResult(
                query = cleanQuery,
                products = foundProducts,
                didYouMean = suggestions
            )
        }
    }

    private fun queryBarcodeEndpoint(baseUrl: String, cleanCode: String): FoodProductInfo {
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
            return mapDtoToProduct(product, cleanCode)
        }
    }

    private fun querySearchEndpoint(baseUrl: String, cleanQuery: String): List<FoodProductInfo> {
        val encoded = URLEncoder.encode(cleanQuery, "UTF-8")
        val fields = "code,product_name,product_name_pt,generic_name,brands,quantity,serving_size,nutriscore_grade,image_front_small_url,image_front_url,nutriments"
        val url = "$baseUrl?search_terms=$encoded&search_simple=1&action=process&json=1&page=1&page_size=12&fields=$fields"
        val req = Request.Builder()
            .url(url)
            .addHeader("User-Agent", "LeniMetabolicIntelligence-Android/1.0 (https://github.com/Caio23364/libre)")
            .get()
            .build()

        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) {
                throw IllegalStateException("Erro HTTP ${resp.code} ao pesquisar \"$cleanQuery\".")
            }
            val raw = resp.body?.string().orEmpty()
            val dto = json.decodeFromString<OffSearchResponseDto>(raw)
            return dto.products.mapNotNull { item ->
                val hasName = !item.productNamePt.isNullOrBlank() ||
                    !item.productName.isNullOrBlank() ||
                    !item.genericName.isNullOrBlank()
                if (!hasName) return@mapNotNull null
                mapDtoToProduct(item, item.code.orEmpty().ifBlank { cleanQuery })
            }.distinctBy { "${it.name.lowercase(Locale.ROOT)}|${it.brand.lowercase(Locale.ROOT)}" }
        }
    }

    private fun mapDtoToProduct(product: OffProductDto, fallbackCode: String): FoodProductInfo {
        val n = product.nutriments
        val resolvedName = listOfNotNull(
            product.productNamePt?.trim()?.takeIf { it.isNotBlank() },
            product.productName?.trim()?.takeIf { it.isNotBlank() },
            product.genericName?.trim()?.takeIf { it.isNotBlank() }
        ).firstOrNull() ?: "Produto $fallbackCode"

        return FoodProductInfo(
            barcode = product.code?.takeIf { it.isNotBlank() } ?: fallbackCode,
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
            fatPer100g = round1(n?.fat100g ?: 0.0),
            imageUrl = product.imageFrontSmallUrl?.trim()?.takeIf { it.startsWith("https://") }
                ?: product.imageFrontUrl?.trim()?.takeIf { it.startsWith("https://") }
        )
    }

    private fun round1(v: Double): Double = round(v * 10.0) / 10.0
}
