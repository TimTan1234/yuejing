package com.yuejing.reader.core.model

enum class PageTurnMode { COVER, SCROLL, CURL }

enum class TapAction { PREV, NEXT, MENU }

enum class TapZoneMode { STANDARD, FULL_SCREEN_NEXT, LEFT_HAND, CUSTOM }

enum class ReaderColorPreset(
    val backgroundArgb: Int,
    val bodyArgb: Int,
    val headerArgb: Int,
    val footerArgb: Int,
) {
    CHARCOAL_DARK(0xFF181818.toInt(), 0xFFB2B2B2.toInt(), 0xFF909090.toInt(), 0xFF868686.toInt()),
    MINIMAL_WHITE(0xFFF9F9F9.toInt(), 0xFF222222.toInt(), 0xFF686868.toInt(), 0xFF707070.toInt()),
    PARCHMENT(0xFFF4ECD8.toInt(), 0xFF332B21.toInt(), 0xFF70624F.toInt(), 0xFF756754.toInt()),
    EYE_CARE_GREEN(0xFFCCE8CF.toInt(), 0xFF233326.toInt(), 0xFF475F4C.toInt(), 0xFF506952.toInt()),
    AMOLED_BLACK(0xFF000000.toInt(), 0xFFA8A8A8.toInt(), 0xFF858585.toInt(), 0xFF797979.toInt()),
}

data class ReaderSettings(
    val fontSizeSp: Float = 20f,
    val lineHeightMultiplier: Float = 1.40f,
    val paragraphSpacingEm: Float = 0.70f,
    val letterSpacingEm: Float = 0f,
    val horizontalMarginDp: Float? = null,
    val firstLineIndent: Boolean = true,
    val justify: Boolean = true,
    val punctuationCompression: Boolean = false,
    val fontWeight: Int = 400,
    val fontId: String = "hanyi_zhonghei_jian",
    val colorPreset: ReaderColorPreset = ReaderColorPreset.CHARCOAL_DARK,
    val pageTurnMode: PageTurnMode = PageTurnMode.COVER,
    val localOverride: Boolean = false,
    val keepScreenOn: Boolean = false,
    val pullBookmark: Boolean = true,
    val volumeKeyTurn: Boolean = true,
    val volumeKeyReversed: Boolean = false,
    val tapZoneMode: TapZoneMode = TapZoneMode.STANDARD,
    val customTapGrid: List<TapAction> = listOf(
        TapAction.PREV, TapAction.MENU, TapAction.NEXT,
        TapAction.PREV, TapAction.MENU, TapAction.NEXT,
        TapAction.PREV, TapAction.MENU, TapAction.NEXT,
    ),
    val lastLightPreset: ReaderColorPreset = ReaderColorPreset.MINIMAL_WHITE,
)

/** 返回 (x, y) 处的点击动作；x、y 是相对视图宽高的比例，取值 0..1。 */
fun ReaderSettings.tapActionAt(xFraction: Float, yFraction: Float): TapAction = when (tapZoneMode) {
    TapZoneMode.STANDARD -> horizontalTapAction(xFraction, TapAction.PREV, TapAction.NEXT)
    TapZoneMode.LEFT_HAND -> horizontalTapAction(xFraction, TapAction.NEXT, TapAction.PREV)
    TapZoneMode.FULL_SCREEN_NEXT -> {
        if (xFraction in 0.30f..0.70f && yFraction in 0.30f..0.70f) TapAction.MENU else TapAction.NEXT
    }
    TapZoneMode.CUSTOM -> {
        val column = (xFraction * 3).toInt().coerceIn(0, 2)
        val row = (yFraction * 3).toInt().coerceIn(0, 2)
        val grid = customTapGrid.takeIf { it.size == 9 && TapAction.MENU in it }
            ?: defaultReaderSettings.customTapGrid
        grid[row * 3 + column]
    }
}

/** 只把排版相关字段重置为默认值，其他字段保持不变。 */
fun ReaderSettings.resetTypography(): ReaderSettings = copy(
    fontSizeSp = defaultReaderSettings.fontSizeSp,
    lineHeightMultiplier = defaultReaderSettings.lineHeightMultiplier,
    paragraphSpacingEm = defaultReaderSettings.paragraphSpacingEm,
    letterSpacingEm = defaultReaderSettings.letterSpacingEm,
    horizontalMarginDp = defaultReaderSettings.horizontalMarginDp,
    fontWeight = defaultReaderSettings.fontWeight,
    firstLineIndent = defaultReaderSettings.firstLineIndent,
    justify = defaultReaderSettings.justify,
    punctuationCompression = defaultReaderSettings.punctuationCompression,
)

private val defaultReaderSettings = ReaderSettings()

private fun horizontalTapAction(x: Float, left: TapAction, right: TapAction): TapAction = when {
    x < 0.30f -> left
    x > 0.70f -> right
    else -> TapAction.MENU
}
