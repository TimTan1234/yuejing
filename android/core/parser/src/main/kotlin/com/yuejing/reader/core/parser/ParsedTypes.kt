package com.yuejing.reader.core.parser

import com.yuejing.reader.core.model.SourceType

data class ParsedBook(
    val title: String,
    val author: String,
    val sourceType: SourceType,
    val charset: String?,
    val chapters: List<ParsedChapter>,
    val coverImage: ByteArray?,
    val coverExtension: String?,
)

data class ParsedChapter(
    val index: Int,
    val title: String,
    val volumeTitle: String?,
    val byteStart: Long?,
    val byteEnd: Long?,
    val globalCharStart: Long?,
    val href: String?,
)

sealed interface ParagraphBlock {
    data class Title(val text: String, val level: Int) : ParagraphBlock
    data class Text(val text: String, val spans: List<StyleSpan>) : ParagraphBlock
    data class Image(val zipPath: String) : ParagraphBlock
}

data class StyleSpan(val start: Int, val end: Int, val style: Style) {
    enum class Style { BOLD, ITALIC }
}

class ParseException(message: String, cause: Throwable? = null) : Exception(message, cause)
