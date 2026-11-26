package com.libre.metabolic

import com.libre.metabolic.data.local.BackupFileCandidate
import com.libre.metabolic.data.local.DataBackupAndOptimizationManager
import com.libre.metabolic.data.local.GlucoseBackupDto
import com.libre.metabolic.data.local.InsightBackupDto
import com.libre.metabolic.data.local.InsulinBackupDto
import com.libre.metabolic.data.local.LeniFullBackup
import com.libre.metabolic.data.local.MealBackupDto
import com.libre.metabolic.data.local.db.InsightEntity
import com.libre.metabolic.data.remote.GeminiDirectService
import com.libre.metabolic.data.repository.MetabolicRepositoryImpl
import com.libre.metabolic.domain.engine.PatternEngine
import com.libre.metabolic.domain.model.GlucoseReading
import com.libre.metabolic.domain.model.GlucoseTrend
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.temporal.ChronoUnit

class BackupAndInsightsTest {

    private val json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
        isLenient = true
    }

    @Test
    fun `gzip backup compression and full v3 roundtrip preserves collected data`() {
        val original = LeniFullBackup(
            version = 3,
            createdAtMs = 1_700_000_000_000L,
            appVersion = "0.1.99",
            reason = "weekly",
            glucoseReadings = listOf(
                GlucoseBackupDto(timestampEpochMs = 1_700_000_000_000L, value = 112.0, trendArrow = "→")
            ),
            meals = listOf(
                MealBackupDto(timestampEpochMs = 1_700_000_100_000L, carbsGrams = 42.0, description = "Almoço")
            ),
            insulins = listOf(
                InsulinBackupDto(timestampEpochMs = 1_700_000_120_000L, units = 4.0, type = "Rápida")
            ),
            insights = listOf(
                InsightBackupDto(
                    title = "Estabilidade",
                    text = "Boa faixa no período noturno.",
                    type = "info",
                    source = "ai",
                    ruleKey = "nocturnal_stability",
                    status = "VETOED",
                    createdAtMs = 1_700_000_200_000L,
                    updatedAtMs = 1_700_000_250_000L
                )
            )
        )

        val encodedJson = json.encodeToString(original)
        val compressed = DataBackupAndOptimizationManager.compressGzip(encodedJson)
        assertTrue(compressed.size >= 2)
        assertEquals(0x1f.toByte(), compressed[0])
        assertEquals(0x8b.toByte(), compressed[1])

        val restoredJson = DataBackupAndOptimizationManager.decompressIfGzip(compressed)
        val decoded = json.decodeFromString<LeniFullBackup>(restoredJson)
        assertEquals(1, decoded.glucoseReadings.size)
        assertEquals(112.0, decoded.glucoseReadings.first().value, 0.01)
        assertEquals(1, decoded.meals.size)
        assertEquals(1, decoded.insulins.size)
        assertEquals("VETOED", decoded.insights.first().status)

        // Plain non-gzip JSON also passes through decompressIfGzip intact
        assertEquals(encodedJson, DataBackupAndOptimizationManager.decompressIfGzip(encodedJson.toByteArray()))
    }

    @Test
    fun `selectBackupsToDelete prunes excess and expired backups while preserving newest`() {
        val nowMs = 1_700_000_000_000L
        val dayMs = 86_400_000L
        val candidates = listOf(
            BackupFileCandidate("leni_backup_20261101_000000.json.gz", nowMs - 45 * dayMs, 1000L),
            BackupFileCandidate("leni_backup_20261110_000000.json.gz", nowMs - 20 * dayMs, 1000L),
            BackupFileCandidate("leni_backup_20261117_000000.json.gz", nowMs - 14 * dayMs, 1000L),
            BackupFileCandidate("leni_backup_20261124_000000.json.gz", nowMs - 7 * dayMs, 1000L),
            BackupFileCandidate("leni_backup_20261126_000000.json.gz", nowMs - 1 * dayMs, 1000L)
        )

        // Keep at most 3 backups and max age 30 days -> should keep 26, 24, 17 and delete 10 (index 3 >= 3) & 01 (age 45d > 30d & index 4)
        val toDelete = DataBackupAndOptimizationManager.selectBackupsToDelete(
            candidates = candidates,
            nowMs = nowMs,
            maxKeep = 3,
            maxAgeDays = 30,
            keepNewest = true
        )
        val deletedNames = toDelete.map { it.name }.toSet()
        assertEquals(2, deletedNames.size)
        assertTrue("leni_backup_20261101_000000.json.gz" in deletedNames)
        assertTrue("leni_backup_20261110_000000.json.gz" in deletedNames)
        assertFalse("leni_backup_20261126_000000.json.gz" in deletedNames)

        // Even if the single newest backup is older than maxAgeDays, keepNewest preserves it
        val onlyOld = listOf(
            BackupFileCandidate("leni_backup_20260101_000000.json.gz", nowMs - 90 * dayMs, 1000L)
        )
        val deleteSingle = DataBackupAndOptimizationManager.selectBackupsToDelete(
            candidates = onlyOld,
            nowMs = nowMs,
            maxKeep = 4,
            maxAgeDays = 30,
            keepNewest = true
        )
        assertTrue(deleteSingle.isEmpty())
        assertTrue(DataBackupAndOptimizationManager.isBackupFileName("leni_backup_20261126_120000.json.gz"))
        assertFalse(DataBackupAndOptimizationManager.isBackupFileName("unrelated.txt"))
    }

    @Test
    fun `topic normalization and veto matching block repeated vetoed topics`() {
        val vetoed = listOf(
            InsightEntity(
                id = 1L,
                title = "Pico pós-almoço",
                text = "Sua glicose costuma subir após o almoço.",
                ruleKey = "pico_pos_almoco",
                status = "VETOED"
            )
        )

        assertEquals("pico_pos_almoco", MetabolicRepositoryImpl.normalizeTopicKey("Pico Pós-Almoço!", "texto"))
        assertTrue(
            MetabolicRepositoryImpl.isInsightVetoed(
                vetoedList = vetoed,
                ruleKey = "pico_pos_almoco",
                text = "Outro texto"
            )
        )
        assertTrue(
            MetabolicRepositoryImpl.isInsightVetoed(
                vetoedList = vetoed,
                ruleKey = "alerta_vespertino",
                text = "Notado novo pico depois do almoco hoje."
            )
        )
        assertFalse(
            MetabolicRepositoryImpl.isInsightVetoed(
                vetoedList = vetoed,
                ruleKey = "tendencia_noturna",
                text = "Sua madrugada foi estável."
            )
        )
    }

    @Test
    fun `periodic AI insight payload parser handles JSON and plain text fallback`() {
        val jsonPayload = """
            ```json
            {"title":"Estabilidade noturna","topic_key":"estabilidade_noturna","type":"info","text":"Sua curva da madrugada permaneceu estável."}
            ```
        """.trimIndent()
        val parsed = MetabolicRepositoryImpl.parsePeriodicAiInsightPayload(jsonPayload, json)
        assertEquals("Estabilidade noturna", parsed.title)
        assertEquals("estabilidade_noturna", parsed.topic_key)
        assertEquals("info", parsed.type)
        assertEquals("Sua curva da madrugada permaneceu estável.", parsed.text)

        val plain = MetabolicRepositoryImpl.parsePeriodicAiInsightPayload("Glicemia média estável nas últimas 24h.", json)
        assertEquals("Glicemia média estável nas últimas 24h.", plain.text)
    }

    @Test
    fun `pattern engine assigns semantic ruleKeys and GeminiDirectService declares create_insight tool`() {
        val now = Instant.now()
        val learning = PatternEngine.getAllInsights(
            listOf(
                GlucoseReading(1L, now.minus(5, ChronoUnit.HOURS), 110.0, GlucoseTrend.STABLE),
                GlucoseReading(2L, now, 120.0, GlucoseTrend.STABLE)
            ),
            emptyList(),
            emptyList()
        )
        assertEquals("learning_mode", learning.first().ruleKey)

        val toolDefs = GeminiDirectService.buildToolDefinitions()
        val createInsightTool = toolDefs.firstOrNull { it.function.name == "create_insight" }
        assertTrue(createInsightTool != null)
        assertTrue(createInsightTool!!.function.parameters.toString().contains("topic_key"))
    }
}
