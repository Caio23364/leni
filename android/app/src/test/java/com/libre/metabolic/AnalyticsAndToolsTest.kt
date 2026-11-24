package com.libre.metabolic

import com.libre.metabolic.data.health.PhysiologicalContext
import com.libre.metabolic.data.local.AiProviderPreset
import com.libre.metabolic.data.local.AlertAndCalcConfig
import com.libre.metabolic.data.local.InsulinRegimenConfig
import com.libre.metabolic.data.local.UiCustomizationConfig
import com.libre.metabolic.data.remote.FoodProductInfo
import com.libre.metabolic.data.remote.FoodQueryCorrector
import com.libre.metabolic.data.remote.GeminiDirectService
import com.libre.metabolic.domain.engine.AnalyticsEngine
import com.libre.metabolic.domain.engine.PatternEngine
import com.libre.metabolic.domain.model.GlucoseReading
import com.libre.metabolic.domain.model.GlucoseTrend
import com.libre.metabolic.domain.model.InsulinCatalog
import com.libre.metabolic.domain.model.InsulinCategory
import com.libre.metabolic.domain.model.InsulinMarker
import com.libre.metabolic.domain.model.MealMarker
import com.libre.metabolic.domain.model.MetabolicProfile
import com.libre.metabolic.ui.components.downsampleReadings
import com.libre.metabolic.ui.screens.tools.PortionBasis
import com.libre.metabolic.ui.screens.tools.ToolsViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.temporal.ChronoUnit

class AnalyticsAndToolsTest {

    @Test
    fun `analytics calculates TIR, CV and GMI accurately`() {
        val metrics = AnalyticsEngine.calculateMetrics(listOf(100.0, 120.0, 140.0, 200.0))
        assertEquals(75.0, metrics.tir, 0.1)
        assertEquals(25.0, metrics.hyper, 0.1)
        assertEquals(140.0, metrics.mean, 0.1)
        assertTrue(metrics.gmi > 6.0)
    }

    @Test
    fun `tools bolus calculator computes meal and correction doses`() {
        val (meal, corr, total) = ToolsViewModel.calculateBolusEstimate(
            carbs = 60.0,
            icr = 15.0,
            glucose = 210.0,
            target = 110.0,
            fsi = 50.0
        )
        assertEquals(4.0, meal, 0.01)
        assertEquals(2.0, corr, 0.01)
        assertEquals(6.0, total, 0.01)
    }

    @Test
    fun `pattern engine detects unexpected peak without recent meal`() {
        val now = Instant.now()
        val readings = listOf(
            GlucoseReading(0L, now.minus(50, ChronoUnit.HOURS), 105.0, GlucoseTrend.STABLE),
            GlucoseReading(1L, now.minus(20, ChronoUnit.MINUTES), 100.0, GlucoseTrend.STABLE),
            GlucoseReading(2L, now, 155.0, GlucoseTrend.RISING_FAST)
        )
        val insights = PatternEngine.getAllInsights(readings, emptyList(), emptyList())
        assertTrue(insights.any { it.text.contains("subiu rápido") || it.text.contains("rose rapidly") })
    }

    @Test
    fun `pattern engine stays in learning mode during first 48 hours`() {
        val now = Instant.now()
        val readings = listOf(
            GlucoseReading(1L, now.minus(10, ChronoUnit.HOURS), 100.0, GlucoseTrend.STABLE),
            GlucoseReading(2L, now, 160.0, GlucoseTrend.RISING_FAST)
        )
        val insights = PatternEngine.getAllInsights(readings, emptyList(), emptyList())
        assertTrue(
            insights.size == 1 &&
                (insights.first().text.contains("Aprendendo seu metabolismo") ||
                    insights.first().text.contains("Learning your metabolism"))
        )
    }

    @Test
    fun `downsampleReadings bounds large series while keeping endpoints`() {
        val now = Instant.now()
        val largeSeries = (0 until 300).map { i ->
            GlucoseReading(i.toLong(), now.plus(i.toLong(), ChronoUnit.MINUTES), 100.0 + (i % 40), GlucoseTrend.STABLE)
        }
        val sampled = downsampleReadings(largeSeries, maxPoints = 80)
        assertTrue(sampled.size <= 82)
        assertEquals(largeSeries.first(), sampled.first())
        assertEquals(largeSeries.last(), sampled.last())
    }

    @Test
    fun `active insulin decays linearly over 4 hours`() {
        val now = Instant.now()
        val insulins = listOf(
            InsulinMarker(1L, now.minus(120, ChronoUnit.MINUTES), 4.0, "Rápida")
        )
        val iob = AnalyticsEngine.calculateActiveInsulin(insulins)
        assertEquals(2.0, iob.activeUnits, 0.1)
    }

    @Test
    fun `analytics supports custom target ranges for metrics and advanced metrics`() {
        val now = Instant.now()
        val readings = listOf(
            GlucoseReading(1L, now.minus(90, ChronoUnit.MINUTES), 75.0, GlucoseTrend.STABLE),
            GlucoseReading(2L, now.minus(60, ChronoUnit.MINUTES), 100.0, GlucoseTrend.STABLE),
            GlucoseReading(3L, now.minus(30, ChronoUnit.MINUTES), 150.0, GlucoseTrend.STABLE),
            GlucoseReading(4L, now, 165.0, GlucoseTrend.STABLE)
        )
        val metrics = AnalyticsEngine.calculateMetrics(
            glucoseValues = readings.map { it.value },
            targetMin = 80.0,
            targetMax = 160.0
        )
        assertEquals(50.0, metrics.tir, 0.1)
        assertEquals(25.0, metrics.hypo, 0.1)
        assertEquals(25.0, metrics.hyper, 0.1)

        val advanced = AnalyticsEngine.calculateAdvancedMetrics(
            readings = readings,
            todayMeals = emptyList(),
            todayInsulins = emptyList(),
            targetMin = 80.0,
            targetMax = 160.0
        )
        assertEquals(1, advanced.highs24h)
        assertEquals(1, advanced.lows24h)
        assertEquals("0m", advanced.tirStreakFormatted)
    }

    @Test
    fun `prediction cloud applies conservative clamped rate of change with decay`() {
        val now = Instant.now()
        val cloud = AnalyticsEngine.generatePredictionCloud(
            lastTimestamp = now,
            lastVal = 120.0,
            cv = 20.0,
            rateOfChange = 4.5 // should clamp to 2.0 mg/dL/min
        )
        assertEquals(6, cloud.size)
        assertTrue(cloud.first().predicted > 120.0)
        assertTrue(cloud.last().predicted > cloud.first().predicted)
        // With 2.0 mg/dL/min clamped ROC and 30m decay constant, max delta < 60 mg/dL
        assertTrue(cloud.last().predicted < 180.0)
    }

    @Test
    fun `pattern engine generates multiple insights with more than 48h of data`() {
        val now = Instant.now()
        val readings = listOf(
            GlucoseReading(1L, now.minus(60, ChronoUnit.HOURS), 110.0, GlucoseTrend.STABLE),
            GlucoseReading(2L, now.minus(4, ChronoUnit.HOURS), 195.0, GlucoseTrend.STABLE),
            GlucoseReading(3L, now.minus(2, ChronoUnit.HOURS), 62.0, GlucoseTrend.FALLING),
            GlucoseReading(4L, now.minus(25, ChronoUnit.MINUTES), 100.0, GlucoseTrend.STABLE),
            GlucoseReading(5L, now, 155.0, GlucoseTrend.RISING_FAST)
        )
        val insulins = listOf(
            InsulinMarker(1L, now.minus(3, ChronoUnit.HOURS), 5.0, "Rápida")
        )
        val meals = listOf(
            MealMarker(1L, now.minus(90, ChronoUnit.MINUTES), 45.0, "Lanche")
        )

        val insights = PatternEngine.getAllInsights(readings, meals, insulins)
        assertTrue(insights.isNotEmpty())
        assertTrue(insights.none {
            it.text.contains("Aprendendo seu metabolismo") || it.text.contains("Learning your metabolism")
        })
        assertTrue(insights.any {
            it.text.contains("caiu muito") || it.text.contains("subiu rápido") || it.text.contains("refeição") ||
                it.text.contains("dropped low") || it.text.contains("rose rapidly") || it.text.contains("meal")
        })
    }

    @Test
    fun `metabolic profile calculates BMI accurately when weight and height are provided`() {
        val profile = MetabolicProfile(age = 30, weight = 72.0, heightCm = 175.0)
        assertEquals(23.5, profile.bmi ?: 0.0, 0.1)

        val incomplete = MetabolicProfile(age = 30, weight = 72.0, heightCm = null)
        assertNull(incomplete.bmi)
    }

    @Test
    fun `ui customization defaults include all 5 nav routes and 4 home sections`() {
        val defaults = UiCustomizationConfig()
        assertEquals(listOf("home", "metrics", "tools", "ai", "settings"), defaults.navOrder)
        assertEquals(listOf("hero", "insights", "chart", "timeline"), defaults.homeSectionsOrder)
        assertTrue(defaults.carModuleEnabled && defaults.aiModuleEnabled && defaults.barcodeModuleEnabled && defaults.foodSearchModuleEnabled)
    }

    @Test
    fun `food query corrector produces Did You Mean suggestions for misspelled Portuguese foods`() {
        val yogurt = FoodQueryCorrector.suggestCorrections("iorgute")
        assertTrue("Expected iogurte in $yogurt", yogurt.contains("iogurte"))

        val rice = FoodQueryCorrector.suggestCorrections("arros")
        assertTrue("Expected arroz in $rice", rice.contains("arroz"))

        val bread = FoodQueryCorrector.suggestCorrections("pao frances")
        assertTrue("Expected pão francês in $bread", bread.any { it.contains("pão") })
    }

    @Test
    fun `alert config defaults include dedicated hypo and hyper thresholds`() {
        val cfg = AlertAndCalcConfig()
        assertEquals(70.0, cfg.hypoAlertThreshold, 0.01)
        assertEquals(250.0, cfg.hyperAlertThreshold, 0.01)
    }

    @Test
    fun `capillary readings work with analytics metrics when no CGM sensor is present`() {
        val now = Instant.now()
        val capillaries = listOf(
            GlucoseReading(1L, now.minus(4, ChronoUnit.HOURS), 95.0, GlucoseTrend.STABLE, isCalibration = true),
            GlucoseReading(2L, now.minus(2, ChronoUnit.HOURS), 145.0, GlucoseTrend.STABLE, isCalibration = true),
            GlucoseReading(3L, now, 65.0, GlucoseTrend.STABLE, isCalibration = true)
        )
        val metrics = AnalyticsEngine.calculateMetrics(capillaries.map { it.value }, targetMin = 70.0, targetMax = 180.0)
        assertEquals(3, metrics.totalReadings)
        assertEquals(66.7, metrics.tir, 0.2)
        assertEquals(33.3, metrics.hypo, 0.2)
    }

    @Test
    fun `tools bolus calculator deducts active insulin and clamps negative correction to zero`() {
        val (meal, corr, total) = ToolsViewModel.calculateBolusEstimate(
            carbs = 30.0,
            icr = 10.0,
            glucose = 160.0,
            target = 110.0,
            fsi = 50.0,
            activeInsulin = 2.5
        )
        assertEquals(3.0, meal, 0.01)
        assertEquals(0.0, corr, 0.01)
        assertEquals(3.0, total, 0.01)
    }

    @Test
    fun `lag time flags rapid glucose rate of change above 2 mg per dL per min`() {
        val now = Instant.now()
        val rapidRise = listOf(
            GlucoseReading(1L, now.minus(10, ChronoUnit.MINUTES), 110.0, GlucoseTrend.STABLE),
            GlucoseReading(2L, now, 136.0, GlucoseTrend.RISING_FAST)
        )
        val status = AnalyticsEngine.checkLagTime(rapidRise)
        assertTrue(status.warning)
        assertEquals(2.6, status.rateOfChange, 0.05)
    }

    @Test
    fun `pattern engine correlates short sleep and exercise with physiological context`() {
        val now = Instant.now()
        val readings = listOf(
            GlucoseReading(1L, now.minus(55, ChronoUnit.HOURS), 110.0, GlucoseTrend.STABLE),
            GlucoseReading(2L, now.minus(6, ChronoUnit.HOURS), 178.0, GlucoseTrend.RISING),
            GlucoseReading(3L, now, 82.0, GlucoseTrend.FALLING)
        )
        val physio = PhysiologicalContext(
            sleepHoursLastNight = 4.8,
            avgHrvMs = 19.0,
            recentExerciseMinutes = 45L
        )
        val insights = PatternEngine.getAllInsights(readings, emptyList(), emptyList(), physio)
        assertTrue(insights.size >= 2)
        assertTrue(insights.any { it.id == 888001L || it.id == 888002L || it.id == 888003L })
    }

    @Test
    fun `active insulin respects custom user DIA duration`() {
        val nowMs = 1_700_000_000_000L
        val dose90MinAgo = InsulinMarker(
            id = 1L,
            timestamp = Instant.ofEpochMilli(nowMs - 90L * 60_000L),
            units = 6.0,
            type = "Rápida"
        )
        // With 180 min DIA (e.g. Fiasp): 90 min left -> 50% = 3.0 U
        val fiaspIob = AnalyticsEngine.calculateActiveInsulin(
            insulins = listOf(dose90MinAgo),
            diaMinutes = 180.0,
            insulinName = "Fiasp",
            nowMs = nowMs
        )
        assertEquals(3.0, fiaspIob.activeUnits, 0.05)
        assertEquals(90, fiaspIob.durationLeftMinutes)
        assertEquals(180, fiaspIob.configuredDiaMinutes)
        assertEquals("Fiasp", fiaspIob.insulinName)
    }

    @Test
    fun `insulin consumption estimates pen lifespan monthly pens and remaining units`() {
        val nowMs = 1_700_000_000_000L
        val dayMs = 24L * 60L * 60L * 1000L
        val insulins = (0 until 10).map { d ->
            InsulinMarker(
                id = d.toLong() + 1L,
                timestamp = Instant.ofEpochMilli(nowMs - d * dayMs),
                units = 30.0,
                type = "Rápida"
            )
        }
        val regimen = InsulinRegimenConfig(
            rapidName = "NovoRapid",
            rapidUnitsPerContainer = 300.0,
            rapidContainerOpenedAtMs = nowMs - 3L * dayMs,
            basalName = "Lantus",
            basalDailyScheduledUnits = 20.0,
            basalUnitsPerContainer = 300.0
        )
        val report = AnalyticsEngine.calculateInsulinConsumption(insulins, regimen, nowMs = nowMs)
        assertEquals(10, report.observedDays)
        assertEquals(30.0, report.rapid.avgDailyUnits, 0.1)
        assertEquals(10.0, report.rapid.estimatedDaysPerContainer ?: 0.0, 0.1)
        assertEquals(3.0, report.rapid.estimatedContainersPerMonth ?: 0.0, 0.1)
        // Opened 3 days ago (inclusive of days 0,1,2,3 = 4 doses * 30U = 120U used -> 180U left, 6 days)
        assertEquals(120.0, report.rapid.unitsUsedSinceOpened, 0.1)
        assertEquals(180.0, report.rapid.remainingUnitsInCurrentContainer ?: 0.0, 0.1)
        assertEquals(6.0, report.rapid.estimatedDaysLeftInCurrentContainer ?: 0.0, 0.1)

        // Basal fallback uses basalDailyScheduledUnits = 20 U/day -> 15 days/pen -> 2.0 pens/month
        assertEquals(20.0, report.basal.avgDailyUnits, 0.1)
        assertEquals(15.0, report.basal.estimatedDaysPerContainer ?: 0.0, 0.1)
        assertEquals(2.0, report.basal.estimatedContainersPerMonth ?: 0.0, 0.1)
    }

    @Test
    fun `scaled product portions calculate serving and 100g carbs accurately`() {
        val product = FoodProductInfo(
            barcode = "7891000",
            name = "Iogurte Natural",
            brand = "Marca",
            servingSize = "170 g",
            carbsPer100g = 6.0,
            carbsPerServing = 10.2,
            sugarsPer100g = 5.0,
            fiberPer100g = 1.0,
            proteinsPer100g = 4.0
        )
        assertEquals(15.3, ToolsViewModel.calculateScaledCarbs(product, PortionBasis.SERVING, 1.5), 0.05)
        assertEquals(10.0, ToolsViewModel.calculateScaledCarbs(product, PortionBasis.PER_100G, 2.0), 0.05)
    }

    @Test
    fun `analytics computes Klonoff GRI score zones and tight range TITR`() {
        // 10 readings:
        // 1 very low (<54): 10% -> *3.0 = 30.0
        // 1 low (54..<70): 10% -> *2.4 = 24.0
        // 4 tight in-range (70..140): 40% TITR
        // 1 upper in-range (160): TIR = 50%
        // 2 high (>180..250): 20% -> *0.8 = 16.0
        // 1 very high (>250): 10% -> *1.6 = 16.0
        // Total GRI = 30 + 24 + 16 + 16 = 86.0 -> Zone E (>80)
        val readings = listOf(48.0, 62.0, 95.0, 110.0, 125.0, 138.0, 160.0, 200.0, 220.0, 280.0)
        val metrics = AnalyticsEngine.calculateMetrics(readings)
        assertEquals(50.0, metrics.tir, 0.1)
        assertEquals(40.0, metrics.titr, 0.1)
        assertEquals(86.0, metrics.gri, 0.1)
        assertEquals("E", metrics.griZone)

        // Ideal normoglycemia: 100% inside 70..140 -> TITR=100%, GRI=0.0, Zone A
        val optimal = AnalyticsEngine.calculateMetrics(listOf(95.0, 105.0, 118.0, 132.0))
        assertEquals(100.0, optimal.titr, 0.1)
        assertEquals(0.0, optimal.gri, 0.1)
        assertEquals("A", optimal.griZone)
    }

    @Test
    fun `insulin catalog search covers all 18 formulations across basal rapid and premixed`() {
        assertEquals(18, InsulinCatalog.entries.size)
        assertTrue(InsulinCatalog.search("zulrik").any { it.id == "basal_glargina_u100" })
        assertTrue(InsulinCatalog.search("awiqli").any { it.id == "basal_icodec" && it.durationLabel.contains("7 dias") })
        assertTrue(InsulinCatalog.search("ryzodeg").any { it.id == "mix_ryzodeg" && it.category == InsulinCategory.PREMIXED })
        assertTrue(InsulinCatalog.search("afrezza").any { it.id == "rapid_afrezza" && it.clinicalNotes.contains("DPOC", ignoreCase = true) })
        assertTrue(InsulinCatalog.search("SUS", category = InsulinCategory.BASAL).any { it.id == "basal_nph" })
    }

    @Test
    fun `premixed insulin uses rapidFraction in active insulin IOB calculation`() {
        val nowMs = 1_700_000_000_000L
        val doseAtStart = InsulinMarker(
            id = 1L,
            timestamp = Instant.ofEpochMilli(nowMs),
            units = 10.0,
            type = "Pré-mistura"
        )
        val iob = AnalyticsEngine.calculateActiveInsulin(
            insulins = listOf(doseAtStart),
            diaMinutes = 240.0,
            insulinName = "Ryzodeg",
            rapidFraction = 0.30,
            nowMs = nowMs
        )
        assertEquals(3.0, iob.activeUnits, 0.05)
    }

    @Test
    fun `four hour periodic AI insight enforces 48h observation span and 4h cooldown`() {
        val nowMs = 1_700_000_000_000L
        val tooShortSpan = listOf(
            GlucoseReading(1L, Instant.ofEpochMilli(nowMs - 36L * 3_600_000L), 110.0, GlucoseTrend.STABLE),
            GlucoseReading(2L, Instant.ofEpochMilli(nowMs), 115.0, GlucoseTrend.STABLE)
        )
        assertFalse(AnalyticsEngine.isEligibleForFourHourAiInsight(tooShortSpan, lastAiRunMs = 0L, nowMs = nowMs))

        val validSpan = listOf(
            GlucoseReading(1L, Instant.ofEpochMilli(nowMs - 50L * 3_600_000L), 110.0, GlucoseTrend.STABLE),
            GlucoseReading(2L, Instant.ofEpochMilli(nowMs), 115.0, GlucoseTrend.STABLE)
        )
        assertTrue(AnalyticsEngine.isEligibleForFourHourAiInsight(validSpan, lastAiRunMs = 0L, nowMs = nowMs))
        assertFalse(AnalyticsEngine.isEligibleForFourHourAiInsight(validSpan, lastAiRunMs = nowMs - 2L * 3_600_000L, nowMs = nowMs))
        assertTrue(AnalyticsEngine.isEligibleForFourHourAiInsight(validSpan, lastAiRunMs = nowMs - 4L * 3_600_000L, nowMs = nowMs))
    }

    @Test
    fun `openai v1 preset resolution and endpoint URL formatting work cleanly`() {
        assertEquals(AiProviderPreset.GEMINI, AiProviderPreset.fromId("unknown"))
        assertEquals(AiProviderPreset.OPENROUTER, AiProviderPreset.fromId("openrouter"))
        assertEquals(AiProviderPreset.CUSTOM, AiProviderPreset.fromId("custom"))
        assertEquals("https://openrouter.ai/api/v1/chat/completions", GeminiDirectService.resolveChatCompletionsUrl("https://openrouter.ai/api/v1/"))
        assertEquals("gemini-2.5-flash", GeminiDirectService.normalizeModelForEndpoint("google/gemini-2.5-flash", AiProviderPreset.GEMINI.defaultBaseUrl))
    }

    @Test
    fun `insulin consumption uses calendar days, deduplicates exact duplicates, and ignores incomplete today`() {
        val zone = java.time.ZoneId.of("UTC")
        // Two calendar days spanning < 24h (yesterday 20:00 + today 14:00) must divide by 2 days, not 1
        val yesterdayEvening = java.time.ZonedDateTime.of(2026, 11, 23, 20, 0, 0, 0, zone).toInstant()
        val todayAfternoon = java.time.ZonedDateTime.of(2026, 11, 24, 14, 0, 0, 0, zone).toInstant()
        val twoDayInsulins = listOf(
            InsulinMarker(1L, yesterdayEvening, 40.0, "Basal"),
            InsulinMarker(2L, todayAfternoon, 40.0, "Basal"),
            // Exact duplicate timestamp+type+units should be ignored
            InsulinMarker(3L, todayAfternoon, 40.0, "Basal")
        )
        val regimen = InsulinRegimenConfig(basalUnitsPerContainer = 300.0)
        val twoDayReport = AnalyticsEngine.calculateInsulinConsumption(
            insulins = twoDayInsulins,
            regimen = regimen,
            nowMs = todayAfternoon.toEpochMilli(),
            zoneId = zone
        )
        assertEquals(2, twoDayReport.observedDays)
        assertEquals(40.0, twoDayReport.basal.avgDailyUnits, 0.1)
        assertEquals(1200.0, twoDayReport.basal.estimatedMonthlyUnits, 0.1)
        assertEquals(4.0, twoDayReport.basal.estimatedContainersPerMonth ?: 0.0, 0.1)

        // Incomplete today (only 5U morning bolus when prior 5 days averaged 20U/day) should not dilute average
        val priorAndPartialToday = (1..5).map { d ->
            InsulinMarker(
                id = 10L + d,
                timestamp = java.time.ZonedDateTime.of(2026, 11, 24 - d, 12, 0, 0, 0, zone).toInstant(),
                units = 20.0,
                type = "Rápida"
            )
        } + InsulinMarker(
            id = 99L,
            timestamp = java.time.ZonedDateTime.of(2026, 11, 24, 8, 0, 0, 0, zone).toInstant(),
            units = 5.0,
            type = "Rápida"
        )
        val rapidReport = AnalyticsEngine.calculateInsulinConsumption(
            insulins = priorAndPartialToday,
            regimen = regimen,
            nowMs = todayAfternoon.toEpochMilli(),
            zoneId = zone
        )
        assertEquals(20.0, rapidReport.rapid.avgDailyUnits, 0.1)
        assertEquals(600.0, rapidReport.rapid.estimatedMonthlyUnits, 0.1)
        assertEquals(6, rapidReport.rapid.doseCount)
        assertEquals(6, rapidReport.rapid.loggedDays)
        assertEquals(105.0, rapidReport.rapid.totalPeriodUnits, 0.1)
    }

    @Test
    fun `insulin consumption handles missing days without diluting basal and supports premixed`() {
        val zone = java.time.ZoneId.of("UTC")
        val nowMs = java.time.ZonedDateTime.of(2026, 11, 24, 18, 0, 0, 0, zone).toInstant().toEpochMilli()
        // 20 logged days out of a 30-day span at 49U basal each + 10 days of premix 15U
        val basalEvents = (0 until 20).map { idx ->
            InsulinMarker(
                id = idx.toLong() + 1L,
                timestamp = java.time.ZonedDateTime.of(2026, 11, 24, 9, 0, 0, 0, zone).minusDays(idx.toLong()).toInstant(),
                units = 49.0,
                type = "Basal"
            )
        }
        val premixEvents = (0 until 10).map { idx ->
            InsulinMarker(
                id = 100L + idx,
                timestamp = java.time.ZonedDateTime.of(2026, 11, 24, 12, 0, 0, 0, zone).minusDays(idx.toLong()).toInstant(),
                units = 15.0,
                type = "Pré-mistura"
            )
        }
        val regimen = InsulinRegimenConfig(isPremixed = true, rapidName = "Ryzodeg")
        val report = AnalyticsEngine.calculateInsulinConsumption(
            insulins = basalEvents + premixEvents,
            regimen = regimen,
            nowMs = nowMs,
            zoneId = zone
        )
        assertEquals(49.0, report.basal.avgDailyUnits, 0.1)
        assertEquals("Pré-mistura", report.rapid.category)
        assertEquals(7.5, report.rapid.avgDailyUnits, 0.1)
    }
}
