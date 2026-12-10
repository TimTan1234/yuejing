package com.yuejing.reader.core.model

import kotlin.test.Test
import kotlin.test.assertEquals

class ReaderSettingsTest {
    @Test
    fun standardAndLeftHandKeepBothBoundaryLinesInTheMenu() {
        val standard = ReaderSettings()
        val leftHand = standard.copy(tapZoneMode = TapZoneMode.LEFT_HAND)
        val xs = listOf(0f, Math.nextDown(0.30f), 0.30f, 0.70f, Math.nextUp(0.70f), 1f)

        for (y in listOf(0f, 1f)) {
            assertEquals(
                listOf(TapAction.PREV, TapAction.PREV, TapAction.MENU, TapAction.MENU, TapAction.NEXT, TapAction.NEXT),
                xs.map { standard.tapActionAt(it, y) },
            )
            assertEquals(
                listOf(TapAction.NEXT, TapAction.NEXT, TapAction.MENU, TapAction.MENU, TapAction.PREV, TapAction.PREV),
                xs.map { leftHand.tapActionAt(it, y) },
            )
        }
    }

    @Test
    fun fullScreenNextRequiresBothCoordinatesInsideTheMenuRectangle() {
        val settings = ReaderSettings(tapZoneMode = TapZoneMode.FULL_SCREEN_NEXT)
        for (x in listOf(0.30f, 0.50f, 0.70f)) {
            for (y in listOf(0.30f, 0.50f, 0.70f)) {
                assertEquals(TapAction.MENU, settings.tapActionAt(x, y))
            }
        }
        for (outside in listOf(0f, Math.nextDown(0.30f), Math.nextUp(0.70f), 1f)) {
            assertEquals(TapAction.NEXT, settings.tapActionAt(outside, 0.50f))
            assertEquals(TapAction.NEXT, settings.tapActionAt(0.50f, outside))
        }
    }

    @Test
    fun customGridUsesRowMajorOrderAndAssignsBoundariesToTheNextCell() {
        val grid = listOf(
            TapAction.PREV, TapAction.NEXT, TapAction.MENU,
            TapAction.MENU, TapAction.PREV, TapAction.NEXT,
            TapAction.NEXT, TapAction.MENU, TapAction.PREV,
        )
        val settings = ReaderSettings(tapZoneMode = TapZoneMode.CUSTOM, customTapGrid = grid)
        val midpoints = listOf(1f / 6f, 0.5f, 5f / 6f)
        val boundaries = listOf(0f, 1f / 3f, 2f / 3f)

        for (coordinates in listOf(midpoints, boundaries)) {
            assertEquals(grid, coordinates.flatMap { y -> coordinates.map { x -> settings.tapActionAt(x, y) } })
        }
        assertEquals(grid[0], settings.tapActionAt(Math.nextDown(1f / 3f), Math.nextDown(1f / 3f)))
        assertEquals(grid[4], settings.tapActionAt(Math.nextDown(2f / 3f), Math.nextDown(2f / 3f)))
        assertEquals(grid[8], settings.tapActionAt(1f, 1f))
    }

    @Test
    fun invalidCustomGridStillLeavesAMenuAction() {
        val settings = ReaderSettings(tapZoneMode = TapZoneMode.CUSTOM)
        for (grid in listOf(emptyList(), List(9) { TapAction.NEXT })) {
            assertEquals(TapAction.MENU, settings.copy(customTapGrid = grid).tapActionAt(0.5f, 0.5f))
        }
    }

    @Test
    fun resetTypographyRestoresOnlyTypographyDefaults() {
        val customGrid = List(9) { TapAction.MENU }
        val preferences = ReaderSettings(
            fontId = "file:custom.ttf",
            colorPreset = ReaderColorPreset.AMOLED_BLACK,
            pageTurnMode = PageTurnMode.SCROLL,
            localOverride = true,
            volumeKeyTurn = false,
            volumeKeyReversed = true,
            tapZoneMode = TapZoneMode.CUSTOM,
            customTapGrid = customGrid,
            lastLightPreset = ReaderColorPreset.PARCHMENT,
        )
        val changed = preferences.copy(
            fontSizeSp = 28f,
            lineHeightMultiplier = 1.75f,
            paragraphSpacingEm = 1.2f,
            letterSpacingEm = -0.03f,
            horizontalMarginDp = 24f,
            fontWeight = 500,
            firstLineIndent = false,
            justify = false,
            punctuationCompression = true,
        )
        assertEquals(preferences, changed.resetTypography())
    }
}
