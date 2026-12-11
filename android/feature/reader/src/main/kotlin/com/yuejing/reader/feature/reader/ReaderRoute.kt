package com.yuejing.reader.feature.reader

import kotlinx.serialization.Serializable

@Serializable
data class ReaderRoute(
    val bookId: String,
    val chapterIndex: Int? = null,
    val charOffset: Int? = null,
)
