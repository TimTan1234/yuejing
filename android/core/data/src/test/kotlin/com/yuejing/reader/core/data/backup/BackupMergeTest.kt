package com.yuejing.reader.core.data.backup

import kotlin.test.Test
import kotlin.test.assertEquals

class BackupMergeTest {
    @Test
    fun mergeByIdWritesOnlyNewOrStrictlyNewerRows() {
        val localOnly = highlightFixture.copy(id = "local", updatedAt = 1)
        val equal = highlightFixture.copy(id = "equal", updatedAt = 2, isDeleted = true)
        val replace = highlightFixture.copy(id = "replace", updatedAt = 1)
        val newerLocal = highlightFixture.copy(id = "newer-local", updatedAt = 5, isDeleted = true)
        val new = highlightFixture.copy(id = "new", updatedAt = 1)
        val replacement = replace.copy(updatedAt = 3, isDeleted = true)
        assertEquals(
            MergePlan(listOf(new, replacement)),
            BackupMerge.mergeById(
                listOf(localOnly, equal, replace, newerLocal),
                listOf(new, equal.copy(isDeleted = false), replacement, newerLocal.copy(updatedAt = 4, isDeleted = false)),
                HighlightNoteDto::id, HighlightNoteDto::updatedAt,
            ),
        )
    }

    @Test
    fun readingSessionsTakeMaxDurationEvenFromAnOlderRecordAndStayIdempotent() {
        val local = ReadingSessionDto("session", bookFixture.bookKey, 20800, 30, "device", 200)
        val incoming = local.copy(durationSeconds = 70, updatedAt = 100)
        val merged = local.copy(durationSeconds = 70)
        assertEquals(MergePlan(listOf(merged)), BackupMerge.mergeSessions(listOf(local), listOf(incoming)))
        assertEquals(MergePlan(emptyList()), BackupMerge.mergeSessions(listOf(merged), listOf(incoming)))
        assertEquals(
            MergePlan(listOf(merged.copy(updatedAt = 300))),
            BackupMerge.mergeSessions(listOf(merged), listOf(local.copy(updatedAt = 300))),
        )
    }

    @Test
    fun booksMatchByBookKeyKeepLocalIdAndRequireFilesOnlyForNewBooks() {
        val existing = bookFixture.copy(updatedAt = 10)
        val incoming = existing.copy(id = "backup-id", updatedAt = 20, title = "新书名")
        val tiedLocal = existing.copy(id = "tied-local-id", bookKey = "tied")
        val available = bookFixture.copy(id = "available-id", bookKey = "available")
        val missing = bookFixture.copy(id = "missing-id", bookKey = "missing")
        val fileLookups = mutableListOf<String>()
        val plan = BackupMerge.mergeBooks(
            listOf(existing, tiedLocal),
            listOf(incoming, tiedLocal.copy(id = "tied-backup-id", title = "不覆盖"), available, missing),
        ) { key ->
            fileLookups.add(key)
            key == "available"
        }
        assertEquals(BookMergePlan(listOf(incoming.copy(id = existing.id), available), setOf("available"), setOf("missing")), plan)
        assertEquals(listOf("available", "missing"), fileLookups)
    }
}
