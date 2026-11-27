package com.libre.metabolic.data.local

import android.content.Context
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.provider.OpenableColumns
import androidx.room.withTransaction
import com.libre.metabolic.data.local.db.ContextEventDao
import com.libre.metabolic.data.local.db.ContextEventEntity
import com.libre.metabolic.data.local.db.GlucoseDao
import com.libre.metabolic.data.local.db.GlucoseEntity
import com.libre.metabolic.data.local.db.InsulinDao
import com.libre.metabolic.data.local.db.InsulinEntity
import com.libre.metabolic.data.local.db.MealDao
import com.libre.metabolic.data.local.db.MealEntity
import com.libre.metabolic.data.local.db.MetabolicDatabase
import com.libre.metabolic.data.local.db.MetabolicProfileEntity
import com.libre.metabolic.data.local.db.ProfileDao
import com.libre.metabolic.data.remote.GeminiDirectService
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.InputStream
import java.io.InputStreamReader
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Pure Kotlin reconciliation engine to cross-reference LibreView CSV, LibreView PDF,
 * and live CGM/manual records without creating duplicates.
 *
 * Rules:
 * - Glucose: merges readings within ±2 min with matching calibration flag and close value (≤ 5 mg/dL),
 *   preserving live trend arrows when present.
 * - Meals: merges within ±10 min when carbs match within ±5g. CSV upgrades/replaces approximate PDF entries;
 *   PDF never duplicates existing CSV or manual entries.
 * - Insulins: merges same type within ±10 min when units match within ±0.5U. CSV upgrades/replaces PDF entries.
 * - Notes/Summaries: deduplicates within ±10 min (or exact summary description for PDF reports).
 */
object LibreViewReconciler {
    private const val GLUCOSE_WINDOW_MS = 2 * 60_000L
    private const val EVENT_WINDOW_MS = 10 * 60_000L

    data class MealReconciliation(
        val toInsert: List<MealEntity>,
        val toUpdate: List<MealEntity>
    )

    data class InsulinReconciliation(
        val toInsert: List<InsulinEntity>,
        val toUpdate: List<InsulinEntity>
    )

    fun reconcileGlucose(
        existing: List<GlucoseEntity>,
        incoming: List<GlucoseEntity>
    ): List<GlucoseEntity> {
        if (incoming.isEmpty()) return emptyList()
        val buckets = HashMap<Long, MutableList<GlucoseEntity>>(existing.size)
        for (ex in existing) {
            buckets.getOrPut(ex.timestampEpochMs / GLUCOSE_WINDOW_MS) { mutableListOf() }.add(ex)
        }
        val toInsert = mutableListOf<GlucoseEntity>()

        for (item in incoming) {
            val b = item.timestampEpochMs / GLUCOSE_WINDOW_MS
            var conflict: GlucoseEntity? = null
            for (bucketIdx in (b - 1)..(b + 1)) {
                val list = buckets[bucketIdx] ?: continue
                for (ex in list) {
                    if (ex.isCalibration == item.isCalibration &&
                        abs(ex.timestampEpochMs - item.timestampEpochMs) <= GLUCOSE_WINDOW_MS &&
                        abs(ex.value - item.value) <= 5.0
                    ) {
                        conflict = ex
                        break
                    }
                }
                if (conflict != null) break
            }
            if (conflict == null) {
                toInsert += item
                buckets.getOrPut(b) { mutableListOf() }.add(item)
            } else if (conflict.timestampEpochMs == item.timestampEpochMs &&
                conflict.trendArrow == "→" && item.trendArrow != "→"
            ) {
                toInsert += item
            }
        }
        return toInsert
    }

    fun reconcileMeals(
        existing: List<MealEntity>,
        incoming: List<MealEntity>
    ): MealReconciliation {
        if (incoming.isEmpty()) return MealReconciliation(emptyList(), emptyList())
        val working = existing.toMutableList()
        val toInsert = mutableListOf<MealEntity>()
        val toUpdate = mutableListOf<MealEntity>()

        for (item in incoming) {
            val matchIdx = working.indexOfFirst { ex ->
                val closeTime = abs(ex.timestampEpochMs - item.timestampEpochMs) <= EVENT_WINDOW_MS
                val closeCarbs = ex.carbsGrams != null && item.carbsGrams != null &&
                    abs(ex.carbsGrams - item.carbsGrams) <= 5.0
                closeTime && closeCarbs
            }
            if (matchIdx == -1) {
                toInsert += item
                working += item
            } else {
                val ex = working[matchIdx]
                // CSV has higher precision than PDF: upgrade approximate PDF record in place
                if (ex.source == "LibreView PDF" && item.source == "LibreView CSV") {
                    val upgraded = ex.copy(
                        timestampEpochMs = item.timestampEpochMs,
                        carbsGrams = item.carbsGrams ?: ex.carbsGrams,
                        description = item.description?.takeIf { it != "LibreView CSV" } ?: ex.description,
                        source = "LibreView CSV"
                    )
                    working[matchIdx] = upgraded
                    toUpdate += upgraded
                }
            }
        }
        return MealReconciliation(toInsert = toInsert, toUpdate = toUpdate)
    }

    fun reconcileInsulins(
        existing: List<InsulinEntity>,
        incoming: List<InsulinEntity>
    ): InsulinReconciliation {
        if (incoming.isEmpty()) return InsulinReconciliation(emptyList(), emptyList())
        val working = existing.toMutableList()
        val toInsert = mutableListOf<InsulinEntity>()
        val toUpdate = mutableListOf<InsulinEntity>()

        for (item in incoming) {
            val matchIdx = working.indexOfFirst { ex ->
                ex.type.equals(item.type, ignoreCase = true) &&
                    abs(ex.timestampEpochMs - item.timestampEpochMs) <= EVENT_WINDOW_MS &&
                    ex.units != null && item.units != null &&
                    abs(ex.units - item.units) <= 0.5
            }
            if (matchIdx == -1) {
                toInsert += item
                working += item
            } else {
                val ex = working[matchIdx]
                if (ex.source == "LibreView PDF" && item.source == "LibreView CSV") {
                    val upgraded = ex.copy(
                        timestampEpochMs = item.timestampEpochMs,
                        units = item.units ?: ex.units,
                        source = "LibreView CSV"
                    )
                    working[matchIdx] = upgraded
                    toUpdate += upgraded
                }
            }
        }
        return InsulinReconciliation(toInsert = toInsert, toUpdate = toUpdate)
    }

    fun reconcileContextEvents(
        existing: List<ContextEventEntity>,
        incoming: List<ContextEventEntity>
    ): List<ContextEventEntity> {
        if (incoming.isEmpty()) return emptyList()
        val working = existing.toMutableList()
        val toInsert = mutableListOf<ContextEventEntity>()

        for (item in incoming) {
            val normDesc = item.description.orEmpty().trim().lowercase(Locale.ROOT)
            val isDuplicate = working.any { ex ->
                val exDesc = ex.description.orEmpty().trim().lowercase(Locale.ROOT)
                when {
                    item.eventType == "LibreView PDF" && ex.eventType == "LibreView PDF" ->
                        exDesc == normDesc
                    else ->
                        ex.eventType == item.eventType &&
                            abs(ex.timestampEpochMs - item.timestampEpochMs) <= EVENT_WINDOW_MS &&
                            (exDesc == normDesc || normDesc.isBlank())
                }
            }
            if (!isDuplicate) {
                toInsert += item
                working += item
            }
        }
        return toInsert
    }
}

data class LibreViewImportResult(
    val fileName: String,
    val format: String,
    val glucoseReadingsImported: Int = 0,
    val calibrationReadingsImported: Int = 0,
    val mealsImported: Int = 0,
    val insulinsImported: Int = 0,
    val notesImported: Int = 0,
    val targetsUpdated: String? = null,
    val dateRange: String? = null,
    val reportSummary: String? = null
)

data class ParsedCsvData(
    val glucoseReadings: List<GlucoseEntity>,
    val calibrationCount: Int,
    val meals: List<MealEntity>,
    val insulins: List<InsulinEntity>,
    val notes: List<ContextEventEntity>,
    val minTimestampMs: Long?,
    val maxTimestampMs: Long?
)

/**
 * Pure Kotlin streaming parser for LibreView CSV exports (Portuguese and English headers).
 */
object LibreViewCsvParser {

    private val dayFirstFormatters = listOf(
        DateTimeFormatter.ofPattern("dd-MM-yyyy HH:mm"),
        DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm"),
        DateTimeFormatter.ofPattern("dd-MM-yyyy HH:mm:ss"),
        DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm:ss"),
        DateTimeFormatter.ofPattern("MM-dd-yyyy HH:mm"),
        DateTimeFormatter.ofPattern("MM/dd/yyyy HH:mm"),
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"),
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"),
        DateTimeFormatter.ISO_LOCAL_DATE_TIME
    )

    private val monthFirstFormatters = listOf(
        DateTimeFormatter.ofPattern("MM-dd-yyyy HH:mm"),
        DateTimeFormatter.ofPattern("MM/dd/yyyy HH:mm"),
        DateTimeFormatter.ofPattern("MM-dd-yyyy HH:mm:ss"),
        DateTimeFormatter.ofPattern("MM/dd/yyyy HH:mm:ss"),
        DateTimeFormatter.ofPattern("dd-MM-yyyy HH:mm"),
        DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm"),
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"),
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"),
        DateTimeFormatter.ISO_LOCAL_DATE_TIME
    )

    private data class ColumnMap(
        val timestamp: Int = 2,
        val recordType: Int = 3,
        val historicGlucose: Int = 4,
        val historicIsMmol: Boolean = false,
        val scanGlucose: Int = 5,
        val scanIsMmol: Boolean = false,
        val rapidInsulin: Int = 7,
        val carbsGrams: Int = 9,
        val carbsServings: Int = 10,
        val longInsulin: Int = 12,
        val notes: Int = 13,
        val stripGlucose: Int = 14,
        val stripIsMmol: Boolean = false,
        val mealInsulin: Int = 16,
        val correctionInsulin: Int = 17,
        val userChangeInsulin: Int = 18
    )

    fun parse(inputStream: InputStream, zoneId: ZoneId = ZoneId.systemDefault()): ParsedCsvData {
        val reader = BufferedReader(InputStreamReader(inputStream, Charsets.UTF_8))
        val sensorByTs = LinkedHashMap<Long, GlucoseEntity>()
        val stripByTs = LinkedHashMap<Long, GlucoseEntity>()
        val meals = mutableListOf<MealEntity>()
        val insulins = mutableListOf<InsulinEntity>()
        val seenInsulinKeys = HashSet<String>()
        val notes = mutableListOf<ContextEventEntity>()
        var calibrationCount = 0
        var minTs: Long? = null
        var maxTs: Long? = null
        var cols: ColumnMap? = null
        var delimiter = ','
        var preferDayFirst = true

        var rawLine = reader.readLine()
        var lineIndex = 0
        while (rawLine != null) {
            val line = if (lineIndex == 0) rawLine.removePrefix("\uFEFF") else rawLine
            lineIndex++
            if (line.isBlank()) {
                rawLine = reader.readLine()
                continue
            }

            if (lineIndex == 1 && line.lowercase(Locale.ROOT).let { it.contains("generated on") || it.contains("glucose data") }) {
                preferDayFirst = false
            }

            var fields = parseCsvLine(line, delimiter)
            if (cols == null && delimiter == ',' && fields.size < 5) {
                val semiFields = parseCsvLine(line, ';')
                if (semiFields.size >= 10) {
                    delimiter = ';'
                    fields = semiFields
                }
            }

            if (cols == null) {
                if (looksLikeHeader(fields)) {
                    val joined = fields.joinToString("|").lowercase(Locale.ROOT)
                    if (joined.contains("carimbo de data")) {
                        preferDayFirst = true
                    }
                    cols = resolveColumns(fields)
                    rawLine = reader.readLine()
                    continue
                } else if (lineIndex > 3 && fields.size >= 6 && parseTimestamp(fields.getOrNull(2), zoneId, preferDayFirst) != null) {
                    // Headerless LibreView fallback
                    cols = ColumnMap()
                } else {
                    rawLine = reader.readLine()
                    continue
                }
            }

            val tsMs = parseTimestamp(fields.getOrNull(cols.timestamp), zoneId, preferDayFirst)
            if (tsMs == null) {
                rawLine = reader.readLine()
                continue
            }
            if (minTs == null || tsMs < minTs) minTs = tsMs
            if (maxTs == null || tsMs > maxTs) maxTs = tsMs

            val recordType = fields.getOrNull(cols.recordType)?.trim().orEmpty()
            val noteText = fields.getOrNull(cols.notes)?.trim()?.takeIf { it.isNotBlank() }

            // Historic glucose (Type 0)
            val historicVal = parseGlucoseMgDl(fields.getOrNull(cols.historicGlucose), cols.historicIsMmol)
            if (historicVal != null && (recordType.isBlank() || recordType == "0")) {
                sensorByTs[tsMs] = GlucoseEntity(
                    timestampEpochMs = tsMs,
                    value = historicVal,
                    trendArrow = "→",
                    isCalibration = false
                )
            }

            // Scan glucose (Type 1)
            val scanVal = parseGlucoseMgDl(fields.getOrNull(cols.scanGlucose), cols.scanIsMmol)
            if (scanVal != null && (recordType.isBlank() || recordType == "1")) {
                sensorByTs.putIfAbsent(
                    tsMs,
                    GlucoseEntity(
                        timestampEpochMs = tsMs,
                        value = scanVal,
                        trendArrow = "→",
                        isCalibration = false
                    )
                )
            }

            // Capillary strip glucose (Type 2) — stored separately so it never overwrites sensor readings at tsMs
            val stripVal = parseGlucoseMgDl(fields.getOrNull(cols.stripGlucose), cols.stripIsMmol)
            if (stripVal != null) {
                stripByTs[tsMs] = GlucoseEntity(
                    timestampEpochMs = tsMs,
                    value = stripVal,
                    trendArrow = "→",
                    isCalibration = true
                )
                calibrationCount++
            }

            // Carbs (grams, or servings * 15g fallback)
            val carbsG = parseDecimal(fields.getOrNull(cols.carbsGrams))
                ?: parseDecimal(fields.getOrNull(cols.carbsServings))?.times(15.0)
            if (carbsG != null && carbsG > 0.0) {
                meals += MealEntity(
                    timestampEpochMs = tsMs,
                    carbsGrams = carbsG,
                    description = noteText ?: "LibreView CSV",
                    source = "LibreView CSV"
                )
            }

            // Rapid insulin
            val rapidUnits = parseDecimal(fields.getOrNull(cols.rapidInsulin))
                ?: listOfNotNull(
                    parseDecimal(fields.getOrNull(cols.mealInsulin)),
                    parseDecimal(fields.getOrNull(cols.correctionInsulin)),
                    parseDecimal(fields.getOrNull(cols.userChangeInsulin))
                ).takeIf { it.isNotEmpty() }?.sum()
            if (rapidUnits != null && rapidUnits > 0.0) {
                val key = "$tsMs|Rápida|${(rapidUnits * 100.0).roundToInt()}"
                if (seenInsulinKeys.add(key)) {
                    insulins += InsulinEntity(
                        timestampEpochMs = tsMs,
                        units = rapidUnits,
                        type = "Rápida",
                        source = "LibreView CSV"
                    )
                }
            }

            // Long/basal insulin
            val longUnits = parseDecimal(fields.getOrNull(cols.longInsulin))
            if (longUnits != null && longUnits > 0.0) {
                val key = "$tsMs|Basal|${(longUnits * 100.0).roundToInt()}"
                if (seenInsulinKeys.add(key)) {
                    insulins += InsulinEntity(
                        timestampEpochMs = tsMs,
                        units = longUnits,
                        type = "Basal",
                        source = "LibreView CSV"
                    )
                }
            }

            // Free-text observations
            if (noteText != null && (carbsG == null || carbsG <= 0.0)) {
                notes += ContextEventEntity(
                    timestampEpochMs = tsMs,
                    insightId = null,
                    eventType = "LibreView Nota",
                    description = noteText
                )
            }

            rawLine = reader.readLine()
        }

        if (cols == null) {
            throw IllegalArgumentException("Formato de CSV do LibreView não reconhecido.")
        }

        return ParsedCsvData(
            glucoseReadings = sensorByTs.values.toList() + stripByTs.values.toList(),
            calibrationCount = calibrationCount,
            meals = meals,
            insulins = insulins,
            notes = notes,
            minTimestampMs = minTs,
            maxTimestampMs = maxTs
        )
    }

    private fun looksLikeHeader(fields: List<String>): Boolean {
        val joined = fields.joinToString("|").lowercase(Locale.ROOT)
        return (joined.contains("carimbo de data") || joined.contains("device timestamp")) &&
            (joined.contains("tipo de registro") || joined.contains("record type"))
    }

    private fun resolveColumns(headers: List<String>): ColumnMap {
        val norm = headers.map { it.trim().lowercase(Locale.ROOT) }
        fun findCol(vararg keywords: String, exclude: List<String> = emptyList()): Int {
            return norm.indexOfFirst { h ->
                keywords.any { k -> h.contains(k) } && exclude.none { ex -> h.contains(ex) }
            }
        }

        val histIdx = findCol("histórico de glicose", "historico de glicose", "historic glucose")
        val scanIdx = findCol("analisar glicose", "escanear glicose", "scan glucose")
        val stripIdx = findCol("tira de glicose", "strip glucose")

        return ColumnMap(
            timestamp = findCol("carimbo de data", "device timestamp"),
            recordType = findCol("tipo de registro", "record type"),
            historicGlucose = histIdx,
            historicIsMmol = norm.getOrNull(histIdx)?.contains("mmol") == true,
            scanGlucose = scanIdx,
            scanIsMmol = norm.getOrNull(scanIdx)?.contains("mmol") == true,
            rapidInsulin = findCol(
                "insulina de ação rápida (unidades)",
                "insulina de acao rapida (unidades)",
                "rapid-acting insulin (units)",
                "rapid acting insulin (units)",
                exclude = listOf("não numérica", "nao numerica", "non-numeric")
            ),
            carbsGrams = findCol("carboidratos (gramas)", "carbohydrates (grams)"),
            carbsServings = findCol("carboidratos (porções)", "carboidratos (porcoes)", "carbohydrates (servings)"),
            longInsulin = findCol(
                "insulina de ação prolongada (unidades)",
                "insulina de acao prolongada (unidades)",
                "long-acting insulin (units)",
                "long acting insulin (units)",
                exclude = listOf("não numérica", "nao numerica", "non-numeric")
            ),
            notes = findCol("observações", "observacoes", "notes"),
            stripGlucose = stripIdx,
            stripIsMmol = norm.getOrNull(stripIdx)?.contains("mmol") == true,
            mealInsulin = findCol("insulina de refeição", "insulina de refeicao", "meal insulin"),
            correctionInsulin = findCol("insulina de correção", "insulina de correcao", "correction insulin"),
            userChangeInsulin = findCol("alteração do usuário", "alteracao do usuario", "user change insulin")
        )
    }

    internal fun parseCsvLine(line: String, delimiter: Char = ','): List<String> {
        val out = ArrayList<String>(21)
        val current = StringBuilder()
        var inQuotes = false
        var i = 0
        while (i < line.length) {
            val ch = line[i]
            when {
                ch == '"' -> {
                    if (inQuotes && i + 1 < line.length && line[i + 1] == '"') {
                        current.append('"')
                        i++
                    } else {
                        inQuotes = !inQuotes
                    }
                }
                ch == delimiter && !inQuotes -> {
                    out.add(current.toString())
                    current.setLength(0)
                }
                else -> current.append(ch)
            }
            i++
        }
        out.add(current.toString())
        return out
    }

    private fun parseTimestamp(raw: String?, zoneId: ZoneId, preferDayFirst: Boolean = true): Long? {
        val text = raw?.trim()?.takeIf { it.isNotBlank() } ?: return null
        val formatters = if (preferDayFirst) dayFirstFormatters else monthFirstFormatters
        for (formatter in formatters) {
            val parsed = runCatching { LocalDateTime.parse(text, formatter) }.getOrNull()
            if (parsed != null) {
                return parsed.atZone(zoneId).toInstant().toEpochMilli()
            }
        }
        return null
    }

    private fun parseDecimal(raw: String?): Double? {
        val cleaned = raw?.trim()?.replace(" ", "")?.replace(',', '.') ?: return null
        if (cleaned.isBlank()) return null
        return cleaned.toDoubleOrNull()
    }

    private fun parseGlucoseMgDl(raw: String?, isMmol: Boolean): Double? {
        val parsed = parseDecimal(raw) ?: return null
        val mgDl = if (isMmol) parsed * 18.0182 else parsed
        return mgDl.takeIf { it in 20.0..650.0 }?.let { (it * 10.0).roundToInt() / 10.0 }
    }
}

@Singleton
class LibreViewImporter @Inject constructor(
    @ApplicationContext private val context: Context,
    private val database: MetabolicDatabase,
    private val glucoseDao: GlucoseDao,
    private val mealDao: MealDao,
    private val insulinDao: InsulinDao,
    private val contextEventDao: ContextEventDao,
    private val profileDao: ProfileDao,
    private val preferencesManager: PreferencesManager,
    private val geminiDirectService: GeminiDirectService
) {
    companion object {
        private const val MAX_PDF_BYTES = 18 * 1024 * 1024
        private const val DB_CHUNK_SIZE = 500
    }

    suspend fun importFromUri(uri: Uri): Result<LibreViewImportResult> = withContext(Dispatchers.IO) {
        runCatching {
            val fileName = resolveFileName(uri)
            val mimeType = context.contentResolver.getType(uri).orEmpty().lowercase(Locale.ROOT)
            val isPortuguese = Locale.getDefault().language.startsWith("pt", ignoreCase = true)

            val isPdf = fileName.lowercase(Locale.ROOT).endsWith(".pdf") ||
                mimeType.contains("pdf") ||
                hasPdfMagicHeader(uri)

            if (isPdf) {
                importPdf(uri, fileName, isPortuguese)
            } else {
                importCsv(uri, fileName, isPortuguese)
            }
        }
    }

    private suspend fun importCsv(uri: Uri, fileName: String, isPortuguese: Boolean): LibreViewImportResult {
        val parsed = context.contentResolver.openInputStream(uri)?.use { stream ->
            LibreViewCsvParser.parse(stream)
        } ?: throw IllegalStateException(
            if (isPortuguese) "Não foi possível abrir o arquivo CSV selecionado."
            else "Could not open the selected CSV file."
        )

        var insertedGlucose = 0
        var insertedMeals = 0
        var insertedInsulins = 0
        var insertedNotes = 0

        database.withTransaction {
            val minTs = parsed.minTimestampMs
            val maxTs = parsed.maxTimestampMs
            val windowStart = (minTs ?: 0L) - 12L * 60L * 60_000L
            val windowEnd = (maxTs ?: Long.MAX_VALUE) + 12L * 60L * 60_000L

            if (parsed.glucoseReadings.isNotEmpty()) {
                val minWindow = (minTs ?: 0L) - 5 * 60_000L
                val maxWindow = (maxTs ?: Long.MAX_VALUE) + 5 * 60_000L
                val existingGlucose = glucoseDao.getReadingsBetween(minWindow, maxWindow)
                val newGlucose = LibreViewReconciler.reconcileGlucose(existingGlucose, parsed.glucoseReadings)
                insertedGlucose = newGlucose.size
                newGlucose.chunked(DB_CHUNK_SIZE).forEach { chunk ->
                    glucoseDao.insertAll(chunk)
                }
            }

            if (parsed.meals.isNotEmpty()) {
                val existingMeals = if (minTs != null && maxTs != null) {
                    mealDao.getMealsBetween(windowStart, windowEnd)
                } else {
                    mealDao.getAllMeals()
                }
                val mealRec = LibreViewReconciler.reconcileMeals(existingMeals, parsed.meals)
                insertedMeals = mealRec.toInsert.size
                mealRec.toInsert.chunked(DB_CHUNK_SIZE).forEach { mealDao.insertAll(it) }
                if (mealRec.toUpdate.isNotEmpty()) {
                    mealDao.updateAll(mealRec.toUpdate)
                }
            }

            if (parsed.insulins.isNotEmpty()) {
                val existingInsulins = if (minTs != null && maxTs != null) {
                    insulinDao.getInsulinsBetween(windowStart, windowEnd)
                } else {
                    insulinDao.getAllInsulins()
                }
                val insRec = LibreViewReconciler.reconcileInsulins(existingInsulins, parsed.insulins)
                insertedInsulins = insRec.toInsert.size
                insRec.toInsert.chunked(DB_CHUNK_SIZE).forEach { insulinDao.insertAll(it) }
                if (insRec.toUpdate.isNotEmpty()) {
                    insulinDao.updateAll(insRec.toUpdate)
                }
            }

            if (parsed.notes.isNotEmpty()) {
                val existingNotes = if (minTs != null && maxTs != null) {
                    contextEventDao.getEventsBetween(windowStart, windowEnd)
                } else {
                    contextEventDao.getAllEvents()
                }
                val newNotes = LibreViewReconciler.reconcileContextEvents(existingNotes, parsed.notes)
                insertedNotes = newNotes.size
                newNotes.chunked(DB_CHUNK_SIZE).forEach { contextEventDao.insertAll(it) }
            }
        }

        val fmt = DateTimeFormatter.ofPattern("dd/MM/yyyy").withZone(ZoneId.systemDefault())
        val rangeStr = if (parsed.minTimestampMs != null && parsed.maxTimestampMs != null) {
            "${fmt.format(Instant.ofEpochMilli(parsed.minTimestampMs))} – ${fmt.format(Instant.ofEpochMilli(parsed.maxTimestampMs))}"
        } else null

        return LibreViewImportResult(
            fileName = fileName,
            format = "CSV",
            glucoseReadingsImported = insertedGlucose,
            calibrationReadingsImported = parsed.calibrationCount,
            mealsImported = insertedMeals,
            insulinsImported = insertedInsulins,
            notesImported = insertedNotes,
            dateRange = rangeStr
        )
    }

    private suspend fun importPdf(uri: Uri, fileName: String, isPortuguese: Boolean): LibreViewImportResult {
        // Validate PDF structure locally with Android's native PdfRenderer
        val pageCount = context.contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
            PdfRenderer(pfd).use { renderer -> renderer.pageCount }
        } ?: throw IllegalStateException(
            if (isPortuguese) "Não foi possível abrir o arquivo PDF."
            else "Could not open PDF file."
        )
        if (pageCount <= 0) {
            throw IllegalStateException(
                if (isPortuguese) "Arquivo PDF inválido ou vazio."
                else "Invalid or empty PDF file."
            )
        }

        val pdfBytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            ?: throw IllegalStateException("Could not read PDF bytes.")
        if (pdfBytes.size > MAX_PDF_BYTES) {
            throw IllegalStateException(
                if (isPortuguese) "PDF excede o limite de 18 MB para análise."
                else "PDF exceeds the 18 MB analysis limit."
            )
        }

        val apiKey = preferencesManager.geminiApiKeyFlow.first().trim()
        val model = preferencesManager.geminiModelFlow.first().trim()
        val baseUrl = preferencesManager.getAiBaseUrl()
        val report = geminiDirectService.extractLibreViewPdfReport(
            apiKey = apiKey,
            model = model,
            baseUrl = baseUrl,
            pdfBytes = pdfBytes,
            isPortuguese = isPortuguese
        )

        var targetsText: String? = null
        var insertedMeals = 0
        var insertedInsulins = 0
        var insertedNotes = 0

        val zone = ZoneId.systemDefault()
        database.withTransaction {
            val min = report.targetMin
            val max = report.targetMax
            if (min != null && max != null && min in 40.0..150.0 && max in 100.0..350.0 && max > min) {
                val current = profileDao.getProfile() ?: MetabolicProfileEntity()
                profileDao.upsert(current.copy(targetMin = min, targetMax = max))
                targetsText = "${min.toInt()} – ${max.toInt()} mg/dL"
            }

            val summaryParts = buildList {
                report.reportPeriod?.takeIf { it.isNotBlank() }?.let { add(it) }
                report.tirPercent?.let { add("TIR ${it.toInt()}%") }
                report.meanGlucoseMgDl?.let { add("Média ${it.toInt()} mg/dL") }
                report.gmiPercent?.let { add("GMI ${"%.1f".format(Locale.US, it)}%") }
                report.cvPercent?.let { add("CV ${"%.1f".format(Locale.US, it)}%") }
                report.summary?.takeIf { it.isNotBlank() }?.let { add(it) }
            }
            val summaryText = summaryParts.joinToString(" • ").ifBlank {
                if (isPortuguese) "Relatório LibreView PDF importado ($pageCount pág.)"
                else "LibreView PDF report imported ($pageCount pages)"
            }

            val existingMeals = mealDao.getAllMeals()
            val existingInsulins = insulinDao.getAllInsulins()
            val existingNotes = contextEventDao.getAllEvents()

            val summaryEvent = ContextEventEntity(
                timestampEpochMs = System.currentTimeMillis(),
                insightId = null,
                eventType = "LibreView PDF",
                description = summaryText
            )

            val candidateMeals = mutableListOf<MealEntity>()
            val candidateInsulins = mutableListOf<InsulinEntity>()
            val candidateNotes = mutableListOf<ContextEventEntity>()
            candidateNotes += summaryEvent

            for (obs in report.observations) {
                val ts = parseObsTimestamp(obs.date, obs.time, zone) ?: continue
                obs.carbsGrams?.takeIf { it > 0.0 }?.let { carbs ->
                    candidateMeals += MealEntity(
                        timestampEpochMs = ts,
                        carbsGrams = carbs,
                        description = obs.note ?: "LibreView PDF",
                        source = "LibreView PDF"
                    )
                }
                obs.rapidInsulin?.takeIf { it > 0.0 }?.let { units ->
                    candidateInsulins += InsulinEntity(
                        timestampEpochMs = ts,
                        units = units,
                        type = "Rápida",
                        source = "LibreView PDF"
                    )
                }
                obs.longInsulin?.takeIf { it > 0.0 }?.let { units ->
                    candidateInsulins += InsulinEntity(
                        timestampEpochMs = ts,
                        units = units,
                        type = "Basal",
                        source = "LibreView PDF"
                    )
                }
                obs.note?.takeIf { it.isNotBlank() && (obs.carbsGrams == null || obs.carbsGrams <= 0.0) }?.let { note ->
                    candidateNotes += ContextEventEntity(
                        timestampEpochMs = ts,
                        insightId = null,
                        eventType = "LibreView Nota",
                        description = note
                    )
                }
            }

            val mealRec = LibreViewReconciler.reconcileMeals(existingMeals, candidateMeals)
            if (mealRec.toInsert.isNotEmpty()) {
                mealDao.insertAll(mealRec.toInsert)
                insertedMeals += mealRec.toInsert.size
            }
            val insRec = LibreViewReconciler.reconcileInsulins(existingInsulins, candidateInsulins)
            if (insRec.toInsert.isNotEmpty()) {
                insulinDao.insertAll(insRec.toInsert)
                insertedInsulins += insRec.toInsert.size
            }
            val newNotes = LibreViewReconciler.reconcileContextEvents(existingNotes, candidateNotes)
            if (newNotes.isNotEmpty()) {
                contextEventDao.insertAll(newNotes)
                insertedNotes += newNotes.size
            }
        }

        val summaryDisplay = buildString {
            report.summary?.takeIf { it.isNotBlank() }?.let { append(it) }
            val metricsLine = listOfNotNull(
                report.tirPercent?.let { "TIR: ${it.toInt()}%" },
                report.meanGlucoseMgDl?.let { "Mean: ${it.toInt()} mg/dL" },
                report.gmiPercent?.let { "GMI: ${"%.1f".format(Locale.US, it)}%" },
                report.cvPercent?.let { "CV: ${"%.1f".format(Locale.US, it)}%" }
            ).joinToString(" • ")
            if (metricsLine.isNotBlank()) {
                if (isNotEmpty()) append("\n\n")
                append(metricsLine)
            }
        }.ifBlank { null }

        return LibreViewImportResult(
            fileName = fileName,
            format = "PDF ($pageCount p.)",
            mealsImported = insertedMeals,
            insulinsImported = insertedInsulins,
            notesImported = insertedNotes,
            targetsUpdated = targetsText,
            dateRange = report.reportPeriod,
            reportSummary = summaryDisplay
        )
    }

    private fun parseObsTimestamp(dateStr: String?, timeStr: String?, zone: ZoneId): Long? {
        val d = dateStr?.trim()?.takeIf { it.isNotBlank() } ?: return null
        val localDate = runCatching { LocalDate.parse(d) }.getOrNull()
            ?: runCatching { LocalDate.parse(d, DateTimeFormatter.ofPattern("dd/MM/yyyy")) }.getOrNull()
            ?: runCatching { LocalDate.parse(d, DateTimeFormatter.ofPattern("dd-MM-yyyy")) }.getOrNull()
            ?: return null
        val t = timeStr?.trim()?.takeIf { it.isNotBlank() } ?: "12:00"
        val localTime = runCatching { LocalTime.parse(t) }.getOrNull() ?: LocalTime.NOON
        return LocalDateTime.of(localDate, localTime).atZone(zone).toInstant().toEpochMilli()
    }

    private fun resolveFileName(uri: Uri): String {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0) {
                    val name = cursor.getString(idx)
                    if (!name.isNullOrBlank()) return name
                }
            }
        }
        return uri.lastPathSegment?.substringAfterLast('/') ?: "libreview_file"
    }

    private fun hasPdfMagicHeader(uri: Uri): Boolean {
        return runCatching {
            context.contentResolver.openInputStream(uri)?.use { input ->
                val header = ByteArray(5)
                val read = input.read(header)
                read >= 4 && header.decodeToString(0, 4) == "%PDF"
            } ?: false
        }.getOrDefault(false)
    }
}
