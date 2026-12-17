package com.yuejing.reader.feature.library

import com.yuejing.reader.core.data.InsightBook
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
data class BookDetailRoute(
    val bookId: String? = null,
    val rankedBookId: String? = null,
    /** A DaoSearch work as JSON, so the page can show and search it before its full record arrives. */
    val work: String? = null,
)

internal fun workRoute(book: InsightBook) = BookDetailRoute(work = Json.encodeToString(book))
