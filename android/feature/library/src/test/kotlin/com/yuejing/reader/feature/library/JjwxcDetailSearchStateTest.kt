package com.yuejing.reader.feature.library

import com.yuejing.reader.core.model.Book
import com.yuejing.reader.core.model.DiscoveryPlatform
import com.yuejing.reader.core.model.OnlineSearchGroup
import com.yuejing.reader.core.model.OnlineSearchHit
import com.yuejing.reader.core.model.OnlineSearchState
import com.yuejing.reader.core.model.RankedBook
import com.yuejing.reader.core.model.ReadStatus
import com.yuejing.reader.core.model.ShelfBookDetail
import com.yuejing.reader.core.model.SourceType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class JjwxcDetailSearchStateTest {
    private fun hit(sourceId: String) = OnlineSearchHit(
        sourceId = sourceId, sourceName = "源$sourceId", bookUrl = "https://$sourceId.example/1",
        name = "小师妹", author = "纪婴", coverUrl = null, intro = null, kind = null, lastChapter = null,
    )

    private fun group(vararg hits: OnlineSearchHit) =
        OnlineSearchGroup("online:k", "小师妹", "纪婴", null, null, hits.toList(), null)

    private fun state(done: Int, total: Int = 3, failed: Int = 0, finished: Boolean = false) =
        OnlineSearchState("小师妹", emptyList(), done, total, failed, finished)

    private fun detail(platform: DiscoveryPlatform) = BookDetailUiState(
        isLoading = false,
        searchFinished = false,
        searchAttempted = true,
        rankedDetail = RankedBookDetail(
            RankedBook("1", "小师妹", "纪婴", "", "", "", "", 1, platform = platform),
            "榜单",
        ),
    )

    private val shelved = ShelfBookDetail(
        book = Book(
            id = "shelf-1", bookKey = "online:k", title = "小师妹", author = "纪婴", sourceType = SourceType.BOOK_SOURCE,
            readStatus = ReadStatus.UNREAD, isPinned = false, pinnedAt = null, groupId = null, addedAt = 1L,
            lastReadAt = null, totalChapters = 10, tocRegex = null, updatedAt = 1L, isDeleted = false,
        ),
        coverPath = null, coverUrl = null, intro = null, kind = null, sourceName = "源a", chapterCount = 10,
        lastChapterTitle = null, fileSize = null, hasReadingProgress = false, progressPercent = null,
        progressChapterTitle = null, progressChapterIndex = null, newChapterCount = 0,
    )

    /** Number of original-site entries the page shows. */
    private fun siteEntries(ui: BookDetailUiState) =
        listOf(ui.originalSiteInSourceRow, ui.originalSiteInBottomBar).count { it }

    @Test
    fun jjwxcRemoteDetailAlwaysHasExactlyOneOriginalSiteEntry() {
        val searching = detail(DiscoveryPlatform.JJWXC)
        val matched = searching.withSearchUpdate(group(hit("a")), state(done = 1))
        val noMatch = searching.withSearchUpdate(null, state(done = 3, finished = true))
        val failed = searching.withSearchFailed()
        // addToShelf finished: shelfDetail loaded and the search stopped.
        val added = matched.copy(shelfDetail = shelved, searchFinished = true)
        // Back from the reader, or shelved via an earlier session: no matchedGroup at all.
        val shelvedNoGroup = noMatch.copy(shelfDetail = shelved)
        for (ui in listOf(searching, matched, noMatch, failed, added, shelvedNoGroup)) {
            assertEquals("$ui", 1, siteEntries(ui))
        }
        assertTrue(added.originalSiteInSourceRow)
        assertTrue(shelvedNoGroup.originalSiteInSourceRow)
        assertTrue(noMatch.originalSiteInBottomBar)
        assertTrue(failed.originalSiteInBottomBar)
    }

    @Test
    fun localShelfDetailGetsNoPlatformEntryAndQidianKeepsOneEntry() {
        val local = BookDetailUiState(isLoading = false, shelfDetail = shelved)
        assertFalse(local.originalSiteInSourceRow)
        assertFalse(local.originalSiteInBottomBar)
        val qidianShelved = detail(DiscoveryPlatform.QIDIAN).copy(shelfDetail = shelved, searchFinished = true)
        assertTrue(qidianShelved.originalSiteInSourceRow)
        assertFalse(qidianShelved.originalSiteInBottomBar)
    }

    @Test
    fun searchStopsWithoutDroppingAnAlreadyFoundCandidate() {
        val candidate = group(hit("a"))
        val found = detail(DiscoveryPlatform.QIDIAN).withSearchUpdate(candidate, state(done = 10))
        val stopped = found.withSearchEnded(stopped = true)
        assertEquals(DetailActionState.READY, found.actionState)
        assertEquals(DetailActionState.READY, stopped.actionState)
        assertEquals(candidate, stopped.matchedGroup)
        assertEquals(SourceSearchOutcome.STOPPED, stopped.copy(matchedGroup = null).sourceSearchOutcome)
    }

    @Test
    fun pausedSearchKeepsManualChoiceUntilExplicitRetry() {
        val chosen = hit("b")
        val found = detail(DiscoveryPlatform.JJWXC)
            .withSearchUpdate(group(hit("a"), chosen), state(2).copy(paused = true))
        val paused = found.copy(sourceSelection = found.sourceSelection.onUserSelect(chosen))
        assertFalse(paused.canStartSourceSearch)
        val stopped = paused.withSearchEnded(stopped = true)
        assertTrue(stopped.canStartSourceSearch)
        assertFalse(stopped.searchPaused)
        assertEquals(chosen, stopped.activeHit)
        val restarted = stopped.withSearchStarted()
        assertFalse(restarted.canStartSourceSearch)
        assertFalse(restarted.searchStopped)
        assertNull(restarted.activeHit)
    }

    @Test
    fun retryIsBlockedWhileAddingOrAlreadyOnShelf() {
        val failed = detail(DiscoveryPlatform.QIDIAN).copy(searchSlow = true).withSearchFailed()
        assertFalse(failed.searchSlow)
        assertTrue(failed.canStartSourceSearch)
        assertFalse(failed.copy(isAdding = true).canStartSourceSearch)
        assertFalse(failed.copy(shelfDetail = shelved).canStartSourceSearch)
        assertFalse(failed.copy(matchedGroup = group(hit("a")).copy(shelfBookId = "existing")).canStartSourceSearch)
    }

    @Test
    fun outcomeSeparatesFailureNoSourcesAllFailedAndNoMatch() {
        val start = detail(DiscoveryPlatform.JJWXC)
        assertEquals(SourceSearchOutcome.SEARCHING, start.sourceSearchOutcome)
        // Thrown before any progress: totals are still 0 but this is not "no sources".
        assertEquals(SourceSearchOutcome.SEARCH_FAILED, start.withSearchFailed().sourceSearchOutcome)
        // Thrown after partial progress without a match: not "no match".
        assertEquals(
            SourceSearchOutcome.SEARCH_FAILED,
            start.withSearchUpdate(null, state(done = 1)).withSearchFailed().sourceSearchOutcome,
        )
        assertEquals(
            SourceSearchOutcome.NO_SOURCES,
            start.withSearchUpdate(null, state(done = 0, total = 0, finished = true)).sourceSearchOutcome,
        )
        assertEquals(
            SourceSearchOutcome.ALL_REQUESTS_FAILED,
            start.withSearchUpdate(null, state(done = 3, failed = 3, finished = true)).sourceSearchOutcome,
        )
        assertEquals(
            SourceSearchOutcome.NO_MATCH,
            start.withSearchUpdate(null, state(done = 3, failed = 2, finished = true)).sourceSearchOutcome,
        )
    }

    @Test
    fun rankedDetailCanWaitForUserToStartSourceSearch() {
        val initial = BookDetailUiState(
            isLoading = false,
            rankedDetail = RankedBookDetail(
                RankedBook("1", "小师妹", "纪婴", "", "", "", "", 1, platform = DiscoveryPlatform.JJWXC),
                "榜单",
            ),
        )
        assertEquals(DetailActionState.TERMINAL, initial.actionState)
        assertEquals(SourceSearchOutcome.NOT_STARTED, initial.sourceSearchOutcome)
        assertEquals(SourceSearchOutcome.SEARCHING, initial.withSearchStarted().sourceSearchOutcome)
    }

    @Test
    fun failureKeepsCandidatesAndRetryClearsTheFailure() {
        val b = hit("b")
        var ui = detail(DiscoveryPlatform.JJWXC).withSearchUpdate(group(hit("a"), b), state(done = 2))
        ui = ui.copy(sourceSelection = ui.sourceSelection.onUserSelect(b))
        ui = ui.withSearchFailed()
        assertEquals(b, ui.activeHit)
        assertEquals(2, ui.matchedGroup!!.hits.size)
        assertTrue(ui.originalSiteInSourceRow)

        val retried = ui.withSearchStarted()
        assertFalse(retried.searchFailed)
        assertFalse(retried.searchFinished)
        assertNull(retried.matchedGroup)
        assertEquals(0, retried.totalSources)
        assertEquals(SourceSearchOutcome.SEARCHING, retried.sourceSearchOutcome)
        val success = retried.withSearchUpdate(group(b), state(done = 3, finished = true))
        assertEquals(b, success.activeHit)
        assertFalse(success.searchFailed)
    }

    @Test
    fun manualChoiceSurvivesLaterSourcesAndOriginalSiteStaysInSourceRow() {
        val a = hit("a")
        val b = hit("b")
        val c = hit("c")
        var ui = detail(DiscoveryPlatform.JJWXC)
        assertFalse(ui.originalSiteInSourceRow) // one platform exit lives in the fixed bottom bar while searching
        assertTrue(ui.originalSiteInBottomBar)

        ui = ui.withSearchUpdate(group(b), state(done = 1))
        assertEquals(b, ui.activeHit)
        assertTrue(ui.originalSiteInSourceRow)

        ui = ui.copy(sourceSelection = ui.sourceSelection.onUserSelect(b))
        // A higher-weight source arrives later and is inserted first; the choice does not move.
        ui = ui.withSearchUpdate(group(a, b), state(done = 2))
        ui = ui.withSearchUpdate(group(a, c, b), state(done = 3, finished = true))
        assertEquals(b, ui.activeHit)
        assertFalse(ui.selectedHitMissing)
        assertEquals(3, ui.matchedGroup!!.hits.size)
        assertTrue(ui.originalSiteInSourceRow)
    }

    @Test
    fun noMatchFailureAndNoSourcesMoveOriginalSiteToBottomBar() {
        val noMatch = detail(DiscoveryPlatform.JJWXC).withSearchUpdate(null, state(done = 3, finished = true))
        assertTrue(noMatch.searchFinished)
        assertNull(noMatch.matchedGroup)
        assertFalse(noMatch.originalSiteInSourceRow)

        val allFailed = detail(DiscoveryPlatform.JJWXC).withSearchUpdate(null, state(done = 3, failed = 3, finished = true))
        assertEquals(allFailed.totalSources, allFailed.failedSources)

        val noSources = detail(DiscoveryPlatform.JJWXC).withSearchUpdate(null, state(done = 0, total = 0, finished = true))
        assertEquals(0, noSources.totalSources)
        assertFalse(noSources.originalSiteInSourceRow)
    }

    @Test
    fun retryResetClearsChoiceAndMissingSelectionIsNotSilentlyReplaced() {
        val a = hit("a")
        val b = hit("b")
        var ui = detail(DiscoveryPlatform.JJWXC).withSearchUpdate(group(a, b), state(done = 2))
        ui = ui.copy(sourceSelection = ui.sourceSelection.onUserSelect(b))
        ui = ui.withSearchUpdate(group(a), state(done = 3, finished = true))
        assertTrue(ui.selectedHitMissing)
        assertNull(ui.activeHit)

        val retried = ui.copy(sourceSelection = ui.sourceSelection.reset())
            .withSearchUpdate(group(a), state(done = 3, finished = true))
        assertEquals(a, retried.activeHit)
    }

    @Test
    fun onlyJjwxcRemoteDetailsShowOriginalSiteInSourceRow() {
        assertFalse(detail(DiscoveryPlatform.QIDIAN).originalSiteInSourceRow)
        val jjwxc = detail(DiscoveryPlatform.JJWXC).withSearchUpdate(group(hit("a")), state(done = 1))
        assertTrue(jjwxc.originalSiteInSourceRow)
    }
}
