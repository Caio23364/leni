package com.libre.metabolic

import com.libre.metabolic.domain.model.GlucoseTrend
import org.junit.Assert.assertEquals
import org.junit.Test

class GlucoseTrendTest {
    @Test
    fun `fromRaw maps numeric and arrow strings correctly`() {
        assertEquals(GlucoseTrend.FALLING_FAST, GlucoseTrend.fromRaw("1"))
        assertEquals(GlucoseTrend.FALLING, GlucoseTrend.fromRaw("2"))
        assertEquals(GlucoseTrend.STABLE, GlucoseTrend.fromRaw("3"))
        assertEquals(GlucoseTrend.RISING, GlucoseTrend.fromRaw("4"))
        assertEquals(GlucoseTrend.RISING_FAST, GlucoseTrend.fromRaw("5"))
        assertEquals(GlucoseTrend.RISING, GlucoseTrend.fromRaw("↗"))
        assertEquals(GlucoseTrend.STABLE, GlucoseTrend.fromRaw(null))
    }
}
