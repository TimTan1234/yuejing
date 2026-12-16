package com.yuejing.reader.feature.reader

import com.yuejing.reader.core.model.ReaderColorPreset
import com.yuejing.reader.core.model.ReaderSettings
import kotlin.math.pow
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ReadingSpacingTest {
    @Test
    fun spacingUpdatesBothValuesWithoutResettingOtherPreferences() {
        val custom = ReaderSettings(fontSizeSp = 24f, horizontalMarginDp = 17f, paragraphSpacingEm = 0.6f)
        assertTrue(ReadingSpacing.entries.none { it.matches(custom) })
        for (preset in ReadingSpacing.entries) {
            val result = preset.applyTo(custom)
            assertEquals(listOf(preset), ReadingSpacing.entries.filter { it.matches(result) })
            assertEquals(custom.copy(lineHeightMultiplier = preset.line, paragraphSpacingEm = preset.paragraph), result)
        }
        assertEquals(ReaderSettings(), ReadingSpacing.STANDARD.applyTo(ReaderSettings()))
    }

    @Test
    fun secondaryPageTextHasSufficientContrastOnEachPaper() {
        fun luminance(argb: Int): Double {
            fun channel(shift: Int): Double {
                val v = (argb ushr shift and 255) / 255.0
                return if (v <= 0.04045) v / 12.92 else ((v + 0.055) / 1.055).pow(2.4)
            }
            return 0.2126 * channel(16) + 0.7152 * channel(8) + 0.0722 * channel(0)
        }
        for (paper in ReaderColorPreset.entries) {
            val background = luminance(paper.backgroundArgb)
            for (color in listOf(paper.headerArgb, paper.footerArgb)) {
                val ink = luminance(color)
                val ratio = (maxOf(ink, background) + 0.05) / (minOf(ink, background) + 0.05)
                assertTrue(ratio >= 4.5, "$paper contrast $ratio")
            }
        }
    }
}
