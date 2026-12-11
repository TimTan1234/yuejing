package com.yuejing.reader.core.model

data class BookSourceItem(
    val id: String,
    val name: String,
    val url: String,
    val group: String?,
    val enabled: Boolean,
    val supported: Boolean,
    val hasJs: Boolean,
    val subscriptionId: String?,
    val weight: Int,
)

data class SourceSubscription(
    val id: String,
    val name: String,
    val url: String,
    val lastFetchedAt: Long?,
    val sourceCount: Int,
)

data class SourceImportResult(val added: Int, val updated: Int, val invalid: Int, val removed: Int = 0)
