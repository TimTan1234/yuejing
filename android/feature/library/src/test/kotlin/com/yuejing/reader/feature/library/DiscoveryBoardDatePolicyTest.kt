package com.yuejing.reader.feature.library

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class DiscoveryBoardDatePolicyTest {
    private val today = LocalDate.of(2026, 12, 13)

    @Test
    fun boardsWithinTwoCalendarDaysAreNotHistorical() {
        assertFalse(DiscoveryBoardDatePolicy.isHistorical("2026-12-13", today))
        assertFalse(DiscoveryBoardDatePolicy.isHistorical("2026-12-12", today))
        assertFalse(DiscoveryBoardDatePolicy.isHistorical("2026-12-11", today))
    }

    @Test
    fun boardsOlderThanTwoCalendarDaysAreMarkedHistorical() {
        assertTrue(DiscoveryBoardDatePolicy.isHistorical("2026-12-10", today))
        assertTrue(DiscoveryBoardDatePolicy.isHistorical("2026-10-13", today))
    }

    @Test
    fun detectsFutureBoardDatesInBeijingCalendar() {
        assertFalse(DiscoveryBoardDatePolicy.isFuture("2026-12-13", today))
        assertTrue(DiscoveryBoardDatePolicy.isFuture("2026-12-14", today))
        assertFalse(DiscoveryBoardDatePolicy.isFuture("invalid", today))
    }

    @Test
    fun invalidDateStringDoesNotCrash() {
        assertFalse(DiscoveryBoardDatePolicy.isHistorical("invalid", today))
    }

    @Test
    fun jjwxcQuickActionsStayStrictlyWithinCurrentChannel() {
        assertEquals("romance-month", jjwxcQuickActionTargetSlug("romance", "YUEPIAO"))
        assertEquals("romance-gold-modern", jjwxcQuickActionTargetSlug("romance", "HOTSALES"))
        assertEquals("romance-finished-modern", jjwxcQuickActionTargetSlug("romance", "NEWBOOK"))
        assertEquals("danmei-month", jjwxcQuickActionTargetSlug("danmei", "YUEPIAO"))
        assertEquals("danmei-gold-urban", jjwxcQuickActionTargetSlug("danmei", "HOTSALES"))
        assertEquals("danmei-finished-urban", jjwxcQuickActionTargetSlug("danmei", "NEWBOOK"))
        assertNull(jjwxcQuickActionTargetSlug("danmei", "CATEGORY"))
        assertNull(jjwxcQuickActionTargetSlug("male", "HOTSALES"))
    }
}
