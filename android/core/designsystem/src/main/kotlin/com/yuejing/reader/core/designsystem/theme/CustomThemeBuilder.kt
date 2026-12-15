package com.yuejing.reader.core.designsystem.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.lerp
import com.yuejing.reader.core.model.CustomThemeConfig
import com.yuejing.reader.core.model.ThemeColorHex
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * 将「阅读 / Legado」风格的 [CustomThemeConfig] 转换为 Material 3 [ColorScheme]
 * 与 [YueJingExtendedColors]，并自动推导卡片层次与 WCAG AA 对比度文字色。
 */
internal fun buildCustomYueJingTheme(
    config: CustomThemeConfig,
): Pair<ColorScheme, YueJingExtendedColors> {
    val fallbackBase = if (config.isNightTheme) YueJingColors.DarkBackground else YueJingColors.LightBackground
    val fallbackAccent = if (config.isNightTheme) YueJingColors.DarkPrimary else YueJingColors.LightPrimary

    val background = parseColorOrDefault(config.backgroundColor, fallbackBase).copy(alpha = 1f)
    val accent = parseColorOrDefault(config.accentColor, fallbackAccent).compositeOver(background)
    val topBarBg = parseColorOrDefault(config.primaryColor, background).compositeOver(background)
    val bottomBarBg = parseColorOrDefault(config.bottomBackground, background).compositeOver(background)

    val bgLuminance = relativeLuminance(background)
    val isDarkSurface = bgLuminance < 0.35

    val cardSurface = when {
        isDarkSurface -> lerp(background, Color.White, 0.075f)
        bgLuminance > 0.90 -> Color.White
        else -> lerp(background, Color.White, 0.56f)
    }
    val cardSurfaceElevated = when {
        isDarkSurface -> lerp(background, Color.White, 0.14f)
        else -> lerp(background, Color.Black, 0.06f)
    }
    val divider = if (isDarkSurface) {
        lerp(background, Color.White, 0.14f)
    } else {
        lerp(background, Color.Black, 0.12f)
    }

    val onSurface = bestInkColor(cardSurface, background)
    val baseVariantInk = if (isDarkSurface) Color(0xFFA6AAB8) else Color(0xFF565A64)
    val onSurfaceVariant = ensureContrast(
        foreground = ensureContrast(baseVariantInk, cardSurface, 4.5),
        background = background,
        minRatio = 4.5,
    )
    val baseOutline = if (isDarkSurface) Color(0xFF7D8294) else Color(0xFF767A85)
    val outline = ensureContrast(baseOutline, cardSurface, 3.0)

    val onPrimary = bestOnColor(accent)
    val primaryContainer = lerp(cardSurface, accent, if (isDarkSurface) 0.28f else 0.20f)
    val secondaryContainer = lerp(cardSurface, accent, if (isDarkSurface) 0.20f else 0.14f)
    val onPrimaryContainer = ensureContrast(accent, primaryContainer, 4.5)
    val onSecondaryContainer = ensureContrast(accent, secondaryContainer, 4.5)

    val onTopBarBackground = bestOnColor(topBarBg)
    val baseBottomMuted = if (relativeLuminance(bottomBarBg) < 0.35) Color(0xFFA6AAB8) else Color(0xFF565A64)
    val onBottomBarBackground = ensureContrast(baseBottomMuted, bottomBarBg, 4.5)

    val tagChipBackground = if (isDarkSurface) {
        lerp(cardSurface, Color.White, 0.08f)
    } else {
        lerp(background, Color.Black, 0.06f)
    }
    val tagChipText = ensureContrast(onSurfaceVariant, tagChipBackground, 4.5)

    val colorScheme = if (config.isNightTheme || isDarkSurface) {
        darkColorScheme(
            primary = accent,
            onPrimary = onPrimary,
            primaryContainer = primaryContainer,
            onPrimaryContainer = onPrimaryContainer,
            secondary = onSurfaceVariant,
            onSecondary = background,
            secondaryContainer = secondaryContainer,
            onSecondaryContainer = onSecondaryContainer,
            background = background,
            onBackground = onSurface,
            surface = cardSurface,
            onSurface = onSurface,
            surfaceVariant = cardSurfaceElevated,
            onSurfaceVariant = onSurfaceVariant,
            surfaceContainer = cardSurface,
            surfaceContainerLow = cardSurface,
            surfaceContainerHigh = cardSurfaceElevated,
            outline = outline,
            outlineVariant = divider,
            error = Color(0xFFFFB3B6),
            onError = Color(0xFF680016),
            errorContainer = Color(0xFF811B2A),
            onErrorContainer = Color(0xFFFFDAD9),
        )
    } else {
        lightColorScheme(
            primary = accent,
            onPrimary = onPrimary,
            primaryContainer = primaryContainer,
            onPrimaryContainer = onPrimaryContainer,
            secondary = onSurfaceVariant,
            onSecondary = onPrimary,
            secondaryContainer = secondaryContainer,
            onSecondaryContainer = onSecondaryContainer,
            background = background,
            onBackground = onSurface,
            surface = cardSurface,
            onSurface = onSurface,
            surfaceVariant = cardSurfaceElevated,
            onSurfaceVariant = onSurfaceVariant,
            surfaceContainer = cardSurface,
            surfaceContainerLow = cardSurface,
            surfaceContainerHigh = cardSurfaceElevated,
            outline = outline,
            outlineVariant = divider,
            error = Color(0xFFB32632),
            onError = Color.White,
            errorContainer = Color(0xFFFFDAD9),
            onErrorContainer = Color(0xFF690017),
        )
    }

    val baseExtended = if (config.isNightTheme || isDarkSurface) {
        DarkExtendedColors
    } else {
        LightExtendedColors
    }

    val extendedColors = baseExtended.copy(
        divider = divider,
        pageBackground = background,
        cardSurface = cardSurface,
        cardSurfaceElevated = cardSurfaceElevated,
        tagChipBackground = tagChipBackground,
        tagChipText = tagChipText,
        topBarBackground = topBarBg,
        onTopBarBackground = onTopBarBackground,
        bottomBarBackground = bottomBarBg,
        onBottomBarBackground = onBottomBarBackground,
    )

    return colorScheme to extendedColors
}

fun parseThemeColorOrNull(rawHex: String): Color? {
    val argb = ThemeColorHex.parseArgb(rawHex) ?: return null
    return Color(argb.toInt())
}

private fun parseColorOrDefault(rawHex: String, fallback: Color): Color =
    parseThemeColorOrNull(rawHex) ?: fallback

private fun linearize(channel: Float): Double {
    val c = channel.toDouble()
    return if (c <= 0.04045) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
}

internal fun relativeLuminance(color: Color): Double {
    val r = linearize(color.red)
    val g = linearize(color.green)
    val b = linearize(color.blue)
    return 0.2126 * r + 0.7152 * g + 0.0722 * b
}

internal fun contrastRatio(foreground: Color, background: Color): Double {
    val l1 = relativeLuminance(foreground)
    val l2 = relativeLuminance(background)
    return (max(l1, l2) + 0.05) / (min(l1, l2) + 0.05)
}

private fun bestOnColor(background: Color): Color {
    val lightInk = Color.White
    val darkInk = Color(0xFF14151B)
    return if (contrastRatio(lightInk, background) >= contrastRatio(darkInk, background)) {
        lightInk
    } else {
        darkInk
    }
}

private fun bestInkColor(primaryBg: Color, secondaryBg: Color): Color {
    val darkInk = Color(0xFF1C1D22)
    val lightInk = Color(0xFFECECF2)
    val darkScore = min(contrastRatio(darkInk, primaryBg), contrastRatio(darkInk, secondaryBg))
    val lightScore = min(contrastRatio(lightInk, primaryBg), contrastRatio(lightInk, secondaryBg))
    return if (darkScore >= lightScore) darkInk else lightInk
}

private fun ensureContrast(
    foreground: Color,
    background: Color,
    minRatio: Double,
): Color {
    if (contrastRatio(foreground, background) >= minRatio) return foreground
    val target = bestOnColor(background)
    var low = 0f
    var high = 1f
    var best = target
    repeat(12) {
        val mid = (low + high) / 2f
        val candidate = lerp(foreground, target, mid)
        if (contrastRatio(candidate, background) >= minRatio) {
            best = candidate
            high = mid
        } else {
            low = mid
        }
    }
    return best
}
