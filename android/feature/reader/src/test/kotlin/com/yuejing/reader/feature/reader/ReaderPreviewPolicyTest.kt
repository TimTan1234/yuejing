package com.yuejing.reader.feature.reader

import com.yuejing.reader.core.model.ReaderColorPreset
import com.yuejing.reader.core.model.ReaderSettings
import com.yuejing.reader.core.model.PageTurnMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class ReaderPreviewPolicyTest {
    @Test
    fun visualThemeChangeDoesNotChangeTypesettingKey() {
        val original = ReaderSettings()
        val night = original.copy(colorPreset = ReaderColorPreset.AMOLED_BLACK)

        assertEquals(original.forTypesetting(), night.forTypesetting())
    }

    @Test
    fun visualPreferencesDoNotInvalidateTypesettingButScrollModeDoes() {
        val original = ReaderSettings()
        assertEquals(original.forTypesetting(), original.copy(volumeKeyTurn = false).forTypesetting())
        assertEquals(original.forTypesetting(), original.copy(pageTurnMode = PageTurnMode.CURL).forTypesetting())
        assertNotEquals(original.forTypesetting(), original.copy(pageTurnMode = PageTurnMode.SCROLL).forTypesetting())
    }

    @Test
    fun programmaticScrollRestoreKeepsCharacterAnchor() {
        val original = ReaderAnchor(chapterIndex = 4, rawOffset = 812)

        assertEquals(original, settledReaderAnchor(original, 4, 760, restoredProgrammatically = true))
        assertEquals(ReaderAnchor(4, 760), settledReaderAnchor(original, 4, 760, restoredProgrammatically = false))
        assertEquals(ReaderAnchor(5, 30), settledReaderAnchor(original, 5, 30, restoredProgrammatically = true))
    }

    @Test
    fun brightnessIsWindowScopedAndClamped() {
        assertEquals(-1f, normalizeReaderBrightness(-1f))
        assertEquals(-1f, normalizeReaderBrightness(Float.NaN))
        assertEquals(0.05f, normalizeReaderBrightness(0f))
        assertEquals(1f, normalizeReaderBrightness(2f))
    }

    @Test
    fun openingPanelAfterRestoreDoesNotReplaceAnchorWithLineStart() {
        val motion = ReaderScrollMotion()
        motion.record(0f, 10f)
        assertEquals(true, motion.shouldReport(restoredProgrammatically = true))
        motion.record(10f, 10f)
        assertEquals(false, motion.shouldReport(restoredProgrammatically = false))
        motion.record(10f, 12f)
        assertEquals(true, motion.shouldReport(restoredProgrammatically = false))
        assertEquals(false, motion.shouldReport(restoredProgrammatically = false))
    }
}
