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
    val status: String? = null,
    val metadataPlatform: String? = null,
    val metadataName: String? = null,
    val metadataUrl: String? = null,
    val platformKey: String? = null,
) {
    fun readingProgressState(): BookReadingProgressState {
        return readingProgressDisplay(
            if (hasReadingProgress) progressPercent else null,
            book.readStatus,
            book.lastReadAt != null,
        ).state
    }
}

private val kindSeparator = Regex("""[,，、/|·\s]+""")

/** Book sources pack categories, status, word counts and update times into one field. Keep only the words. */
fun sourceKindLabels(kind: String?): List<String> = kind.orEmpty().split(kindSeparator)
    .filter { label -> label.any(Char::isLetter) && label.none(Char::isDigit) }
    .distinct()

fun sourceStatus(label: String): Boolean = label in setOf(
    "连载", "连载中", "完结", "已完结", "完本", "已完本", "已完成", "暂停", "暂停更新", "断更",
)
