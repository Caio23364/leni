package com.libre.metabolic.domain.engine

import com.libre.metabolic.domain.model.ActiveInsulin
import com.libre.metabolic.domain.model.AdvancedMetrics
import com.libre.metabolic.domain.model.DashboardMetrics
import com.libre.metabolic.domain.model.GlucoseReading
import com.libre.metabolic.domain.model.InsulinMarker
import com.libre.metabolic.domain.model.LagTimeStatus
import com.libre.metabolic.domain.model.MealMarker
import com.libre.metabolic.domain.model.PredictionPoint
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

object AnalyticsEngine {

    private val dayFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd")
        .withZone(ZoneId.systemDefault())

    fun calculateMetrics(glucoseValues: List<Double>): DashboardMetrics {
        val valid = glucoseValues.filter { !it.isNaN() && it > 0 }
        if (valid.isEmpty()) return DashboardMetrics()

        val total = valid.size
        val inTarget = valid.count { it in 70.0..180.0 }
        val inHypo = valid.count { it < 70.0 }
        val inSevereHypo = valid.count { it < 54.0 }
        val inHyper = valid.count { it > 180.0 }
        val inSevereHyper = valid.count { it > 250.0 }

        val tir = (inTarget.toDouble() / total) * 100.0
        val hypo = (inHypo.toDouble() / total) * 100.0
        val severeHypo = (inSevereHypo.toDouble() / total) * 100.0
        val hyper = (inHyper.toDouble() / total) * 100.0
        val severeHyper = (inSevereHyper.toDouble() / total) * 100.0

        val mean = valid.average()
        val std = if (total > 1) {
            val variance = valid.sumOf { (it - mean).pow(2) } / (total - 1)
            sqrt(variance)
        } else 0.0

        val cv = if (std > 0 && mean > 0) (std / mean) * 100.0 else 0.0
        val gmi = 3.31 + 0.02392 * mean

        return DashboardMetrics(
            tir = round1(tir),
            hypo = round1(hypo),
            severeHypo = round1(severeHypo),
            hyper = round1(hyper),
            severeHyper = round1(severeHyper),
            cv = round1(cv),
            mean = round1(mean),
            gmi = round1(gmi),
            totalReadings = total
        )
    }

    fun calculateAdvancedMetrics(
        readings: List<GlucoseReading>,
        todayMeals: List<MealMarker>,
        todayInsulins: List<InsulinMarker>
    ): AdvancedMetrics {
        if (readings.isEmpty()) return AdvancedMetrics()

        val sortedNewestFirst = readings.sortedByDescending { it.timestamp }
        var oldestInStreak = sortedNewestFirst.first().timestamp
        for (r in sortedNewestFirst) {
            if (r.value in 70.0..180.0) {
                oldestInStreak = r.timestamp
            } else {
                break
            }
        }

        val tirStreakMs = if (sortedNewestFirst.first().value in 70.0..180.0) {
            sortedNewestFirst.first().timestamp.toEpochMilli() - oldestInStreak.toEpochMilli()
        } else 0L

        val tirStreakFormatted = if (tirStreakMs > 0) {
            val hours = tirStreakMs / (1000 * 60 * 60)
            val mins = (tirStreakMs % (1000 * 60 * 60)) / (1000 * 60)
            if (hours > 0) "${hours}h ${mins}m" else "${mins}m"
        } else "0m"

        val dailyReadings = readings.groupBy { dayFormatter.format(it.timestamp) }
        val sortedDays = dailyReadings.keys.sortedDescending()
        var daysTir70Streak = 0
        for (day in sortedDays) {
            val vals = dailyReadings[day].orEmpty()
            if (vals.isEmpty()) continue
            val inRange = vals.count { it.value in 70.0..180.0 }
            val tir = (inRange.toDouble() / vals.size) * 100.0
            if (tir >= 70.0) daysTir70Streak++ else break
        }

        val sevenDaysAgo = Instant.now().minus(7, ChronoUnit.DAYS)
        val exact100Count = readings.count { it.timestamp.isAfter(sevenDaysAgo) && it.value == 100.0 }

        val twentyFourHoursAgo = Instant.now().minus(24, ChronoUnit.HOURS)
        val highs24h = readings.count { it.timestamp.isAfter(twentyFourHoursAgo) && it.value > 180.0 }
        val lows24h = readings.count { it.timestamp.isAfter(twentyFourHoursAgo) && it.value < 70.0 }

        val totalCarbs = todayMeals.sumOf { it.carbsGrams ?: 0.0 }
        val totalInsulin = todayInsulins.sumOf { it.units ?: 0.0 }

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
        if (recentReadings.size < 2) return LagTimeStatus()
        val prev = recentReadings[recentReadings.size - 2]
        val curr = recentReadings[recentReadings.size - 1]
        val diffMins = (curr.timestamp.toEpochMilli() - prev.timestamp.toEpochMilli()) / 60000.0
        if (diffMins <= 0) return LagTimeStatus()

        val roc = (curr.value - prev.value) / diffMins
        return LagTimeStatus(
            warning = abs(roc) >= 2.0,
            rateOfChange = (roc * 100.0).roundToInt() / 100.0
        )
    }

    fun generatePredictionCloud(lastTimestamp: Instant, lastVal: Double, cv: Double): List<PredictionPoint> {
        val variance = max(cv, 10.0) / 100.0
        return (1..6).map { i ->
            val t = lastTimestamp.plus(i * 10L, ChronoUnit.MINUTES)
            val spread = lastVal * variance * (i / 6.0)
            PredictionPoint(
                timestamp = t,
                predicted = lastVal,
                min = round1(lastVal - spread),
                max = round1(lastVal + spread)
            )
        }
    }

    fun calculateActiveInsulin(insulins: List<InsulinMarker>): ActiveInsulin {
        var active = 0.0
        var maxDurationLeft = 0.0
        val nowMs = System.currentTimeMillis()
        val durationMins = 240.0

        for (ins in insulins) {
            val units = ins.units ?: continue
            if (!ins.type.equals("Rápida", ignoreCase = true)) continue
            val elapsedMins = (nowMs - ins.timestamp.toEpochMilli()) / 60000.0
            if (elapsedMins in 0.0..durationMins) {
                active += units * (1.0 - elapsedMins / durationMins)
                maxDurationLeft = max(maxDurationLeft, durationMins - elapsedMins)
            }
        }

        return ActiveInsulin(
            activeUnits = (active * 100.0).roundToInt() / 100.0,
            durationLeftMinutes = maxDurationLeft.roundToInt()
        )
    }

    private fun round1(v: Double): Double = (v * 10.0).roundToInt() / 10.0
}
