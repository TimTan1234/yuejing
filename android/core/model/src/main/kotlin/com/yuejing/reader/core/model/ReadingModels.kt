package com.yuejing.reader.core.model

enum class SourceType { LOCAL_TXT, LOCAL_EPUB, WEBDAV, OPDS, BOOK_SOURCE }

enum class ReadStatus { UNREAD, READING, FINISHED }

data class Book(
    val id: String,
    val bookKey: String,
    val title: String,
    val author: String,
    val sourceType: SourceType,
    val totalChapters: Int,
    val tocRegex: String?,
    val readStatus: ReadStatus,
    val groupId: String?,
    val isPinned: Boolean,
    val pinnedAt: Long?,
    val lastReadAt: Long?,
    val addedAt: Long,
    val updatedAt: Long,
    val isDeleted: Boolean,
)

data class ShelfGroup(
    val id: String,
    val name: String,
    val sortOrder: Int,
    val updatedAt: Long,
    val isDeleted: Boolean,
    val isPinned: Boolean,
    val pinnedAt: Long?,
)

data class ReadingProgress(
    val bookKey: String,
    val chapterIndex: Int,
    val charOffset: Int,
    val globalCharOffset: Long?,
    val chapterTitle: String,
    val progressPercent: Float,
    val deviceId: String,
    val updatedAt: Long,
)

data class Bookmark(
    val id: String,
    val bookKey: String,
    val chapterIndex: Int,
    val charOffset: Int,
    val globalCharOffset: Long?,
    val chapterTitle: String,
    val excerpt: String,
    val createdAt: Long,
    val updatedAt: Long,
    val isDeleted: Boolean,
)

data class HighlightNote(
    val id: String,
    val bookKey: String,
    val chapterIndex: Int,
    val startOffset: Int,
    val endOffset: Int,
    val globalStartOffset: Long?,
    val globalEndOffset: Long?,
    val chapterTitle: String,
    val selectedText: String,
    val noteContent: String?,
    val colorHex: String,
    val createdAt: Long,
    val updatedAt: Long,
    val isDeleted: Boolean,
)

data class ReadingSession(
    val id: String,
    val bookKey: String,
    val dateEpochDay: Long,
    val durationSeconds: Long,
    val deviceId: String,
    val updatedAt: Long,
)
