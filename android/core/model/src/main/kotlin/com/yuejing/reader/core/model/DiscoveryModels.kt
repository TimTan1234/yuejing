package com.yuejing.reader.core.model

data class RankedBook(
    val id: String,
    val title: String,
    val author: String,
    val category: String,
    val intro: String,
    val cover: String,
    val status: String,
    val rank: Int,
)

data class BookBoard(
    val slug: String,
    val name: String,
    val channel: String,
    val date: String,
    val books: List<RankedBook>,
    val sourceUpdatedAt: String? = null,
)
