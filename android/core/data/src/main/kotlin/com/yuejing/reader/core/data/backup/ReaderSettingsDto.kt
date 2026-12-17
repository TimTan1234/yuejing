package com.yuejing.reader.core.data.backup

import com.yuejing.reader.core.model.ReaderSettings
import com.yuejing.reader.core.model.TapAction
import kotlinx.serialization.Serializable

@Serializable
data class ReaderSettingsDto(
    val fontSizeSp: Float = defaults.fontSizeSp,
    val lineHeightMultiplier: Float = defaults.lineHeightMultiplier,
    val paragraphSpacingEm: Float = defaults.paragraphSpacingEm,
    val letterSpacingEm: Float = defaults.letterSpacingEm,
    val horizontalMarginDp: Float? = defaults.horizontalMarginDp,
    val firstLineIndent: Boolean = defaults.firstLineIndent,
    val justify: Boolean = defaults.justify,
    val punctuationCompression: Boolean = defaults.punctuationCompression,
    val fontWeight: Int = defaults.fontWeight,
    val fontId: String = defaults.fontId,
    val colorPreset: String = defaults.colorPreset.name,
    val pageTurnMode: String = defaults.pageTurnMode.name,
    val localOverride: Boolean = defaults.localOverride,
    val keepScreenOn: Boolean = defaults.keepScreenOn,
    val pullBookmark: Boolean = defaults.pullBookmark,
    val volumeKeyTurn: Boolean = defaults.volumeKeyTurn,
    val volumeKeyReversed: Boolean = defaults.volumeKeyReversed,
    val tapZoneMode: String = defaults.tapZoneMode.name,
    val customTapGrid: List<String> = defaults.customTapGrid.map { it.name },
    val lastLightPreset: String = defaults.lastLightPreset.name,
) {
    fun toModel(): ReaderSettings = ReaderSettings(
        fontSizeSp = fontSizeSp,
        lineHeightMultiplier = lineHeightMultiplier,
        paragraphSpacingEm = paragraphSpacingEm,
        letterSpacingEm = letterSpacingEm,
        horizontalMarginDp = horizontalMarginDp,
        firstLineIndent = firstLineIndent,
        justify = justify,
        punctuationCompression = punctuationCompression,
        fontWeight = fontWeight,
        fontId = fontId,
        colorPreset = enumByName(colorPreset, defaults.colorPreset),
        pageTurnMode = enumByName(pageTurnMode, defaults.pageTurnMode),
        localOverride = localOverride,
        keepScreenOn = keepScreenOn,
        pullBookmark = pullBookmark,
        volumeKeyTurn = volumeKeyTurn,
        volumeKeyReversed = volumeKeyReversed,
        tapZoneMode = enumByName(tapZoneMode, defaults.tapZoneMode),
        customTapGrid = decodeTapGrid(),
        lastLightPreset = enumByName(lastLightPreset, defaults.lastLightPreset),
    )

    private fun decodeTapGrid(): List<TapAction> {
        if (customTapGrid.size != defaults.customTapGrid.size) return defaults.customTapGrid
        val grid = customTapGrid.mapIndexed { index, action -> enumByName(action, defaults.customTapGrid[index]) }
        return if (TapAction.MENU in grid) grid else defaults.customTapGrid
    }
}

fun ReaderSettings.toDto(): ReaderSettingsDto = ReaderSettingsDto(
    fontSizeSp = fontSizeSp,
    lineHeightMultiplier = lineHeightMultiplier,
    paragraphSpacingEm = paragraphSpacingEm,
    letterSpacingEm = letterSpacingEm,
    horizontalMarginDp = horizontalMarginDp,
    firstLineIndent = firstLineIndent,
    justify = justify,
    punctuationCompression = punctuationCompression,
    fontWeight = fontWeight,
    fontId = fontId,
    colorPreset = colorPreset.name,
    pageTurnMode = pageTurnMode.name,
    localOverride = localOverride,
    keepScreenOn = keepScreenOn,
    pullBookmark = pullBookmark,
    volumeKeyTurn = volumeKeyTurn,
    volumeKeyReversed = volumeKeyReversed,
    tapZoneMode = tapZoneMode.name,
    customTapGrid = customTapGrid.map { it.name },
    lastLightPreset = lastLightPreset.name,
)

internal inline fun <reified T : Enum<T>> enumByName(value: String, default: T): T =
    enumValues<T>().firstOrNull { it.name == value } ?: default

private val defaults = ReaderSettings()
