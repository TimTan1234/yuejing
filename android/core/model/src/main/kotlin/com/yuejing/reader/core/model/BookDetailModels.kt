package com.yuejing.reader.core.model

/**
 * Explicit reading progress state derived from true ReadingProgress + Book.readStatus/lastReadAt.
 * Distinguishes unread, opened without saved progress, real 0%, in-progress, and finished.
 */
enum class BookReadingProgressState {
    UNREAD,
    OPENED_NO_PROGRESS,
    ZERO_PERCENT,
    IN_PROGRESS,
    FINISHED,
}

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
    /** True only when a persisted ReadingProgress row exists for this book. */
    val hasReadingProgress: Boolean,
    /** Persisted reading progress percentage in 0..100, or null when no ReadingProgress exists. */
    val progressPercent: Float?,
    val progressChapterTitle: String?,
    /** Persisted chapter index clamped to available chapters, or null when no ReadingProgress exists. */
    val progressChapterIndex: Int?,
    val newChapterCount: Int,
) {
    fun readingProgressState(): BookReadingProgressState {
        if (book.readStatus == ReadStatus.FINISHED) {
            return BookReadingProgressState.FINISHED
        }
        val pct = if (hasReadingProgress) progressPercent?.coerceIn(0f, 100f) else null
        return when {
            pct != null && pct >= 100f -> BookReadingProgressState.FINISHED
            pct != null && pct <= 0f -> BookReadingProgressState.ZERO_PERCENT
            pct != null -> BookReadingProgressState.IN_PROGRESS
            book.lastReadAt != null -> BookReadingProgressState.OPENED_NO_PROGRESS
            else -> BookReadingProgressState.UNREAD
        }
    }
}
