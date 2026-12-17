package com.yuejing.reader.core.model

data class OnlineSearchHit(
    val sourceId: String,
    val sourceName: String,
    val bookUrl: String,
    val name: String,
    val author: String,
    val coverUrl: String?,
    val intro: String?,
    val kind: String?,
    val lastChapter: String?,
    val searchLatencyMs: Long? = null,
)

/** Hits with the same trimmed name and author, ordered by source weight then arrival. */
data class OnlineSearchGroup(
    val bookKey: String,
    val name: String,
    val author: String,
    val coverUrl: String?,
    val intro: String?,
    val hits: List<OnlineSearchHit>,
    /** Non-null when this bookKey is already on the shelf. */
    val shelfBookId: String?,
)

data class OnlineSearchState(
    val keyword: String,
    val groups: List<OnlineSearchGroup>,
    val doneSources: Int,
    val totalSources: Int,
    val failedSources: Int,
    val finished: Boolean,
    val paused: Boolean = false,
    /** Set when the results come from another name of the book, not from [keyword]'s original title. */
    val alias: String? = null,
)

/** [total] counts chapters to fetch; [done] successes; [error] is set only when the job stopped after repeated failures. */
data class CacheProgress(val done: Int, val total: Int, val failed: Int, val running: Boolean, val error: String?)

data class UpdateSummary(val checked: Int, val updatedBooks: Int, val failed: Int)
