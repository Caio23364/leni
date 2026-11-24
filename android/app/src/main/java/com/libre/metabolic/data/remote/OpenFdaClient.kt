package com.libre.metabolic.data.remote

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder
import javax.inject.Inject
import javax.inject.Singleton

@Serializable
private data class OpenFdaResponseDto(
    val results: List<OpenFdaLabelDto> = emptyList()
)

@Serializable
private data class OpenFdaLabelDto(
    @SerialName("openfda") val openFda: OpenFdaMetaDto? = null,
    val warnings: List<String> = emptyList(),
    @SerialName("drug_interactions") val drugInteractions: List<String> = emptyList(),
    @SerialName("indications_and_usage") val indications: List<String> = emptyList()
)

@Serializable
private data class OpenFdaMetaDto(
    @SerialName("brand_name") val brandName: List<String> = emptyList(),
    @SerialName("generic_name") val genericName: List<String> = emptyList()
)

data class MedicationLabelInfo(
    val name: String,
    val summary: String,
    val glycemicNote: String
)

@Singleton
class OpenFdaClient @Inject constructor(
    private val client: OkHttpClient,
    private val json: Json
) {
    private val ptToEnActiveIngredient = mapOf(
        "metformina" to "metformin",
        "glifage" to "metformin",
        "prednisona" to "prednisone",
        "prednisolona" to "prednisolone",
        "dexametasona" to "dexamethasone",
        "hidrocortisona" to "hydrocortisone",
        "glibenclamida" to "glyburide",
        "gliclazida" to "gliclazide",
        "glimepirida" to "glimepiride",
        "empagliflozina" to "empagliflozin",
        "jardiance" to "empagliflozin",
        "dapagliflozina" to "dapagliflozin",
        "forxiga" to "dapagliflozin",
        "semaglutida" to "semaglutide",
        "ozempic" to "semaglutide",
        "liraglutida" to "liraglutide",
        "saxenda" to "liraglutide",
        "sitagliptina" to "sitagliptin",
        "vildagliptina" to "vildagliptin",
        "insulina" to "insulin",
        "glargina" to "insulin glargine",
        "lantus" to "insulin glargine",
        "asparte" to "insulin aspart",
        "novorapid" to "insulin aspart",
        "lispro" to "insulin lispro",
        "humalog" to "insulin lispro",
        "degludeca" to "insulin degludec",
        "tresiba" to "insulin degludec",
        "dipirona" to "metamizole",
        "paracetamol" to "acetaminophen",
        "ibuprofeno" to "ibuprofen",
        "losartana" to "losartan",
        "atorvastatina" to "atorvastatin",
        "sinvastatina" to "simvastatin",
        "rosuvastatina" to "rosuvastatin",
        "omeprazol" to "omeprazole",
        "pantoprazol" to "pantoprazole",
        "levotiroxina" to "levothyroxine",
        "hidroclorotiazida" to "hydrochlorothiazide",
        "amoxicilina" to "amoxicillin",
        "azitromicina" to "azithromycin"
    )

    suspend fun lookupMedication(query: String): Result<MedicationLabelInfo> = withContext(Dispatchers.IO) {
        runCatching {
            val clean = query.trim().lowercase()
            val mappedQuery = ptToEnActiveIngredient[clean] ?: query.trim()
            val encoded = URLEncoder.encode("\"$mappedQuery\"", "UTF-8")
            val url = "https://api.fda.gov/drug/label.json?search=openfda.generic_name:$encoded+openfda.brand_name:$encoded&limit=1"
            val req = Request.Builder().url(url).get().build()

            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    throw IllegalStateException("Medicamento \"$query\" não encontrado na OpenFDA.")
                }
                val raw = resp.body?.string().orEmpty()
                val dto = json.decodeFromString<OpenFdaResponseDto>(raw)
                val first = dto.results.firstOrNull()
                    ?: throw IllegalStateException("Nenhuma bula encontrada para \"$query\".")

                val title = first.openFda?.brandName?.firstOrNull()
                    ?: first.openFda?.genericName?.firstOrNull()
                    ?: query

                val warningText = (first.warnings.firstOrNull() ?: first.drugInteractions.firstOrNull() ?: first.indications.firstOrNull() ?: "")
                    .take(360)

                val lower = (first.warnings + first.drugInteractions).joinToString(" ").lowercase()
                val glycemicNote = when {
                    "hypoglycemia" in lower || "blood glucose" in lower ->
                        "⚠️ A bula menciona risco de alteração na glicemia (hipo ou hiperglicemia). Monitore mais vezes ao iniciar ou ajustar."
                    "corticosteroid" in lower || "prednisone" in lower ->
                        "⚠️ Corticoides costumam elevar a resistência à insulina e a glicemia pós-prandial."
                    else ->
                        "ℹ️ Consulte seu médico ou farmacêutico sobre ajustes de dose ou horários."
                }

                MedicationLabelInfo(
                    name = title,
                    summary = warningText.ifBlank { "Sem resumo de advertências disponível." },
                    glycemicNote = glycemicNote
                )
            }
        }
    }
}
