package com.libre.metabolic

import com.libre.metabolic.domain.engine.AnalyticsEngine
import com.libre.metabolic.domain.engine.PatternEngine
import com.libre.metabolic.domain.model.GlucoseReading
import com.libre.metabolic.domain.model.GlucoseTrend
import com.libre.metabolic.domain.model.InsulinMarker
import com.libre.metabolic.domain.model.MealMarker
import com.libre.metabolic.ui.components.downsampleReadings
import com.libre.metabolic.ui.screens.tools.ToolsViewModel
import org.junit.Assert.assertEquals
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
    fun `tools viewmodel calculates meal and correction bolus`() {
        val vm = ToolsViewModel()
        vm.updateCarbs("60")
        vm.updateIcr("15")
        vm.updateGlucose("210")
        vm.updateTarget("110")
        vm.updateFsi("50")

        val state = vm.uiState.value
        assertEquals(4.0, state.mealBolus, 0.01)
        assertEquals(2.0, state.correctionBolus, 0.01)
        assertEquals(6.0, state.totalBolus, 0.01)
    }

    @Test
    fun `pattern engine detects unexpected peak without recent meal`() {
        val now = Instant.now()
        val readings = listOf(
            GlucoseReading(1L, now.minus(20, ChronoUnit.MINUTES), 100.0, GlucoseTrend.STABLE),
            GlucoseReading(2L, now, 155.0, GlucoseTrend.RISING_FAST)
        )
        val insights = PatternEngine.getAllInsights(readings, emptyList(), emptyList())
        assertTrue(insights.any { it.text.contains("subiu rápido") })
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
}
