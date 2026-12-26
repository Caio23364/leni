package com.libre.metabolic.data.repository

import android.content.Context
import com.libre.metabolic.data.health.HealthConnectManager
import com.libre.metabolic.data.health.HealthConnectSyncSummary
import com.libre.metabolic.data.local.PreferencesManager
import com.libre.metabolic.widget.GlucoseGlanceWidget
import com.libre.metabolic.worker.AlertNotifier
import dagger.hilt.android.qualifiers.ApplicationContext
import com.libre.metabolic.data.local.TacoKnowledgeBase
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
import com.libre.metabolic.data.local.db.MetabolicProfileEntity
import com.libre.metabolic.data.local.db.ProfileDao
import com.libre.metabolic.data.remote.GeminiDirectService
import com.libre.metabolic.data.remote.LibreDirectClient
import com.libre.metabolic.data.remote.NightscoutDirectClient
import com.libre.metabolic.data.remote.OpenFoodFactsClient
import com.libre.metabolic.data.remote.ToolExecutionResult
import com.libre.metabolic.domain.engine.AnalyticsEngine
import com.libre.metabolic.domain.engine.PatternEngine
import com.libre.metabolic.domain.model.ActiveInsulin
import com.libre.metabolic.domain.model.ChartData
import com.libre.metabolic.domain.model.ChatMessage
import com.libre.metabolic.domain.model.ChatReply
import com.libre.metabolic.domain.model.ChatSession
import com.libre.metabolic.domain.model.DashboardState
import com.libre.metabolic.domain.model.GlucoseReading
import com.libre.metabolic.domain.model.GlucoseTrend
import com.libre.metabolic.domain.model.InsightActionReceipt
import com.libre.metabolic.domain.model.InsightDecision
import com.libre.metabolic.domain.model.InsightItem
import com.libre.metabolic.domain.model.InsulinCatalog
import com.libre.metabolic.domain.model.InsulinCatalogEntry
import com.libre.metabolic.domain.model.InsulinCategory
import com.libre.metabolic.domain.model.InsulinConsumptionReport
import com.libre.metabolic.domain.model.InsulinMarker
import com.libre.metabolic.domain.model.MealMarker
import com.libre.metabolic.domain.model.MetabolicProfile
import com.libre.metabolic.domain.model.TimelineEvent
import com.libre.metabolic.domain.model.VetoedInsightInfo
import com.libre.metabolic.domain.repository.MetabolicRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.io.File
import java.text.Normalizer
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

@Serializable
internal data class PeriodicInsightPayload(
    val title: String? = null,
    val topic_key: String? = null,
    val type: String? = null,
    val text: String = ""
)

@Singleton
class MetabolicRepositoryImpl @Inject constructor(
    @ApplicationContext private val appContext: Context,
    private val glucoseDao: GlucoseDao,
    private val mealDao: MealDao,
    private val insulinDao: InsulinDao,
    private val contextEventDao: ContextEventDao,
    private val insightDao: InsightDao,
    private val profileDao: ProfileDao,
    private val chatDao: ChatDao,
    private val healthConnectManager: HealthConnectManager,
    private val preferencesManager: PreferencesManager,
    private val geminiDirectService: GeminiDirectService,
    private val libreDirectClient: LibreDirectClient,
    private val nightscoutDirectClient: NightscoutDirectClient,
    private val openFoodFactsClient: OpenFoodFactsClient,
    private val tacoKnowledgeBase: TacoKnowledgeBase,
    private val alertNotifier: AlertNotifier,
    private val json: Json
) : MetabolicRepository {

    companion object {
        private val RECURRING_PATTERN_IDS = setOf(0L, 1L, 888001L, 888002L, 888003L, 999999L)
        private const val RECURRING_COOLDOWN_MS = 24L * 60L * 60L * 1000L

        fun normalizeTopicKey(rawTopic: String?, fallbackText: String): String {
            val base = rawTopic?.trim().takeIf { !it.isNullOrBlank() }
                ?: fallbackText.trim().split(Regex("\\s+")).take(6).joinToString("_")
            val ascii = Normalizer.normalize(base.lowercase(), Normalizer.Form.NFD)
                .replace("\\p{InCombiningDiacriticalMarks}+".toRegex(), "")
            return ascii
                .replace(Regex("[^a-z0-9]+"), "_")
                .trim('_')
                .take(48)
                .ifBlank { "ai_insight" }
        }

        fun normalizeTextKey(raw: String): String {
            val ascii = Normalizer.normalize(raw.trim().lowercase(), Normalizer.Form.NFD)
                .replace("\\p{InCombiningDiacriticalMarks}+".toRegex(), "")
            return ascii.replace(Regex("\\s+"), " ").trim()
        }

        fun isInsightVetoed(
            vetoedList: List<InsightEntity>,
            ruleKey: String,
            text: String,
            title: String? = null
        ): Boolean {
            if (vetoedList.isEmpty()) return false
            val normRule = normalizeTopicKey(ruleKey, text)
            val normText = normalizeTextKey(text)
            val normTitle = normalizeTextKey(title.orEmpty())
            val combined = "$normTitle $normText".trim()

            return vetoedList.any { veto ->
                val vetoRule = veto.ruleKey.trim()
                val vetoText = normalizeTextKey(veto.text)
                if (vetoRule.isNotBlank() && vetoRule.equals(normRule, ignoreCase = true)) {
                    return@any true
                }
                if (vetoText.isNotBlank() && vetoText == normText) {
                    return@any true
                }
                if (vetoRule.length >= 6) {
                    val tokens = vetoRule.split('_').filter { it.length >= 4 }
                    if (tokens.size >= 2 && tokens.all { combined.contains(it) }) {
                        return@any true
                    }
                }
                false
            }
        }

        internal fun parsePeriodicAiInsightPayload(rawText: String, json: Json): PeriodicInsightPayload {
            val cleaned = rawText.trim()
                .removePrefix("```json")
                .removePrefix("```")
                .removeSuffix("```")
                .trim()
            val parsed = runCatching { json.decodeFromString<PeriodicInsightPayload>(cleaned) }.getOrNull()
            return if (parsed != null && parsed.text.isNotBlank()) {
                parsed
            } else {
                PeriodicInsightPayload(text = cleaned)
            }
        }
    }

    private val timeFormatter = DateTimeFormatter.ofPattern("HH:mm")
        .withZone(ZoneId.systemDefault())

    override fun observeLatestReadings(): Flow<List<GlucoseReading>> {
        return glucoseDao.observeAll().map { entities ->
            entities.map { it.toDomain() }
        }
    }

    override fun observeActiveInsightsSignal(): Flow<Int> {
        return insightDao.observeActiveInsights().map { list ->
            list.fold(list.size) { acc, item -> 31 * acc + item.id.toInt() + item.updatedAtMs.toInt() }
        }
    }

    override fun observeVetoedInsights(): Flow<List<VetoedInsightInfo>> {
        return insightDao.observeVetoedInsights().map { list ->
            list.map {
                VetoedInsightInfo(
                    id = it.id,
                    title = it.title,
                    text = it.text,
                    ruleKey = it.ruleKey,
                    source = it.source,
                    updatedAtMs = it.updatedAtMs
                )
            }
        }
    }

    override suspend fun getDashboard(): Result<DashboardState> = withContext(Dispatchers.IO) {
        runCatching {
            coroutineScope {
                val regimen = preferencesManager.getInsulinRegimen()
                val diaHours = ((regimen.rapidDurationMinutes / 60) + 1).coerceAtLeast(4).toLong()
                val fourteenDaysAgo = Instant.now().minus(14, ChronoUnit.DAYS).toEpochMilli()
                val diaWindowAgo = Instant.now().minus(diaHours, ChronoUnit.HOURS).toEpochMilli()
                val startOfDayMs = LocalDate.now().atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()

                val allReadingsDeferred = async { glucoseDao.getAllValidReadingsSince(fourteenDaysAgo).map { it.toDomain() } }
                val recentInsulinsDeferred = async { insulinDao.getInsulinsSince(diaWindowAgo).map { it.toDomain() } }
                val todayMealsDeferred = async { mealDao.getMealsSince(startOfDayMs).map { it.toDomain() } }
                val todayInsulinsDeferred = async { insulinDao.getInsulinsSince(startOfDayMs).map { it.toDomain() } }
                val profileDeferred = async { profileDao.getProfile() ?: MetabolicProfileEntity().also { profileDao.upsert(it) } }

                val allReadings = allReadingsDeferred.await()
                val cgmReadings = allReadings.filter { !it.isCalibration }
                // If user has no CGM sensor connected, use capillary readings seamlessly
                val readings = cgmReadings.ifEmpty { allReadings }
                val recentInsulins = recentInsulinsDeferred.await()
                val todayMeals = todayMealsDeferred.await()
                val todayInsulins = todayInsulinsDeferred.await()
                val profileEntity = profileDeferred.await()

                DashboardState(
                    metrics = AnalyticsEngine.calculateMetrics(
                        glucoseValues = readings.map { it.value },
                        targetMin = profileEntity.targetMin,
                        targetMax = profileEntity.targetMax
                    ),
                    advancedMetrics = AnalyticsEngine.calculateAdvancedMetrics(
                        readings = readings,
                        todayMeals = todayMeals,
                        todayInsulins = todayInsulins,
                        targetMin = profileEntity.targetMin,
                        targetMax = profileEntity.targetMax
                    ),
                    lagTime = AnalyticsEngine.checkLagTime(readings.takeLast(12)),
                    activeInsulin = AnalyticsEngine.calculateActiveInsulin(
                        insulins = recentInsulins,
                        diaMinutes = regimen.rapidDurationMinutes.toDouble(),
                        insulinName = regimen.rapidName,
                        rapidFraction = regimen.rapidFraction
                    ),
                    profile = MetabolicProfile(
                        targetMin = profileEntity.targetMin,
                        targetMax = profileEntity.targetMax,
                        age = profileEntity.age,
                        weight = profileEntity.weight,
                        heightCm = profileEntity.heightCm
                    )
                )
            }
        }
    }

    override suspend fun getActiveInsulin(): Result<ActiveInsulin> = withContext(Dispatchers.IO) {
        runCatching {
            val regimen = preferencesManager.getInsulinRegimen()
            val diaHours = ((regimen.rapidDurationMinutes / 60) + 1).coerceAtLeast(4).toLong()
            val diaWindowAgo = Instant.now().minus(diaHours, ChronoUnit.HOURS).toEpochMilli()
            val recentInsulins = insulinDao.getInsulinsSince(diaWindowAgo).map { it.toDomain() }
            AnalyticsEngine.calculateActiveInsulin(
                insulins = recentInsulins,
                diaMinutes = regimen.rapidDurationMinutes.toDouble(),
                insulinName = regimen.rapidName,
                rapidFraction = regimen.rapidFraction
            )
        }
    }

    override suspend fun getInsulinConsumption(): Result<InsulinConsumptionReport> = withContext(Dispatchers.IO) {
        runCatching {
            val regimen = preferencesManager.getInsulinRegimen()
            val nowMs = System.currentTimeMillis()
            val thirtyDaysAgo = Instant.ofEpochMilli(nowMs).minus(30, ChronoUnit.DAYS).toEpochMilli()
            val maxLookback = Instant.ofEpochMilli(nowMs).minus(180, ChronoUnit.DAYS).toEpochMilli()
            val earliestOpened = listOf(regimen.rapidContainerOpenedAtMs, regimen.basalContainerOpenedAtMs)
                .filter { it in maxLookback..nowMs }
                .minOrNull()
            val querySince = if (earliestOpened != null) minOf(thirtyDaysAgo, earliestOpened) else thirtyDaysAgo
            val insulins = insulinDao.getInsulinsSince(querySince).map { it.toDomain() }
            AnalyticsEngine.calculateInsulinConsumption(insulins = insulins, regimen = regimen, nowMs = nowMs)
        }
    }

    override suspend fun getChartData(): Result<ChartData> = withContext(Dispatchers.IO) {
        runCatching {
            coroutineScope {
                val regimen = preferencesManager.getInsulinRegimen()
                val since7d = Instant.now().minus(7, ChronoUnit.DAYS).toEpochMilli()
                val readingsDeferred = async { glucoseDao.getAllValidReadingsSince(since7d).map { it.toDomain() } }
                val insulinsDeferred = async { insulinDao.getInsulinsSince(since7d).map { it.toDomain() } }
                val mealsDeferred = async { mealDao.getMealsSince(since7d).map { it.toDomain() } }

                val readings = readingsDeferred.await()
                val insulins = insulinsDeferred.await()
                val meals = mealsDeferred.await()

                val prediction = if (readings.size >= 2) {
                    val latest = readings.last()
                    val cgmOnly = readings.filter { !it.isCalibration }
                    val rocSource = if (cgmOnly.size >= 2 && !latest.isCalibration) cgmOnly else readings
                    val recentMetrics = AnalyticsEngine.calculateMetrics(rocSource.takeLast(12).map { it.value })
                    val roc = AnalyticsEngine.checkLagTime(rocSource.takeLast(12)).rateOfChange
                    AnalyticsEngine.generatePredictionCloud(
                        lastTimestamp = latest.timestamp,
                        lastVal = latest.value,
                        cv = recentMetrics.cv,
                        rateOfChange = roc
                    )
                } else {
                    emptyList()
                }

                ChartData(
                    history = readings,
                    prediction = prediction,
                    insulins = insulins,
                    meals = meals,
                    rapidDurationMinutes = regimen.rapidDurationMinutes,
                    basalDurationHours = regimen.basalDurationHours,
                    rapidInsulinName = regimen.rapidName,
                    basalInsulinName = regimen.basalName
                )
            }
        }
    }

    override suspend fun getInsights(): Result<List<InsightItem>> = withContext(Dispatchers.IO) {
        runCatching {
            coroutineScope {
                val uiConfig = preferencesManager.getUiCustomization()
                if (!uiConfig.patternInsightsModuleEnabled) {
                    return@coroutineScope emptyList()
                }
                val nowMs = System.currentTimeMillis()
                val since72h = Instant.ofEpochMilli(nowMs).minus(72, ChronoUnit.HOURS).toEpochMilli()

                val activeAiDeferred = async { insightDao.getActiveInsights() }
                val vetoedDeferred = async { insightDao.getVetoedInsights() }
                val suppressionsDeferred = async { insightDao.getActiveSuppressions(nowMs) }
                val glucoseDeferred = async { glucoseDao.getAllValidReadingsSince(since72h).map { it.toDomain() } }
                val mealsDeferred = async { mealDao.getMealsSince(since72h).map { it.toDomain() } }
                val insulinsDeferred = async { insulinDao.getInsulinsSince(since72h).map { it.toDomain() } }
                val hcEnabled = preferencesManager.healthConnectEnabledFlow.first()
                val physioDeferred = async {
                    if (hcEnabled) healthConnectManager.readPhysiologicalContext(24)
                    else com.libre.metabolic.data.health.PhysiologicalContext()
                }

                val vetoedList = vetoedDeferred.await()
                val vetoedRules = vetoedList.map { it.ruleKey.lowercase() }.filter { it.isNotBlank() }.toSet()
                val suppressedPatternIds = suppressionsDeferred.await()
                    .filter { it.source == "pattern" && it.patternInsightId != null }
                    .mapNotNull { it.patternInsightId }
                    .toSet()

                val aiItems = activeAiDeferred.await()
                    .filterNot { isInsightVetoed(vetoedList, it.ruleKey, it.text, it.title) }
                    .map { it.toDomainInsight() }

                val rawPatternInsights = PatternEngine.getAllInsights(
                    glucose = glucoseDeferred.await(),
                    meals = mealsDeferred.await(),
                    insulins = insulinsDeferred.await(),
                    physio = physioDeferred.await()
                )
                val filteredPatternInsights = rawPatternInsights.filterNot { item ->
                    val ruleVetoed = item.ruleKey.isNotBlank() && item.ruleKey.lowercase() in vetoedRules
                    val instanceSuppressed = item.id in suppressedPatternIds
                    ruleVetoed || instanceSuppressed
                }

                aiItems + filteredPatternInsights
            }
        }
    }

    override suspend fun respondToInsight(
        insight: InsightItem,
        decision: InsightDecision,
        chosenOption: String?,
        note: String?
    ): Result<InsightActionReceipt> = withContext(Dispatchers.IO) {
        runCatching {
            val nowMs = System.currentTimeMillis()
            val statusStr = decision.name
            val chosenLabel = when (decision) {
                InsightDecision.ACCEPTED -> chosenOption?.trim()?.takeIf { it.isNotBlank() } ?: "👍 Ok"
                InsightDecision.DENIED -> chosenOption?.trim()?.takeIf { it.isNotBlank() } ?: "❌ Negado"
                InsightDecision.VETOED -> "🚫 Vetado"
                InsightDecision.CANCELLED -> "Cancelado"
            }
            val expiresAtMs = when {
                decision == InsightDecision.VETOED -> null
                insight.storageId == null && insight.id in RECURRING_PATTERN_IDS -> nowMs + RECURRING_COOLDOWN_MS
                else -> null
            }

            val storageId = insight.storageId
            val existingRow = if (storageId != null) insightDao.getById(storageId) else null
            val entityId = if (existingRow != null) {
                insightDao.update(
                    existingRow.copy(
                        status = statusStr,
                        chosenAction = chosenLabel,
                        feedbackNote = note?.trim()?.takeIf { it.isNotBlank() } ?: existingRow.feedbackNote,
                        updatedAtMs = nowMs,
                        expiresAtMs = expiresAtMs
                    )
                )
                existingRow.id
            } else {
                val ruleKey = insight.ruleKey.ifBlank { normalizeTopicKey(insight.title, insight.text) }
                insightDao.insert(
                    InsightEntity(
                        title = insight.title,
                        text = insight.text,
                        type = insight.type,
                        source = insight.source,
                        ruleKey = ruleKey,
                        patternInsightId = if (insight.source == "pattern") insight.id else null,
                        optionsJson = json.encodeToString(insight.options),
                        status = statusStr,
                        chosenAction = chosenLabel,
                        feedbackNote = note?.trim()?.takeIf { it.isNotBlank() },
                        createdAtMs = insight.createdAtMs ?: nowMs,
                        updatedAtMs = nowMs,
                        expiresAtMs = expiresAtMs
                    )
                )
            }

            val contextEventId = when (decision) {
                InsightDecision.ACCEPTED -> if (insight.id != 0L) {
                    contextEventDao.insert(
                        ContextEventEntity(
                            timestampEpochMs = nowMs,
                            insightId = entityId,
                            eventType = chosenLabel,
                            description = insight.text,
                            alertPrompt = insight.text
                        )
                    )
                } else null
                InsightDecision.DENIED -> contextEventDao.insert(
                    ContextEventEntity(
                        timestampEpochMs = nowMs,
                        insightId = entityId,
                        eventType = "❌ Insight negado",
                        description = insight.text,
                        alertPrompt = insight.text
                    )
                )
                InsightDecision.VETOED -> contextEventDao.insert(
                    ContextEventEntity(
                        timestampEpochMs = nowMs,
                        insightId = entityId,
                        eventType = "🚫 Insight vetado",
                        description = insight.text,
                        alertPrompt = insight.text
                    )
                )
                InsightDecision.CANCELLED -> null
            }

            InsightActionReceipt(
                insightEntityId = entityId,
                patternInsightId = if (existingRow == null && insight.source == "pattern") insight.id else null,
                wasExistingRow = existingRow != null,
                previousStatus = existingRow?.status,
                previousChosenAction = existingRow?.chosenAction,
                previousExpiresAtMs = existingRow?.expiresAtMs,
                contextEventId = contextEventId
            )
        }
    }

    override suspend fun undoInsightResponse(receipt: InsightActionReceipt): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                receipt.contextEventId?.let { contextEventDao.deleteById(it) }
                if (receipt.wasExistingRow) {
                    insightDao.getById(receipt.insightEntityId)?.let { current ->
                        insightDao.update(
                            current.copy(
                                status = receipt.previousStatus ?: "ACTIVE",
                                chosenAction = receipt.previousChosenAction,
                                updatedAtMs = System.currentTimeMillis(),
                                expiresAtMs = receipt.previousExpiresAtMs
                            )
                        )
                    }
                } else {
                    insightDao.deleteById(receipt.insightEntityId)
                }
                Unit
            }
        }

    override suspend fun restoreVetoedInsight(insightEntityId: Long): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                insightDao.deleteById(insightEntityId)
                Unit
            }
        }

    override suspend fun createAiInsight(
        title: String?,
        text: String,
        type: String,
        topicKey: String?,
        options: List<String>,
        source: String
    ): Result<InsightItem> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanText = text.trim()
            require(cleanText.isNotBlank()) { "Texto do insight não pode estar vazio." }

            val cleanTitle = title?.trim()?.takeIf { it.isNotBlank() }?.take(64)
            val safeType = when (type.trim().lowercase()) {
                "warning", "alerta" -> "warning"
                "question", "pergunta" -> "question"
                else -> "info"
            }
            val safeRuleKey = normalizeTopicKey(topicKey ?: cleanTitle, cleanText)
            val vetoedList = insightDao.getVetoedInsights()
            if (isInsightVetoed(vetoedList, safeRuleKey, cleanText, cleanTitle)) {
                throw IllegalStateException("VETOED:$safeRuleKey")
            }

            val normIncoming = normalizeTextKey(cleanText)
            val nowMs = System.currentTimeMillis()
            val twelveHoursAgo = nowMs - 12L * 3_600_000L
            val existingActive = insightDao.getActiveInsights().firstOrNull { active ->
                (safeRuleKey.isNotBlank() && active.ruleKey == safeRuleKey && active.createdAtMs >= twelveHoursAgo) ||
                    normalizeTextKey(active.text) == normIncoming
            }
            if (existingActive != null) {
                return@runCatching existingActive.toDomainInsight()
            }

            val defaultOpt = if (java.util.Locale.getDefault().language.equals("pt", ignoreCase = true)) {
                listOf("👍 Ok", "📝 Anotar detalhe")
            } else {
                listOf("👍 Ok", "📝 Add note")
            }
            val cleanOptions = options.map { it.trim() }.filter { it.isNotBlank() }.distinct().take(3)
                .ifEmpty { defaultOpt }

            val entity = InsightEntity(
                title = cleanTitle,
                text = cleanText,
                type = safeType,
                source = source,
                ruleKey = safeRuleKey,
                patternInsightId = null,
                optionsJson = json.encodeToString(cleanOptions),
                status = "ACTIVE",
                createdAtMs = nowMs,
                updatedAtMs = nowMs
            )
            val insertedId = insightDao.insert(entity)
            entity.copy(id = insertedId).toDomainInsight()
        }
    }

    override suspend fun getInsightGuidanceForAiPrompt(): String = withContext(Dispatchers.IO) {
        val vetoed = insightDao.getVetoedInsights().take(12)
        val denied = insightDao.getRecentDeniedInsights().take(8)
        if (vetoed.isEmpty() && denied.isEmpty()) return@withContext ""
        buildString {
            if (vetoed.isNotEmpty()) {
                appendLine("Tópicos/insights VETADOS pelo usuário (NUNCA gere insights ou sugestões sobre estes temas):")
                vetoed.forEach { v ->
                    val label = v.title?.takeIf { it.isNotBlank() } ?: v.ruleKey.ifBlank { "tópico" }
                    appendLine("- [$label / ${v.ruleKey}]: ${v.text.take(120)}")
                }
            }
            if (denied.isNotEmpty()) {
                appendLine("Insights NEGADOS recentemente pelo usuário (evite repetir estas premissas):")
                denied.forEach { d ->
                    appendLine("- ${d.text.take(120)}")
                }
            }
        }.trimEnd()
    }

    private fun InsightEntity.toDomainInsight(): InsightItem {
        val parsedOptions = runCatching {
            json.decodeFromString<List<String>>(optionsJson)
        }.getOrDefault(emptyList()).ifEmpty { listOf("👍 Ok") }
        return InsightItem(
            id = -id,
            type = type,
            text = text,
            options = parsedOptions,
            title = title,
            source = source,
            ruleKey = ruleKey,
            storageId = id,
            createdAtMs = createdAtMs
        )
    }

    override suspend fun getTimeline(): Result<List<TimelineEvent>> = withContext(Dispatchers.IO) {
        runCatching {
            coroutineScope {
                val mealsDeferred = async { mealDao.getRecentMeals() }
                val insulinsDeferred = async { insulinDao.getRecentInsulins() }
                val contextsDeferred = async { contextEventDao.getRecentEvents() }
                val capillariesDeferred = async { glucoseDao.getRecentCapillaries() }

                val events = mutableListOf<TimelineEvent>()
                capillariesDeferred.await().forEach { g ->
                    events += TimelineEvent(
                        id = g.timestampEpochMs,
                        category = "glucose",
                        timestamp = Instant.ofEpochMilli(g.timestampEpochMs),
                        type = "🩸 Glicemia Capilar",
                        description = "${g.value.toInt()} mg/dL",
                        source = "Ponta de dedo"
                    )
                }
                mealsDeferred.await().forEach { m ->
                    events += TimelineEvent(
                        id = m.id,
                        category = "meal",
                        timestamp = Instant.ofEpochMilli(m.timestampEpochMs),
                        type = "Refeição",
                        description = "${m.carbsGrams ?: 0.0}g carbs - ${m.description.orEmpty()}",
                        source = m.source
                    )
                }
                insulinsDeferred.await().forEach { i ->
                    events += TimelineEvent(
                        id = i.id,
                        category = "insulin",
                        timestamp = Instant.ofEpochMilli(i.timestampEpochMs),
                        type = "Insulina ${i.type}",
                        description = "${i.units ?: 0.0}U",
                        source = i.source
                    )
                }
                contextsDeferred.await().forEach { c ->
                    events += TimelineEvent(
                        id = c.id,
                        category = "context",
                        timestamp = Instant.ofEpochMilli(c.timestampEpochMs),
                        type = c.eventType,
                        description = c.description.orEmpty(),
                        source = "Manual",
                        alertPrompt = c.alertPrompt
                    )
                }
                events.sortedByDescending { it.timestamp }.take(20)
            }
        }
    }

    override suspend fun getLatestGlucoseReading(): Result<GlucoseReading?> = withContext(Dispatchers.IO) {
        runCatching {
            glucoseDao.getRecentValidReadings(1).firstOrNull()?.toDomain()
        }
    }

    override suspend fun syncLibre(): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            coroutineScope {
                val libreEnabled = preferencesManager.isLibreEnabled()
                val email = preferencesManager.getLibreEmail()
                val password = preferencesManager.getLibrePassword()
                val region = preferencesManager.getLibreRegion()
                val nsEnabled = preferencesManager.isNightscoutEnabled()
                val nsUrl = preferencesManager.getNightscoutUrl()
                val nsSecret = preferencesManager.getNightscoutSecret()
                val hcEnabled = preferencesManager.healthConnectEnabledFlow.first()

                val libreShouldRun = libreEnabled && email.isNotBlank() && password.isNotBlank()
                val nsShouldRun = nsEnabled && nsUrl.isNotBlank()

                val libreJob = async {
                    if (libreShouldRun) {
                        runCatching {
                            val libreReadings = libreDirectClient.fetchReadings(email, password, region).getOrThrow()
                            if (libreReadings.isNotEmpty()) {
                                glucoseDao.insertAll(libreReadings)
                            }
                        }
                    } else null
                }
                val nsJob = async {
                    if (nsShouldRun) {
                        runCatching {
                            val nsReadings = nightscoutDirectClient.fetchEntries(nsUrl, nsSecret).getOrThrow()
                            if (nsReadings.isNotEmpty()) {
                                glucoseDao.insertAll(nsReadings)
                            }
                        }
                    } else null
                }
                val hcJob = async {
                    if (hcEnabled) {
                        runCatching { syncHealthConnectToBackend().getOrThrow() }
                    } else null
                }

                val results = listOfNotNull(libreJob.await(), nsJob.await(), hcJob.await())
                if (results.isNotEmpty() && results.all { it.isFailure }) {
                    throw results.first().exceptionOrNull()
                        ?: IllegalStateException("All enabled sync sources failed")
                }

                preferencesManager.markSensorSyncedNow()

                val since24h = Instant.now().minus(24, ChronoUnit.HOURS).toEpochMilli()
                val latest = glucoseDao.getAllValidReadingsSince(since24h).maxByOrNull { it.timestampEpochMs }
                    ?: glucoseDao.getRecentValidReadings(1).firstOrNull()
                latest?.let {
                    preferencesManager.saveLastGlucoseSnapshot(
                        value = it.value,
                        trendArrow = it.trendArrow,
                        formattedTime = timeFormatter.format(Instant.ofEpochMilli(it.timestampEpochMs)),
                        timestampEpochMs = it.timestampEpochMs
                    )
                    GlucoseGlanceWidget.updateAllIfPresent(appContext)
                    val minsAgo = java.time.Duration.between(
                        Instant.ofEpochMilli(it.timestampEpochMs),
                        Instant.now()
                    ).toMinutes()
                    alertNotifier.checkAndNotify(it.value, minsAgo)
                }
                Unit
            }
        }
    }

    override suspend fun syncHealthConnectDetailed(): Result<HealthConnectSyncSummary> = withContext(Dispatchers.IO) {
        runCatching {
            val summary = healthConnectManager.syncFullSnapshot(hoursBack = 168)

            if (summary.latestWeightKg != null || summary.latestHeightCm != null) {
                val currentProfile = profileDao.getProfile() ?: MetabolicProfileEntity()
                val updatedProfile = currentProfile.copy(
                    weight = summary.latestWeightKg ?: currentProfile.weight,
                    heightCm = summary.latestHeightCm ?: currentProfile.heightCm
                )
                profileDao.upsert(updatedProfile)
            }

            val hcReadings = summary.glucoseReadings
            if (hcReadings.isNotEmpty()) {
                val entities = hcReadings.map { dto ->
                    val instant = runCatching { Instant.parse(dto.time) }.getOrElse { Instant.now() }
                    GlucoseEntity(
                        timestampEpochMs = instant.toEpochMilli(),
                        value = dto.level,
                        trendArrow = dto.trendArrow ?: "→"
                    )
                }
                glucoseDao.insertAll(entities)

                entities.maxByOrNull { it.timestampEpochMs }?.let { latest ->
                    preferencesManager.saveLastGlucoseSnapshot(
                        value = latest.value,
                        trendArrow = latest.trendArrow,
                        formattedTime = timeFormatter.format(Instant.ofEpochMilli(latest.timestampEpochMs)),
                        timestampEpochMs = latest.timestampEpochMs
                    )
                    GlucoseGlanceWidget.updateAllIfPresent(appContext)
                }
            }
            summary
        }
    }

    override suspend fun syncHealthConnectToBackend(): Result<Int> =
        syncHealthConnectDetailed().map { it.glucoseReadings.size }

    override suspend fun calibrateGlucose(value: Double): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val now = Instant.now()
            val nowMs = now.toEpochMilli()
            glucoseDao.insert(
                GlucoseEntity(
                    timestampEpochMs = nowMs,
                    value = value,
                    trendArrow = "→",
                    isCalibration = true
                )
            )
            preferencesManager.saveLastGlucoseSnapshot(
                value = value,
                trendArrow = "→",
                formattedTime = timeFormatter.format(now),
                timestampEpochMs = nowMs
            )
            GlucoseGlanceWidget.updateAllIfPresent(appContext)
            alertNotifier.checkAndNotify(value, minutesSinceLastReading = 0L, bypassCooldown = true)
        }
    }

    override suspend fun recordMeal(carbs: Double?, description: String?): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            mealDao.insert(
                MealEntity(
                    timestampEpochMs = System.currentTimeMillis(),
                    carbsGrams = carbs,
                    description = description
                )
            )
            Unit
        }
    }

    override suspend fun recordInsulin(units: Double?, type: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            insulinDao.insert(
                InsulinEntity(
                    timestampEpochMs = System.currentTimeMillis(),
                    units = units,
                    type = type
                )
            )
            Unit
        }
    }

    override suspend fun recordContextEvent(
        insightId: Long,
        answer: String,
        description: String?,
        alertPrompt: String?
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            contextEventDao.insert(
                ContextEventEntity(
                    timestampEpochMs = System.currentTimeMillis(),
                    insightId = insightId,
                    eventType = answer,
                    description = description,
                    alertPrompt = alertPrompt
                )
            )
            Unit
        }
    }

    override suspend fun deleteEvent(category: String, id: Long): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            when (category) {
                "meal" -> mealDao.deleteById(id)
                "insulin" -> insulinDao.deleteById(id)
                "context" -> contextEventDao.deleteById(id)
                "glucose" -> glucoseDao.deleteByTimestamp(id)
            }
        }
    }

    override suspend fun sendChatMessage(history: List<ChatMessage>, attachment: File?): Result<ChatReply> =
        withContext(Dispatchers.IO) {
            coroutineScope {
                val apiKeyDeferred = async { preferencesManager.getGeminiApiKey() }
                val modelDeferred = async { preferencesManager.getGeminiModel() }
                val baseUrlDeferred = async { preferencesManager.getAiBaseUrl() }
                val regimenDeferred = async { preferencesManager.getInsulinRegimen() }
                val since24h = Instant.now().minus(24, ChronoUnit.HOURS).toEpochMilli()
                val thirtyDaysAgo = Instant.now().minus(30, ChronoUnit.DAYS).toEpochMilli()
                val allReadingsDeferred = async { glucoseDao.getAllValidReadingsSince(since24h).map { it.toDomain() } }
                val profileDeferred = async { profileDao.getProfile() ?: MetabolicProfileEntity() }
                val hcEnabled = preferencesManager.healthConnectEnabledFlow.first()
                val physioDeferred = async {
                    if (hcEnabled) healthConnectManager.readPhysiologicalContext(24)
                    else com.libre.metabolic.data.health.PhysiologicalContext()
                }
                val lastUserQuery = history.lastOrNull { it.role == "user" }?.content.orEmpty()
                val tacoDeferred = async { tacoKnowledgeBase.search(lastUserQuery) }

                val apiKey = apiKeyDeferred.await()
                val model = modelDeferred.await()
                val baseUrl = baseUrlDeferred.await()
                val regimen = regimenDeferred.await()
                val nowMs = System.currentTimeMillis()
                val maxLookback = Instant.ofEpochMilli(nowMs).minus(180, ChronoUnit.DAYS).toEpochMilli()
                val earliestOpened = listOf(regimen.rapidContainerOpenedAtMs, regimen.basalContainerOpenedAtMs)
                    .filter { it in maxLookback..nowMs }
                    .minOrNull()
                val insulinsQuerySince = if (earliestOpened != null) minOf(thirtyDaysAgo, earliestOpened) else thirtyDaysAgo
                val insulins30d = insulinDao.getInsulinsSince(insulinsQuerySince).map { it.toDomain() }
                val allReadings = allReadingsDeferred.await()
                val readings = allReadings.filter { !it.isCalibration }.ifEmpty { allReadings }
                val diaWindowMs = Instant.ofEpochMilli(nowMs).minus(regimen.rapidDurationMinutes.toLong(), ChronoUnit.MINUTES)
                val recentInsulins = insulins30d.filter { !it.timestamp.isBefore(diaWindowMs) }
                val profile = profileDeferred.await()
                val physio = physioDeferred.await()
                val tacoContext = tacoDeferred.await()

                val metrics = AnalyticsEngine.calculateMetrics(
                    glucoseValues = readings.map { it.value },
                    targetMin = profile.targetMin,
                    targetMax = profile.targetMax
                )
                val iob = AnalyticsEngine.calculateActiveInsulin(
                    insulins = recentInsulins,
                    diaMinutes = regimen.rapidDurationMinutes.toDouble(),
                    insulinName = regimen.rapidName,
                    rapidFraction = regimen.rapidFraction
                )
                val consumption = AnalyticsEngine.calculateInsulinConsumption(insulins30d, regimen)
                val latest = readings.lastOrNull()
                val photoGuidance = if (attachment != null) {
                    "O usuário enviou uma FOTO do prato. Estime os gramas de cada alimento visível, consulte `search_taco` se necessário e calcule carboidratos líquidos e carga glicêmica estimada."
                } else ""

                val rapidSummary = buildString {
                    append("${regimen.rapidName} (Início ~${regimen.rapidOnsetMinutes} min, Pico ~${regimen.rapidPeakMinutes} min, Duração/DIA ${regimen.rapidDurationMinutes} min, ${regimen.rapidContainerType})")
                    if (regimen.isPremixed) {
                        append(" [PRÉ-MISTURA ${(regimen.rapidFraction * 100).toInt()}% rápida]")
                    }
                    if (regimen.rapidClinicalNotes.isNotBlank()) {
                        append(" | Nota clínica: ${regimen.rapidClinicalNotes}")
                    }
                    consumption.rapid.estimatedContainersPerMonth?.let {
                        append(" | Média ${consumption.rapid.avgDailyUnits}U/dia, ~${consumption.rapid.estimatedDaysPerContainer} dias/caneta (${it}/mês)")
                    }
                    consumption.rapid.remainingUnitsInCurrentContainer?.let {
                        append(" | Frasco/caneta atual: restam ${it}U (~${consumption.rapid.estimatedDaysLeftInCurrentContainer ?: "--"} dias)")
                    }
                }
                val basalSummary = buildString {
                    append("${regimen.basalName} (Duração ~${regimen.basalDurationHours}h, ${regimen.basalContainerType})")
                    if (regimen.basalClinicalNotes.isNotBlank()) {
                        append(" | Nota clínica: ${regimen.basalClinicalNotes}")
                    }
                    consumption.basal.estimatedContainersPerMonth?.let {
                        append(" | Média ${consumption.basal.avgDailyUnits}U/dia, ~${consumption.basal.estimatedDaysPerContainer} dias/caneta (${it}/mês)")
                    }
                    consumption.basal.remainingUnitsInCurrentContainer?.let {
                        append(" | Frasco/caneta atual: restam ${it}U (~${consumption.basal.estimatedDaysLeftInCurrentContainer ?: "--"} dias)")
                    }
                }

                val memories = preferencesManager.getAiLearnedMemories()
                val memoriesBlock = if (memories.isEmpty()) "" else buildString {
                    appendLine()
                    appendLine("Memória aprendida sobre este usuário (use com naturalidade):")
                    memories.forEach { appendLine("- $it") }
                }
                val insightGuidance = getInsightGuidanceForAiPrompt()
                val insightGuidanceBlock = if (insightGuidance.isBlank()) "" else "\n$insightGuidance"

                val isPt = java.util.Locale.getDefault().language.equals("pt", ignoreCase = true)
                val languageDirective = if (isPt) {
                    "O idioma do aplicativo é Português (Brasil). Responda inicialmente em Português do Brasil, a menos que o usuário escreva em outro idioma."
                } else {
                    "The app language is English. Respond initially in English unless the user writes in another language."
                }
                val systemPrompt = """
                    Você é Leni, uma IA especialista em inteligência metabólica e estabilidade glicêmica conversando com o paciente.
                    $languageDirective
                    Seja conciso, calmo, claro e bem estruturado (use listas curtas com `-` e **negrito** apenas em números ou pontos-chave).
                    Você possui ferramentas (tools) para registrar ações e configurar o aplicativo para o usuário:
                    - Use `record_meal` quando o usuário pedir para registrar/anotar uma refeição ou carboidratos.
                    - Use `record_insulin` quando pedir para registrar/aplicar uma dose de insulina ('Rápida', 'Basal' ou 'Pré-mistura').
                    - Use `calibrate_glucose` quando informar uma glicemia capilar/ponta de dedo para calibrar.
                    - Use `record_context_event` para registrar exercício, estresse, sintomas ou notas.
                    - Use `search_taco` para consultar alimentos na Tabela TACO brasileira quando não estiverem no contexto abaixo.
                    - Use `get_metabolic_summary` para ver detalhes completos do perfil, histórico recente, insulinas em uso, consumo mensal e métricas de 14 dias.
                    - Use `get_metabolic_history` para consultar TODO o histórico de refeições, doses de insulina, glicemias e eventos/notas nas últimas 24h (ou até 720h/30d).
                    - Use `get_last_scanned_product` para ver o último alimento escaneado no leitor de código de barras ou selecionado na busca nutricional.
                    - Use `lookup_food_product` para pesquisar rótulos/produtos industrializados no Open Food Facts por código de barras ou nome.
                    - Use `get_insulin_consumption` para consultar estoque atual, unidades restantes na caneta/frasco, dias até acabar, dias desde abertura (validade 28d) e consumo mensal.
                    - Use `list_insulin_catalog` para consultar as insulinas disponíveis no catálogo clínico antes de configurar, se tiver dúvida.
                    - Use `update_user_profile` para alterar idade, peso (kg), altura (cm) e faixa-alvo glicêmica (`target_min`, `target_max`).
                    - Use `configure_insulin_regimen` para trocar a insulina rápida/bolus ou basal (por nome/marca), definir dose basal diária fixa, volume do frasco/caneta ou marcar que uma nova caneta foi aberta hoje.
                    - Use `update_alerts_and_calculator` para ajustar alertas de hipo/hiper e padrões da calculadora (ICR, FSI, glicemia alvo).
                    - Use `save_ai_memory` sempre que o usuário compartilhar uma preferência, rotina, alimento favorito ou padrão importante que valha lembrar nas próximas conversas e no Modo Live.
                    - Use `create_insight` quando, após analisar os dados metabólicos, identificar um padrão, correlação ou observação relevante que mereça aparecer como card de Insight na tela inicial (respeite sempre os tópicos vetados pelo usuário).
                    Nunca afirme ter registrado ou alterado algo sem antes executar a tool correspondente. Nunca prescreva doses médicas — apenas estimativas educacionais.

                    Estado atual (24h):
                    - Glicose Atual: ${latest?.value?.toInt() ?: "--"} mg/dL (${latest?.trend?.arrow ?: "→"})
                    - Faixa-alvo: ${profile.targetMin.toInt()}–${profile.targetMax.toInt()} mg/dL
                    - Insulina Ativa (IOB): ${iob.activeUnits} U (${iob.durationLeftMinutes} min restantes, DIA ${regimen.rapidDurationMinutes} min)
                    - Insulina Rápida / Bolus do usuário: $rapidSummary
                    - Insulina Basal do usuário: $basalSummary
                    - TIR 24h: ${metrics.tir}% | TITR (70-140): ${metrics.titr}% | GRI: ${metrics.gri} (Zona ${metrics.griZone}) | Média: ${metrics.mean} mg/dL | CV: ${metrics.cv}%
                    - Sono recente: ${physio.sleepHoursLastNight?.let { "%.1f".format(it) } ?: "--"} | Passos 24h: ${physio.stepsCount} | FC média: ${physio.avgHeartRateBpm?.toInt() ?: "--"} bpm | Exercício 24h: ${physio.recentExerciseMinutes} min | HRV: ${physio.avgHrvMs?.toInt() ?: "--"} ms
                    - Perfil físico: Idade ${profile.age ?: "--"} anos | Peso ${profile.weight ?: "--"} kg | Altura ${profile.heightCm ?: "--"} cm | IMC ${MetabolicProfile(profile.targetMin, profile.targetMax, profile.age, profile.weight, profile.heightCm).bmi ?: "--"}
                    $photoGuidance
                    $tacoContext$memoriesBlock$insightGuidanceBlock
                """.trimIndent()

                generateWithProviderFallback(
                    apiKey = apiKey,
                    model = model,
                    baseUrl = baseUrl,
                    systemPrompt = systemPrompt,
                    history = history,
                    attachment = attachment,
                    enableTools = true
                )
            }
        }

    private suspend fun generateWithProviderFallback(
        apiKey: String,
        model: String,
        baseUrl: String,
        systemPrompt: String,
        history: List<ChatMessage>,
        attachment: File? = null,
        enableTools: Boolean = true
    ): Result<ChatReply> {
        val activePreset = preferencesManager.getAiProviderPreset()
        val autoFallback = preferencesManager.aiAutoFallbackFlow.first()
        val executor: suspend (String, JsonObject?) -> ToolExecutionResult = { name, args ->
            executeChatTool(name, args)
        }

        val primaryResult = geminiDirectService.generateReplyWithTools(
            apiKey = apiKey,
            model = model,
            baseUrl = baseUrl,
            systemPrompt = systemPrompt,
            history = history,
            attachment = attachment,
            enableTools = enableTools,
            toolExecutor = executor
        )

        if (primaryResult.isSuccess || !autoFallback) {
            return primaryResult
        }

        val candidates = com.libre.metabolic.data.local.AiProviderPreset.entries
            .filter { it != activePreset }
            .filter { attachment == null || it.supportsVision }
            .mapNotNull { preset ->
                val key = preferencesManager.getApiKeyForPreset(preset)
                if (key.isNotBlank() || !preset.requiresApiKey) {
                    Triple(preset, key, preset.defaultModel)
                } else {
                    null
                }
            }

        var finalResult = primaryResult
        for ((fallbackPreset, fallbackKey, fallbackModel) in candidates) {
            val attempt = geminiDirectService.generateReplyWithTools(
                apiKey = fallbackKey,
                model = fallbackModel,
                baseUrl = fallbackPreset.defaultBaseUrl,
                systemPrompt = systemPrompt,
                history = history,
                attachment = attachment,
                enableTools = enableTools,
                toolExecutor = executor
            )
            if (attempt.isSuccess) {
                val reply = attempt.getOrThrow()
                finalResult = Result.success(
                    reply.copy(executedTools = (reply.executedTools + "🔄 Fallback: ${fallbackPreset.label}").distinct())
                )
                break
            }
        }
        return finalResult
    }

    override suspend fun runPeriodicAiInsightIfDue(): Result<Boolean> = withContext(Dispatchers.IO) {
        runCatching {
            val uiConfig = preferencesManager.getUiCustomization()
            if (!uiConfig.aiModuleEnabled || !uiConfig.patternInsightsModuleEnabled) {
                return@runCatching false
            }
            val apiKey = preferencesManager.getGeminiApiKey().trim()
            val preset = preferencesManager.getAiProviderPreset()
            val autoFallback = preferencesManager.aiAutoFallbackFlow.first()
            if (apiKey.isBlank() && preset.requiresApiKey && !autoFallback) {
                return@runCatching false
            }

            val nowMs = System.currentTimeMillis()
            val lastAiRunMs = preferencesManager.getLastAiInsightRunMs()
            if (lastAiRunMs > 0L && (nowMs - lastAiRunMs) < 4L * 60L * 60L * 1000L) {
                return@runCatching false
            }
            val since72h = Instant.ofEpochMilli(nowMs).minus(72, ChronoUnit.HOURS).toEpochMilli()
            val readings72h = glucoseDao.getAllValidReadingsSince(since72h).map { it.toDomain() }

            if (!AnalyticsEngine.isEligibleForFourHourAiInsight(readings72h, lastAiRunMs, nowMs)) {
                return@runCatching false
            }

            val since24h = Instant.ofEpochMilli(nowMs).minus(24, ChronoUnit.HOURS)
            val readings24h = readings72h.filter { !it.timestamp.isBefore(since24h) }
            val profile = profileDao.getProfile() ?: MetabolicProfileEntity()
            val regimen = preferencesManager.getInsulinRegimen()
            val metrics24h = AnalyticsEngine.calculateMetrics(
                glucoseValues = readings24h.map { it.value },
                targetMin = profile.targetMin,
                targetMax = profile.targetMax
            )
            val recentMeals = mealDao.getRecentMeals().take(3)
                .joinToString("; ") { "${it.carbsGrams ?: 0.0}g (${it.description.orEmpty()})" }
            val recentInsulins = insulinDao.getRecentInsulins().take(3)
                .joinToString("; ") { "${it.units ?: 0.0}U ${it.type}" }
            val physio = if (preferencesManager.healthConnectEnabledFlow.first()) {
                healthConnectManager.readPhysiologicalContext(24)
            } else {
                com.libre.metabolic.data.health.PhysiologicalContext()
            }
            val insightGuidance = getInsightGuidanceForAiPrompt()

            val model = preferencesManager.getGeminiModel()
            val baseUrl = preferencesManager.getAiBaseUrl()
            val sysPrompt = buildString {
                appendLine("Você é o motor de insights periódicos (4h) do app Leni.")
                appendLine("Gere um insight BREVE (2 a 3 frases objetivas em Português Brasileiro, sem cumprimentos e sem prescrever doses médicas) analisando a janela metabólica atual e apontando o padrão mais útil para o usuário.")
                appendLine("Responda preferencialmente em JSON válido: {\"title\":\"título curto\",\"topic_key\":\"slug_snake_case\",\"type\":\"info|warning|question\",\"text\":\"insight conciso\"}.")
                if (insightGuidance.isNotBlank()) {
                    appendLine()
                    appendLine(insightGuidance)
                }
            }.trim()
            val userSummaryPrompt = buildString {
                appendLine("Resumo 24h após janela inicial de 48h:")
                appendLine("- Leituras 24h: ${readings24h.size} | Média: ${metrics24h.mean} mg/dL | TIR: ${metrics24h.tir}% | TBR: ${metrics24h.hypo}% | TAR: ${metrics24h.hyper}% | CV: ${metrics24h.cv}% | GRI: ${metrics24h.gri} (${metrics24h.griZone})")
                appendLine("- Insulinas configuradas: Rápida ${regimen.rapidName} | Basal ${regimen.basalName}")
                if (recentMeals.isNotBlank()) appendLine("- Refeições recentes: $recentMeals")
                if (recentInsulins.isNotBlank()) appendLine("- Insulinas recentes: $recentInsulins")
                physio.sleepHoursLastNight?.let { appendLine("- Sono: ${"%.1f".format(it)}h | Passos: ${physio.stepsCount} | Exercício: ${physio.recentExerciseMinutes} min") }
            }

            val reply = generateWithProviderFallback(
                apiKey = apiKey,
                model = model,
                baseUrl = baseUrl,
                systemPrompt = sysPrompt,
                history = listOf(
                    ChatMessage(
                        id = "periodic_4h",
                        role = "user",
                        content = userSummaryPrompt
                    )
                ),
                enableTools = false
            ).getOrThrow()

            val cleanReply = reply.text.trim()
            if (cleanReply.isBlank() || cleanReply.startsWith("⚠️")) {
                return@runCatching false
            }

            preferencesManager.setLastAiInsightRunMs(nowMs)
            val parsed = parsePeriodicAiInsightPayload(cleanReply, json)
            val createdResult = createAiInsight(
                title = parsed.title,
                text = parsed.text,
                type = parsed.type ?: "info",
                topicKey = parsed.topic_key,
                source = "ai_periodic"
            )
            createdResult.fold(
                onSuccess = { created ->
                    contextEventDao.insert(
                        ContextEventEntity(
                            timestampEpochMs = nowMs,
                            insightId = created.storageId,
                            eventType = "🤖 Insight IA (4h)",
                            description = if (created.text.length > 180) "${created.text.take(177)}..." else created.text,
                            alertPrompt = created.text
                        )
                    )
                    true
                },
                onFailure = {
                    false
                }
            )
        }
    }

    override suspend fun executeAiTool(name: String, args: JsonObject?): ToolExecutionResult =
        withContext(Dispatchers.IO) {
            executeChatTool(name, args)
        }

    private suspend fun executeChatTool(name: String, args: JsonObject?): ToolExecutionResult {
        return when (name) {
            "record_meal" -> {
                val carbs = args?.get("carbs_grams")?.jsonPrimitive?.doubleOrNull
                val desc = args?.get("description")?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                if (carbs == null || carbs < 0.0) {
                    ToolExecutionResult(buildJsonObject { put("error", "carbs_grams inválido") })
                } else {
                    mealDao.insert(
                        MealEntity(
                            timestampEpochMs = System.currentTimeMillis(),
                            carbsGrams = carbs,
                            description = desc.ifBlank { "Via Copiloto IA" },
                            source = "IA Copiloto"
                        )
                    )
                    ToolExecutionResult(
                        output = buildJsonObject {
                            put("status", "saved")
                            put("carbs_grams", carbs)
                            put("description", desc)
                        },
                        label = "🍽️ ${carbs.toInt()}g ${desc.take(24)}".trim()
                    )
                }
            }
            "record_insulin" -> {
                val units = args?.get("units")?.jsonPrimitive?.doubleOrNull
                val rawType = args?.get("type")?.jsonPrimitive?.contentOrNull ?: "Rápida"
                val type = when {
                    rawType.equals("Basal", ignoreCase = true) -> "Basal"
                    rawType.contains("mist", ignoreCase = true) || rawType.contains("pre", ignoreCase = true) -> "Pré-mistura"
                    else -> "Rápida"
                }
                if (units == null || units <= 0.0) {
                    ToolExecutionResult(buildJsonObject { put("error", "units inválido") })
                } else {
                    insulinDao.insert(
                        InsulinEntity(
                            timestampEpochMs = System.currentTimeMillis(),
                            units = units,
                            type = type,
                            source = "IA Copiloto"
                        )
                    )
                    ToolExecutionResult(
                        output = buildJsonObject {
                            put("status", "saved")
                            put("units", units)
                            put("type", type)
                        },
                        label = "💉 ${units}U ($type)"
                    )
                }
            }
            "calibrate_glucose" -> {
                val value = args?.get("value_mg_dl")?.jsonPrimitive?.doubleOrNull
                if (value == null || value !in 20.0..600.0) {
                    ToolExecutionResult(buildJsonObject { put("error", "value_mg_dl inválido (20-600)") })
                } else {
                    calibrateGlucose(value)
                    ToolExecutionResult(
                        output = buildJsonObject {
                            put("status", "saved")
                            put("value_mg_dl", value)
                        },
                        label = "🩸 Calibração ${value.toInt()} mg/dL"
                    )
                }
            }
            "record_context_event" -> {
                val eventType = args?.get("event_type")?.jsonPrimitive?.contentOrNull?.ifBlank { "Nota" } ?: "Nota"
                val desc = args?.get("description")?.jsonPrimitive?.contentOrNull.orEmpty()
                contextEventDao.insert(
                    ContextEventEntity(
                        timestampEpochMs = System.currentTimeMillis(),
                        insightId = null,
                        eventType = eventType,
                        description = desc
                    )
                )
                ToolExecutionResult(
                    output = buildJsonObject {
                        put("status", "saved")
                        put("event_type", eventType)
                        put("description", desc)
                    },
                    label = "📝 $eventType"
                )
            }
            "search_taco" -> {
                val query = args?.get("query")?.jsonPrimitive?.contentOrNull.orEmpty()
                val hits = tacoKnowledgeBase.search(query)
                ToolExecutionResult(
                    output = buildJsonObject {
                        put("query", query)
                        put("results", hits.ifBlank { "Nenhum alimento encontrado na Tabela TACO para '$query'." })
                    },
                    label = "🥗 TACO: $query"
                )
            }
            "get_metabolic_summary" -> {
                val dash = getDashboard().getOrNull()
                val consumption = getInsulinConsumption().getOrNull()
                val regimen = preferencesManager.getInsulinRegimen()
                val recentMeals = mealDao.getRecentMeals().take(3)
                    .joinToString("; ") { "${it.carbsGrams ?: 0.0}g (${it.description.orEmpty()})" }
                val recentInsulins = insulinDao.getRecentInsulins().take(3)
                    .joinToString("; ") { "${it.units ?: 0.0}U ${it.type}" }
                ToolExecutionResult(
                    output = buildJsonObject {
                        put("tir_14d_percent", dash?.metrics?.tir ?: 0.0)
                        put("titr_70_140_14d_percent", dash?.metrics?.titr ?: 0.0)
                        put("gri_14d_score", dash?.metrics?.gri ?: 0.0)
                        put("gri_14d_zone", dash?.metrics?.griZone ?: "A")
                        put("cv_14d_percent", dash?.metrics?.cv ?: 0.0)
                        put("gmi_14d_percent", dash?.metrics?.gmi ?: 0.0)
                        put("mean_14d_mg_dl", dash?.metrics?.mean ?: 0.0)
                        put("active_insulin_u", dash?.activeInsulin?.activeUnits ?: 0.0)
                        put("rapid_insulin_name", regimen.rapidName)
                        put("rapid_duration_minutes", regimen.rapidDurationMinutes)
                        put("rapid_is_premixed", regimen.isPremixed)
                        put("rapid_clinical_notes", regimen.rapidClinicalNotes)
                        put("rapid_containers_per_month", consumption?.rapid?.estimatedContainersPerMonth ?: 0.0)
                        put("rapid_days_per_container", consumption?.rapid?.estimatedDaysPerContainer ?: 0.0)
                        put("basal_insulin_name", regimen.basalName)
                        put("basal_duration_hours", regimen.basalDurationHours)
                        put("basal_clinical_notes", regimen.basalClinicalNotes)
                        put("basal_containers_per_month", consumption?.basal?.estimatedContainersPerMonth ?: 0.0)
                        put("target_min", dash?.profile?.targetMin ?: 70.0)
                        put("target_max", dash?.profile?.targetMax ?: 180.0)
                        put("recent_meals", recentMeals.ifBlank { "Nenhuma" })
                        put("recent_insulins", recentInsulins.ifBlank { "Nenhuma" })
                    },
                    label = "📊 Resumo 14d"
                )
            }
            "get_insulin_consumption" -> {
                val consumption = getInsulinConsumption().getOrNull()
                val regimen = preferencesManager.getInsulinRegimen()
                val nowMs = System.currentTimeMillis()
                val rapidDaysOpen = if (regimen.rapidContainerOpenedAtMs > 0L) {
                    ((nowMs - regimen.rapidContainerOpenedAtMs) / 86_400_000L).toInt().coerceAtLeast(0)
                } else null
                val basalDaysOpen = if (regimen.basalContainerOpenedAtMs > 0L) {
                    ((nowMs - regimen.basalContainerOpenedAtMs) / 86_400_000L).toInt().coerceAtLeast(0)
                } else null
                ToolExecutionResult(
                    output = buildJsonObject {
                        put("rapid_name", regimen.rapidName)
                        put("rapid_container", regimen.rapidContainerType)
                        put("rapid_container_units", regimen.rapidUnitsPerContainer)
                        put("rapid_remaining_units", consumption?.rapid?.remainingUnitsInCurrentContainer ?: 0.0)
                        put("rapid_days_left_in_container", consumption?.rapid?.estimatedDaysLeftInCurrentContainer ?: 0.0)
                        put("rapid_daily_avg_units", consumption?.rapid?.avgDailyUnits ?: 0.0)
                        put("rapid_containers_per_month", consumption?.rapid?.estimatedContainersPerMonth ?: 0.0)
                        if (rapidDaysOpen != null) put("rapid_days_since_opened", rapidDaysOpen)

                        put("basal_name", regimen.basalName)
                        put("basal_container", regimen.basalContainerType)
                        put("basal_container_units", regimen.basalUnitsPerContainer)
                        put("basal_daily_scheduled_units", regimen.basalDailyScheduledUnits)
                        put("basal_remaining_units", consumption?.basal?.remainingUnitsInCurrentContainer ?: 0.0)
                        put("basal_days_left_in_container", consumption?.basal?.estimatedDaysLeftInCurrentContainer ?: 0.0)
                        put("basal_daily_avg_units", consumption?.basal?.avgDailyUnits ?: 0.0)
                        put("basal_containers_per_month", consumption?.basal?.estimatedContainersPerMonth ?: 0.0)
                        if (basalDaysOpen != null) put("basal_days_since_opened", basalDaysOpen)
                    },
                    label = "💉 Consumo de Insulina"
                )
            }
            "list_insulin_catalog" -> {
                val q = args?.get("query")?.jsonPrimitive?.contentOrNull?.trim()?.lowercase().orEmpty()
                val matches = if (q.isBlank()) {
                    InsulinCatalog.entries
                } else {
                    InsulinCatalog.entries.filter {
                        it.id.lowercase().contains(q) ||
                            it.searchableText.contains(q) ||
                            it.category.name.lowercase().contains(q)
                    }
                }
                ToolExecutionResult(
                    output = buildJsonObject {
                        put("count", matches.size)
                        put("insulins", matches.joinToString("\n") {
                            "${it.id} | ${it.category.name} | ${it.displayName} | duração: ${it.durationLabel}"
                        })
                    },
                    label = "📋 Catálogo de Insulinas"
                )
            }
            "update_user_profile" -> {
                val current = profileDao.getProfile() ?: MetabolicProfileEntity()
                val age = args?.get("age")?.jsonPrimitive?.intOrNull ?: current.age
                val weight = args?.get("weight_kg")?.jsonPrimitive?.doubleOrNull ?: current.weight
                val height = args?.get("height_cm")?.jsonPrimitive?.doubleOrNull ?: current.heightCm
                val targetMin = args?.get("target_min")?.jsonPrimitive?.doubleOrNull ?: current.targetMin
                val targetMax = args?.get("target_max")?.jsonPrimitive?.doubleOrNull ?: current.targetMax
                updateProfile(age = age, weight = weight, heightCm = height, targetMin = targetMin, targetMax = targetMax)
                val updated = profileDao.getProfile() ?: current
                val bmi = MetabolicProfile(updated.targetMin, updated.targetMax, updated.age, updated.weight, updated.heightCm).bmi
                ToolExecutionResult(
                    output = buildJsonObject {
                        put("status", "updated")
                        put("age", updated.age ?: 0)
                        put("weight_kg", updated.weight ?: 0.0)
                        put("height_cm", updated.heightCm ?: 0.0)
                        put("bmi", bmi ?: 0.0)
                        put("target_min", updated.targetMin)
                        put("target_max", updated.targetMax)
                    },
                    label = "👤 Perfil atualizado"
                )
            }
            "configure_insulin_regimen" -> {
                var regimen = preferencesManager.getInsulinRegimen()
                val rapidQuery = args?.get("rapid_query")?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                val basalQuery = args?.get("basal_query")?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                val basalDaily = args?.get("basal_daily_units")?.jsonPrimitive?.doubleOrNull
                val rapidVol = args?.get("rapid_units_per_container")?.jsonPrimitive?.doubleOrNull
                val basalVol = args?.get("basal_units_per_container")?.jsonPrimitive?.doubleOrNull
                val markRapidOpened = args?.get("mark_rapid_opened_now")?.jsonPrimitive?.booleanOrNull == true
                val markBasalOpened = args?.get("mark_basal_opened_now")?.jsonPrimitive?.booleanOrNull == true

                fun findCatalog(query: String, preferBasal: Boolean): InsulinCatalogEntry? {
                    if (query.isBlank()) return null
                    val q = query.lowercase()
                    val exactId = InsulinCatalog.entries.firstOrNull { it.id.equals(q, ignoreCase = true) }
                    if (exactId != null) return exactId
                    val candidates = InsulinCatalog.entries.filter {
                        it.searchableText.contains(q) || it.displayName.lowercase().contains(q)
                    }
                    return if (preferBasal) {
                        candidates.firstOrNull { it.category == InsulinCategory.BASAL } ?: candidates.firstOrNull()
                    } else {
                        candidates.firstOrNull { it.category != InsulinCategory.BASAL } ?: candidates.firstOrNull()
                    }
                }

                findCatalog(rapidQuery, preferBasal = false)?.let { entry ->
                    regimen = regimen.copy(
                        rapidName = entry.displayName,
                        rapidOnsetMinutes = entry.onsetMinutes,
                        rapidPeakMinutes = entry.peakMinutes,
                        rapidDurationMinutes = entry.bolusDiaMinutes,
                        rapidFraction = entry.rapidFraction,
                        rapidUnitsPerContainer = entry.defaultContainerUnits,
                        rapidContainerType = entry.defaultContainerLabel,
                        rapidClinicalNotes = entry.clinicalNotes,
                        isPremixed = entry.category == InsulinCategory.PREMIXED
                    )
                }
                findCatalog(basalQuery, preferBasal = true)?.let { entry ->
                    regimen = regimen.copy(
                        basalName = entry.displayName,
                        basalDurationHours = (entry.durationMinutes / 60).coerceIn(6, 168),
                        basalUnitsPerContainer = entry.defaultContainerUnits,
                        basalContainerType = entry.defaultContainerLabel,
                        basalClinicalNotes = entry.clinicalNotes
                    )
                }
                if (basalDaily != null) {
                    regimen = regimen.copy(basalDailyScheduledUnits = basalDaily.coerceAtLeast(0.0))
                }
                if (rapidVol != null) {
                    regimen = regimen.copy(rapidUnitsPerContainer = rapidVol.coerceAtLeast(10.0))
                }
                if (basalVol != null) {
                    regimen = regimen.copy(basalUnitsPerContainer = basalVol.coerceAtLeast(10.0))
                }
                preferencesManager.setInsulinRegimen(regimen)
                if (markRapidOpened) preferencesManager.markRapidContainerOpenedNow()
                if (markBasalOpened) preferencesManager.markBasalContainerOpenedNow()

                ToolExecutionResult(
                    output = buildJsonObject {
                        put("status", "updated")
                        put("rapid_name", regimen.rapidName)
                        put("rapid_duration_minutes", regimen.rapidDurationMinutes)
                        put("basal_name", regimen.basalName)
                        put("basal_duration_hours", regimen.basalDurationHours)
                        put("basal_daily_scheduled_units", regimen.basalDailyScheduledUnits)
                    },
                    label = "💉 Insulinas configuradas"
                )
            }
            "update_alerts_and_calculator" -> {
                val current = preferencesManager.alertAndCalcConfigFlow.first()
                val alertsEnabled = args?.get("alerts_enabled")?.jsonPrimitive?.booleanOrNull ?: current.alertsEnabled
                val hypo = args?.get("hypo_threshold")?.jsonPrimitive?.doubleOrNull ?: current.hypoAlertThreshold
                val hyper = args?.get("hyper_threshold")?.jsonPrimitive?.doubleOrNull ?: current.hyperAlertThreshold
                val icr = args?.get("default_icr")?.jsonPrimitive?.doubleOrNull ?: current.defaultIcr
                val fsi = args?.get("default_fsi")?.jsonPrimitive?.doubleOrNull ?: current.defaultFsi
                val target = args?.get("default_target_glucose")?.jsonPrimitive?.doubleOrNull ?: current.defaultTargetGlucose
                preferencesManager.setAlertAndCalcConfig(
                    alertsEnabled = alertsEnabled,
                    hypoThreshold = hypo,
                    hyperThreshold = hyper,
                    defaultIcr = icr,
                    defaultFsi = fsi,
                    defaultTargetGlucose = target
                )
                ToolExecutionResult(
                    output = buildJsonObject {
                        put("status", "updated")
                        put("alerts_enabled", alertsEnabled)
                        put("hypo_threshold", hypo)
                        put("hyper_threshold", hyper)
                        put("default_icr", icr)
                        put("default_fsi", fsi)
                        put("default_target_glucose", target)
                    },
                    label = "⚙️ Alertas/Calc atualizados"
                )
            }
            "get_metabolic_history" -> {
                val hours = (args?.get("hours")?.jsonPrimitive?.intOrNull ?: 24).coerceIn(1, 720)
                val category = args?.get("category")?.jsonPrimitive?.contentOrNull?.lowercase() ?: "all"
                val sinceMs = System.currentTimeMillis() - hours.toLong() * 3_600_000L
                val dtFormatter = DateTimeFormatter.ofPattern("dd/MM HH:mm").withZone(ZoneId.systemDefault())

                val mealsText = if (category == "all" || category == "meals") {
                    val list = mealDao.getMealsSince(sinceMs)
                    if (list.isEmpty()) "Nenhuma refeição registrada."
                    else list.joinToString("\n") {
                        "${dtFormatter.format(Instant.ofEpochMilli(it.timestampEpochMs))} | ${it.carbsGrams ?: 0.0}g carb | ${it.description.orEmpty()} (${it.source})"
                    }
                } else ""

                val insulinsText = if (category == "all" || category == "insulins") {
                    val list = insulinDao.getInsulinsSince(sinceMs)
                    if (list.isEmpty()) "Nenhuma insulina registrada."
                    else list.joinToString("\n") {
                        "${dtFormatter.format(Instant.ofEpochMilli(it.timestampEpochMs))} | ${it.units ?: 0.0}U | ${it.type} (${it.source})"
                    }
                } else ""

                val glucoseText = if (category == "all" || category == "glucose") {
                    val list = glucoseDao.getAllValidReadingsSince(sinceMs)
                    if (list.isEmpty()) "Nenhuma leitura de glicose no período."
                    else {
                        val minG = list.minOf { it.value }.toInt()
                        val maxG = list.maxOf { it.value }.toInt()
                        val avgG = list.map { it.value }.average().toInt()
                        val step = (list.size / 24).coerceAtLeast(1)
                        val sampled = list.filterIndexed { idx, _ -> idx % step == 0 || idx == list.lastIndex }
                            .joinToString(", ") {
                                "${dtFormatter.format(Instant.ofEpochMilli(it.timestampEpochMs))}=${it.value.toInt()}"
                            }
                        "Total: ${list.size} leituras | Mín: $minG | Méd: $avgG | Máx: $maxG mg/dL\nAmostra: $sampled"
                    }
                } else ""

                val eventsText = if (category == "all" || category == "events") {
                    val list = contextEventDao.getEventsSince(sinceMs)
                    if (list.isEmpty()) "Nenhum evento/nota no período."
                    else list.joinToString("\n") {
                        "${dtFormatter.format(Instant.ofEpochMilli(it.timestampEpochMs))} | ${it.eventType}: ${it.description}"
                    }
                } else ""

                ToolExecutionResult(
                    output = buildJsonObject {
                        put("window_hours", hours)
                        if (mealsText.isNotBlank()) put("meals", mealsText)
                        if (insulinsText.isNotBlank()) put("insulins", insulinsText)
                        if (glucoseText.isNotBlank()) put("glucose", glucoseText)
                        if (eventsText.isNotBlank()) put("events", eventsText)
                    },
                    label = "📜 Histórico (${hours}h)"
                )
            }
            "get_last_scanned_product" -> {
                val cached = preferencesManager.getLastScannedFoodProduct()
                if (cached == null) {
                    ToolExecutionResult(
                        output = buildJsonObject {
                            put("status", "empty")
                            put("message", "Nenhum produto foi escaneado ou selecionado recentemente no leitor.")
                        },
                        label = "📷 Leitor vazio"
                    )
                } else {
                    val (prod, scannedAtMs) = cached
                    val dtFormatter = DateTimeFormatter.ofPattern("dd/MM HH:mm").withZone(ZoneId.systemDefault())
                    ToolExecutionResult(
                        output = buildJsonObject {
                            put("scanned_at", dtFormatter.format(Instant.ofEpochMilli(scannedAtMs)))
                            put("barcode", prod.barcode)
                            put("name", prod.name)
                            put("brand", prod.brand)
                            put("serving_size", prod.servingSize ?: "--")
                            put("carbs_per_100g", prod.carbsPer100g)
                            put("net_carbs_per_100g", prod.netCarbsPer100g)
                            put("carbs_per_serving", prod.carbsPerServing ?: 0.0)
                            put("sugars_per_100g", prod.sugarsPer100g)
                            put("fiber_per_100g", prod.fiberPer100g)
                            put("proteins_per_100g", prod.proteinsPer100g)
                            put("fat_per_100g", prod.fatPer100g)
                            put("kcal_per_100g", prod.kcalPer100g)
                            put("nutriscore", prod.nutriscoreGrade ?: "--")
                        },
                        label = "📷 ${prod.name.take(22)}"
                    )
                }
            }
            "lookup_food_product" -> {
                val barcode = args?.get("barcode")?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                val query = args?.get("query")?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                if (barcode.isNotBlank()) {
                    val res = openFoodFactsClient.fetchProduct(barcode)
                    res.fold(
                        onSuccess = { prod ->
                            preferencesManager.saveLastScannedFoodProduct(prod)
                            ToolExecutionResult(
                                output = buildJsonObject {
                                    put("barcode", prod.barcode)
                                    put("name", prod.name)
                                    put("brand", prod.brand)
                                    put("serving_size", prod.servingSize ?: "--")
                                    put("carbs_per_100g", prod.carbsPer100g)
                                    put("net_carbs_per_100g", prod.netCarbsPer100g)
                                    put("carbs_per_serving", prod.carbsPerServing ?: 0.0)
                                    put("sugars_per_100g", prod.sugarsPer100g)
                                    put("fiber_per_100g", prod.fiberPer100g)
                                    put("proteins_per_100g", prod.proteinsPer100g)
                                    put("fat_per_100g", prod.fatPer100g)
                                    put("nutriscore", prod.nutriscoreGrade ?: "--")
                                },
                                label = "🔍 ${prod.name.take(22)}"
                            )
                        },
                        onFailure = { err ->
                            ToolExecutionResult(buildJsonObject { put("error", err.message ?: "Produto não encontrado") })
                        }
                    )
                } else if (query.isNotBlank()) {
                    val res = openFoodFactsClient.searchProductsByName(query)
                    res.fold(
                        onSuccess = { search ->
                            val summary = search.products.take(5).joinToString("\n") { p ->
                                "${p.name} (${p.brand}) | Código: ${p.barcode} | Carb: ${p.carbsPer100g}g/100g | Açúcar: ${p.sugarsPer100g}g | Fibra: ${p.fiberPer100g}g | Porção: ${p.servingSize ?: "--"}"
                            }
                            ToolExecutionResult(
                                output = buildJsonObject {
                                    put("query", query)
                                    put("results", summary.ifBlank { "Nenhum produto encontrado para '$query'." })
                                },
                                label = "🔍 Busca: ${query.take(18)}"
                            )
                        },
                        onFailure = { err ->
                            ToolExecutionResult(buildJsonObject { put("error", err.message ?: "Erro na busca") })
                        }
                    )
                } else {
                    ToolExecutionResult(buildJsonObject { put("error", "Informe barcode ou query.") })
                }
            }
            "save_ai_memory" -> {
                val fact = args?.get("fact")?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                if (fact.isBlank()) {
                    ToolExecutionResult(buildJsonObject { put("error", "fact vazio") })
                } else {
                    preferencesManager.addAiLearnedMemory(fact)
                    ToolExecutionResult(
                        output = buildJsonObject {
                            put("status", "saved")
                            put("fact", fact)
                        },
                        label = "🧠 Aprendido"
                    )
                }
            }
            "create_insight" -> {
                val title = args?.get("title")?.jsonPrimitive?.contentOrNull?.trim()
                val text = args?.get("text")?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                val type = args?.get("type")?.jsonPrimitive?.contentOrNull?.trim() ?: "info"
                val topicKey = args?.get("topic_key")?.jsonPrimitive?.contentOrNull?.trim()
                val options = (args?.get("options") as? JsonArray)
                    ?.mapNotNull { it.jsonPrimitive.contentOrNull?.trim() }
                    .orEmpty()

                if (text.isBlank()) {
                    ToolExecutionResult(buildJsonObject { put("error", "text vazio") })
                } else {
                    createAiInsight(
                        title = title,
                        text = text,
                        type = type,
                        topicKey = topicKey,
                        options = options,
                        source = "ai"
                    ).fold(
                        onSuccess = { created ->
                            ToolExecutionResult(
                                output = buildJsonObject {
                                    put("status", "created")
                                    put("id", created.storageId ?: created.id)
                                    put("title", created.title.orEmpty())
                                    put("topic_key", created.ruleKey)
                                    put("type", created.type)
                                },
                                label = "💡 Insight criado"
                            )
                        },
                        onFailure = { err ->
                            val msg = err.message.orEmpty()
                            if (msg.startsWith("VETOED:")) {
                                val vetoedKey = msg.removePrefix("VETOED:")
                                ToolExecutionResult(
                                    output = buildJsonObject {
                                        put("status", "blocked_by_veto")
                                        put("topic_key", vetoedKey)
                                        put("message", "O usuário vetou insights sobre este tópico.")
                                    },
                                    label = "🚫 Tópico vetado"
                                )
                            } else {
                                ToolExecutionResult(buildJsonObject { put("error", msg.ifBlank { "Erro ao criar insight" }) })
                            }
                        }
                    )
                }
            }
            else -> ToolExecutionResult(buildJsonObject { put("error", "Tool desconhecida: $name") })
        }
    }

    override fun observeChatSessions(): Flow<List<ChatSession>> {
        return chatDao.observeSessions().map { entities ->
            entities.map { it.toDomain() }
        }
    }

    override fun observeChatMessages(sessionId: String): Flow<List<ChatMessage>> {
        return chatDao.observeMessagesForSession(sessionId).map { entities ->
            entities.map { it.toDomain() }
        }
    }

    override suspend fun createChatSession(title: String): Result<ChatSession> = withContext(Dispatchers.IO) {
        runCatching {
            val nowMs = System.currentTimeMillis()
            val entity = ChatSessionEntity(
                id = UUID.randomUUID().toString(),
                title = title.trim(),
                createdAtMs = nowMs,
                updatedAtMs = nowMs
            )
            chatDao.upsertSession(entity)
            entity.toDomain()
        }
    }

    override suspend fun appendChatMessage(sessionId: String, message: ChatMessage): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                val msgTimeMs = message.timestamp.toEpochMilli()
                val nowMs = maxOf(System.currentTimeMillis(), msgTimeMs)
                val existing = chatDao.getSessionById(sessionId)
                val currentTitle = existing?.title.orEmpty()
                val updatedTitle = if (message.role == "user" && isDefaultOrBlankTitle(currentTitle)) {
                    buildAutoTitle(message.content).ifBlank { currentTitle }
                } else {
                    currentTitle
                }
                val sessionEntity = ChatSessionEntity(
                    id = sessionId,
                    title = updatedTitle,
                    createdAtMs = existing?.createdAtMs ?: nowMs,
                    updatedAtMs = maxOf(existing?.updatedAtMs ?: 0L, nowMs)
                )
                chatDao.upsertSession(sessionEntity)
                chatDao.insertMessage(
                    ChatMessageEntity(
                        id = message.id,
                        sessionId = sessionId,
                        role = message.role,
                        content = message.content,
                        timestampMs = msgTimeMs,
                        imageUri = message.imageUri,
                        executedToolsJson = json.encodeToString(message.executedTools),
                        isLiveTranscript = message.isLiveTranscript
                    )
                )
            }
        }

    override suspend fun deleteChatSession(sessionId: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            chatDao.deleteSession(sessionId)
        }
    }

    override suspend fun clearAllChatSessions(): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            chatDao.clearAllSessions()
        }
    }

    override suspend fun migrateLegacyChatSessions(): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val legacy = preferencesManager.consumeLegacyChatSessions()
            if (legacy.isEmpty()) return@runCatching
            for (session in legacy) {
                val createdAtMs = session.messages.minOfOrNull { it.timestampMs } ?: session.updatedAtMs
                chatDao.upsertSession(
                    ChatSessionEntity(
                        id = session.id,
                        title = session.title,
                        createdAtMs = createdAtMs,
                        updatedAtMs = session.updatedAtMs
                    )
                )
                for (msg in session.messages) {
                    chatDao.insertMessage(
                        ChatMessageEntity(
                            id = msg.id,
                            sessionId = session.id,
                            role = msg.role,
                            content = msg.content,
                            timestampMs = msg.timestampMs,
                            executedToolsJson = json.encodeToString(msg.executedTools)
                        )
                    )
                }
            }
        }
    }

    override suspend fun extractMemoriesFromChat(messages: List<ChatMessage>): Result<Unit> =
        withContext(Dispatchers.IO + NonCancellable) {
            runCatching {
                val relevant = messages.filter { it.id != "welcome" && it.content.isNotBlank() }
                if (relevant.size >= 2 && relevant.any { it.role.equals("user", ignoreCase = true) }) {
                    geminiDirectService.extractAndSaveLearnedMemories(relevant)
                }
                Unit
            }
        }

    private fun buildAutoTitle(content: String): String {
        val normalized = content.replace(Regex("\\s+"), " ").trim()
        if (normalized.isBlank()) return ""
        return if (normalized.length <= 42) normalized else "${normalized.take(39).trimEnd()}..."
    }

    private fun isDefaultOrBlankTitle(title: String): Boolean {
        val t = title.trim()
        return t.isEmpty() || t.equals("Nova conversa", ignoreCase = true) || t.equals("New chat", ignoreCase = true)
    }

    override suspend fun getProfile(): Result<MetabolicProfile> = withContext(Dispatchers.IO) {
        runCatching {
            val entity = profileDao.getProfile() ?: MetabolicProfileEntity().also { profileDao.upsert(it) }
            MetabolicProfile(entity.targetMin, entity.targetMax, entity.age, entity.weight, entity.heightCm)
        }
    }

    override suspend fun updateProfile(
        age: Int?,
        weight: Double?,
        heightCm: Double?,
        targetMin: Double,
        targetMax: Double
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val current = profileDao.getProfile() ?: MetabolicProfileEntity()
            val safeMin = targetMin.coerceIn(50.0, 140.0)
            val safeMax = targetMax.coerceIn(safeMin + 20.0, 300.0)
            profileDao.upsert(
                current.copy(
                    age = age,
                    weight = weight,
                    heightCm = heightCm,
                    targetMin = safeMin,
                    targetMax = safeMax
                )
            )
        }
    }

    private fun GlucoseEntity.toDomain() = GlucoseReading(
        id = timestampEpochMs,
        timestamp = Instant.ofEpochMilli(timestampEpochMs),
        value = value,
        trend = GlucoseTrend.fromRaw(trendArrow),
        isError = isError,
        isCalibration = isCalibration
    )

    private fun MealEntity.toDomain() = MealMarker(
        id = id,
        timestamp = Instant.ofEpochMilli(timestampEpochMs),
        carbsGrams = carbsGrams,
        description = description
    )

    private fun InsulinEntity.toDomain() = InsulinMarker(
        id = id,
        timestamp = Instant.ofEpochMilli(timestampEpochMs),
        units = units,
        type = type
    )

    private fun ChatSessionEntity.toDomain() = ChatSession(
        id = id,
        title = title,
        createdAt = Instant.ofEpochMilli(createdAtMs),
        updatedAt = Instant.ofEpochMilli(updatedAtMs)
    )

    private fun ChatMessageEntity.toDomain() = ChatMessage(
        id = id,
        role = role,
        content = content,
        timestamp = Instant.ofEpochMilli(timestampMs),
        imageUri = imageUri,
        executedTools = runCatching {
            json.decodeFromString<List<String>>(executedToolsJson)
        }.getOrDefault(emptyList()),
        isLiveTranscript = isLiveTranscript
    )
}
