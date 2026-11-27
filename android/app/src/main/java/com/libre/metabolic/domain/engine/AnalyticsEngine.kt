package com.libre.metabolic.domain.engine

import com.libre.metabolic.data.local.InsulinRegimenConfig
import com.libre.metabolic.domain.model.ActiveInsulin
import com.libre.metabolic.domain.model.AdvancedMetrics
import com.libre.metabolic.domain.model.DashboardMetrics
import com.libre.metabolic.domain.model.GlucoseReading
import com.libre.metabolic.domain.model.InsulinConsumptionItem
import com.libre.metabolic.domain.model.InsulinConsumptionReport
import com.libre.metabolic.domain.model.InsulinMarker
import com.libre.metabolic.domain.model.LagTimeStatus
import com.libre.metabolic.domain.model.MealMarker
import com.libre.metabolic.domain.model.PredictionPoint
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlin.math.sqrt

object AnalyticsEngine {

    private const val MAX_TIR_STREAK_GAP_MS = 12L * 60L * 60L * 1000L
    private const val MIN_ROC_GAP_MINUTES = 1.0
    private const val PREFERRED_ROC_GAP_MINUTES = 4.0
    private const val MAX_ROC_GAP_MINUTES = 60.0

    fun calculateMetrics(
        glucoseValues: List<Double>,
        targetMin: Double = 70.0,
        targetMax: Double = 180.0
    ): DashboardMetrics {
        val valid = glucoseValues.filter { it.isFinite() && it > 0.0 }
        if (valid.isEmpty()) return DashboardMetrics()

        val safeMin = minOf(targetMin, targetMax)
        val safeMax = maxOf(targetMin, targetMax)

        val total = valid.size
        val inTarget = valid.count { it in safeMin..safeMax }
        val inTightTarget = valid.count { it in 70.0..140.0 }
        val inHypo = valid.count { it < safeMin }
        val inSevereHypo = valid.count { it < 54.0 }
        val inHyper = valid.count { it > safeMax }
        val inSevereHyper = valid.count { it > 250.0 }

        val tir = (inTarget.toDouble() / total) * 100.0
        val titr = (inTightTarget.toDouble() / total) * 100.0
        val hypo = (inHypo.toDouble() / total) * 100.0
        val severeHypo = (inSevereHypo.toDouble() / total) * 100.0
        val hyper = (inHyper.toDouble() / total) * 100.0
        val severeHyper = (inSevereHyper.toDouble() / total) * 100.0

        // Glycemia Risk Index (Klonoff et al., J Diabetes Sci Technol 2023; PMC10012056)
        val griVLow = (valid.count { it < 54.0 }.toDouble() / total) * 100.0
        val griLow = (valid.count { it >= 54.0 && it < 70.0 }.toDouble() / total) * 100.0
        val griHigh = (valid.count { it > 180.0 && it <= 250.0 }.toDouble() / total) * 100.0
        val griVHigh = (valid.count { it > 250.0 }.toDouble() / total) * 100.0
        val rawGri = ((3.0 * griVLow) + (2.4 * griLow) + (1.6 * griVHigh) + (0.8 * griHigh)).coerceIn(0.0, 100.0)
        val gri = round1(rawGri)
        val griZone = when {
            gri <= 20.0 -> "A"
            gri <= 40.0 -> "B"
            gri <= 60.0 -> "C"
            gri <= 80.0 -> "D"
            else -> "E"
        }

        val mean = valid.average()
        val std = if (total > 1) {
            val variance = valid.sumOf { (it - mean).pow(2) } / (total - 1)
            sqrt(variance)
        } else 0.0

        val cv = if (std > 0.0 && mean > 0.0) (std / mean) * 100.0 else 0.0
        val gmi = 3.31 + 0.02392 * mean

        return DashboardMetrics(
            tir = round1(tir),
            titr = round1(titr),
            hypo = round1(hypo),
            severeHypo = round1(severeHypo),
            hyper = round1(hyper),
            severeHyper = round1(severeHyper),
            cv = round1(cv),
            mean = round1(mean),
            gmi = round1(gmi),
            gri = gri,
            griZone = griZone,
            totalReadings = total
        )
    }

    fun calculateAdvancedMetrics(
        readings: List<GlucoseReading>,
        todayMeals: List<MealMarker>,
        todayInsulins: List<InsulinMarker>,
        targetMin: Double = 70.0,
        targetMax: Double = 180.0,
        now: Instant = Instant.now(),
        zoneId: ZoneId = ZoneId.systemDefault()
    ): AdvancedMetrics {
        val validReadings = readings.filter { it.value.isFinite() && it.value > 0.0 }
        val totalCarbs = round1(todayMeals.sumOf { (it.carbsGrams ?: 0.0).takeIf { v -> v.isFinite() && v >= 0.0 } ?: 0.0 })
        val totalInsulin = round1(todayInsulins.sumOf { (it.units ?: 0.0).takeIf { v -> v.isFinite() && v >= 0.0 } ?: 0.0 })
        if (validReadings.isEmpty()) {
            return AdvancedMetrics(totalCarbs = totalCarbs, totalInsulin = totalInsulin)
        }

        val safeMin = minOf(targetMin, targetMax)
        val safeMax = maxOf(targetMin, targetMax)

        val sortedNewestFirst = validReadings.sortedByDescending { it.timestamp }
        var oldestInStreak = sortedNewestFirst.first().timestamp
        var previousTs = sortedNewestFirst.first().timestamp
        for (r in sortedNewestFirst) {
            val gapMs = previousTs.toEpochMilli() - r.timestamp.toEpochMilli()
            if (gapMs > MAX_TIR_STREAK_GAP_MS) break
            if (r.value in safeMin..safeMax) {
                oldestInStreak = r.timestamp
                previousTs = r.timestamp
            } else {
                break
            }
        }

        val tirStreakMs = if (sortedNewestFirst.first().value in safeMin..safeMax) {
            (sortedNewestFirst.first().timestamp.toEpochMilli() - oldestInStreak.toEpochMilli()).coerceAtLeast(0L)
        } else 0L

        val tirStreakFormatted = if (tirStreakMs > 0L) {
            val hours = tirStreakMs / (1000L * 60L * 60L)
            val mins = (tirStreakMs % (1000L * 60L * 60L)) / (1000L * 60L)
            if (hours > 0L) "${hours}h ${mins}m" else "${mins}m"
        } else "0m"

        val dailyReadings: Map<LocalDate, List<GlucoseReading>> = validReadings.groupBy {
            it.timestamp.atZone(zoneId).toLocalDate()
        }
        val today = now.atZone(zoneId).toLocalDate()
        val latestDate = dailyReadings.keys.maxOrNull()
        var daysTir70Streak = 0
        if (latestDate != null && ChronoUnit.DAYS.between(latestDate, today) <= 1L) {
            var cursorDate: LocalDate = latestDate
            while (true) {
                val vals = dailyReadings[cursorDate] ?: break
                if (vals.isEmpty()) break
                val inRange = vals.count { it.value in safeMin..safeMax }
                val tir = (inRange.toDouble() / vals.size) * 100.0
                if (tir >= 70.0) {
                    daysTir70Streak++
                    cursorDate = cursorDate.minusDays(1)
                } else {
                    break
                }
            }
        }

        val sevenDaysAgo = now.minus(7, ChronoUnit.DAYS)
        val exact100Count = validReadings.count {
            !it.timestamp.isBefore(sevenDaysAgo) && !it.timestamp.isAfter(now) && round1(it.value) == 100.0
        }

        val twentyFourHoursAgo = now.minus(24, ChronoUnit.HOURS)
        val highs24h = validReadings.count {
            !it.timestamp.isBefore(twentyFourHoursAgo) && !it.timestamp.isAfter(now) && it.value > safeMax
        }
        val lows24h = validReadings.count {
            !it.timestamp.isBefore(twentyFourHoursAgo) && !it.timestamp.isAfter(now) && it.value < safeMin
        }

        return AdvancedMetrics(
            tirStreakFormatted = tirStreakFormatted,
            daysTir70Streak = daysTir70Streak,
            exact100Count = exact100Count,
            highs24h = highs24h,
            lows24h = lows24h,
            totalCarbs = totalCarbs,
            totalInsulin = totalInsulin
        )
    }

    fun checkLagTime(recentReadings: List<GlucoseReading>): LagTimeStatus {
        val sorted = recentReadings
            .filter { it.value.isFinite() && it.value > 0.0 }
            .sortedBy { it.timestamp }
        if (sorted.size < 2) return LagTimeStatus()

        val curr = sorted.last()
        val currMs = curr.timestamp.toEpochMilli()

        // Prefer a baseline reading at least 4 min earlier (filtering sub-minute scan/calibration jitter)
        var baseline: GlucoseReading? = null
        var fallback: GlucoseReading? = null
        for (i in sorted.lastIndex - 1 downTo 0) {
            val candidate = sorted[i]
            val diffMins = (currMs - candidate.timestamp.toEpochMilli()) / 60000.0
            if (diffMins > MAX_ROC_GAP_MINUTES) break
            if (diffMins >= PREFERRED_ROC_GAP_MINUTES) {
                baseline = candidate
                break
            }
            if (fallback == null && diffMins >= MIN_ROC_GAP_MINUTES) {
                fallback = candidate
            }
        }
        val prev = baseline ?: fallback ?: return LagTimeStatus()
        val diffMins = (currMs - prev.timestamp.toEpochMilli()) / 60000.0
        if (diffMins < MIN_ROC_GAP_MINUTES || diffMins > MAX_ROC_GAP_MINUTES) return LagTimeStatus()

        val roc = (curr.value - prev.value) / diffMins
        if (!roc.isFinite()) return LagTimeStatus()

        val roundedRoc = round2(roc)
        return LagTimeStatus(
            warning = abs(roc) >= 2.0,
            rateOfChange = roundedRoc
        )
    }

    fun generatePredictionCloud(
        lastTimestamp: Instant,
        lastVal: Double,
        cv: Double,
        rateOfChange: Double = 0.0
    ): List<PredictionPoint> {
        if (!lastVal.isFinite() || lastVal <= 0.0) return emptyList()
        val safeCv = if (cv.isFinite()) cv.coerceIn(10.0, 60.0) else 10.0
        val safeRoc = if (rateOfChange.isFinite()) rateOfChange.coerceIn(-2.0, 2.0) else 0.0
        val variance = safeCv / 100.0

        return (1..6).map { i ->
            val t = lastTimestamp.plus(i * 10L, ChronoUnit.MINUTES)
            val minutes = i * 10.0
            val delta = safeRoc * 30.0 * (1.0 - exp(-minutes / 30.0))
            val predicted = round1((lastVal + delta).coerceIn(20.0, 650.0))
            // Diffusion / random-walk error standard deviation scales with sqrt(horizon)
            val spread = predicted * variance * sqrt(i / 6.0)
            PredictionPoint(
                timestamp = t,
                predicted = predicted,
                min = round1((predicted - spread).coerceAtLeast(20.0)),
                max = round1((predicted + spread).coerceAtMost(650.0))
            )
        }
    }

    fun calculateActiveInsulin(
        insulins: List<InsulinMarker>,
        diaMinutes: Double = 240.0,
        insulinName: String = "",
        rapidFraction: Double = 1.0,
        nowMs: Long = System.currentTimeMillis()
    ): ActiveInsulin {
        var active = 0.0
        var maxDurationLeft = 0.0
        val durationMins = if (diaMinutes.isFinite()) diaMinutes.coerceIn(60.0, 480.0) else 240.0
        val safeFraction = if (rapidFraction.isFinite()) rapidFraction.coerceIn(0.1, 1.0) else 1.0

        for (ins in insulins) {
            val units = ins.units ?: continue
            if (!units.isFinite() || units <= 0.0) continue
            val isRapid = isRapidType(ins.type)
            val isPremixed = isPremixedType(ins.type)
            if (!isRapid && !isPremixed) continue

            val effectiveUnits = if (isPremixed) units * safeFraction else units
            val elapsedMins = (nowMs - ins.timestamp.toEpochMilli()) / 60000.0
            if (elapsedMins >= 0.0 && elapsedMins < durationMins) {
                active += effectiveUnits * (1.0 - elapsedMins / durationMins)
                maxDurationLeft = max(maxDurationLeft, durationMins - elapsedMins)
            }
        }

        return ActiveInsulin(
            activeUnits = round2(active),
            durationLeftMinutes = maxDurationLeft.roundToInt(),
            insulinName = insulinName,
            configuredDiaMinutes = durationMins.roundToInt()
        )
    }

    /**
     * Enforces both rules for periodic 4-hour AI brief analysis:
     * 1) The 48-hour initial observation span must be completed (same threshold as PatternEngine).
     * 2) At least 4 hours must have elapsed since the previous automated AI insight run.
     */
    fun isEligibleForFourHourAiInsight(
        readings: List<GlucoseReading>,
        lastAiRunMs: Long,
        nowMs: Long = System.currentTimeMillis()
    ): Boolean {
        val valid = readings.filter { it.value.isFinite() && it.value > 0.0 }
        if (valid.size < 2) return false
        val sorted = valid.sortedBy { it.timestamp }
        val observationHours = java.time.Duration.between(sorted.first().timestamp, sorted.last().timestamp).toHours()
        if (observationHours < 48L) return false
        return lastAiRunMs <= 0L || (nowMs - lastAiRunMs) >= 4L * 60L * 60L * 1000L
    }

    /**
     * Estimates pen/vial duration and monthly container consumption for Rapid/Premixed and Basal insulins
     * over up to 30 days of logged doses (or configured daily basal schedule fallback).
     * Active container remaining units consider all logged doses since `openedAtMs` (even beyond 30 days).
     */
    fun calculateInsulinConsumption(
        insulins: List<InsulinMarker>,
        regimen: InsulinRegimenConfig,
        nowMs: Long = System.currentTimeMillis()
    ): InsulinConsumptionReport {
        val dayMs = 24.0 * 60.0 * 60.0 * 1000.0
        val thirtyDaysAgoMs = nowMs - 30L * 24L * 60L * 60L * 1000L

        val validAll = insulins.filter {
            val u = it.units
            val t = it.timestamp.toEpochMilli()
            u != null && u.isFinite() && u > 0.0 && t <= nowMs
        }
        val recent = validAll.filter { it.timestamp.toEpochMilli() >= thirtyDaysAgoMs }

        fun observedSpanDays(events: List<InsulinMarker>): Int {
            val oldestMs = events.minOfOrNull { it.timestamp.toEpochMilli() } ?: return 1
            val rawDays = ((nowMs - oldestMs) / dayMs).toInt() + 1
            return rawDays.coerceIn(1, 30)
        }

        val overallObservedDays = observedSpanDays(recent)

        val rapidAllEvents = validAll.filter { isRapidType(it.type) || isPremixedType(it.type) }
        val rapidRecentEvents = recent.filter { isRapidType(it.type) || isPremixedType(it.type) }
        val basalAllEvents = validAll.filter { isBasalType(it.type) }
        val basalRecentEvents = recent.filter { isBasalType(it.type) }

        val rapidAvgDaily = if (rapidRecentEvents.isNotEmpty()) {
            rapidRecentEvents.sumOf { it.units ?: 0.0 } / observedSpanDays(rapidRecentEvents).toDouble()
        } else 0.0

        val basalLoggedAvg = if (basalRecentEvents.isNotEmpty()) {
            basalRecentEvents.sumOf { it.units ?: 0.0 } / observedSpanDays(basalRecentEvents).toDouble()
        } else 0.0
        val basalAvgDaily = if (basalLoggedAvg > 0.0) {
            basalLoggedAvg
        } else {
            regimen.basalDailyScheduledUnits.takeIf { it.isFinite() }?.coerceAtLeast(0.0) ?: 0.0
        }

        fun buildItem(
            name: String,
            category: String,
            containerLabel: String,
            unitsPerContainer: Double,
            avgDaily: Double,
            openedAtMs: Long,
            allMatchingEvents: List<InsulinMarker>,
            recentMatchingEvents: List<InsulinMarker>
        ): InsulinConsumptionItem {
            val safeContainer = if (unitsPerContainer.isFinite()) unitsPerContainer.coerceAtLeast(10.0) else 300.0
            val safeAvg = round1(avgDaily)
            val daysPerContainer = if (avgDaily > 0.05) round1(safeContainer / avgDaily) else null
            val containersPerMonth = if (avgDaily > 0.05) round1((avgDaily * 30.0) / safeContainer) else null
            val monthlyUnits = round1(avgDaily * 30.0)

            val validOpened = openedAtMs.takeIf { it > 0L && it <= nowMs }
            val rawUsedSinceOpened = if (validOpened != null) {
                allMatchingEvents
                    .filter { it.timestamp.toEpochMilli() in validOpened..nowMs }
                    .sumOf { it.units ?: 0.0 }
            } else 0.0
            val rawRemaining = if (validOpened != null) {
                (safeContainer - rawUsedSinceOpened).coerceAtLeast(0.0)
            } else null
            val daysLeft = if (rawRemaining != null && avgDaily > 0.05) round1(rawRemaining / avgDaily) else null

            val zone = ZoneId.systemDefault()
            val loggedDays = recentMatchingEvents
                .map { it.timestamp.atZone(zone).toLocalDate() }
                .distinct()
                .size
            val doseCount = recentMatchingEvents.size
            val totalPeriodUnits = round1(recentMatchingEvents.sumOf { it.units ?: 0.0 })

            return InsulinConsumptionItem(
                name = name,
                category = category,
                containerLabel = containerLabel,
                unitsPerContainer = safeContainer,
                avgDailyUnits = safeAvg,
                estimatedDaysPerContainer = daysPerContainer,
                estimatedContainersPerMonth = containersPerMonth,
                estimatedMonthlyUnits = monthlyUnits,
                openedAtEpochMs = validOpened,
                unitsUsedSinceOpened = round1(rawUsedSinceOpened),
                remainingUnitsInCurrentContainer = rawRemaining?.let(::round1),
                estimatedDaysLeftInCurrentContainer = daysLeft,
                loggedDays = loggedDays,
                doseCount = doseCount,
                totalPeriodUnits = totalPeriodUnits
            )
        }

        return InsulinConsumptionReport(
            rapid = buildItem(
                name = regimen.rapidName,
                category = if (regimen.isPremixed) "Pré-mistura" else "Rápida",
                containerLabel = regimen.rapidContainerType,
                unitsPerContainer = regimen.rapidUnitsPerContainer,
                avgDaily = rapidAvgDaily,
                openedAtMs = regimen.rapidContainerOpenedAtMs,
                allMatchingEvents = rapidAllEvents,
                recentMatchingEvents = rapidRecentEvents
            ),
            basal = buildItem(
                name = regimen.basalName,
                category = "Basal",
                containerLabel = regimen.basalContainerType,
                unitsPerContainer = regimen.basalUnitsPerContainer,
                avgDaily = basalAvgDaily,
                openedAtMs = regimen.basalContainerOpenedAtMs,
                allMatchingEvents = basalAllEvents,
                recentMatchingEvents = basalRecentEvents
            ),
            observedDays = overallObservedDays
        )
    }

    internal fun isRapidType(type: String): Boolean =
        type.equals("Rápida", ignoreCase = true) || type.equals("Rapid", ignoreCase = true)

    internal fun isPremixedType(type: String): Boolean =
        type.contains("Pré-mistura", ignoreCase = true) || type.contains("Bifásica", ignoreCase = true)

    internal fun isBasalType(type: String): Boolean =
        type.equals("Basal", ignoreCase = true)

    private fun round1(v: Double): Double =
        if (v.isFinite()) (v * 10.0).roundToLong() / 10.0 else 0.0

    private fun round2(v: Double): Double =
        if (v.isFinite()) (v * 100.0).roundToLong() / 100.0 else 0.0
}
