package com.yuejing.reader.feature.settings

import org.junit.Assert.assertEquals
import org.junit.Test

class MineFormattingTest {

    @Test
    fun classifyReadingDuration_zeroAndNegative() {
        assertEquals(ReadingDurationPart.Minutes(0L), classifyReadingDuration(0L))
        assertEquals(ReadingDurationPart.Minutes(0L), classifyReadingDuration(-42L))
    }

    @Test
    fun classifyReadingDuration_underOneMinute() {
        assertEquals(ReadingDurationPart.UnderOneMinute, classifyReadingDuration(1L))
        assertEquals(ReadingDurationPart.UnderOneMinute, classifyReadingDuration(30L))
        assertEquals(ReadingDurationPart.UnderOneMinute, classifyReadingDuration(59L))
    }

    @Test
    fun classifyReadingDuration_minutesOnly() {
        assertEquals(ReadingDurationPart.Minutes(1L), classifyReadingDuration(60L))
        assertEquals(ReadingDurationPart.Minutes(1L), classifyReadingDuration(119L))
        assertEquals(ReadingDurationPart.Minutes(59L), classifyReadingDuration(3599L))
    }

    @Test
    fun classifyReadingDuration_hoursAndMinutes() {
        assertEquals(ReadingDurationPart.HoursMinutes(1L, 0L), classifyReadingDuration(3600L))
        assertEquals(ReadingDurationPart.HoursMinutes(1L, 30L), classifyReadingDuration(5400L))
        assertEquals(ReadingDurationPart.HoursMinutes(12L, 45L), classifyReadingDuration(12L * 3600L + 45L * 60L))
    }

    @Test
    fun classifyReadingDuration_largeDurationDoesNotOverflowInt() {
        val hugeSeconds = (Int.MAX_VALUE.toLong() + 1000L) * 60L
        val result = classifyReadingDuration(hugeSeconds)
        val expectedMinutes = hugeSeconds / 60L
        assertEquals(
            ReadingDurationPart.HoursMinutes(expectedMinutes / 60L, expectedMinutes % 60L),
            result,
        )
    }

    @Test
    fun formatFileSize_boundaries() {
        assertEquals("0 B", formatFileSize(-5L))
        assertEquals("512 B", formatFileSize(512L))
        assertEquals("1.0 KB", formatFileSize(1024L))
        assertEquals("1.5 MB", formatFileSize((1.5 * 1024 * 1024).toLong()))
        assertEquals("2.00 GB", formatFileSize(2L * 1024L * 1024L * 1024L))
    }
}
