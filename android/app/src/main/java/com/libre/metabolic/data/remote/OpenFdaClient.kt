package com.libre.metabolic.data.remote

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder
import java.util.Locale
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
    private fun isPt(): Boolean = Locale.getDefault().language.equals("pt", ignoreCase = true)

    private fun truncateAtWordBoundary(text: String, maxChars: Int = 360): String {
        val normalized = text.trim().replace(Regex("\\s+"), " ")
        if (normalized.length <= maxChars) return normalized
        val slice = normalized.substring(0, maxChars)
        val lastSpace = slice.lastIndexOf(' ')
        val cut = if (lastSpace > maxChars / 2) slice.substring(0, lastSpace) else slice
        return "${cut.trimEnd('.', ',', ';', ':')}..."
    }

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

    private val ptClinicalSummaries = mapOf(
        "metformina" to "Metformina: Reduz a produção de glicose pelo fígado e melhora a sensibilidade à insulina. Baixo risco de hipoglicemia isolada; tomar junto às refeições reduz desconforto gástrico.",
        "glifage" to "Metformina (Glifage): Reduz a produção de glicose pelo fígado. Baixo risco de hipoglicemia isolada; tomar junto às refeições.",
        "prednisona" to "Prednisona (Corticoide): Pode elevar bastante a glicemia, principalmente após as refeições. Monitore com mais frequência.",
        "prednisolona" to "Prednisolona (Corticoide): Tende a aumentar a resistência à insulina e elevar a glicemia.",
        "dexametasona" to "Dexametasona (Corticoide): Corticoide potente que frequentemente eleva a glicemia por 24–72h.",
        "glibenclamida" to "Glibenclamida (Sulfonilureia): Estimula o pâncreas a liberar insulina. Atenção ao risco de hipoglicemia se pular refeições.",
        "gliclazida" to "Gliclazida (Sulfonilureia): Estimula a liberação de insulina. Pode causar hipoglicemia em jejum prolongado.",
        "glimepirida" to "Glimepirida (Sulfonilureia): Estimula a liberação de insulina. Monitore para evitar hipoglicemias.",
        "empagliflozina" to "Empagliflozina (iSGLT2): Elimina glicose pela urina e protege coração/rins. Mantenha boa hidratação.",
        "jardiance" to "Empagliflozina (Jardiance): Elimina glicose pela urina. Beba bastante água.",
        "dapagliflozina" to "Dapagliflozina (iSGLT2): Elimina glicose pela urina e protege coração/rins. Mantenha boa hidratação.",
        "forxiga" to "Dapagliflozina (Forxiga): Elimina glicose pela urina. Mantenha boa hidratação.",
        "semaglutida" to "Semaglutida (GLP-1): Ajuda a controlar a glicemia após refeições e reduz o apetite. Baixo risco de hipoglicemia isolada.",
        "ozempic" to "Semaglutida (Ozempic): Controla picos pós-refeição. Pode causar náusea no início.",
        "losartana" to "Losartana: Anti-hipertensivo protetor renal. Não costuma alterar diretamente a glicemia.",
        "dipirona" to "Dipirona: Analgésico/antitérmico. Não altera a glicemia, mas infecções/febre podem elevá-la."
    )

    suspend fun lookupMedication(query: String): Result<MedicationLabelInfo> = withContext(Dispatchers.IO) {
        runCatching {
            val pt = isPt()
            val clean = query.trim().lowercase()
            val mappedQuery = (ptToEnActiveIngredient[clean] ?: query.trim())
                .replace(Regex("[+\\-&|!(){}\\[\\]^\"~*?:\\\\/]"), " ")
                .replace(Regex("\\s+"), " ")
                .trim()
            if (mappedQuery.isBlank()) {
                throw IllegalArgumentException(
                    if (pt) "Informe o nome de um medicamento válido."
                    else "Enter a valid medication name."
                )
            }
            val encoded = URLEncoder.encode("\"$mappedQuery\"", "UTF-8")
            val url = "https://api.fda.gov/drug/label.json?search=openfda.generic_name:$encoded+openfda.brand_name:$encoded&limit=1"
            val req = Request.Builder().url(url).get().build()

            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    throw IllegalStateException(
                        if (pt) "Medicamento \"$query\" não encontrado na OpenFDA."
                        else "Medication \"$query\" not found in OpenFDA."
                    )
                }
                val raw = resp.body?.string().orEmpty()
                val dto = json.decodeFromString<OpenFdaResponseDto>(raw)
                val first = dto.results.firstOrNull()
                    ?: throw IllegalStateException(
                        if (pt) "Nenhuma bula encontrada para \"$query\"."
                        else "No label found for \"$query\"."
                    )

                val title = first.openFda?.brandName?.firstOrNull()
                    ?: first.openFda?.genericName?.firstOrNull()
                    ?: query

                val rawSummary = first.warnings.firstOrNull()
                    ?: first.drugInteractions.firstOrNull()
                    ?: first.indications.firstOrNull()
                    ?: ""
                val warningText = truncateAtWordBoundary(rawSummary, 360)

                val lower = (first.warnings + first.drugInteractions).joinToString(" ").lowercase()
                val glycemicNote = when {
                    "hypoglycemia" in lower || "blood glucose" in lower ->
                        if (pt) "⚠️ A bula menciona risco de alteração na glicemia (hipo ou hiperglicemia). Monitore mais vezes ao iniciar ou ajustar."
                        else "⚠️ Label mentions blood glucose impact (hypoglycemia or hyperglycemia). Monitor more closely when starting or adjusting."
                    "corticosteroid" in lower || "prednisone" in lower ->
                        if (pt) "⚠️ Corticoides costumam elevar a resistência à insulina e a glicemia pós-prandial."
                        else "⚠️ Corticosteroids often increase insulin resistance and post-meal glucose."
                    else ->
                        if (pt) "ℹ️ Consulte seu médico ou farmacêutico sobre ajustes de dose ou horários."
                        else "ℹ️ Consult your doctor or pharmacist regarding dosing and timing."
                }

                val ptSummary = if (pt) ptClinicalSummaries[clean] else null
                val combinedSummary = buildString {
                    if (!ptSummary.isNullOrBlank()) {
                        appendLine(ptSummary)
                        appendLine()
                    }
                    if (warningText.isNotBlank()) {
                        if (pt && !ptSummary.isNullOrBlank()) append("Bula FDA (EN): ")
                        append(warningText)
                    } else if (ptSummary.isNullOrBlank()) {
                        append(if (pt) "Sem resumo de advertências disponível." else "No warning summary available.")
                    }
                }.trim()

                MedicationLabelInfo(
                    name = title,
                    summary = combinedSummary,
                    glycemicNote = glycemicNote
                )
            }
        }
    }
}
