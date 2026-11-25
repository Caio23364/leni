package com.libre.metabolic.data.repository

import com.libre.metabolic.data.health.HealthConnectManager
import com.libre.metabolic.data.health.HealthConnectSyncSummary
import com.libre.metabolic.data.local.PreferencesManager
import com.libre.metabolic.worker.AlertNotifier
import com.libre.metabolic.data.local.TacoKnowledgeBase
import com.libre.metabolic.data.local.db.ContextEventDao
import com.libre.metabolic.data.local.db.ContextEventEntity
import com.libre.metabolic.data.local.db.GlucoseDao
import com.libre.metabolic.data.local.db.GlucoseEntity
import com.libre.metabolic.data.local.db.InsulinDao
import com.libre.metabolic.data.local.db.InsulinEntity
import com.libre.metabolic.data.local.db.MealDao
import com.libre.metabolic.data.local.db.MealEntity
import com.libre.metabolic.data.local.db.MetabolicProfileEntity
import com.libre.metabolic.data.local.db.ProfileDao
import com.libre.metabolic.data.remote.GeminiDirectService
import com.libre.metabolic.data.remote.LibreDirectClient
import com.libre.metabolic.data.remote.NightscoutDirectClient
import com.libre.metabolic.data.remote.ToolExecutionResult
import com.libre.metabolic.domain.engine.AnalyticsEngine
import com.libre.metabolic.domain.engine.PatternEngine
import com.libre.metabolic.domain.model.ActiveInsulin
import com.libre.metabolic.domain.model.ChartData
import com.libre.metabolic.domain.model.ChatMessage
import com.libre.metabolic.domain.model.ChatReply
import com.libre.metabolic.domain.model.DashboardState
import com.libre.metabolic.domain.model.GlucoseReading
import com.libre.metabolic.domain.model.GlucoseTrend
import com.libre.metabolic.domain.model.InsightItem
import com.libre.metabolic.domain.model.InsulinConsumptionReport
import com.libre.metabolic.domain.model.InsulinMarker
import com.libre.metabolic.domain.model.MealMarker
import com.libre.metabolic.domain.model.MetabolicProfile
import com.libre.metabolic.domain.model.TimelineEvent
import com.libre.metabolic.domain.repository.MetabolicRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class MetabolicRepositoryImpl @Inject constructor(
    private val glucoseDao: GlucoseDao,
    private val mealDao: MealDao,
    private val insulinDao: InsulinDao,
    private val contextEventDao: ContextEventDao,
    private val profileDao: ProfileDao,
    private val healthConnectManager: HealthConnectManager,
    private val preferencesManager: PreferencesManager,
    private val geminiDirectService: GeminiDirectService,
    private val libreDirectClient: LibreDirectClient,
    private val nightscoutDirectClient: NightscoutDirectClient,
    private val tacoKnowledgeBase: TacoKnowledgeBase,
    private val alertNotifier: AlertNotifier
) : MetabolicRepository {

    private val timeFormatter = DateTimeFormatter.ofPattern("HH:mm")
        .withZone(ZoneId.systemDefault())

    override fun observeLatestReadings(): Flow<List<GlucoseReading>> {
        return glucoseDao.observeAll().map { entities ->
            entities.map { it.toDomain() }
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

                val cgmReadingsDeferred = async { glucoseDao.getReadingsSince(fourteenDaysAgo).map { it.toDomain() } }
                val allReadingsDeferred = async { glucoseDao.getAllValidReadingsSince(fourteenDaysAgo).map { it.toDomain() } }
                val recentInsulinsDeferred = async { insulinDao.getInsulinsSince(diaWindowAgo).map { it.toDomain() } }
                val todayMealsDeferred = async { mealDao.getMealsSince(startOfDayMs).map { it.toDomain() } }
                val todayInsulinsDeferred = async { insulinDao.getInsulinsSince(startOfDayMs).map { it.toDomain() } }
                val profileDeferred = async { profileDao.getProfile() ?: MetabolicProfileEntity().also { profileDao.upsert(it) } }

                val cgmReadings = cgmReadingsDeferred.await()
                val allReadings = allReadingsDeferred.await()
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
                val since72h = Instant.now().minus(72, ChronoUnit.HOURS).toEpochMilli()
                val uiConfig = preferencesManager.getUiCustomization()
                if (!uiConfig.patternInsightsModuleEnabled) {
                    return@coroutineScope emptyList()
                }
                val glucoseDeferred = async { glucoseDao.getAllValidReadingsSince(since72h).map { it.toDomain() } }
                val mealsDeferred = async { mealDao.getMealsSince(since72h).map { it.toDomain() } }
                val insulinsDeferred = async { insulinDao.getInsulinsSince(since72h).map { it.toDomain() } }
                val hcEnabled = preferencesManager.healthConnectEnabledFlow.first()
                val physioDeferred = async {
                    if (hcEnabled) healthConnectManager.readPhysiologicalContext(24)
                    else com.libre.metabolic.data.health.PhysiologicalContext()
                }

                PatternEngine.getAllInsights(
                    glucose = glucoseDeferred.await(),
                    meals = mealsDeferred.await(),
                    insulins = insulinsDeferred.await(),
                    physio = physioDeferred.await()
                )
            }
        }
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

                val since24h = Instant.now().minus(24, ChronoUnit.HOURS).toEpochMilli()
                glucoseDao.getAllValidReadingsSince(since24h).maxByOrNull { it.timestampEpochMs }?.let { latest ->
                    preferencesManager.saveLastGlucoseSnapshot(
                        value = latest.value,
                        trendArrow = latest.trendArrow,
                        formattedTime = timeFormatter.format(Instant.ofEpochMilli(latest.timestampEpochMs))
                    )
                    val minsAgo = java.time.Duration.between(
                        Instant.ofEpochMilli(latest.timestampEpochMs),
                        Instant.now()
                    ).toMinutes()
                    alertNotifier.checkAndNotify(latest.value, minsAgo)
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
                        formattedTime = timeFormatter.format(Instant.ofEpochMilli(latest.timestampEpochMs))
                    )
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
            glucoseDao.insert(
                GlucoseEntity(
                    timestampEpochMs = now.toEpochMilli(),
                    value = value,
                    trendArrow = "→",
                    isCalibration = true
                )
            )
            preferencesManager.saveLastGlucoseSnapshot(value, "→", timeFormatter.format(now))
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
                val cgmReadingsDeferred = async { glucoseDao.getReadingsSince(since24h).map { it.toDomain() } }
                val allReadingsDeferred = async { glucoseDao.getAllValidReadingsSince(since24h).map { it.toDomain() } }
                val profileDeferred = async { profileDao.getProfile() ?: MetabolicProfileEntity() }
                val physioDeferred = async { healthConnectManager.readPhysiologicalContext(24) }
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
                val readings = cgmReadingsDeferred.await().ifEmpty { allReadingsDeferred.await() }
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

                val systemPrompt = """
                    Você é Leni, uma IA especialista em inteligência metabólica e estabilidade glicêmica conversando com o paciente.
                    Responda no mesmo idioma da mensagem do usuário (Português ou Inglês).
                    Seja conciso, calmo, claro e bem estruturado (use listas curtas com `-` e **negrito** apenas em números ou pontos-chave).
                    Você possui ferramentas (tools) para registrar ações reais no diário do usuário:
                    - Use `record_meal` quando o usuário pedir para registrar/anotar uma refeição ou carboidratos.
                    - Use `record_insulin` quando pedir para registrar/aplicar uma dose de insulina ('Rápida', 'Basal' ou 'Pré-mistura').
                    - Use `calibrate_glucose` quando informar uma glicemia capilar/ponta de dedo para calibrar.
                    - Use `record_context_event` para registrar exercício, estresse, sintomas ou notas.
                    - Use `search_taco` para consultar alimentos na Tabela TACO brasileira quando não estiverem no contexto abaixo.
                    - Use `get_metabolic_summary` para ver detalhes completos do perfil, histórico recente, insulinas em uso, consumo mensal e métricas de 14 dias.
                    Nunca afirme ter registrado algo sem antes executar a tool correspondente. Nunca prescreva doses médicas — apenas estimativas educacionais.

                    Estado atual (24h):
                    - Glicose Atual: ${latest?.value?.toInt() ?: "--"} mg/dL (${latest?.trend?.arrow ?: "→"})
                    - Faixa-alvo: ${profile.targetMin.toInt()}–${profile.targetMax.toInt()} mg/dL
                    - Insulina Ativa (IOB): ${iob.activeUnits} U (${iob.durationLeftMinutes} min restantes, DIA ${regimen.rapidDurationMinutes} min)
                    - Insulina Rápida / Bolus do usuário: $rapidSummary
                    - Insulina Basal do usuário: $basalSummary
                    - TIR 24h: ${metrics.tir}% | TITR (70-140): ${metrics.titr}% | GRI: ${metrics.gri} (Zona ${metrics.griZone}) | Média: ${metrics.mean} mg/dL | CV: ${metrics.cv}%
                    - Sono recente: ${physio.sleepHoursLastNight?.let { "%.1fh".format(it) } ?: "--"} | Passos 24h: ${physio.stepsCount} | FC média: ${physio.avgHeartRateBpm?.toInt() ?: "--"} bpm | Exercício 24h: ${physio.recentExerciseMinutes} min | HRV: ${physio.avgHrvMs?.toInt() ?: "--"} ms
                    - Perfil físico: Idade ${profile.age ?: "--"} anos | Peso ${profile.weight ?: "--"} kg | Altura ${profile.heightCm ?: "--"} cm | IMC ${MetabolicProfile(profile.targetMin, profile.targetMax, profile.age, profile.weight, profile.heightCm).bmi ?: "--"}
                    $photoGuidance
                    $tacoContext
                """.trimIndent()

                geminiDirectService.generateReplyWithTools(
                    apiKey = apiKey,
                    model = model,
                    baseUrl = baseUrl,
                    systemPrompt = systemPrompt,
                    history = history,
                    attachment = attachment,
                    toolExecutor = { name, args -> executeChatTool(name, args) }
                )
            }
        }

    override suspend fun runPeriodicAiInsightIfDue(): Result<Boolean> = withContext(Dispatchers.IO) {
        runCatching {
            val uiConfig = preferencesManager.getUiCustomization()
            if (!uiConfig.aiModuleEnabled || !uiConfig.patternInsightsModuleEnabled) {
                return@runCatching false
            }
            val apiKey = preferencesManager.getGeminiApiKey().trim()
            if (apiKey.isBlank()) {
                return@runCatching false
            }

            val nowMs = System.currentTimeMillis()
            val lastAiRunMs = preferencesManager.getLastAiInsightRunMs()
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

            val model = preferencesManager.getGeminiModel()
            val baseUrl = preferencesManager.getAiBaseUrl()
            val sysPrompt = """
                Você é o motor de insights periódicos (4h) do app Leni.
                Gere um insight BREVE (2 a 3 frases objetivas em Português Brasileiro, sem cumprimentos e sem prescrever doses médicas) analisando a janela metabólica atual e apontando o padrão mais útil para o usuário.
            """.trimIndent()
            val userSummaryPrompt = buildString {
                appendLine("Resumo 24h após janela inicial de 48h:")
                appendLine("- Leituras 24h: ${readings24h.size} | Média: ${metrics24h.mean} mg/dL | TIR: ${metrics24h.tir}% | TBR: ${metrics24h.hypo}% | TAR: ${metrics24h.hyper}% | CV: ${metrics24h.cv}% | GRI: ${metrics24h.gri} (${metrics24h.griZone})")
                appendLine("- Insulinas configuradas: Rápida ${regimen.rapidName} | Basal ${regimen.basalName}")
                if (recentMeals.isNotBlank()) appendLine("- Refeições recentes: $recentMeals")
                if (recentInsulins.isNotBlank()) appendLine("- Insulinas recentes: $recentInsulins")
                physio.sleepHoursLastNight?.let { appendLine("- Sono: ${"%.1f".format(it)}h | Passos: ${physio.stepsCount} | Exercício: ${physio.recentExerciseMinutes} min") }
            }

            val reply = geminiDirectService.generateReplyWithTools(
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

            val cleanText = reply.text.trim()
            if (cleanText.isNotBlank() && !cleanText.startsWith("⚠️")) {
                preferencesManager.setLastAiInsightRunMs(nowMs)
                contextEventDao.insert(
                    ContextEventEntity(
                        timestampEpochMs = nowMs,
                        insightId = null,
                        eventType = "🤖 Insight IA (4h)",
                        description = if (cleanText.length > 180) "${cleanText.take(177)}..." else cleanText,
                        alertPrompt = cleanText
                    )
                )
                true
            } else {
                false
            }
        }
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
            else -> ToolExecutionResult(buildJsonObject { put("error", "Tool desconhecida: $name") })
        }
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
}
