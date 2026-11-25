package com.libre.metabolic.data.local

import android.content.Context
import androidx.room.withTransaction
import com.libre.metabolic.data.local.db.MetabolicDatabase
import com.libre.metabolic.data.local.db.TacoChunkEntity
import com.libre.metabolic.data.local.db.TacoDao
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.text.Normalizer
import javax.inject.Inject
import javax.inject.Singleton

data class TacoFoodItem(
    val name: String,
    val carbsPer100g: Double?,
    val kcalPer100g: Int?
)

@Singleton
class TacoKnowledgeBase @Inject constructor(
    @ApplicationContext private val context: Context,
    private val database: MetabolicDatabase,
    private val tacoDao: TacoDao
) {
    private val indexMutex = Mutex()
    @Volatile
    private var isIndexed = false

    private suspend fun ensureIndexed() {
        if (isIndexed) return
        indexMutex.withLock {
            if (isIndexed) return
            if (tacoDao.countChunks() > 0) {
                isIndexed = true
                return
            }

            withContext(Dispatchers.IO) {
                runCatching {
                    val chunks = mutableListOf<TacoChunkEntity>()
                    context.assets.open("knowledge_base.txt").bufferedReader().use { reader ->
                        val buffer = StringBuilder()
                        while (true) {
                            val line = reader.readLine() ?: break
                            val clean = line.trim()
                            if (clean.isNotEmpty()) {
                                buffer.append(clean).append(' ')
                                if (buffer.length >= 450) {
                                    chunks += TacoChunkEntity(content = buffer.toString().trim())
                                    buffer.clear()
                                }
                            }
                        }
                        if (buffer.isNotEmpty()) {
                            chunks += TacoChunkEntity(content = buffer.toString().trim())
                        }
                    }
                    database.withTransaction {
                        tacoDao.clearChunks()
                        chunks.chunked(200).forEach { batch ->
                            tacoDao.insertChunks(batch)
                        }
                    }
                }.onSuccess {
                    isIndexed = true
                }
            }
        }
    }

    private fun extractSearchTokens(query: String, minLength: Int): List<String> {
        val reservedFts = setOf("and", "or", "not", "near")
        return query.lowercase()
            .replace(Regex("[^a-z0-9áéíóúâêôãõç\\s]"), " ")
            .split(Regex("\\s+"))
            .filter { it.length >= minLength && it !in reservedFts }
            .distinct()
            .take(3)
    }

    private fun stripAccents(input: String): String =
        Normalizer.normalize(input, Normalizer.Form.NFD)
            .replace("\\p{InCombiningDiacriticalMarks}+".toRegex(), "")
            .lowercase()

    suspend fun search(query: String): String = withContext(Dispatchers.IO) {
        ensureIndexed()
        val tokens = extractSearchTokens(query, minLength = 4)
        if (tokens.isEmpty()) return@withContext ""

        val ftsQuery = tokens.joinToString(" OR ") { "${it}*" }
        val matches = runCatching { tacoDao.searchFts(ftsQuery) }.getOrDefault(emptyList())
        if (matches.isEmpty()) "" else "Tabela TACO:\n" + matches.joinToString("\n") { "[...$it...]" }
    }

    suspend fun searchFormatted(query: String): List<TacoFoodItem> = withContext(Dispatchers.IO) {
        ensureIndexed()
        val tokens = extractSearchTokens(query, minLength = 3)
        if (tokens.isEmpty()) return@withContext emptyList()
        val normalizedTokens = tokens.map(::stripAccents)

        val ftsQuery = tokens.joinToString(" OR ") { "${it}*" }
        val matches = runCatching { tacoDao.searchFts(ftsQuery) }.getOrDefault(emptyList())
        if (matches.isEmpty()) return@withContext emptyList()

        // Parse clean food entries from TACO chunks, skipping appendix/vitamin metadata
        val entryRegex = Regex("""\b\d{1,4}[A-Z]?\s+([A-ZÁÉÍÓÚÂÊÔÃÕÇ][^0-9\n<>{}\[\]]{3,55}?)(?=\s+\d|\s+—|\s*$)""")
        val seen = linkedSetOf<String>()
        val items = mutableListOf<TacoFoodItem>()

        for (chunk in matches) {
            if (chunk.contains("APÊNDICE", ignoreCase = true) || chunk.contains("<VITA", ignoreCase = true)) {
                continue
            }
            for (match in entryRegex.findAll(chunk)) {
                val rawName = match.groupValues[1]
                    .replace(Regex("<<[^>]+>>"), "")
                    .replace(Regex("\\s+"), " ")
                    .trim(' ', ',', ';', '.', '-', '—')
                if (rawName.length < 4) continue
                val normalizedName = stripAccents(rawName)
                if (!normalizedTokens.any { normalizedName.contains(it) }) continue
                if (!seen.add(normalizedName)) continue

                // Extract positional TACO columns: [0]Umidade [1]kcal [2]kJ [3]Proteína [4]Lipídeos [5]Colesterol [6]Carboidrato
                val afterName = chunk.substring(match.range.last + 1).take(90)
                val (kcal, carbs) = parseTacoColumns(afterName)

                items += TacoFoodItem(
                    name = rawName,
                    carbsPer100g = carbs,
                    kcalPer100g = kcal
                )
                if (items.size >= 6) return@withContext items
            }
        }
        items
    }

    companion object {
        private val tacoColumnRegex = Regex("""(?:\d+(?:[.,]\d+)?|NA|Tr|\*|—)""")

        /**
         * Parses positional columns of TACO 4th Edition primary composition rows:
         * [0] Umidade (%), [1] Energia (kcal), [2] Energia (kJ), [3] Proteína (g),
         * [4] Lipídeos (g), [5] Colesterol (mg | NA | Tr), [6] Carboidrato (g | NA | Tr).
         * Validates kcal <-> kJ consistency (~4.184) so non-primary TACO tables are not misread.
         */
        fun parseTacoColumns(afterName: String): Pair<Int?, Double?> {
            val tokens = tacoColumnRegex.findAll(afterName).map { it.value }.toList()
            if (tokens.size < 7) return null to null

            fun parseNumeric(token: String): Double? = when (token) {
                "Tr" -> 0.0
                "NA", "*", "—" -> null
                else -> token.replace(',', '.').toDoubleOrNull()
            }

            val kcalVal = parseNumeric(tokens[1])?.takeIf { it in 1.0..950.0 }
            val kjVal = parseNumeric(tokens[2])
            if (kcalVal != null && kjVal != null && kjVal > 0.0) {
                val expectedKj = kcalVal * 4.184
                if (kotlin.math.abs(kjVal - expectedKj) > expectedKj * 0.15 + 10.0) {
                    return null to null
                }
            } else {
                return null to null
            }

            val carbsVal = parseNumeric(tokens[6])?.takeIf { it in 0.0..100.0 }
            return kcalVal.toInt() to carbsVal
        }
    }
}
