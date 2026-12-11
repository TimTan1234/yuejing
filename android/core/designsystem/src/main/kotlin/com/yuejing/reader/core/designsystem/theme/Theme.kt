package com.yuejing.reader.core.designsystem.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

@Immutable
data class YueJingExtendedColors(
    val divider: Color,
    val shelfHeaderBackground: Color,
    val shelfHeaderCard: Color,
    val discoveryHeroBackground: Color,
    val discoveryHeroScrimStart: Color,
    val discoveryHeroScrimMid: Color,
    val discoveryHeroScrimEnd: Color,
    val discoveryHeroAccent: Color,
    val discoveryHeroOnBackground: Color,
    val discoveryCoverPlaceholder: Color,
    val discoveryOnCoverPlaceholder: Color,
    val discoveryCategoryBadge: Color,
    val discoveryYuepiaoBadge: Color,
    val discoveryHotsalesBadge: Color,
    val discoveryNewbookBadge: Color,
    val discoveryOnBadge: Color,
)

private val LightExtendedColors = YueJingExtendedColors(
    divider = YueJingColors.LightDivider,
    shelfHeaderBackground = YueJingColors.LightShelfHeaderBackground,
    shelfHeaderCard = YueJingColors.LightShelfHeaderCard,
    discoveryHeroBackground = YueJingColors.LightDiscoveryHeroBackground,
    discoveryHeroScrimStart = YueJingColors.LightDiscoveryHeroScrimStart,
    discoveryHeroScrimMid = YueJingColors.LightDiscoveryHeroScrimMid,
    discoveryHeroScrimEnd = YueJingColors.LightDiscoveryHeroScrimEnd,
    discoveryHeroAccent = YueJingColors.LightDiscoveryHeroAccent,
    discoveryHeroOnBackground = YueJingColors.LightDiscoveryHeroOnBackground,
    discoveryCoverPlaceholder = YueJingColors.LightDiscoveryCoverPlaceholder,
    discoveryOnCoverPlaceholder = YueJingColors.LightDiscoveryOnCoverPlaceholder,
    discoveryCategoryBadge = YueJingColors.LightDiscoveryCategoryBadge,
    discoveryYuepiaoBadge = YueJingColors.LightDiscoveryYuepiaoBadge,
    discoveryHotsalesBadge = YueJingColors.LightDiscoveryHotsalesBadge,
    discoveryNewbookBadge = YueJingColors.LightDiscoveryNewbookBadge,
    discoveryOnBadge = YueJingColors.LightDiscoveryOnBadge,
)

private val DarkExtendedColors = YueJingExtendedColors(
    divider = YueJingColors.DarkDivider,
    shelfHeaderBackground = YueJingColors.DarkShelfHeaderBackground,
    shelfHeaderCard = YueJingColors.DarkShelfHeaderCard,
    discoveryHeroBackground = YueJingColors.DarkDiscoveryHeroBackground,
    discoveryHeroScrimStart = YueJingColors.DarkDiscoveryHeroScrimStart,
    discoveryHeroScrimMid = YueJingColors.DarkDiscoveryHeroScrimMid,
    discoveryHeroScrimEnd = YueJingColors.DarkDiscoveryHeroScrimEnd,
    discoveryHeroAccent = YueJingColors.DarkDiscoveryHeroAccent,
    discoveryHeroOnBackground = YueJingColors.DarkDiscoveryHeroOnBackground,
    discoveryCoverPlaceholder = YueJingColors.DarkDiscoveryCoverPlaceholder,
    discoveryOnCoverPlaceholder = YueJingColors.DarkDiscoveryOnCoverPlaceholder,
    discoveryCategoryBadge = YueJingColors.DarkDiscoveryCategoryBadge,
    discoveryYuepiaoBadge = YueJingColors.DarkDiscoveryYuepiaoBadge,
    discoveryHotsalesBadge = YueJingColors.DarkDiscoveryHotsalesBadge,
    discoveryNewbookBadge = YueJingColors.DarkDiscoveryNewbookBadge,
    discoveryOnBadge = YueJingColors.DarkDiscoveryOnBadge,
)

val LocalYueJingExtendedColors = staticCompositionLocalOf { LightExtendedColors }

private val YueJingLightColorScheme = lightColorScheme(
    primary = YueJingColors.LightPrimary,
    onPrimary = YueJingColors.LightOnPrimary,
    primaryContainer = YueJingColors.LightPrimaryContainer,
    onPrimaryContainer = YueJingColors.LightOnPrimaryContainer,
    secondary = YueJingColors.LightOnSurfaceVariant,
    onSecondary = YueJingColors.LightOnPrimary,
    secondaryContainer = YueJingColors.LightSecondaryContainer,
    onSecondaryContainer = YueJingColors.LightPrimary,
    background = YueJingColors.LightBackground,
    onBackground = YueJingColors.LightOnSurface,
    surface = YueJingColors.LightSurface,
    onSurface = YueJingColors.LightOnSurface,
    surfaceVariant = YueJingColors.LightBackground,
    onSurfaceVariant = YueJingColors.LightOnSurfaceVariant,
    surfaceContainer = YueJingColors.LightSurface,
    surfaceContainerLow = YueJingColors.LightSurface,
    surfaceContainerHigh = YueJingColors.LightSurface,
    outline = YueJingColors.LightDivider,
    outlineVariant = YueJingColors.LightDivider,
)

private val YueJingDarkColorScheme = darkColorScheme(
    primary = YueJingColors.DarkPrimary,
    onPrimary = YueJingColors.DarkOnPrimary,
    primaryContainer = YueJingColors.DarkPrimaryContainer,
    onPrimaryContainer = YueJingColors.DarkOnPrimaryContainer,
    secondary = YueJingColors.DarkOnSurfaceVariant,
    onSecondary = YueJingColors.DarkBackground,
    secondaryContainer = YueJingColors.DarkSecondaryContainer,
    onSecondaryContainer = YueJingColors.DarkPrimary,
    background = YueJingColors.DarkBackground,
    onBackground = YueJingColors.DarkOnSurface,
    surface = YueJingColors.DarkSurface,
    onSurface = YueJingColors.DarkOnSurface,
    surfaceVariant = YueJingColors.DarkSurfaceVariant,
    onSurfaceVariant = YueJingColors.DarkOnSurfaceVariant,
    surfaceContainer = YueJingColors.DarkSurface,
    surfaceContainerLow = YueJingColors.DarkSurface,
    surfaceContainerHigh = YueJingColors.DarkSurfaceVariant,
    outline = YueJingColors.DarkDivider,
    outlineVariant = YueJingColors.DarkDivider,
)

object YueJingThemeTokens {
    val extendedColors: YueJingExtendedColors
        @Composable
        @ReadOnlyComposable
        get() = LocalYueJingExtendedColors.current
}

@Composable
fun YueJingTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val colorScheme = if (darkTheme) YueJingDarkColorScheme else YueJingLightColorScheme
    val extendedColors = if (darkTheme) DarkExtendedColors else LightExtendedColors

    CompositionLocalProvider(LocalYueJingExtendedColors provides extendedColors) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = YueJingTypography,
            content = content,
        )
    }
}
