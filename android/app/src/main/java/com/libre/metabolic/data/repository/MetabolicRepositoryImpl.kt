package com.libre.metabolic.data.repository

import com.libre.metabolic.data.health.HealthConnectManager
import com.libre.metabolic.data.local.PreferencesManager
import com.libre.metabolic.data.local.db.GlucoseDao
import com.libre.metabolic.data.local.db.GlucoseEntity
import com.libre.metabolic.data.remote.MetabolicApiService
import com.libre.metabolic.data.remote.dto.CalibrateRequestDto
import com.libre.metabolic.data.remote.dto.ChatHistoryItemDto
import com.libre.metabolic.data.remote.dto.ContextEventRequestDto
import com.libre.metabolic.data.remote.dto.HealthConnectSyncRequestDto
import com.libre.metabolic.data.remote.dto.InsulinRequestDto
import com.libre.metabolic.data.remote.dto.MealRequestDto
import com.libre.metabolic.data.remote.dto.ProfileUpdateRequestDto
import com.libre.metabolic.domain.model.ActiveInsulin
import com.libre.metabolic.domain.model.AdvancedMetrics
import com.libre.metabolic.domain.model.ChartData
import com.libre.metabolic.domain.model.ChatMessage
import com.libre.metabolic.domain.model.DashboardMetrics
import com.libre.metabolic.domain.model.DashboardState
import com.libre.metabolic.domain.model.GlucoseReading
import com.libre.metabolic.domain.model.GlucoseTrend
import com.libre.metabolic.domain.model.InsightItem
import com.libre.metabolic.domain.model.InsulinMarker
import com.libre.metabolic.domain.model.LagTimeStatus
import com.libre.metabolic.domain.model.MealMarker
import com.libre.metabolic.domain.model.MetabolicProfile
import com.libre.metabolic.domain.model.PredictionPoint
import com.libre.metabolic.domain.model.TimelineEvent
import com.libre.metabolic.domain.repository.MetabolicRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class MetabolicRepositoryImpl @Inject constructor(
    private val api: MetabolicApiService,
    private val glucoseDao: GlucoseDao,
    private val healthConnectManager: HealthConnectManager,
    private val preferencesManager: PreferencesManager,
    private val json: Json
) : MetabolicRepository {

    private val timeFormatter = DateTimeFormatter.ofPattern("HH:mm")
        .withZone(ZoneId.systemDefault())

    override fun observeLatestReadings(): Flow<List<GlucoseReading>> {
        return glucoseDao.observeAll().map { entities ->
            entities.map { entity ->
                GlucoseReading(
                    id = entity.remoteId,
                    timestamp = Instant.ofEpochMilli(entity.timestampEpochMs),
                    value = entity.value,
                    trend = GlucoseTrend.fromRaw(entity.trendArrow),
                    isError = entity.isError
                )
            }
        }
    }

    override suspend fun getDashboard(): Result<DashboardState> = runCatching {
        val dto = api.getDashboard()
        DashboardState(
            metrics = dto.metrics?.let {
                DashboardMetrics(
                    tir = it.tir,
                    hypo = it.hypo,
                    severeHypo = it.severeHypo,
                    hyper = it.hyper,
                    severeHyper = it.severeHyper,
                    cv = it.cv,
                    mean = it.mean,
                    gmi = it.gmi,
                    totalReadings = it.totalReadings
                )
            } ?: DashboardMetrics(),
            advancedMetrics = dto.advancedMetrics?.let {
                AdvancedMetrics(
                    tirStreakFormatted = it.tirStreakFormatted,
                    daysTir70Streak = it.daysTir70Streak,
                    exact100Count = it.exact100Count,
                    highs24h = it.highs24h,
                    lows24h = it.lows24h,
                    totalCarbs = it.totalCarbs,
                    totalInsulin = it.totalInsulin
                )
            } ?: AdvancedMetrics(),
            lagTime = dto.lagTime?.let {
                LagTimeStatus(warning = it.warning, rateOfChange = it.roc)
            } ?: LagTimeStatus(),
            activeInsulin = dto.activeInsulin?.let {
                ActiveInsulin(activeUnits = it.activeUnits, durationLeftMinutes = it.durationLeft)
            } ?: ActiveInsulin(),
            profile = dto.profile?.let {
                MetabolicProfile(
                    targetMin = it.targetMin,
                    targetMax = it.targetMax,
                    age = it.age,
                    weight = it.weight
                )
            } ?: MetabolicProfile()
        )
    }

    override suspend fun getChartData(): Result<ChartData> = runCatching {
        val dto = api.getChartData()
        val readings = dto.history.map { r ->
            val instant = runCatching { Instant.parse(r.timestamp) }.getOrElse { Instant.now() }
            GlucoseReading(
                id = r.id,
                timestamp = instant,
                value = r.value,
                trend = GlucoseTrend.fromRaw(r.trendArrow),
                isError = r.isError
            )
        }

        if (readings.isNotEmpty()) {
            val entities = readings.map { r ->
                GlucoseEntity(
                    timestampEpochMs = r.timestamp.toEpochMilli(),
                    remoteId = r.id,
                    value = r.value,
                    trendArrow = r.trend.arrow,
                    isError = r.isError
                )
            }
            glucoseDao.insertAll(entities)
            val latest = readings.last()
            preferencesManager.saveLastGlucoseSnapshot(
                value = latest.value,
                trendArrow = latest.trend.arrow,
                formattedTime = timeFormatter.format(latest.timestamp)
            )
        }

        ChartData(
            history = readings,
            prediction = dto.prediction.map { p ->
                PredictionPoint(
                    timestamp = runCatching { Instant.parse(p.timestamp) }.getOrElse { Instant.now() },
                    predicted = p.predicted,
                    min = p.min,
                    max = p.max
                )
            },
            insulins = dto.insulins.map { i ->
                InsulinMarker(
                    id = i.id,
                    timestamp = runCatching { Instant.parse(i.timestamp) }.getOrElse { Instant.now() },
                    units = i.units,
                    type = i.type
                )
            },
            meals = dto.meals.map { m ->
                MealMarker(
                    id = m.id,
                    timestamp = runCatching { Instant.parse(m.timestamp) }.getOrElse { Instant.now() },
                    carbsGrams = m.carbsG,
                    description = m.description
                )
            }
        )
    }

    override suspend fun getInsights(): Result<List<InsightItem>> = runCatching {
        api.getInsights().insights.map {
            InsightItem(id = it.id, type = it.type, text = it.text, options = it.options)
        }
    }

    override suspend fun getTimeline(): Result<List<TimelineEvent>> = runCatching {
        api.getTimeline().events.map {
            TimelineEvent(
                id = it.id,
                category = it.category,
                timestamp = runCatching { Instant.parse(it.timestamp) }.getOrElse { Instant.now() },
                type = it.type,
                description = it.desc,
                source = it.source
            )
        }
    }

    override suspend fun syncLibre(): Result<Unit> = runCatching {
        api.syncLibre()
        Unit
    }

    override suspend fun syncHealthConnectToBackend(): Result<Int> = runCatching {
        val readings = healthConnectManager.readRecentGlucose(hoursBack = 24)
        if (readings.isEmpty()) return@runCatching 0
        val res = api.syncHealthConnect(HealthConnectSyncRequestDto(readings))
        res.inserted
    }

    override suspend fun calibrateGlucose(value: Double): Result<Unit> = runCatching {
        api.calibrate(CalibrateRequestDto(value))
        Unit
    }

    override suspend fun recordMeal(carbs: Double?, description: String?): Result<Unit> = runCatching {
        api.recordMeal(MealRequestDto(carbs, description))
        Unit
    }

    override suspend fun recordInsulin(units: Double?, type: String): Result<Unit> = runCatching {
        api.recordInsulin(InsulinRequestDto(units, type))
        Unit
    }

    override suspend fun recordContextEvent(
        insightId: Long,
        answer: String,
        description: String?
    ): Result<Unit> = runCatching {
        api.recordContextEvent(ContextEventRequestDto(insightId, answer, description))
        Unit
    }

    override suspend fun deleteEvent(category: String, id: Long): Result<Unit> = runCatching {
        api.deleteEvent(category, id)
        Unit
    }

    override suspend fun sendChatMessage(history: List<ChatMessage>, attachment: File?): Result<String> =
        runCatching {
            val historyDtos = history.map { ChatHistoryItemDto(role = it.role, content = it.content) }
            val historyBody = json.encodeToString(historyDtos)
                .toRequestBody("application/json".toMediaType())

            val filePart = attachment?.let { file ->
                val mime = when (file.extension.lowercase()) {
                    "jpg", "jpeg" -> "image/jpeg"
                    "png" -> "image/png"
                    "m4a", "mp3", "wav" -> "audio/mpeg"
                    else -> "application/octet-stream"
                }
                val reqFile = file.asRequestBody(mime.toMediaType())
                MultipartBody.Part.createFormData("file", file.name, reqFile)
            }

            val response = api.sendChat(historyBody, filePart)
            response.response ?: "Sem resposta do assistente."
        }

    override suspend fun getProfile(): Result<MetabolicProfile> = runCatching {
        val dto = api.getProfile()
        MetabolicProfile(
            targetMin = dto.targetMin,
            targetMax = dto.targetMax,
            age = dto.age,
            weight = dto.weight
        )
    }

    override suspend fun updateProfile(age: Int?, weight: Double?): Result<Unit> = runCatching {
        api.updateProfile(ProfileUpdateRequestDto(age, weight))
        Unit
    }
}
