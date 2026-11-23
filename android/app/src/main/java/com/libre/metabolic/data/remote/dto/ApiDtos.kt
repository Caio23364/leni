package com.libre.metabolic.data.remote.dto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class DashboardResponseDto(
    val metrics: MetricsDto? = null,
    @SerialName("advanced_metrics") val advancedMetrics: AdvancedMetricsDto? = null,
    @SerialName("lag_time") val lagTime: LagTimeDto? = null,
    @SerialName("active_insulin") val activeInsulin: ActiveInsulinDto? = null,
    val profile: ProfileDto? = null
)

@Serializable
data class MetricsDto(
    val tir: Double = 0.0,
    val hypo: Double = 0.0,
    @SerialName("severe_hypo") val severeHypo: Double = 0.0,
    val hyper: Double = 0.0,
    @SerialName("severe_hyper") val severeHyper: Double = 0.0,
    val cv: Double = 0.0,
    val mean: Double = 0.0,
    val gmi: Double = 0.0,
    @SerialName("total_readings") val totalReadings: Int = 0
)

@Serializable
data class AdvancedMetricsDto(
    @SerialName("tir_streak_formatted") val tirStreakFormatted: String = "0m",
    @SerialName("days_tir_70_streak") val daysTir70Streak: Int = 0,
    @SerialName("exact_100_count") val exact100Count: Int = 0,
    @SerialName("highs_24h") val highs24h: Int = 0,
    @SerialName("lows_24h") val lows24h: Int = 0,
    @SerialName("total_carbs") val totalCarbs: Double = 0.0,
    @SerialName("total_insulin") val totalInsulin: Double = 0.0
)

@Serializable
data class LagTimeDto(
    val warning: Boolean = false,
    val roc: Double = 0.0
)

@Serializable
data class ActiveInsulinDto(
    val activeUnits: Double = 0.0,
    val durationLeft: Int = 0
)

@Serializable
data class ProfileDto(
    @SerialName("target_min") val targetMin: Double = 70.0,
    @SerialName("target_max") val targetMax: Double = 180.0,
    val age: Int? = null,
    val weight: Double? = null
)

@Serializable
data class ChartDataResponseDto(
    val history: List<GlucoseReadingDto> = emptyList(),
    val prediction: List<PredictionPointDto> = emptyList(),
    val insulins: List<InsulinEventDto> = emptyList(),
    val meals: List<MealEventDto> = emptyList()
)

@Serializable
data class GlucoseReadingDto(
    val id: Long = 0,
    val timestamp: String,
    val value: Double,
    @SerialName("trend_arrow") val trendArrow: String? = null,
    @SerialName("is_error") val isError: Boolean = false
)

@Serializable
data class PredictionPointDto(
    val timestamp: String,
    val predicted: Double,
    val min: Double,
    val max: Double
)

@Serializable
data class InsulinEventDto(
    val id: Long = 0,
    val timestamp: String,
    val units: Double? = null,
    val type: String = "Rápida"
)

@Serializable
data class MealEventDto(
    val id: Long = 0,
    val timestamp: String,
    @SerialName("carbs_g") val carbsG: Double? = null,
    val description: String? = null
)

@Serializable
data class InsightsResponseDto(
    val insights: List<InsightDto> = emptyList()
)

@Serializable
data class InsightDto(
    val id: Long,
    val type: String,
    val text: String,
    val options: List<String> = emptyList()
)

@Serializable
data class TimelineResponseDto(
    val events: List<TimelineEventDto> = emptyList()
)

@Serializable
data class TimelineEventDto(
    val id: Long,
    val category: String,
    val timestamp: String,
    val type: String,
    val desc: String = "",
    val source: String = "Manual"
)

@Serializable
data class CalibrateRequestDto(val value: Double)

@Serializable
data class MealRequestDto(val carbs: Double?, val description: String?)

@Serializable
data class InsulinRequestDto(val units: Double?, val type: String)

@Serializable
data class ContextEventRequestDto(
    @SerialName("insight_id") val insightId: Long,
    val answer: String,
    val description: String?
)

@Serializable
data class HealthConnectReadingDto(
    val time: String,
    val level: Double,
    @SerialName("trend_arrow") val trendArrow: String? = null
)

@Serializable
data class HealthConnectSyncRequestDto(
    val readings: List<HealthConnectReadingDto>
)

@Serializable
data class HealthConnectSyncResponseDto(
    val status: String,
    val inserted: Int = 0
)

@Serializable
data class ProfileUpdateRequestDto(
    val age: Int?,
    val weight: Double?
)

@Serializable
data class ChatResponseDto(
    val response: String? = null,
    val audio: String? = null
)

@Serializable
data class ChatHistoryItemDto(
    val role: String,
    val content: String
)

@Serializable
data class GenericStatusDto(
    val status: String = "success"
)
