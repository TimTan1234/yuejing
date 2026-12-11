package com.yuejing.reader.feature.reader

import android.graphics.Color
import com.yuejing.reader.core.model.HighlightNote

internal object HighlightColors {
    const val YELLOW = "#F2C14E"
    const val RED = "#E5534B"
    const val GREEN = "#57B47E"
    const val BLUE = "#4A90E2"

    val ALL: List<String> = listOf(YELLOW, RED, GREEN, BLUE)

    fun parseArgb(hex: String): Int = runCatching {
        Color.parseColor(hex)
    }.getOrElse { Color.parseColor(YELLOW) }

    fun withAlpha(argb: Int, alphaFraction: Float): Int {
        val alpha = (alphaFraction.coerceIn(0f, 1f) * 255f).toInt()
        return Color.argb(alpha, Color.red(argb), Color.green(argb), Color.blue(argb))
    }
}

internal data class ActiveSelection(
    val chapterIndex: Int,
    val startOffset: Int,
    val endOffset: Int,
    val selectedText: String,
)

internal data class SelectionAnchorBounds(
    val leftPx: Float,
    val topPx: Float,
    val rightPx: Float,
    val bottomPx: Float,
)

internal data class TempSearchHighlight(
    val chapterIndex: Int,
    val startOffset: Int,
    val endOffset: Int,
)

internal data class ChapterAnnotationData(
    val highlights: List<HighlightNote> = emptyList(),
    val bookmarkOffsets: List<Int> = emptyList(),
    val tempHighlight: TempSearchHighlight? = null,
)
