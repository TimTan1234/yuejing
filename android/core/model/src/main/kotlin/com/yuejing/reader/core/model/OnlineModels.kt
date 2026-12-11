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
)
