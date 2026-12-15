package com.yuejing.reader.feature.reader

import androidx.lifecycle.SavedStateHandle

/**
 * Persists uncommitted highlight note drafts per (bookId, highlightId) in SavedStateHandle
 * so rotation and Activity recreation never lose user input, while deleted highlights never
 * get resurrected by dismiss auto-save.
 */
internal class HighlightNoteDraftStore(
    private val savedStateHandle: SavedStateHandle,
) {
    private val deletedIds = mutableSetOf<String>()

    private fun draftKey(bookId: String, highlightId: String): String =
        "highlight_note_draft::$bookId::$highlightId"

    fun resolveDraft(bookId: String, highlightId: String, savedContent: String?): String {
        val persisted = savedStateHandle.get<String>(draftKey(bookId, highlightId))
        return persisted ?: savedContent.orEmpty()
    }

    fun hasDraft(bookId: String, highlightId: String): Boolean =
        savedStateHandle.contains(draftKey(bookId, highlightId))

    fun saveDraft(bookId: String, highlightId: String, text: String) {
        deletedIds.remove(highlightId)
        savedStateHandle[draftKey(bookId, highlightId)] = text
    }

    fun clearDraft(bookId: String, highlightId: String) {
        savedStateHandle.remove<String>(draftKey(bookId, highlightId))
    }

    fun markDeleted(bookId: String, highlightId: String) {
        deletedIds.add(highlightId)
        clearDraft(bookId, highlightId)
    }

    fun isDeleted(highlightId: String): Boolean = highlightId in deletedIds

    fun shouldAutoSaveOnDismiss(
        bookId: String,
        highlightId: String,
        currentDraft: String,
        savedContent: String?,
    ): Boolean {
        if (isDeleted(highlightId)) return false
        return currentDraft != savedContent.orEmpty()
    }
}
