package com.yuejing.reader.feature.reader

import kotlin.test.Test
import kotlin.test.assertEquals

class CoverSettleTest {
    @Test
    fun durationTracksRemainingWidthAndBoundsShortAndLongDrags() {
        assertEquals(100L, coverSettleDuration(50f, 1000))
        assertEquals(125L, coverSettleDuration(500f, 1000))
        assertEquals(125L, coverSettleDuration(1000f, 2000))
        assertEquals(250L, coverSettleDuration(1000f, 1000))
        assertEquals(250L, coverSettleDuration(1001f, 1000))
    }
}
