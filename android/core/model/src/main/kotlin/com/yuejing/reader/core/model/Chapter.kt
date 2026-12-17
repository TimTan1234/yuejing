package com.yuejing.reader.core.model

data class Chapter(val index: Int, val title: String, val volumeTitle: String?, val isCached: Boolean = false)

// Both renderers give each chapter equal weight in overall progress.
fun chapterPercent(overall: Float?, index: Int?, count: Int): Int? {
    if (overall == null || index == null || index !in 0 until count || !overall.isFinite()) return null
    return kotlin.math.round(overall * count - index * 100f).toInt().coerceIn(0, 100)
}

fun Chapter.catalogInfo(currentPercent: Int?): String = listOfNotNull(
    if (isCached) "已缓存" else null,
    currentPercent?.let { "本章已读 $it%" },
).joinToString(" · ")
