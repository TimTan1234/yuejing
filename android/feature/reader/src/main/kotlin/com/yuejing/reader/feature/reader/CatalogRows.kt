package com.yuejing.reader.feature.reader

import com.yuejing.reader.core.model.Chapter

internal sealed interface CatalogTocRow {
    data class VolumeHeader(val title: String) : CatalogTocRow
    data class ChapterRow(val chapter: Chapter) : CatalogTocRow
}

// Reverse chapters before inserting volume headers. Chapter indices stay in reading order.
internal fun catalogRows(chapters: List<Chapter>, reversed: Boolean): List<CatalogTocRow> = buildList {
    var previousVolume: String? = null
    for (chapter in if (reversed) chapters.asReversed() else chapters) {
        val volume = chapter.volumeTitle?.takeIf { it.isNotBlank() }
        if (volume != null && volume != previousVolume) add(CatalogTocRow.VolumeHeader(volume))
        add(CatalogTocRow.ChapterRow(chapter))
        previousVolume = volume
    }
}
