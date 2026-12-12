package com.yuejing.reader.core.model

/** Everything the book detail page shows for a book that is on the shelf. */
data class ShelfBookDetail(
    val book: Book,
    val coverPath: String?,
    val coverUrl: String?,
    val intro: String?,
    val kind: String?,
    /** Book source name for online books; null for local books. */
    val sourceName: String?,
    val chapterCount: Int,
    val lastChapterTitle: String?,
    /** Local file size in bytes; null for online books. */
    val fileSize: Long?,
    val progressPercent: Float,
    val progressChapterTitle: String?,
    val progressChapterIndex: Int,
    val newChapterCount: Int,
)
