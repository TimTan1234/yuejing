package com.yuejing.reader.feature.library

import com.yuejing.reader.core.model.OnlineSearchHit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BookSourceSelectionTest {

    private fun hit(
        sourceId: String,
        bookUrl: String,
        sourceName: String = "Source-$sourceId",
    ) = OnlineSearchHit(
        sourceId = sourceId,
        sourceName = sourceName,
        bookUrl = bookUrl,
        name = "夜无疆",
        author = "辰东",
        coverUrl = null,
        intro = null,
        kind = "玄幻",
        lastChapter = "第100章",
    )

    @Test
    fun defaultsToFirstRecommendedHitBeforeUserSelects() {
        val hitA = hit("src-a", "https://a.example/1")
        val hitB = hit("src-b", "https://b.example/1")
        val initial = SourceSelectionState()

        val afterFirstBatch = initial.onHitsUpdated(listOf(hitB))
        assertEquals(hitB, afterFirstBatch.resolveActiveHit(listOf(hitB)))
        assertFalse(afterFirstBatch.selectedHitMissing)

        // Before user actively picks, a higher-weight source inserted at index 0 becomes the default recommendation.
        val afterInsert = afterFirstBatch.onHitsUpdated(listOf(hitA, hitB))
        assertEquals(hitA, afterInsert.resolveActiveHit(listOf(hitA, hitB)))
        assertFalse(afterInsert.selectedHitMissing)
    }

    @Test
    fun maintainsUserSelectionWhenAsyncResultsInsertEarlierHit() {
        val hitA = hit("src-a", "https://a.example/1")
        val hitB = hit("src-b", "https://b.example/1")
        val hitC = hit("src-c", "https://c.example/1")

        // User selects hitB when it is at index 0.
        val selected = SourceSelectionState().onUserSelect(hitB)
        assertEquals(hitB, selected.resolveActiveHit(listOf(hitB)))

        // Async search returns hitA and hitC ahead of hitB.
        val updatedHits = listOf(hitA, hitC, hitB)
        val afterUpdate = selected.onHitsUpdated(updatedHits)

        assertFalse(afterUpdate.selectedHitMissing)
        assertEquals(hitB, afterUpdate.resolveActiveHit(updatedHits))
    }

    @Test
    fun maintainsUserSelectionWhenHitsAreReordered() {
        val hitA = hit("src-a", "https://a.example/1")
        val hitB = hit("src-b", "https://b.example/1")
        val hitC = hit("src-c", "https://c.example/1")

        val selected = SourceSelectionState().onUserSelect(hitC)
        val reordered = listOf(hitC, hitA, hitB)
        val afterReorder = selected.onHitsUpdated(reordered)

        assertFalse(afterReorder.selectedHitMissing)
        assertEquals(hitC, afterReorder.resolveActiveHit(reordered))
    }

    @Test
    fun distinguishesDifferentBookUrlsFromSameSourceId() {
        val hit1 = hit("src-a", "https://a.example/book-1")
        val hit2 = hit("src-a", "https://a.example/book-2")

        val selected = SourceSelectionState().onUserSelect(hit2)
        val updated = selected.onHitsUpdated(listOf(hit1, hit2))

        assertFalse(updated.selectedHitMissing)
        assertEquals(hit2, updated.resolveActiveHit(listOf(hit1, hit2)))

        // If book-2 disappears while book-1 from the same sourceId remains, treat selection as missing.
        val afterDrop = updated.onHitsUpdated(listOf(hit1))
        assertTrue(afterDrop.selectedHitMissing)
        assertNull(afterDrop.resolveActiveHit(listOf(hit1)))
    }

    @Test
    fun marksSelectedHitMissingInsteadOfSilentlySwitching() {
        val hitA = hit("src-a", "https://a.example/1")
        val hitB = hit("src-b", "https://b.example/1")
        val hitC = hit("src-c", "https://c.example/1")

        val selected = SourceSelectionState().onUserSelect(hitB)
        val remainingHits = listOf(hitA, hitC)
        val afterDisappear = selected.onHitsUpdated(remainingHits)

        assertTrue(afterDisappear.selectedHitMissing)
        assertNull(afterDisappear.resolveActiveHit(remainingHits))

        // User explicitly re-selects hitC -> recovers cleanly.
        val reselected = afterDisappear.onUserSelect(hitC)
        assertFalse(reselected.selectedHitMissing)
        assertEquals(hitC, reselected.resolveActiveHit(remainingHits))
    }

    @Test
    fun resetClearsSelectionAndMissingFlagForRetry() {
        val hitA = hit("src-a", "https://a.example/1")
        val hitB = hit("src-b", "https://b.example/1")

        val missing = SourceSelectionState()
            .onUserSelect(hitB)
            .onHitsUpdated(listOf(hitA))
        assertTrue(missing.selectedHitMissing)

        val reset = missing.reset()
        assertNull(reset.userSelectedKey)
        assertFalse(reset.selectedHitMissing)
        assertEquals(hitA, reset.resolveActiveHit(listOf(hitA)))
    }
}
