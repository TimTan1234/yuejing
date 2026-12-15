package com.yuejing.reader.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ReadingProgressDisplayTest {
    @Test fun `display rounds down while reader keeps one decimal`() {
        assertEquals(0, readingProgressDisplay(0.2f).percent)
        assertTrue(readingProgressDisplay(0.2f).belowOnePercent)
        assertEquals(52, readingProgressDisplay(52.7f).percent)
        assertEquals(52.7f, readingProgressDisplay(52.7f).readerPercent)
    }

    @Test fun `incomplete raw progress never rounds to a finished reader page`() {
        assertEquals(99, readingProgressDisplay(99.96f).percent)
        assertEquals(99.9f, readingProgressDisplay(99.96f).readerPercent)
        assertEquals(100f, readingProgressDisplay(100f).readerPercent)
    }

    @Test fun `placeholder colors are stable and input is clamped`() {
        assertEquals(bookCoverPlaceholderArgb("title"), bookCoverPlaceholderArgb("title"))
        assertEquals(100, readingProgressDisplay(101f).percent)
        assertEquals(0, readingProgressDisplay(-1f).percent)
    }
}
