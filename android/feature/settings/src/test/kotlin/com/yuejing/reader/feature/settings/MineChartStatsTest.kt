package com.yuejing.reader.feature.settings

import com.yuejing.reader.core.data.DayStat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MineChartStatsTest {

    @Test
    fun handlesAllZeroDays() {
        val summary = summarizeChartStats((1L..7L).map { DayStat(it, 0L) })
        assertEquals(0L, summary.totalSeconds)
        assertEquals(0, summary.activeDays)
        assertNull(summary.peakDay)
    }

    @Test
    fun handlesSingleUnderOneMinuteDay() {
        val days = listOf(
            DayStat(100L, 0L),
            DayStat(101L, 35L),
            DayStat(102L, 0L),
        )
        val summary = summarizeChartStats(days)
        assertEquals(35L, summary.totalSeconds)
        assertEquals(1, summary.activeDays)
        assertEquals(DayStat(101L, 35L), summary.peakDay)
        assertEquals(ReadingDurationPart.UnderOneMinute, classifyReadingDuration(35L))
    }

    @Test
    fun findsPeakAcrossMultipleDays() {
        val days = listOf(
            DayStat(1L, 120L),
            DayStat(2L, 3660L),
            DayStat(3L, 600L),
        )
        val summary = summarizeChartStats(days)
        assertEquals(4380L, summary.totalSeconds)
        assertEquals(3, summary.activeDays)
        assertEquals(DayStat(2L, 3660L), summary.peakDay)
    }
}
