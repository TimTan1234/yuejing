package com.yuejing.reader.feature.library

import com.yuejing.reader.core.model.OnlineSearchGroup
import com.yuejing.reader.core.model.OnlineSearchHit
import com.yuejing.reader.core.model.OnlineSearchState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OnlineSearchUiStateTest {

    @Test
    fun ordinarySearchDistinguishesIdleNoSourcesFailureAndNoMatch() {
        val idle = OnlineSearchUiState().withNewSession(1, " ")
        assertEquals(R.string.online_search_prompt, idle.emptyResultTitle)
        val submitted = idle.withNewSession(2, "渡口")
        val finished = submitted.searchState.copy(finished = true)
        assertEquals(R.string.book_detail_enable_sources_first, submitted.withSearchUpdate(finished).emptyResultTitle)
        val failed = finished.copy(totalSources = 2, doneSources = 2, failedSources = 2)
        assertEquals(R.string.book_detail_all_sources_failed, submitted.withSearchUpdate(failed).emptyResultTitle)
        assertEquals(R.string.online_search_empty,
            submitted.withSearchUpdate(failed.copy(failedSources = 1)).emptyResultTitle)
    }

    private fun hit(sourceId: String, url: String) = OnlineSearchHit(
        sourceId = sourceId,
        sourceName = "源-$sourceId",
        bookUrl = url,
        name = "诡秘之主",
        author = "爱潜水的乌贼",
        coverUrl = null,
        intro = null,
        kind = null,
        lastChapter = "第一章",
    )

    @Test
    fun selectedSourceStaysStableAfterAsyncReorder() {
        val h1 = hit("s1", "https://a/1")
        val h2 = hit("s2", "https://b/1")
        val groupInitial = OnlineSearchGroup(
            bookKey = "k1",
            name = "诡秘之主",
            author = "爱潜水的乌贼",
            coverUrl = null,
            intro = null,
            hits = listOf(h1, h2),
            shelfBookId = null,
        )
        val selected = OnlineSearchUiState(
            selectedGroup = groupInitial,
            sourceSelection = SourceSelectionState().onUserSelect(h2),
        )
        assertEquals(h2, selected.activeHit)
        assertFalse(selected.selectedHitMissing)

        // New source arrives and reorders hits
        val h3 = hit("s3", "https://c/1")
        val reordered = OnlineSearchState(
            keyword = "诡秘",
            groups = listOf(groupInitial.copy(hits = listOf(h3, h1, h2))),
            doneSources = 3,
            totalSources = 3,
            failedSources = 0,
            finished = true,
        )
        val afterUpdate = selected.withSearchUpdate(reordered)
        assertEquals(h2, afterUpdate.activeHit)
        assertFalse(afterUpdate.selectedHitMissing)

        // Selected source disappears -> marks invalid instead of silently switching
        val removed = reordered.copy(groups = listOf(groupInitial.copy(hits = listOf(h3, h1))))
        val afterRemoval = afterUpdate.withSearchUpdate(removed)
        assertNull(afterRemoval.activeHit)
        assertTrue(afterRemoval.selectedHitMissing)
    }

    @Test
    fun newSessionFromDiscoveryClearsOldResultsSelectionAndErrors() {
        val h1 = hit("s1", "https://a/1")
        val oldGroup = OnlineSearchGroup(
            bookKey = "k-old",
            name = "书A",
            author = "作者A",
            coverUrl = null,
            intro = null,
            hits = listOf(h1),
            shelfBookId = null,
        )
        val sessionA = OnlineSearchUiState(
            activeSessionId = 1L,
            inputQuery = "书A",
            submittedQuery = "书A",
            searchState = OnlineSearchState("书A", listOf(oldGroup), 1, 1, 0, true),
            selectedGroup = oldGroup,
            sourceSelection = SourceSelectionState().onUserSelect(h1),
            addError = "上次失败",
            pendingAddedToastEventId = 9L,
        )

        // User returns to Discovery and searches B -> new sessionId = 2L
        val sessionB = sessionA.withNewSession(sessionId = 2L, initialKeyword = " 书B ")
        assertEquals(2L, sessionB.activeSessionId)
        assertEquals(" 书B ", sessionB.inputQuery)
        assertEquals("书B", sessionB.submittedQuery)
        assertTrue(sessionB.searchState.groups.isEmpty())
        assertFalse(sessionB.searchState.finished)
        assertNull(sessionB.selectedGroup)
        assertNull(sessionB.addError)
        assertNull(sessionB.pendingAddedToastEventId)

        // User edits input to C without submitting -> submittedQuery and results stay B
        val edited = sessionB.copy(inputQuery = "书C")
        assertEquals("书C", edited.inputQuery)
        assertEquals("书B", edited.submittedQuery)
    }
}
