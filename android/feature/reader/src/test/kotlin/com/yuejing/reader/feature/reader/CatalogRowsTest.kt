package com.yuejing.reader.feature.reader

import com.yuejing.reader.core.model.Chapter
import org.junit.Assert.assertEquals
import org.junit.Test

class CatalogRowsTest {
    @Test fun reversePreservesSourceIndicesAndKeepsVolumeHeadersFirst() {
        val books = listOf(Chapter(2, "甲", "上"), Chapter(4, "乙", "上"), Chapter(9, "丙", "下"))
        assertEquals(
            listOf(
                CatalogTocRow.VolumeHeader("下"),
                CatalogTocRow.ChapterRow(books[2]),
                CatalogTocRow.VolumeHeader("上"),
                CatalogTocRow.ChapterRow(books[1]),
                CatalogTocRow.ChapterRow(books[0]),
            ),
            catalogRows(books, true),
        )
    }

    @Test fun chaptersWithoutVolumesNeedNoHeaders() {
        val chapters = listOf(Chapter(0, "序", null), Chapter(1, "正文", " "))
        assertEquals(chapters.map { CatalogTocRow.ChapterRow(it) }, catalogRows(chapters, false))
        assertEquals(emptyList<CatalogTocRow>(), catalogRows(emptyList(), true))
    }
}
