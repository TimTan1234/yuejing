package com.yuejing.reader.feature.library

import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

class LastReadFormattingTest {
    @Test
    fun todayAndYesterdayUseShortChineseRelativeDates() {
        val now = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 12)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val today = now.timeInMillis - 60 * 60 * 1000L
        val yesterday = (now.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, -1) }.timeInMillis

        assertTrue(formatLastRead(today, now.timeInMillis).startsWith("今天 "))
        assertTrue(formatLastRead(yesterday, now.timeInMillis).startsWith("昨天 "))
    }
}
