package com.yuejing.reader.core.database

import com.yuejing.reader.core.model.Book
import com.yuejing.reader.core.model.Bookmark
import com.yuejing.reader.core.model.Chapter
import com.yuejing.reader.core.model.HighlightNote
import com.yuejing.reader.core.model.ReadingProgress
import com.yuejing.reader.core.model.ReadingSession
import com.yuejing.reader.core.model.ShelfGroup

fun BookEntity.asModel(): Book = Book(
    id = id,
    bookKey = bookKey,
    title = title,
    author = author,
    sourceType = sourceType,
    totalChapters = totalChapters,
    tocRegex = tocRegex,
    readStatus = readStatus,
    groupId = groupId,
    isPinned = isPinned,
    pinnedAt = pinnedAt,
    lastReadAt = lastReadAt,
    addedAt = addedAt,
    updatedAt = updatedAt,
    isDeleted = isDeleted,
)

fun Book.asEntity(): BookEntity = BookEntity(
    id = id,
    bookKey = bookKey,
    title = title,
    author = author,
    sourceType = sourceType,
    totalChapters = totalChapters,
    tocRegex = tocRegex,
    readStatus = readStatus,
    groupId = groupId,
    isPinned = isPinned,
    pinnedAt = pinnedAt,
    lastReadAt = lastReadAt,
    addedAt = addedAt,
    updatedAt = updatedAt,
    isDeleted = isDeleted,
)

fun ChapterEntity.asModel(): Chapter = Chapter(
    index = chapterIndex,
    title = title,
    volumeTitle = volumeTitle,
    isCached = isCached,
)

fun ShelfGroupEntity.asModel(): ShelfGroup = ShelfGroup(
    id = id,
    name = name,
    sortOrder = sortOrder,
    updatedAt = updatedAt,
    isDeleted = isDeleted,
    isPinned = isPinned,
    pinnedAt = pinnedAt,
)

fun ShelfGroup.asEntity(): ShelfGroupEntity = ShelfGroupEntity(
    id = id,
    name = name,
    sortOrder = sortOrder,
    updatedAt = updatedAt,
    isDeleted = isDeleted,
    isPinned = isPinned,
    pinnedAt = pinnedAt,
)

fun ReadingProgressEntity.asModel(): ReadingProgress = ReadingProgress(
    bookKey = bookKey,
    chapterIndex = chapterIndex,
    charOffset = charOffset,
    globalCharOffset = globalCharOffset,
    chapterTitle = chapterTitle,
    progressPercent = progressPercent,
    deviceId = deviceId,
    updatedAt = updatedAt,
)

fun ReadingProgress.asEntity(): ReadingProgressEntity = ReadingProgressEntity(
    bookKey = bookKey,
    chapterIndex = chapterIndex,
    charOffset = charOffset,
    globalCharOffset = globalCharOffset,
    chapterTitle = chapterTitle,
    progressPercent = progressPercent,
    deviceId = deviceId,
    updatedAt = updatedAt,
)

fun BookmarkEntity.asModel(): Bookmark = Bookmark(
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

fun Bookmark.asEntity(): BookmarkEntity = BookmarkEntity(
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

fun HighlightNoteEntity.asModel(): HighlightNote = HighlightNote(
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

fun HighlightNote.asEntity(): HighlightNoteEntity = HighlightNoteEntity(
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

fun ReadingSessionEntity.asModel(): ReadingSession = ReadingSession(
    id = id,
    bookKey = bookKey,
    dateEpochDay = dateEpochDay,
    durationSeconds = durationSeconds,
    deviceId = deviceId,
    updatedAt = updatedAt,
)

fun ReadingSession.asEntity(): ReadingSessionEntity = ReadingSessionEntity(
    id = id,
    bookKey = bookKey,
    dateEpochDay = dateEpochDay,
    durationSeconds = durationSeconds,
    deviceId = deviceId,
    updatedAt = updatedAt,
)
