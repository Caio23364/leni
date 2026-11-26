package com.libre.metabolic.domain.model

import java.time.Instant

enum class GlucoseTrend(val arrow: String, val label: String) {
    FALLING_FAST("↓", "Caindo rápido"),
    FALLING("↘", "Caindo"),
    STABLE("→", "Estável"),
    RISING("↗", "Subindo"),
    RISING_FAST("↑", "Subindo rápido");

    companion object {
        fun fromRaw(raw: String?): GlucoseTrend {
            return when (raw?.trim()) {
                "1", "↓" -> FALLING_FAST
                "2", "↘" -> FALLING
                "3", "→" -> STABLE
                "4", "↗" -> RISING
                "5", "↑" -> RISING_FAST
                else -> STABLE
            }
        }
    }
}

enum class TimeRangeFilter(val label: String, val hours: Long) {
    THREE_HOURS("3h", 3),
    SIX_HOURS("6h", 6),
    TWELVE_HOURS("12h", 12),
    TWENTY_FOUR_HOURS("24h", 24),
    SEVEN_DAYS("7d", 24 * 7)
}

data class GlucoseReading(
    val id: Long,
    val timestamp: Instant,
    val value: Double,
    val trend: GlucoseTrend,
    val isError: Boolean = false,
    val isCalibration: Boolean = false
)

data class PredictionPoint(
    val timestamp: Instant,
    val predicted: Double,
    val min: Double,
    val max: Double
)

data class MealMarker(
    val id: Long,
    val timestamp: Instant,
    val carbsGrams: Double?,
    val description: String?
)

data class InsulinMarker(
    val id: Long,
    val timestamp: Instant,
    val units: Double?,
    val type: String
)

data class DashboardMetrics(
    val tir: Double = 0.0,
    val titr: Double = 0.0,
    val hypo: Double = 0.0,
    val severeHypo: Double = 0.0,
    val hyper: Double = 0.0,
    val severeHyper: Double = 0.0,
    val cv: Double = 0.0,
    val mean: Double = 0.0,
    val gmi: Double = 0.0,
    val gri: Double = 0.0,
    val griZone: String = "A",
    val totalReadings: Int = 0
)

data class AdvancedMetrics(
    val tirStreakFormatted: String = "0m",
    val daysTir70Streak: Int = 0,
    val exact100Count: Int = 0,
    val highs24h: Int = 0,
    val lows24h: Int = 0,
    val totalCarbs: Double = 0.0,
    val totalInsulin: Double = 0.0
)

data class ActiveInsulin(
    val activeUnits: Double = 0.0,
    val durationLeftMinutes: Int = 0,
    val insulinName: String = "",
    val configuredDiaMinutes: Int = 240
)

data class InsulinConsumptionItem(
    val name: String,
    val category: String,
    val containerLabel: String,
    val unitsPerContainer: Double,
    val avgDailyUnits: Double,
    val estimatedDaysPerContainer: Double? = null,
    val estimatedContainersPerMonth: Double? = null,
    val estimatedMonthlyUnits: Double = 0.0,
    val openedAtEpochMs: Long? = null,
    val unitsUsedSinceOpened: Double = 0.0,
    val remainingUnitsInCurrentContainer: Double? = null,
    val estimatedDaysLeftInCurrentContainer: Double? = null,
    val loggedDays: Int = 0,
    val doseCount: Int = 0,
    val totalPeriodUnits: Double = 0.0
)

data class InsulinConsumptionReport(
    val rapid: InsulinConsumptionItem,
    val basal: InsulinConsumptionItem,
    val observedDays: Int = 1
)

data class LagTimeStatus(
    val warning: Boolean = false,
    val rateOfChange: Double = 0.0
)

data class MetabolicProfile(
    val targetMin: Double = 70.0,
    val targetMax: Double = 180.0,
    val age: Int? = null,
    val weight: Double? = null,
    val heightCm: Double? = null
) {
    val bmi: Double?
        get() {
            val w = weight ?: return null
            val h = heightCm ?: return null
            if (!w.isFinite() || !h.isFinite() || w <= 0.0 || h <= 40.0) return null
            val meters = h / 100.0
            val raw = w / (meters * meters)
            if (!raw.isFinite()) return null
            return kotlin.math.round(raw * 10.0) / 10.0
        }
}

data class DashboardState(
    val metrics: DashboardMetrics = DashboardMetrics(),
    val advancedMetrics: AdvancedMetrics = AdvancedMetrics(),
    val lagTime: LagTimeStatus = LagTimeStatus(),
    val activeInsulin: ActiveInsulin = ActiveInsulin(),
    val profile: MetabolicProfile = MetabolicProfile()
)

data class ChartData(
    val history: List<GlucoseReading> = emptyList(),
    val prediction: List<PredictionPoint> = emptyList(),
    val insulins: List<InsulinMarker> = emptyList(),
    val meals: List<MealMarker> = emptyList(),
    val rapidDurationMinutes: Int = 240,
    val basalDurationHours: Int = 24,
    val rapidInsulinName: String = "",
    val basalInsulinName: String = ""
)

enum class InsightDecision {
    ACCEPTED,
    DENIED,
    VETOED,
    CANCELLED
}

data class InsightItem(
    val id: Long,
    val type: String,
    val text: String,
    val options: List<String>,
    val title: String? = null,
    val source: String = "pattern",
    val ruleKey: String = "",
    val storageId: Long? = null,
    val createdAtMs: Long? = null
)

data class InsightActionReceipt(
    val insightEntityId: Long,
    val patternInsightId: Long? = null,
    val wasExistingRow: Boolean,
    val previousStatus: String? = null,
    val previousChosenAction: String? = null,
    val previousExpiresAtMs: Long? = null,
    val contextEventId: Long? = null
)

data class VetoedInsightInfo(
    val id: Long,
    val title: String?,
    val text: String,
    val ruleKey: String,
    val source: String,
    val updatedAtMs: Long
)

data class TimelineEvent(
    val id: Long,
    val category: String,
    val timestamp: Instant,
    val type: String,
    val description: String,
    val source: String,
    val alertPrompt: String? = null
)

data class ChatMessage(
    val id: String,
    val role: String, // "user" or "model"
    val content: String,
    val timestamp: Instant = Instant.now(),
    val imageUri: String? = null,
    val executedTools: List<String> = emptyList(),
    val isLiveTranscript: Boolean = false
)

data class ChatSession(
    val id: String,
    val title: String,
    val createdAt: Instant = Instant.now(),
    val updatedAt: Instant = Instant.now()
)

data class ChatReply(
    val text: String,
    val executedTools: List<String> = emptyList()
)
