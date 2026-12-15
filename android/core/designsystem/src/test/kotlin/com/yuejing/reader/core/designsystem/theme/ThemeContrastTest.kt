package com.yuejing.reader.core.designsystem.theme

import androidx.compose.ui.graphics.Color
import com.yuejing.reader.core.model.CustomThemeConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

class ThemeContrastTest {

    private fun linearize(channel: Float): Double {
        val c = channel.toDouble()
        return if (c <= 0.04045) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
    }

    private fun relativeLuminance(color: Color): Double {
        val r = linearize(color.red)
        val g = linearize(color.green)
        val b = linearize(color.blue)
        return 0.2126 * r + 0.7152 * g + 0.0722 * b
    }

    private fun contrastRatio(foreground: Color, background: Color): Double {
        val l1 = relativeLuminance(foreground)
        val l2 = relativeLuminance(background)
        return (max(l1, l2) + 0.05) / (min(l1, l2) + 0.05)
    }

    @Test
    fun lightSchemePrimaryAndContainersMeetWcagAA() {
        val scheme = YueJingLightColorScheme
        assertTrue(
            "Light onPrimary on primary must be >= 4.5:1",
            contrastRatio(scheme.onPrimary, scheme.primary) >= 4.5,
        )
        assertTrue(
            "Light onPrimaryContainer on primaryContainer must be >= 4.5:1",
            contrastRatio(scheme.onPrimaryContainer, scheme.primaryContainer) >= 4.5,
        )
        assertTrue(
            "Light onSurface on surface must be >= 4.5:1",
            contrastRatio(scheme.onSurface, scheme.surface) >= 4.5,
        )
        assertTrue(
            "Light onSurfaceVariant on surface must be >= 4.5:1",
            contrastRatio(scheme.onSurfaceVariant, scheme.surface) >= 4.5,
        )
        assertTrue(
            "Light outline on surface must be >= 3.0:1",
            contrastRatio(scheme.outline, scheme.surface) >= 3.0,
        )
    }

    @Test
    fun darkSchemePrimaryAndContainersMeetWcagAA() {
        val scheme = YueJingDarkColorScheme
        assertTrue(
            "Dark onPrimary on primary must be >= 4.5:1 (was 3.08:1 with white)",
            contrastRatio(scheme.onPrimary, scheme.primary) >= 4.5,
        )
        assertTrue(
            "Dark primary text on surface must be >= 4.5:1",
            contrastRatio(scheme.primary, scheme.surface) >= 4.5,
        )
        assertTrue(
            "Dark onPrimaryContainer on primaryContainer must be >= 4.5:1",
            contrastRatio(scheme.onPrimaryContainer, scheme.primaryContainer) >= 4.5,
        )
        assertTrue(
            "Dark onSurface on surface must be >= 4.5:1",
            contrastRatio(scheme.onSurface, scheme.surface) >= 4.5,
        )
        assertTrue(
            "Dark outline on surface must be >= 3.0:1",
            contrastRatio(scheme.outline, scheme.surface) >= 3.0,
        )
    }

    @Test
    fun customLightThemeDerivesReadableContrastAndCardSeparation() {
        val config = CustomThemeConfig(
            themeName = "小被子·白猫",
            isNightTheme = false,
            primaryColor = "#ffdbdbd9",
            accentColor = "#ffae6b62",
            backgroundColor = "#ffdbdbd9",
            bottomBackground = "#ffdbdbd9",
        )
        val (scheme, extended) = buildCustomYueJingTheme(config)

        assertEquals(Color(0xFFAE6B62), scheme.primary)
        assertEquals(Color(0xFFDBDBD9), extended.pageBackground)
        assertEquals(Color(0xFFDBDBD9), extended.topBarBackground)
        assertEquals(Color(0xFFDBDBD9), extended.bottomBarBackground)
        assertNotEquals(
            "Card surface should visually separate from #ffdbdbd9 page background",
            extended.pageBackground,
            extended.cardSurface,
        )
        assertTrue(contrastRatio(scheme.onSurface, scheme.surface) >= 4.5)
        assertTrue(contrastRatio(scheme.onSurface, scheme.background) >= 4.5)
        assertTrue(contrastRatio(scheme.onSurfaceVariant, scheme.surface) >= 4.5)
        assertTrue(contrastRatio(scheme.onPrimaryContainer, scheme.primaryContainer) >= 4.5)
        assertTrue(contrastRatio(extended.onTopBarBackground, extended.topBarBackground) >= 4.5)
        assertTrue(contrastRatio(extended.onBottomBarBackground, extended.bottomBarBackground) >= 4.5)
    }

    @Test
    fun customDarkThemeDerivesReadableContrast() {
        val config = CustomThemeConfig(
            themeName = "墨夜",
            isNightTheme = true,
            primaryColor = "#ff1b1e28",
            accentColor = "#ff7aa2f7",
            backgroundColor = "#ff13151c",
            bottomBackground = "#ff1a1d27",
        )
        val (scheme, extended) = buildCustomYueJingTheme(config)

        assertEquals(Color(0xFF7AA2F7), scheme.primary)
        assertTrue(contrastRatio(scheme.onPrimary, scheme.primary) >= 4.5)
        assertTrue(contrastRatio(scheme.onSurface, scheme.surface) >= 4.5)
        assertTrue(contrastRatio(scheme.onSurfaceVariant, scheme.surface) >= 4.5)
        assertTrue(contrastRatio(scheme.onPrimaryContainer, scheme.primaryContainer) >= 4.5)
        assertTrue(contrastRatio(extended.onTopBarBackground, extended.topBarBackground) >= 4.5)
        assertTrue(contrastRatio(extended.onBottomBarBackground, extended.bottomBarBackground) >= 4.5)
    }
}
