package com.yuejing.reader.core.designsystem.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.yuejing.reader.core.model.CustomThemeConfig

object YueJingSpacing {
    val ScreenHorizontal = 16.dp
    val SubPageMaxWidth = 760.dp
    val ContentMaxWidth = 880.dp
    val SectionGap = 20.dp
    val ListItemGap = 10.dp
    val MinTouchTarget = 48.dp
}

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
    val pageBackground: Color,
    val cardSurface: Color,
    val cardSurfaceElevated: Color,
    val tagChipBackground: Color,
    val tagChipText: Color,
    val shelfWallpaperBackdrop: Color,
    val shelfHeaderActionBackdrop: Color,
    val shelfHeaderText: Color,
    val shelfHeaderSubtext: Color,
    val shelfRecentCardBackground: Color,
    val shelfRecentButtonContainer: Color,
    val shelfRecentButtonContent: Color,
    val detailHeaderBackdrop: Color,
    val detailHeaderScrimTop: Color,
    val detailHeaderScrimBottom: Color,
    val detailHeaderOnSurface: Color,
    val detailHeaderSecondary: Color,
    val bannerDotInactive: Color,
    val bannerDotActive: Color,
    val goldAccent: Color,
    val onGoldAccent: Color,
    val goldAccentSubtle: Color,
    val mineHeaderBackdrop: Color,
    val mineHeaderText: Color,
    val mineHeaderSubtext: Color,
    val success: Color,
    val successContainer: Color,
    val onSuccessContainer: Color,
    val warning: Color,
    val warningContainer: Color,
    val onWarningContainer: Color,
    val topBarBackground: Color,
    val onTopBarBackground: Color,
    val bottomBarBackground: Color,
    val onBottomBarBackground: Color,
)

internal val LightExtendedColors = YueJingExtendedColors(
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
    pageBackground = YueJingColors.LightPageBackground,
    cardSurface = YueJingColors.LightCardSurface,
    cardSurfaceElevated = YueJingColors.LightCardSurfaceElevated,
    tagChipBackground = YueJingColors.LightTagChipBackground,
    tagChipText = YueJingColors.LightTagChipText,
    shelfWallpaperBackdrop = YueJingColors.LightShelfWallpaperBackdrop,
    shelfHeaderActionBackdrop = YueJingColors.LightShelfHeaderActionBackdrop,
    shelfHeaderText = YueJingColors.LightShelfHeaderText,
    shelfHeaderSubtext = YueJingColors.LightShelfHeaderSubtext,
    shelfRecentCardBackground = YueJingColors.LightShelfRecentCardBackground,
    shelfRecentButtonContainer = YueJingColors.LightShelfRecentButtonContainer,
    shelfRecentButtonContent = YueJingColors.LightShelfRecentButtonContent,
    detailHeaderBackdrop = YueJingColors.LightDetailHeaderBackdrop,
    detailHeaderScrimTop = YueJingColors.LightDetailHeaderScrimTop,
    detailHeaderScrimBottom = YueJingColors.LightDetailHeaderScrimBottom,
    detailHeaderOnSurface = YueJingColors.LightDetailHeaderOnSurface,
    detailHeaderSecondary = YueJingColors.LightDetailHeaderSecondary,
    bannerDotInactive = YueJingColors.LightBannerDotInactive,
    bannerDotActive = YueJingColors.LightBannerDotActive,
    goldAccent = YueJingColors.GoldAccent,
    onGoldAccent = YueJingColors.OnGoldAccent,
    goldAccentSubtle = YueJingColors.GoldAccentSubtle,
    mineHeaderBackdrop = YueJingColors.MineHeaderBackdrop,
    mineHeaderText = YueJingColors.MineHeaderText,
    mineHeaderSubtext = YueJingColors.MineHeaderSubtext,
    success = YueJingColors.LightSuccess,
    successContainer = YueJingColors.LightSuccessContainer,
    onSuccessContainer = YueJingColors.LightOnSuccessContainer,
    warning = YueJingColors.LightWarning,
    warningContainer = YueJingColors.LightWarningContainer,
    onWarningContainer = YueJingColors.LightOnWarningContainer,
    topBarBackground = YueJingColors.LightPageBackground,
    onTopBarBackground = YueJingColors.LightOnSurface,
    bottomBarBackground = YueJingColors.LightCardSurface,
    onBottomBarBackground = YueJingColors.LightOnSurfaceVariant,
)

internal val DarkExtendedColors = YueJingExtendedColors(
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
    pageBackground = YueJingColors.DarkPageBackground,
    cardSurface = YueJingColors.DarkCardSurface,
    cardSurfaceElevated = YueJingColors.DarkCardSurfaceElevated,
    tagChipBackground = YueJingColors.DarkTagChipBackground,
    tagChipText = YueJingColors.DarkTagChipText,
    shelfWallpaperBackdrop = YueJingColors.DarkShelfWallpaperBackdrop,
    shelfHeaderActionBackdrop = YueJingColors.DarkShelfHeaderActionBackdrop,
    shelfHeaderText = YueJingColors.DarkShelfHeaderText,
    shelfHeaderSubtext = YueJingColors.DarkShelfHeaderSubtext,
    shelfRecentCardBackground = YueJingColors.DarkShelfRecentCardBackground,
    shelfRecentButtonContainer = YueJingColors.DarkShelfRecentButtonContainer,
    shelfRecentButtonContent = YueJingColors.DarkShelfRecentButtonContent,
    detailHeaderBackdrop = YueJingColors.DarkDetailHeaderBackdrop,
    detailHeaderScrimTop = YueJingColors.DarkDetailHeaderScrimTop,
    detailHeaderScrimBottom = YueJingColors.DarkDetailHeaderScrimBottom,
    detailHeaderOnSurface = YueJingColors.DarkDetailHeaderOnSurface,
    detailHeaderSecondary = YueJingColors.DarkDetailHeaderSecondary,
    bannerDotInactive = YueJingColors.DarkBannerDotInactive,
    bannerDotActive = YueJingColors.DarkBannerDotActive,
    goldAccent = YueJingColors.GoldAccent,
    onGoldAccent = YueJingColors.OnGoldAccent,
    goldAccentSubtle = YueJingColors.GoldAccentSubtle,
    mineHeaderBackdrop = YueJingColors.MineHeaderBackdrop,
    mineHeaderText = YueJingColors.MineHeaderText,
    mineHeaderSubtext = YueJingColors.MineHeaderSubtext,
    success = YueJingColors.DarkSuccess,
    successContainer = YueJingColors.DarkSuccessContainer,
    onSuccessContainer = YueJingColors.DarkOnSuccessContainer,
    warning = YueJingColors.DarkWarning,
    warningContainer = YueJingColors.DarkWarningContainer,
    onWarningContainer = YueJingColors.DarkOnWarningContainer,
    topBarBackground = YueJingColors.DarkPageBackground,
    onTopBarBackground = YueJingColors.DarkOnSurface,
    bottomBarBackground = YueJingColors.DarkCardSurface,
    onBottomBarBackground = YueJingColors.DarkOnSurfaceVariant,
)

val LocalYueJingExtendedColors = staticCompositionLocalOf { LightExtendedColors }

internal val YueJingLightColorScheme = lightColorScheme(
    primary = YueJingColors.LightPrimary,
    error = Color(0xFFB32632),
    onError = Color.White,
    errorContainer = Color(0xFFFFDAD9),
    onErrorContainer = Color(0xFF690017),
    onPrimary = YueJingColors.LightOnPrimary,
    primaryContainer = YueJingColors.LightPrimaryContainer,
    onPrimaryContainer = YueJingColors.LightOnPrimaryContainer,
    secondary = YueJingColors.LightOnSurfaceVariant,
    onSecondary = YueJingColors.LightOnPrimary,
    secondaryContainer = YueJingColors.LightSecondaryContainer,
    onSecondaryContainer = YueJingColors.LightOnPrimaryContainer,
    background = YueJingColors.LightBackground,
    onBackground = YueJingColors.LightOnSurface,
    surface = YueJingColors.LightSurface,
    onSurface = YueJingColors.LightOnSurface,
    surfaceVariant = YueJingColors.LightBackground,
    onSurfaceVariant = YueJingColors.LightOnSurfaceVariant,
    surfaceContainer = YueJingColors.LightSurface,
    surfaceContainerLow = YueJingColors.LightSurface,
    surfaceContainerHigh = YueJingColors.LightSurface,
    outline = YueJingColors.LightOutline,
    outlineVariant = YueJingColors.LightDivider,
)

internal val YueJingDarkColorScheme = darkColorScheme(
    primary = YueJingColors.DarkPrimary,
    error = Color(0xFFFFB3B6),
    onError = Color(0xFF680016),
    errorContainer = Color(0xFF811B2A),
    onErrorContainer = Color(0xFFFFDAD9),
    onPrimary = YueJingColors.DarkOnPrimary,
    primaryContainer = YueJingColors.DarkPrimaryContainer,
    onPrimaryContainer = YueJingColors.DarkOnPrimaryContainer,
    secondary = YueJingColors.DarkOnSurfaceVariant,
    onSecondary = YueJingColors.DarkBackground,
    secondaryContainer = YueJingColors.DarkSecondaryContainer,
    onSecondaryContainer = YueJingColors.DarkOnPrimaryContainer,
    background = YueJingColors.DarkBackground,
    onBackground = YueJingColors.DarkOnSurface,
    surface = YueJingColors.DarkSurface,
    onSurface = YueJingColors.DarkOnSurface,
    surfaceVariant = YueJingColors.DarkSurfaceVariant,
    onSurfaceVariant = YueJingColors.DarkOnSurfaceVariant,
    surfaceContainer = YueJingColors.DarkSurface,
    surfaceContainerLow = YueJingColors.DarkSurface,
    surfaceContainerHigh = YueJingColors.DarkSurfaceVariant,
    outline = YueJingColors.DarkOutline,
    outlineVariant = YueJingColors.DarkDivider,
)

object YueJingThemeTokens {
    val extendedColors: YueJingExtendedColors
        @Composable
        @ReadOnlyComposable
        get() = LocalYueJingExtendedColors.current
}

enum class AppAppearance { SYSTEM, LIGHT, DARK }

@Composable
fun YueJingTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    customTheme: CustomThemeConfig? = null,
    content: @Composable () -> Unit,
) {
    val (colorScheme, extendedColors) = remember(darkTheme, customTheme) {
        if (customTheme != null) {
            buildCustomYueJingTheme(customTheme)
        } else if (darkTheme) {
            YueJingDarkColorScheme to DarkExtendedColors
        } else {
            YueJingLightColorScheme to LightExtendedColors
        }
    }

    CompositionLocalProvider(LocalYueJingExtendedColors provides extendedColors) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = YueJingTypography,
            content = content,
        )
    }
}
