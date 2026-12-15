package com.yuejing.reader.feature.reader

import androidx.compose.ui.graphics.Color
import com.yuejing.reader.core.model.ReaderColorPreset
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

class ReaderPanelColorsTest {

    private fun linearize(channel: Float): Double {
        val c = channel.toDouble()
        return if (c <= 0.04045) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
    }

    private fun relativeLuminance(color: Color): Double =
        0.2126 * linearize(color.red) +
            0.7152 * linearize(color.green) +
            0.0722 * linearize(color.blue)

    private fun contrastRatio(fg: Color, bg: Color): Double {
        val l1 = relativeLuminance(fg)
        val l2 = relativeLuminance(bg)
        return (max(l1, l2) + 0.05) / (min(l1, l2) + 0.05)
    }

    @Test
    fun allReaderPresetsMeetContrastForAccentAndError() {
        for (preset in ReaderColorPreset.entries) {
            val colors = ReaderPanelColors.from(preset)
            assertTrue(
                "Preset $preset: onAccent on accent contrast must be >= 4.5:1",
                contrastRatio(colors.onAccent, colors.accent) >= 4.5,
            )
            assertTrue(
                "Preset $preset: error on background contrast must be >= 4.5:1",
                contrastRatio(colors.error, colors.background) >= 4.5,
            )
            assertTrue(
                "Preset $preset: text on background contrast must be >= 4.5:1",
                contrastRatio(colors.text, colors.background) >= 4.5,
            )
        }
    }
}
