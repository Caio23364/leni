package com.libre.metabolic

import com.libre.metabolic.data.health.HealthConnectManager
import com.libre.metabolic.data.health.PhysiologicalContext
import com.libre.metabolic.data.local.AiProviderPreset
import com.libre.metabolic.data.local.AlertAndCalcConfig
import com.libre.metabolic.data.local.InsulinRegimenConfig
import com.libre.metabolic.data.local.TacoKnowledgeBase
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
    fun `insulin catalog search covers all 20 formulations across basal rapid and premixed`() {
        assertEquals(20, InsulinCatalog.entries.size)
        assertTrue(InsulinCatalog.search("zulrik").any { it.id == "basal_glargina_u100" })
        assertTrue(InsulinCatalog.search("awiqli").any { it.id == "basal_icodec" && it.durationLabel.contains("7 dias") })
        assertTrue(InsulinCatalog.search("ryzodeg").any { it.id == "mix_ryzodeg" && it.category == InsulinCategory.PREMIXED })
        assertTrue(InsulinCatalog.search("afrezza").any { it.id == "rapid_afrezza" && it.clinicalNotes.contains("DPOC", ignoreCase = true) })
        assertTrue(InsulinCatalog.search("soliqua").any { it.id == "basal_soliqua" })
        assertTrue(InsulinCatalog.search("xultophy").any { it.id == "basal_xultophy" })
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
        assertEquals("gemini-3.8-flash", GeminiDirectService.normalizeModelForEndpoint("google/gemini-3.8-flash", AiProviderPreset.GEMINI.defaultBaseUrl))
    }

    @Test
    fun `analytics filters non-finite values, normalizes inverted targets and aligns GRI zone with rounded score`() {
        val metrics = AnalyticsEngine.calculateMetrics(
            glucoseValues = listOf(100.0, 120.0, Double.NaN, Double.POSITIVE_INFINITY, -10.0),
            targetMin = 180.0,
            targetMax = 70.0 // inverted bounds should normalize to 70..180
        )
        assertEquals(2, metrics.totalReadings)
        assertEquals(100.0, metrics.tir, 0.01)
        assertEquals(0.0, metrics.hypo, 0.01)
        assertEquals(0.0, metrics.hyper, 0.01)
        assertEquals(110.0, metrics.mean, 0.01)

        // 1 low (54..<70) out of 12 readings => Low = 8.3333% => rawGRI = 2.4 * 8.3333 = 20.0 => Zone A
        // 100 readings: 8 Low + 1 High (185) => 8*2.4 + 1*0.8 = 20.0 => Zone A
        val borderVals = List(8) { 60.0 } + listOf(190.0) + List(91) { 100.0 }
        val borderMetrics = AnalyticsEngine.calculateMetrics(borderVals)
        assertEquals(20.0, borderMetrics.gri, 0.01)
        assertEquals("A", borderMetrics.griZone)
    }

    @Test
    fun `advanced metrics breaks calendar day TIR streak on missing days and continuous streak on large gaps`() {
        val zone = java.time.ZoneOffset.UTC
        val now = Instant.parse("2026-11-24T12:00:00Z")
        val readings = listOf(
            // 3 days ago (gap on Nov 22!)
            GlucoseReading(1L, Instant.parse("2026-11-21T10:00:00Z"), 110.0, GlucoseTrend.STABLE),
            // Yesterday (Nov 23) - 100% TIR, >12h before today's reading
            GlucoseReading(2L, Instant.parse("2026-11-23T10:00:00Z"), 115.0, GlucoseTrend.STABLE),
            // Today (Nov 24) - 2 readings 30 min apart, both in range
            GlucoseReading(3L, Instant.parse("2026-11-24T11:30:00Z"), 100.0, GlucoseTrend.STABLE),
            GlucoseReading(4L, Instant.parse("2026-11-24T12:00:00Z"), 120.0, GlucoseTrend.STABLE)
        )
        val adv = AnalyticsEngine.calculateAdvancedMetrics(
            readings = readings,
            todayMeals = listOf(MealMarker(1L, now, 12.2, "A"), MealMarker(2L, now, 2.4, "B")),
            todayInsulins = listOf(InsulinMarker(1L, now, 1.2, "Rápida"), InsulinMarker(2L, now, 2.4, "Rápida")),
            now = now,
            zoneId = zone
        )
        // Nov 24 + Nov 23 = 2 consecutive days; Nov 21 must NOT count due to missing Nov 22
        assertEquals(2, adv.daysTir70Streak)
        // Continuous TIR streak breaks across the 25.5h gap between Nov 23 10:00 and Nov 24 11:30 -> 30m
        assertEquals("30m", adv.tirStreakFormatted)
        assertEquals(1, adv.exact100Count)
        assertEquals(14.6, adv.totalCarbs, 0.001)
        assertEquals(3.6, adv.totalInsulin, 0.001)
    }

    @Test
    fun `lag time filters sub-minute jitter and rejects stale gaps over 60 minutes`() {
        val now = Instant.parse("2026-11-24T12:00:00Z")
        // Sub-minute noisy scan 10s before current reading should be skipped in favor of 10-min baseline
        val noisy = listOf(
            GlucoseReading(1L, now.minus(10, ChronoUnit.MINUTES), 100.0, GlucoseTrend.STABLE),
            GlucoseReading(2L, now.minus(10, ChronoUnit.SECONDS), 105.0, GlucoseTrend.STABLE),
            GlucoseReading(3L, now, 110.0, GlucoseTrend.STABLE)
        )
        val status = AnalyticsEngine.checkLagTime(noisy)
        assertFalse(status.warning)
        assertEquals(1.0, status.rateOfChange, 0.01)

        // Two readings 90 min apart should not report instantaneous RoC
        val stale = listOf(
            GlucoseReading(1L, now.minus(90, ChronoUnit.MINUTES), 80.0, GlucoseTrend.STABLE),
            GlucoseReading(2L, now, 260.0, GlucoseTrend.RISING_FAST)
        )
        val staleStatus = AnalyticsEngine.checkLagTime(stale)
        assertFalse(staleStatus.warning)
        assertEquals(0.0, staleStatus.rateOfChange, 0.001)
    }

    @Test
    fun `prediction cloud uses sqrt horizon spread and guards non-finite inputs`() {
        val now = Instant.parse("2026-11-24T12:00:00Z")
        assertTrue(AnalyticsEngine.generatePredictionCloud(now, Double.NaN, 20.0, 1.0).isEmpty())

        val cloud = AnalyticsEngine.generatePredictionCloud(now, 100.0, 20.0, 0.0)
        assertEquals(6, cloud.size)
        // Step 1 (10m): spread = 100 * 0.20 * sqrt(1/6) = 8.165 -> min 91.8, max 108.2
        assertEquals(91.8, cloud.first().min, 0.15)
        assertEquals(108.2, cloud.first().max, 0.15)
        // Step 6 (60m): spread = 100 * 0.20 * sqrt(6/6) = 20.0 -> min 80.0, max 120.0
        assertEquals(80.0, cloud.last().min, 0.1)
        assertEquals(120.0, cloud.last().max, 0.1)
    }

    @Test
    fun `insulin consumption tracks premixed pens, isolates rapid vs basal spans and spans over 30 days`() {
        val nowMs = 1_700_000_000_000L
        val dayMs = 24L * 60L * 60L * 1000L
        val insulins = listOf(
            // Old basal dose 20 days ago + today (basal span = 21 days)
            InsulinMarker(1L, Instant.ofEpochMilli(nowMs - 20L * dayMs), 21.0, "Basal"),
            InsulinMarker(2L, Instant.ofEpochMilli(nowMs), 21.0, "Basal"),
            // Premixed doses: 1 old dose 40 days ago (still inside container opened 45d ago), plus 2 doses over last 2 days
            InsulinMarker(3L, Instant.ofEpochMilli(nowMs - 40L * dayMs), 100.0, "Pré-mistura"),
            InsulinMarker(4L, Instant.ofEpochMilli(nowMs - 1L * dayMs), 20.0, "Pré-mistura"),
            InsulinMarker(5L, Instant.ofEpochMilli(nowMs), 20.0, "Pré-mistura")
        )
        val regimen = InsulinRegimenConfig(
            rapidName = "Ryzodeg",
            rapidUnitsPerContainer = 300.0,
            rapidContainerOpenedAtMs = nowMs - 45L * dayMs,
            isPremixed = true,
            basalName = "Lantus",
            basalUnitsPerContainer = 300.0
        )
        val report = AnalyticsEngine.calculateInsulinConsumption(insulins, regimen, nowMs = nowMs)
        // Premixed recent events span 2 days (now - 1d and now): (20 + 20) / 2 = 20 U/day (NOT diluted by 21d basal span!)
        assertEquals("Pré-mistura", report.rapid.category)
        assertEquals(20.0, report.rapid.avgDailyUnits, 0.1)
        // Container opened 45 days ago includes the 40-day-old 100U dose + 40U recent = 140U used -> 160U left
        assertEquals(140.0, report.rapid.unitsUsedSinceOpened, 0.1)
        assertEquals(160.0, report.rapid.remainingUnitsInCurrentContainer ?: 0.0, 0.1)
        // Basal span is 21 days: (21 + 21) / 21 = 2.0 U/day
        assertEquals(2.0, report.basal.avgDailyUnits, 0.1)
    }

    @Test
    fun `insulin catalog premixed entries use rapid bolus DIA and weekly icodec uses 168h`() {
        val ryzodeg = InsulinCatalog.entries.first { it.id == "mix_ryzodeg" }
        assertEquals(240, ryzodeg.bolusDiaMinutes)
        assertEquals(0.30, ryzodeg.rapidFraction, 0.001)

        val mix7030 = InsulinCatalog.entries.first { it.id == "mix_70_30" }
        assertEquals(360, mix7030.bolusDiaMinutes)

        val icodec = InsulinCatalog.entries.first { it.id == "basal_icodec" }
        assertEquals(168 * 60, icodec.durationMinutes)
    }

    @Test
    fun `taco column parser extracts true carbs across NA, Tr and numeric cholesterol rows`() {
        // Real TACO 4th ed rows: [0]Umidade [1]kcal [2]kJ [3]Prot [4]Lip [5]Colest [6]Carb [7]Fibra
        val (kcalRice, carbsRice) = TacoKnowledgeBase.parseTacoColumns(" 70,1 124 517 2,6 1,0 NA 25,8 2,7 0,5 5 59")
        assertEquals(124, kcalRice)
        assertEquals(25.8, carbsRice ?: 0.0, 0.01)

        val (kcalCake, carbsCake) = TacoKnowledgeBase.parseTacoColumns(" 34,1 324 1355 4,4 12,7 73 47,9 0,7 0,8 85 10")
        assertEquals(324, kcalCake)
        assertEquals(47.9, carbsCake ?: 0.0, 0.01)

        val (kcalMix, carbsMix) = TacoKnowledgeBase.parseTacoColumns(" 1,0 419 1752 6,2 6,1 Tr 84,7 1,7 2,0 59 28")
        assertEquals(419, kcalMix)
        assertEquals(84.7, carbsMix ?: 0.0, 0.01)
    }

    @Test
    fun `health connect interval merger deduplicates overlapping sleep and exercise sessions`() {
        val start = Instant.parse("2026-11-24T00:00:00Z")
        val end = Instant.parse("2026-11-24T23:59:00Z")
        val overlapping = listOf(
            Instant.parse("2026-11-24T01:00:00Z") to Instant.parse("2026-11-24T07:00:00Z"), // 6h
            Instant.parse("2026-11-24T01:30:00Z") to Instant.parse("2026-11-24T07:30:00Z"), // overlaps -> union is 6.5h = 390m
            Instant.parse("2026-11-24T14:00:00Z") to Instant.parse("2026-11-24T14:30:00Z")  // +30m nap -> 420m total
        )
        assertEquals(420L, HealthConnectManager.mergeIntervalMinutes(overlapping, start, end))
    }

    @Test
    fun `pattern engine recognizes premixed bolus and restricts short sleep spike correlation to 24h`() {
        val now = Instant.now()
        // Meal 2h ago covered by Pré-mistura -> should NOT emit missed bolus warning
        val readings = listOf(
            GlucoseReading(1L, now.minus(55, ChronoUnit.HOURS), 195.0, GlucoseTrend.STABLE), // >24h ago high
            GlucoseReading(2L, now.minus(2, ChronoUnit.HOURS), 110.0, GlucoseTrend.STABLE),
            GlucoseReading(3L, now, 115.0, GlucoseTrend.STABLE)
        )
        val meals = listOf(MealMarker(1L, now.minus(2, ChronoUnit.HOURS), 50.0, "Almoço"))
        val insulins = listOf(InsulinMarker(1L, now.minus(2, ChronoUnit.HOURS), 10.0, "Pré-mistura"))
        val physio = PhysiologicalContext(sleepHoursLastNight = 4.5)

        val insights = PatternEngine.getAllInsights(readings, meals, insulins, physio)
        assertTrue(insights.none { it.text.contains("insulina rápida próximo") || it.text.contains("no rapid insulin") })
        // High glucose was 55h ago (before last night's sleep), so short-sleep spike insight (888001L) must NOT fire
        assertTrue(insights.none { it.id == 888001L })
    }

    @Test
    fun `bolus calculator and glycemic load guard negative and non-finite inputs`() {
        val (meal, corr, total) = ToolsViewModel.calculateBolusEstimate(
            carbs = -20.0,
            icr = 10.0,
            glucose = 160.0,
            target = 110.0,
            fsi = 50.0,
            activeInsulin = -5.0
        )
        assertEquals(0.0, meal, 0.01)
        assertEquals(1.0, corr, 0.01)
        assertEquals(1.0, total, 0.01)

        assertEquals(0.0, ToolsViewModel.calculateGlycemicLoad(70, -10.0), 0.01)
        assertEquals(19.6, ToolsViewModel.calculateGlycemicLoad(70, 28.0), 0.01)
    }
}
