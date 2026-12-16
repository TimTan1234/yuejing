package com.yuejing.reader.feature.reader

import com.yuejing.reader.core.model.ReaderSettings
import kotlin.math.abs

/** Apply both values together so one tap requests only one repagination. */
internal enum class ReadingSpacing(val line: Float, val paragraph: Float) {
    COMPACT(1.25f, 0.40f),
    STANDARD(1.40f, 0.70f),
    RELAXED(1.60f, 0.90f);

    fun applyTo(settings: ReaderSettings) =
        settings.copy(lineHeightMultiplier = line, paragraphSpacingEm = paragraph)

    fun matches(settings: ReaderSettings) =
        abs(settings.lineHeightMultiplier - line) < 0.001f &&
            abs(settings.paragraphSpacingEm - paragraph) < 0.001f
}
