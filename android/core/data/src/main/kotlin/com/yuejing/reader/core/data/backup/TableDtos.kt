package com.yuejing.reader.core.data.backup

import com.yuejing.reader.core.database.BookEntity
import com.yuejing.reader.core.database.BookmarkEntity
import com.yuejing.reader.core.database.HighlightNoteEntity
import com.yuejing.reader.core.database.ReadingProgressEntity
import com.yuejing.reader.core.database.ReadingSessionEntity
import com.yuejing.reader.core.database.ShelfGroupEntity
import com.yuejing.reader.core.model.ReadStatus
import com.yuejing.reader.core.model.SourceType
import kotlinx.serialization.Serializable

@Serializable
data class BookDto(
    val id: String,
    val bookKey: String,
    val title: String,
    val author: String,
    val sourceType: String,
    val totalChapters: Int,
    val tocRegex: String?,
    val readStatus: String,
    val groupId: String?,
    val isPinned: Boolean,
    val pinnedAt: Long?,
    val lastReadAt: Long?,
    val addedAt: Long,
    val updatedAt: Long,
    val isDeleted: Boolean,
)

fun BookEntity.toDto(): BookDto = BookDto(
    id = id,
    bookKey = bookKey,
    title = title,
    author = author,
    sourceType = sourceType.name,
    totalChapters = totalChapters,
    tocRegex = tocRegex,
    readStatus = readStatus.name,
    groupId = groupId,
    isPinned = isPinned,
    pinnedAt = pinnedAt,
    lastReadAt = lastReadAt,
    addedAt = addedAt,
    updatedAt = updatedAt,
    isDeleted = isDeleted,
)

fun BookDto.toEntity(): BookEntity = BookEntity(
    id = id,
    bookKey = bookKey,
    title = title,
    author = author,
    sourceType = enumByName(sourceType, SourceType.LOCAL_TXT),
    totalChapters = totalChapters,
    tocRegex = tocRegex,
    readStatus = enumByName(readStatus, ReadStatus.UNREAD),
    groupId = groupId,
    isPinned = isPinned,
    pinnedAt = pinnedAt,
    lastReadAt = lastReadAt,
    addedAt = addedAt,
    updatedAt = updatedAt,
    isDeleted = isDeleted,
)

@Serializable
data class ShelfGroupDto(
    val id: String,
    val name: String,
    val sortOrder: Int,
    val updatedAt: Long,
    val isDeleted: Boolean,
    val isPinned: Boolean,
    val pinnedAt: Long?,
)

fun ShelfGroupEntity.toDto(): ShelfGroupDto = ShelfGroupDto(
    id = id,
    name = name,
    sortOrder = sortOrder,
    updatedAt = updatedAt,
    isDeleted = isDeleted,
    isPinned = isPinned,
    pinnedAt = pinnedAt,
)

fun ShelfGroupDto.toEntity(): ShelfGroupEntity = ShelfGroupEntity(
    id = id,
    name = name,
    sortOrder = sortOrder,
    updatedAt = updatedAt,
    isDeleted = isDeleted,
    isPinned = isPinned,
    pinnedAt = pinnedAt,
)

@Serializable
data class ReadingProgressDto(
    val bookKey: String,
    val chapterIndex: Int,
    val charOffset: Int,
    val globalCharOffset: Long?,
    val chapterTitle: String,
    val progressPercent: Float,
    val deviceId: String,
    val updatedAt: Long,
)

fun ReadingProgressEntity.toDto(): ReadingProgressDto = ReadingProgressDto(
    bookKey = bookKey,
    chapterIndex = chapterIndex,
    charOffset = charOffset,
    globalCharOffset = globalCharOffset,
    chapterTitle = chapterTitle,
    progressPercent = progressPercent,
    deviceId = deviceId,
    updatedAt = updatedAt,
)

fun ReadingProgressDto.toEntity(): ReadingProgressEntity = ReadingProgressEntity(
    bookKey = bookKey,
    chapterIndex = chapterIndex,
    charOffset = charOffset,
    globalCharOffset = globalCharOffset,
    chapterTitle = chapterTitle,
    progressPercent = progressPercent,
    deviceId = deviceId,
    updatedAt = updatedAt,
)

@Serializable
data class BookmarkDto(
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

fun BookmarkEntity.toDto(): BookmarkDto = BookmarkDto(
    id = id,
    bookKey = bookKey,
    chapterIndex = chapterIndex,
    charOffset = charOffset,
    globalCharOffset = globalCharOffset,
    chapterTitle = chapterTitle,
    excerpt = excerpt,
    createdAt = createdAt,
    updatedAt = updatedAt,
    isDeleted = isDeleted,
)

fun BookmarkDto.toEntity(): BookmarkEntity = BookmarkEntity(
    id = id,
    bookKey = bookKey,
    chapterIndex = chapterIndex,
    charOffset = charOffset,
    globalCharOffset = globalCharOffset,
    chapterTitle = chapterTitle,
    excerpt = excerpt,
    createdAt = createdAt,
    updatedAt = updatedAt,
    isDeleted = isDeleted,
)

@Serializable
data class HighlightNoteDto(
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

fun HighlightNoteEntity.toDto(): HighlightNoteDto = HighlightNoteDto(
    id = id,
    bookKey = bookKey,
    chapterIndex = chapterIndex,
    startOffset = startOffset,
    endOffset = endOffset,
    globalStartOffset = globalStartOffset,
    globalEndOffset = globalEndOffset,
    chapterTitle = chapterTitle,
    selectedText = selectedText,
    noteContent = noteContent,
    colorHex = colorHex,
    createdAt = createdAt,
    updatedAt = updatedAt,
    isDeleted = isDeleted,
)

fun HighlightNoteDto.toEntity(): HighlightNoteEntity = HighlightNoteEntity(
    id = id,
    bookKey = bookKey,
    chapterIndex = chapterIndex,
    startOffset = startOffset,
    endOffset = endOffset,
    globalStartOffset = globalStartOffset,
    globalEndOffset = globalEndOffset,
    chapterTitle = chapterTitle,
    selectedText = selectedText,
    noteContent = noteContent,
    colorHex = colorHex,
    createdAt = createdAt,
    updatedAt = updatedAt,
    isDeleted = isDeleted,
)

@Serializable
data class ReadingSessionDto(
    val id: String,
    val bookKey: String,
    val dateEpochDay: Long,
    val durationSeconds: Long,
    val deviceId: String,
    val updatedAt: Long,
)

fun ReadingSessionEntity.toDto(): ReadingSessionDto = ReadingSessionDto(
    id = id,
    bookKey = bookKey,
    dateEpochDay = dateEpochDay,
    durationSeconds = durationSeconds,
    deviceId = deviceId,
    updatedAt = updatedAt,
)

fun ReadingSessionDto.toEntity(): ReadingSessionEntity = ReadingSessionEntity(
    id = id,
    bookKey = bookKey,
    dateEpochDay = dateEpochDay,
    durationSeconds = durationSeconds,
    deviceId = deviceId,
    updatedAt = updatedAt,
)
