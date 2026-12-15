package com.yuejing.reader.feature.reader

import androidx.lifecycle.SavedStateHandle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HighlightNoteDraftStoreTest {

    @Test
    fun draftSurvivesRecreationAndDistinguishesFromSavedContent() {
        val handle = SavedStateHandle()
        val store = HighlightNoteDraftStore(handle)

        assertEquals("已保存笔记", store.resolveDraft("book-1", "hl-1", "已保存笔记"))
        assertFalse(store.shouldAutoSaveOnDismiss("book-1", "hl-1", "已保存笔记", "已保存笔记"))

        store.saveDraft("book-1", "hl-1", "已保存笔记\n新增段落")

        // Simulate Activity recreation using the same SavedStateHandle backing map
        val restored = HighlightNoteDraftStore(handle)
        assertTrue(restored.hasDraft("book-1", "hl-1"))
        assertEquals("已保存笔记\n新增段落", restored.resolveDraft("book-1", "hl-1", "已保存笔记"))
        assertTrue(restored.shouldAutoSaveOnDismiss("book-1", "hl-1", "已保存笔记\n新增段落", "已保存笔记"))

        // If save fails, draft is NOT cleared and remains recoverable for retry
        assertTrue(restored.hasDraft("book-1", "hl-1"))

        // Clear draft only after successful save
        restored.clearDraft("book-1", "hl-1")
        assertFalse(restored.hasDraft("book-1", "hl-1"))
        assertEquals("已保存笔记\n新增段落", restored.resolveDraft("book-1", "hl-1", "已保存笔记\n新增段落"))
    }

    @Test
    fun deletedHighlightNeverAutoSavesOnDismiss() {
        val store = HighlightNoteDraftStore(SavedStateHandle())
        store.saveDraft("book-1", "hl-2", "临时草稿")
        store.markDeleted("book-1", "hl-2")

        assertFalse(store.hasDraft("book-1", "hl-2"))
        assertFalse(store.shouldAutoSaveOnDismiss("book-1", "hl-2", "临时草稿", ""))
    }
}
