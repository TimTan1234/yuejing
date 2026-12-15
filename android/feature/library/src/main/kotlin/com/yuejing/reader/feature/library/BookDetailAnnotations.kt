package com.yuejing.reader.feature.library

import com.yuejing.reader.core.model.Bookmark
import com.yuejing.reader.core.model.HighlightNote

internal data class RecentAnnotation(
    val chapterIndex: Int,
    val charOffset: Int,
    val chapterTitle: String,
    val preview: String,
    val createdAt: Long,
    val isBookmark: Boolean,
)

internal fun recentDetailAnnotations(bookmarks: List<Bookmark>, notes: List<HighlightNote>): List<RecentAnnotation> =
    (bookmarks.filterNot { it.isDeleted }.map {
        RecentAnnotation(it.chapterIndex, it.charOffset, it.chapterTitle, it.excerpt, it.createdAt, true)
    } + notes.filterNot { it.isDeleted }.map {
        RecentAnnotation(it.chapterIndex, it.startOffset, it.chapterTitle,
            it.noteContent?.takeIf(String::isNotBlank) ?: it.selectedText, it.createdAt, false)
    }).sortedByDescending { it.createdAt }.take(2)
