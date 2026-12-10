package com.yuejing.reader.core.model

enum class PageTurnMode { COVER, SCROLL, CURL }

enum class ReaderColorPreset(
    val backgroundArgb: Int,
    val bodyArgb: Int,
    val headerArgb: Int,
    val footerArgb: Int,
) {
    CHARCOAL_DARK(0xFF181818.toInt(), 0xFFBFBFBF.toInt(), 0xFF8F8F8F.toInt(), 0xFF666666.toInt()),
    MINIMAL_WHITE(0xFFF9F9F9.toInt(), 0xFF222222.toInt(), 0xFF757575.toInt(), 0xFF999999.toInt()),
    PARCHMENT(0xFFF4ECD8.toInt(), 0xFF332B21.toInt(), 0xFF7D7160.toInt(), 0xFF998D7B.toInt()),
    EYE_CARE_GREEN(0xFFCCE8CF.toInt(), 0xFF233326.toInt(), 0xFF5F7563.toInt(), 0xFF7A917E.toInt()),
    AMOLED_BLACK(0xFF000000.toInt(), 0xFFA8A8A8.toInt(), 0xFF707070.toInt(), 0xFF555555.toInt()),
}

data class ReaderSettings(
    val fontSizeSp: Float = 21f,
    val lineHeightMultiplier: Float = 1.40f,
    val paragraphSpacingEm: Float = 0.70f,
    val letterSpacingEm: Float = 0f,
    val horizontalMarginDp: Float? = null,
    val firstLineIndent: Boolean = true,
    val justify: Boolean = true,
    val punctuationCompression: Boolean = false,
    val fontWeight: Int = 400,
    val fontId: String = "source_han_sans_sc_vf",
    val colorPreset: ReaderColorPreset = ReaderColorPreset.CHARCOAL_DARK,
    val pageTurnMode: PageTurnMode = PageTurnMode.COVER,
    val localOverride: Boolean = false,
)
