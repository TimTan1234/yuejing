package com.yuejing.reader.core.model

import kotlin.math.floor

/** Display only. Never persist rounded values as reading anchors. */
data class ReadingProgressDisplay(
    val state: BookReadingProgressState,
    val percent: Int,
    val belowOnePercent: Boolean,
    val readerPercent: Float,
    val fraction: Float,
)

fun readingProgressDisplay(
    progressPercent: Float?,
    readStatus: ReadStatus = ReadStatus.UNREAD,
    hasOpened: Boolean = false,
): ReadingProgressDisplay {
    val raw = progressPercent?.takeIf { it.isFinite() }?.coerceIn(0f, 100f)
    val value = raw ?: 0f
    return ReadingProgressDisplay(
        state = when {
            readStatus == ReadStatus.FINISHED -> BookReadingProgressState.FINISHED
            raw != null && value >= 100f -> BookReadingProgressState.FINISHED
            raw != null && value > 0f -> BookReadingProgressState.IN_PROGRESS
            raw != null -> BookReadingProgressState.ZERO_PERCENT
            hasOpened -> BookReadingProgressState.OPENED_NO_PROGRESS
            else -> BookReadingProgressState.UNREAD
        },
        percent = if (raw == null && readStatus == ReadStatus.FINISHED) 100 else floor(value.toDouble()).toInt(),
        belowOnePercent = value > 0f && value < 1f,
        // Normal one-decimal rounding, capped below 100 until the raw position reaches the end.
        readerPercent = if (value >= 100f) 100f else
            (kotlin.math.round(value * 10f) / 10f).coerceAtMost(99.9f),
        fraction = if (raw == null && readStatus == ReadStatus.FINISHED) 1f else value / 100f,
    )
}

/** Shared, deterministic placeholder for shelf, detail and discovery. */
fun bookCoverPlaceholderArgb(title: String): Int {
    val palette = intArrayOf(0xFF3A4F63.toInt(), 0xFF4A5D4E.toInt(), 0xFF6B4741.toInt(),
        0xFF4F4A61.toInt(), 0xFF5C5346.toInt(), 0xFF3E5659.toInt())
    return palette[Math.floorMod(title.trim().hashCode(), palette.size)]
}
