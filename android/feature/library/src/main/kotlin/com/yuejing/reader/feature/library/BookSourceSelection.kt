package com.yuejing.reader.feature.library

import com.yuejing.reader.core.model.OnlineSearchHit

/**
 * Stable identity for an online book search hit across asynchronous insertions and reorderings.
 */
internal data class OnlineSourceKey(
    val sourceId: String,
    val bookUrl: String,
)

internal fun OnlineSearchHit.sourceKey(): OnlineSourceKey = OnlineSourceKey(
    sourceId = sourceId,
    bookUrl = bookUrl,
)

/**
 * Tracks the user's explicit source selection separately from the dynamic search hits list.
 *
 * - Before the user actively selects a hit (`userSelectedKey == null`), [activeHit] resolves to
 *   the default recommended hit (`hits.firstOrNull()`).
 * - Once the user selects a hit, [activeHit] keeps pointing to that exact `sourceId + bookUrl`
 *   even when async search updates insert or reorder hits.
 * - If the user-selected hit disappears from updated results, [selectedHitMissing] becomes true
 *   and [activeHit] becomes null — never silently switching to another source.
 */
internal data class SourceSelectionState(
    val userSelectedKey: OnlineSourceKey? = null,
    val selectedHitMissing: Boolean = false,
) {
    fun resolveActiveHit(hits: List<OnlineSearchHit>): OnlineSearchHit? {
        val selected = userSelectedKey ?: return hits.firstOrNull()
        return hits.firstOrNull { it.sourceKey() == selected }
    }

    fun onHitsUpdated(hits: List<OnlineSearchHit>): SourceSelectionState {
        val selected = userSelectedKey ?: return copy(selectedHitMissing = false)
        val stillPresent = hits.any { it.sourceKey() == selected }
        return copy(selectedHitMissing = !stillPresent)
    }

    fun onUserSelect(hit: OnlineSearchHit): SourceSelectionState = SourceSelectionState(
        userSelectedKey = hit.sourceKey(),
        selectedHitMissing = false,
    )

    fun reset(): SourceSelectionState = SourceSelectionState()
}
