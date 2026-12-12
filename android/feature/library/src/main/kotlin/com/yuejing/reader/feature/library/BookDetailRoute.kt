package com.yuejing.reader.feature.library

import kotlinx.serialization.Serializable

@Serializable
data class BookDetailRoute(
    val bookId: String? = null,
    val rankedBookId: String? = null,
)
