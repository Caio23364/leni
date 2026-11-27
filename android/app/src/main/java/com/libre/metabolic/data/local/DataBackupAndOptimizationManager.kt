package com.libre.metabolic.data.local

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import androidx.room.withTransaction
import com.libre.metabolic.BuildConfig
import com.libre.metabolic.data.local.db.ChatDao
import com.libre.metabolic.data.local.db.ChatMessageEntity
import com.libre.metabolic.data.local.db.ChatSessionEntity
import com.libre.metabolic.data.local.db.ContextEventDao
import com.libre.metabolic.data.local.db.ContextEventEntity
import com.libre.metabolic.data.local.db.GlucoseDao
import com.libre.metabolic.data.local.db.GlucoseEntity
import com.libre.metabolic.data.local.db.InsightDao
import com.libre.metabolic.data.local.db.InsightEntity
import com.libre.metabolic.data.local.db.InsulinDao
import com.libre.metabolic.data.local.db.InsulinEntity
import com.libre.metabolic.data.local.db.MealDao
import com.libre.metabolic.data.local.db.MealEntity
import com.libre.metabolic.data.local.db.MetabolicDatabase
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import javax.inject.Inject
import javax.inject.Singleton

@Serializable
data class GlucoseBackupDto(
    val timestampEpochMs: Long,
    val remoteId: Long = 0L,
    val value: Double,
    val trendArrow: String = "→",
    val isError: Boolean = false,
    val isCalibration: Boolean = false
)

@Serializable
data class MealBackupDto(
    val timestampEpochMs: Long,
    val carbsGrams: Double? = null,
    val description: String? = null,
    val source: String = "Manual"
)

@Serializable
data class InsulinBackupDto(
    val timestampEpochMs: Long,
    val units: Double? = null,
    val type: String,
    val source: String = "Manual"
)

@Serializable
data class ContextEventBackupDto(
    val timestampEpochMs: Long,
    val insightId: Long? = null,
    val eventType: String,
    val description: String? = null,
    val alertPrompt: String? = null
)

@Serializable
data class InsightBackupDto(
    val title: String? = null,
    val text: String,
    val type: String = "info",
    val source: String = "ai",
    val ruleKey: String = "",
    val patternInsightId: Long? = null,
    val optionsJson: String = "[]",
    val status: String = "ACTIVE",
    val chosenAction: String? = null,
    val feedbackNote: String? = null,
    val createdAtMs: Long,
    val updatedAtMs: Long,
    val expiresAtMs: Long? = null
)

@Serializable
data class ChatSessionBackupDto(
    val id: String,
    val title: String,
    val createdAtMs: Long,
    val updatedAtMs: Long
)

@Serializable
data class ChatMessageBackupDto(
    val id: String,
    val sessionId: String,
    val role: String,
    val content: String,
    val timestampMs: Long,
    val imageUri: String? = null,
    val executedToolsJson: String = "[]",
    val isLiveTranscript: Boolean = false
)

@Serializable
data class LeniFullBackup(
    val version: Int = 3,
    val createdAtMs: Long = System.currentTimeMillis(),
    val appVersion: String = BuildConfig.VERSION_NAME,
    val reason: String = "weekly",
    val settings: LeniSettingsBackup = LeniSettingsBackup(),
    val learnedMemories: List<LearnedMemoryEntry> = emptyList(),
    val glucoseReadings: List<GlucoseBackupDto> = emptyList(),
    val meals: List<MealBackupDto> = emptyList(),
    val insulins: List<InsulinBackupDto> = emptyList(),
    val contextEvents: List<ContextEventBackupDto> = emptyList(),
    val insights: List<InsightBackupDto> = emptyList(),
    val chatSessions: List<ChatSessionBackupDto> = emptyList(),
    val chatMessages: List<ChatMessageBackupDto> = emptyList()
)

data class StoredBackupInfo(
    val fileName: String,
    val createdAtMs: Long,
    val sizeBytes: Long
)

data class DbOptimizationResult(
    val beforeBytes: Long,
    val afterBytes: Long,
    val savedBytes: Long,
    val prunedGlucoseCount: Int,
    val prunedInsightCount: Int,
    val prunedOrphanMessagesCount: Int,
    val completedAtMs: Long
)

data class BackupPruneResult(
    val deletedCount: Int,
    val freedBytes: Long,
    val remainingCount: Int
)

data class MaintenanceRunResult(
    val optimization: DbOptimizationResult,
    val backup: StoredBackupInfo,
    val pruned: BackupPruneResult
)

internal data class BackupFileCandidate(
    val name: String,
    val timestampMs: Long,
    val sizeBytes: Long
)

@Singleton
class DataBackupAndOptimizationManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val database: MetabolicDatabase,
    private val glucoseDao: GlucoseDao,
    private val mealDao: MealDao,
    private val insulinDao: InsulinDao,
    private val contextEventDao: ContextEventDao,
    private val insightDao: InsightDao,
    private val chatDao: ChatDao,
    private val preferencesManager: PreferencesManager,
    private val settingsBackupManager: SettingsBackupManager,
    private val json: Json
) {
    companion object {
        private const val BACKUPS_DIR_NAME = "backups"
        private const val BACKUP_PREFIX = "leni_backup_"
        private const val BACKUP_EXT_GZ = ".json.gz"
        private const val BACKUP_EXT_JSON = ".json"
        private const val MAX_BACKUP_AGE_DAYS = 30
        private const val DAY_MS = 86_400_000L
        private const val MAX_DECOMPRESSED_BYTES = 50 * 1024 * 1024

        private val fileStampFormatter: DateTimeFormatter = DateTimeFormatter
            .ofPattern("yyyyMMdd_HHmmss")
            .withZone(ZoneId.systemDefault())

        fun isBackupFileName(name: String): Boolean {
            return name.startsWith(BACKUP_PREFIX) &&
                (name.endsWith(BACKUP_EXT_GZ) || name.endsWith(BACKUP_EXT_JSON))
        }

        fun compressGzip(rawText: String): ByteArray {
            val out = ByteArrayOutputStream()
            GZIPOutputStream(out).use { gzip ->
                gzip.write(rawText.toByteArray(Charsets.UTF_8))
            }
            return out.toByteArray()
        }

        fun decompressIfGzip(bytes: ByteArray): String {
            val isGzip = bytes.size >= 2 &&
                bytes[0] == 0x1f.toByte() &&
                bytes[1] == 0x8b.toByte()
            return if (isGzip) {
                GZIPInputStream(ByteArrayInputStream(bytes)).use { gzip ->
                    val out = ByteArrayOutputStream()
                    val buffer = ByteArray(8192)
                    var total = 0
                    while (true) {
                        val read = gzip.read(buffer)
                        if (read == -1) break
                        total += read
                        if (total > MAX_DECOMPRESSED_BYTES) {
                            throw IllegalArgumentException(
                                "Backup excede o limite seguro de ${MAX_DECOMPRESSED_BYTES / (1024 * 1024)} MB após descompressão."
                            )
                        }
                        out.write(buffer, 0, read)
                    }
                    out.toString(Charsets.UTF_8.name())
                }
            } else {
                if (bytes.size > MAX_DECOMPRESSED_BYTES) {
                    throw IllegalArgumentException(
                        "Backup excede o limite seguro de ${MAX_DECOMPRESSED_BYTES / (1024 * 1024)} MB."
                    )
                }
                bytes.toString(Charsets.UTF_8)
            }
        }

        internal fun selectBackupsToDelete(
            candidates: List<BackupFileCandidate>,
            nowMs: Long,
            maxKeep: Int,
            maxAgeDays: Int,
            keepNewest: Boolean = true
        ): List<BackupFileCandidate> {
            val safeKeep = maxKeep.coerceAtLeast(1)
            val maxAgeMs = maxAgeDays.coerceAtLeast(1).toLong() * DAY_MS
            val sorted = candidates.sortedWith(
                compareByDescending<BackupFileCandidate> { it.timestampMs }
                    .thenByDescending { it.name }
            )
            return sorted.filterIndexed { index, item ->
                if (keepNewest && index == 0) {
                    false
                } else {
                    val overCount = index >= safeKeep
                    val expired = (nowMs - item.timestampMs) > maxAgeMs
                    overCount || expired
                }
            }
        }
    }

    private fun getBackupsDir(): File =
        File(context.filesDir, BACKUPS_DIR_NAME).apply { mkdirs() }

    private fun measureDatabaseTotalBytes(): Long {
        val dbName = database.openHelper.databaseName ?: "metabolic_intelligence.db"
        val dbFile = context.getDatabasePath(dbName)
        val walFile = File("${dbFile.path}-wal")
        val shmFile = File("${dbFile.path}-shm")
        return (if (dbFile.exists()) dbFile.length() else 0L) +
            (if (walFile.exists()) walFile.length() else 0L) +
            (if (shmFile.exists()) shmFile.length() else 0L)
    }

    suspend fun optimizeDatabase(): Result<DbOptimizationResult> = withContext(Dispatchers.IO) {
        runCatching {
            val nowMs = System.currentTimeMillis()
            val beforeBytes = measureDatabaseTotalBytes()

            val cutoff365d = Instant.ofEpochMilli(nowMs).minus(365, ChronoUnit.DAYS).toEpochMilli()
            val cutoffTransient7d = Instant.ofEpochMilli(nowMs).minus(7, ChronoUnit.DAYS).toEpochMilli()
            val cutoffResolved90d = Instant.ofEpochMilli(nowMs).minus(90, ChronoUnit.DAYS).toEpochMilli()

            val prunedGlucose = glucoseDao.deleteOlderThan(cutoff365d)

            val prunedTransientInsights = insightDao.deleteExpiredTransient(cutoffTransient7d)
            val prunedOldInsights = insightDao.deleteOldResolved(cutoffResolved90d)
            val prunedOrphans = chatDao.deleteOrphanedMessages()

            val sqlDb = database.openHelper.writableDatabase
            sqlDb.query("PRAGMA wal_checkpoint(TRUNCATE)").use { it.moveToFirst() }
            runCatching {
                sqlDb.execSQL("INSERT INTO taco_chunks_fts(taco_chunks_fts) VALUES('optimize')")
            }
            sqlDb.execSQL("ANALYZE")
            sqlDb.execSQL("VACUUM")
            sqlDb.query("PRAGMA wal_checkpoint(TRUNCATE)").use { it.moveToFirst() }

            val afterBytes = measureDatabaseTotalBytes()
            val savedBytes = (beforeBytes - afterBytes).coerceAtLeast(0L)
            preferencesManager.recordDbOptimizationRun(nowMs, savedBytes)

            DbOptimizationResult(
                beforeBytes = beforeBytes,
                afterBytes = afterBytes,
                savedBytes = savedBytes,
                prunedGlucoseCount = prunedGlucose,
                prunedInsightCount = prunedTransientInsights + prunedOldInsights,
                prunedOrphanMessagesCount = prunedOrphans,
                completedAtMs = nowMs
            )
        }
    }

    suspend fun createFullBackup(reason: String = "weekly"): Result<StoredBackupInfo> =
        withContext(Dispatchers.IO) {
            runCatching {
                val nowMs = System.currentTimeMillis()
                val settingsSnapshot = settingsBackupManager.buildSettingsSnapshot()
                val memories = preferencesManager.getLearnedMemoryEntries()
                val readings = glucoseDao.getAllReadings().map {
                    GlucoseBackupDto(
                        timestampEpochMs = it.timestampEpochMs,
                        remoteId = it.remoteId,
                        value = it.value,
                        trendArrow = it.trendArrow,
                        isError = it.isError,
                        isCalibration = it.isCalibration
                    )
                }
                val meals = mealDao.getAllMeals().map {
                    MealBackupDto(
                        timestampEpochMs = it.timestampEpochMs,
                        carbsGrams = it.carbsGrams,
                        description = it.description,
                        source = it.source
                    )
                }
                val insulins = insulinDao.getAllInsulins().map {
                    InsulinBackupDto(
                        timestampEpochMs = it.timestampEpochMs,
                        units = it.units,
                        type = it.type,
                        source = it.source
                    )
                }
                val contexts = contextEventDao.getAllEvents().map {
                    ContextEventBackupDto(
                        timestampEpochMs = it.timestampEpochMs,
                        insightId = it.insightId,
                        eventType = it.eventType,
                        description = it.description,
                        alertPrompt = it.alertPrompt
                    )
                }
                val insights = insightDao.getAllInsights().map {
                    InsightBackupDto(
                        title = it.title,
                        text = it.text,
                        type = it.type,
                        source = it.source,
                        ruleKey = it.ruleKey,
                        patternInsightId = it.patternInsightId,
                        optionsJson = it.optionsJson,
                        status = it.status,
                        chosenAction = it.chosenAction,
                        feedbackNote = it.feedbackNote,
                        createdAtMs = it.createdAtMs,
                        updatedAtMs = it.updatedAtMs,
                        expiresAtMs = it.expiresAtMs
                    )
                }
                val sessions = chatDao.getAllSessions().map {
                    ChatSessionBackupDto(
                        id = it.id,
                        title = it.title,
                        createdAtMs = it.createdAtMs,
                        updatedAtMs = it.updatedAtMs
                    )
                }
                val messages = chatDao.getAllMessages().map {
                    ChatMessageBackupDto(
                        id = it.id,
                        sessionId = it.sessionId,
                        role = it.role,
                        content = it.content,
                        timestampMs = it.timestampMs,
                        imageUri = it.imageUri,
                        executedToolsJson = it.executedToolsJson,
                        isLiveTranscript = it.isLiveTranscript
                    )
                }

                val payload = LeniFullBackup(
                    version = 3,
                    createdAtMs = nowMs,
                    appVersion = BuildConfig.VERSION_NAME,
                    reason = reason,
                    settings = settingsSnapshot,
                    learnedMemories = memories,
                    glucoseReadings = readings,
                    meals = meals,
                    insulins = insulins,
                    contextEvents = contexts,
                    insights = insights,
                    chatSessions = sessions,
                    chatMessages = messages
                )

                val serialized = json.encodeToString(payload)
                val gzipped = compressGzip(serialized)

                val dir = getBackupsDir()
                val stamp = fileStampFormatter.format(Instant.ofEpochMilli(nowMs))
                var fileName = "$BACKUP_PREFIX${stamp}$BACKUP_EXT_GZ"
                var targetFile = File(dir, fileName)
                if (targetFile.exists()) {
                    fileName = "$BACKUP_PREFIX${stamp}_${nowMs % 1000}$BACKUP_EXT_GZ"
                    targetFile = File(dir, fileName)
                }

                val tmpFile = File(dir, "$fileName.tmp")
                tmpFile.writeBytes(gzipped)
                if (!tmpFile.renameTo(targetFile)) {
                    tmpFile.copyTo(targetFile, overwrite = true)
                    tmpFile.delete()
                }
                targetFile.setLastModified(nowMs)

                val sizeBytes = targetFile.length()
                preferencesManager.recordBackupRun(nowMs, sizeBytes)

                StoredBackupInfo(
                    fileName = targetFile.name,
                    createdAtMs = nowMs,
                    sizeBytes = sizeBytes
                )
            }
        }

    suspend fun pruneOldBackups(
        maxKeep: Int? = null,
        maxAgeDays: Int = MAX_BACKUP_AGE_DAYS,
        keepNewest: Boolean = true
    ): Result<BackupPruneResult> = withContext(Dispatchers.IO) {
        runCatching {
            val nowMs = System.currentTimeMillis()
            val dir = getBackupsDir()

            // Remove stale unfinished temp files older than 1 hour
            dir.listFiles { _, name -> name.endsWith(".tmp") }
                ?.filter { (nowMs - it.lastModified()) > 3_600_000L }
                ?.forEach { it.delete() }

            val keepLimit = (maxKeep ?: preferencesManager.getBackupRetentionCount()).coerceAtLeast(1)
            val files = dir.listFiles { f -> f.isFile && isBackupFileName(f.name) }?.toList().orEmpty()
            val candidates = files.map { f ->
                BackupFileCandidate(
                    name = f.name,
                    timestampMs = f.lastModified(),
                    sizeBytes = f.length()
                )
            }

            val toDelete = selectBackupsToDelete(
                candidates = candidates,
                nowMs = nowMs,
                maxKeep = keepLimit,
                maxAgeDays = maxAgeDays,
                keepNewest = keepNewest
            )
            var deletedCount = 0
            var freedBytes = 0L
            for (victim in toDelete) {
                val f = File(dir, victim.name)
                val len = f.length()
                if (f.delete()) {
                    deletedCount++
                    freedBytes += len
                }
            }
            val remaining = dir.listFiles { f -> f.isFile && isBackupFileName(f.name) }?.size ?: 0
            BackupPruneResult(
                deletedCount = deletedCount,
                freedBytes = freedBytes,
                remainingCount = remaining
            )
        }
    }

    suspend fun runWeeklyMaintenance(keepOnlyLatest: Boolean = false): Result<MaintenanceRunResult> =
        withContext(Dispatchers.IO) {
            runCatching {
                val optimization = optimizeDatabase().getOrThrow()
                val backup = createFullBackup(reason = if (keepOnlyLatest) "manual" else "weekly").getOrThrow()
                val maxKeep = if (keepOnlyLatest) 1 else preferencesManager.getBackupRetentionCount()
                val pruned = pruneOldBackups(maxKeep = maxKeep, keepNewest = true).getOrThrow()
                MaintenanceRunResult(
                    optimization = optimization,
                    backup = backup,
                    pruned = pruned
                )
            }
        }

    suspend fun listStoredBackups(): List<StoredBackupInfo> = withContext(Dispatchers.IO) {
        val dir = getBackupsDir()
        dir.listFiles { f -> f.isFile && isBackupFileName(f.name) }
            ?.map { f ->
                StoredBackupInfo(
                    fileName = f.name,
                    createdAtMs = f.lastModified(),
                    sizeBytes = f.length()
                )
            }
            ?.sortedByDescending { it.createdAtMs }
            .orEmpty()
    }

    suspend fun deleteBackupFile(fileName: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val safeName = File(fileName).name
            if (!isBackupFileName(safeName)) {
                throw IllegalArgumentException("Arquivo de backup inválido.")
            }
            val target = File(getBackupsDir(), safeName)
            if (target.exists() && !target.delete()) {
                throw IllegalStateException("Não foi possível excluir $safeName.")
            }
            Unit
        }
    }

    suspend fun shareBackupFile(fileName: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val safeName = File(fileName).name
            if (!isBackupFileName(safeName)) {
                throw IllegalArgumentException("Arquivo de backup inválido.")
            }
            val file = File(getBackupsDir(), safeName)
            if (!file.exists()) {
                throw IllegalStateException("Backup não encontrado.")
            }
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            val mime = if (safeName.endsWith(BACKUP_EXT_GZ)) "application/gzip" else "application/json"
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = mime
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            withContext(Dispatchers.Main) {
                context.startActivity(Intent.createChooser(intent, "Compartilhar Backup do Leni").apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                })
            }
        }
    }

    suspend fun restoreFromStoredBackup(fileName: String): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val safeName = File(fileName).name
            if (!isBackupFileName(safeName)) {
                throw IllegalArgumentException("Arquivo de backup inválido.")
            }
            val file = File(getBackupsDir(), safeName)
            if (!file.exists()) {
                throw IllegalStateException("Backup não encontrado.")
            }
            importFromBytes(file.readBytes()).getOrThrow()
        }
    }

    suspend fun importFromBytes(bytes: ByteArray): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val rawJson = decompressIfGzip(bytes)
            if (rawJson.contains("\"glucoseReadings\"") || rawJson.contains("\"settings\"")) {
                val full = json.decodeFromString<LeniFullBackup>(rawJson)
                settingsBackupManager.applySettingsSnapshot(full.settings)
                if (full.learnedMemories.isNotEmpty()) {
                    preferencesManager.mergeLearnedMemories(full.learnedMemories)
                }

                var restoredGlucose = 0
                var restoredMeals = 0
                var restoredInsulins = 0
                var restoredEvents = 0
                var restoredInsights = 0
                var restoredChats = 0

                database.withTransaction {
                    if (full.glucoseReadings.isNotEmpty()) {
                        val entities = full.glucoseReadings.map {
                            GlucoseEntity(
                                timestampEpochMs = it.timestampEpochMs,
                                remoteId = it.remoteId,
                                value = it.value,
                                trendArrow = it.trendArrow,
                                isError = it.isError,
                                isCalibration = it.isCalibration
                            )
                        }
                        entities.chunked(500).forEach { batch ->
                            glucoseDao.insertAll(batch)
                        }
                        restoredGlucose = entities.size
                    }

                    if (full.meals.isNotEmpty()) {
                        val existingKeys = mealDao.getAllMeals()
                            .map { "${it.timestampEpochMs}|${it.carbsGrams ?: -1.0}|${it.description.orEmpty()}" }
                            .toHashSet()
                        val toInsert = full.meals.filter {
                            existingKeys.add("${it.timestampEpochMs}|${it.carbsGrams ?: -1.0}|${it.description.orEmpty()}")
                        }.map {
                            MealEntity(
                                timestampEpochMs = it.timestampEpochMs,
                                carbsGrams = it.carbsGrams,
                                description = it.description,
                                source = it.source
                            )
                        }
                        if (toInsert.isNotEmpty()) {
                            mealDao.insertAll(toInsert)
                            restoredMeals = toInsert.size
                        }
                    }

                    if (full.insulins.isNotEmpty()) {
                        val existingKeys = insulinDao.getAllInsulins()
                            .map { "${it.timestampEpochMs}|${it.units ?: -1.0}|${it.type}" }
                            .toHashSet()
                        val toInsert = full.insulins.filter {
                            existingKeys.add("${it.timestampEpochMs}|${it.units ?: -1.0}|${it.type}")
                        }.map {
                            InsulinEntity(
                                timestampEpochMs = it.timestampEpochMs,
                                units = it.units,
                                type = it.type,
                                source = it.source
                            )
                        }
                        if (toInsert.isNotEmpty()) {
                            insulinDao.insertAll(toInsert)
                            restoredInsulins = toInsert.size
                        }
                    }

                    if (full.contextEvents.isNotEmpty()) {
                        val existingKeys = contextEventDao.getAllEvents()
                            .map { "${it.timestampEpochMs}|${it.eventType}|${it.description.orEmpty()}" }
                            .toHashSet()
                        val toInsert = full.contextEvents.filter {
                            existingKeys.add("${it.timestampEpochMs}|${it.eventType}|${it.description.orEmpty()}")
                        }.map {
                            ContextEventEntity(
                                timestampEpochMs = it.timestampEpochMs,
                                insightId = it.insightId,
                                eventType = it.eventType,
                                description = it.description,
                                alertPrompt = it.alertPrompt
                            )
                        }
                        if (toInsert.isNotEmpty()) {
                            contextEventDao.insertAll(toInsert)
                            restoredEvents = toInsert.size
                        }
                    }

                    if (full.insights.isNotEmpty()) {
                        val existingKeys = insightDao.getAllInsights()
                            .map { "${it.source}|${it.ruleKey}|${it.createdAtMs}|${it.text}" }
                            .toHashSet()
                        val toInsert = full.insights.filter {
                            existingKeys.add("${it.source}|${it.ruleKey}|${it.createdAtMs}|${it.text}")
                        }.map {
                            InsightEntity(
                                title = it.title,
                                text = it.text,
                                type = it.type,
                                source = it.source,
                                ruleKey = it.ruleKey,
                                patternInsightId = it.patternInsightId,
                                optionsJson = it.optionsJson,
                                status = it.status,
                                chosenAction = it.chosenAction,
                                feedbackNote = it.feedbackNote,
                                createdAtMs = it.createdAtMs,
                                updatedAtMs = it.updatedAtMs,
                                expiresAtMs = it.expiresAtMs
                            )
                        }
                        if (toInsert.isNotEmpty()) {
                            insightDao.insertAll(toInsert)
                            restoredInsights = toInsert.size
                        }
                    }

                    for (session in full.chatSessions) {
                        val inserted = chatDao.insertSessionIfAbsent(
                            ChatSessionEntity(
                                id = session.id,
                                title = session.title,
                                createdAtMs = session.createdAtMs,
                                updatedAtMs = session.updatedAtMs
                            )
                        )
                        if (inserted != -1L) restoredChats++
                    }
                    for (msg in full.chatMessages) {
                        chatDao.insertMessageIfAbsent(
                            ChatMessageEntity(
                                id = msg.id,
                                sessionId = msg.sessionId,
                                role = msg.role,
                                content = msg.content,
                                timestampMs = msg.timestampMs,
                                imageUri = msg.imageUri,
                                executedToolsJson = msg.executedToolsJson,
                                isLiveTranscript = msg.isLiveTranscript
                            )
                        )
                    }
                }

                "Backup completo restaurado: $restoredGlucose leituras, $restoredMeals refeições, $restoredInsulins insulinas, $restoredEvents eventos, $restoredInsights insights e $restoredChats conversas."
            } else {
                settingsBackupManager.importFromJson(rawJson).getOrThrow()
                "Configurações importadas com sucesso!"
            }
        }
    }
}
