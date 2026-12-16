package com.yuejing.reader.feature.reader

import com.yuejing.reader.core.model.PageTurnMode
import com.yuejing.reader.core.model.ReaderSettings

/** Paint and interaction preferences must not invalidate typesetting or change the anchor. */
internal fun ReaderSettings.forTypesetting(): ReaderSettings = ReaderSettings(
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
    pageTurnMode = if (pageTurnMode == PageTurnMode.SCROLL) PageTurnMode.SCROLL else PageTurnMode.COVER,
)

internal data class ReaderAnchor(val chapterIndex: Int, val rawOffset: Int)

internal fun settledReaderAnchor(
    previous: ReaderAnchor?, chapterIndex: Int, rawOffset: Int, restoredProgrammatically: Boolean,
): ReaderAnchor = if (restoredProgrammatically && previous?.chapterIndex == chapterIndex) previous
    else ReaderAnchor(chapterIndex, rawOffset.coerceAtLeast(0))

/** Only user motion changes the character anchor. Geometry compensation is not motion. */
internal class ReaderScrollMotion {
    private var moved = false

    fun record(previous: Float, current: Float) {
        if (previous != current) moved = true
    }

    fun shouldReport(restoredProgrammatically: Boolean): Boolean {
        val report = restoredProgrammatically || moved
        moved = false
        return report
    }
}
