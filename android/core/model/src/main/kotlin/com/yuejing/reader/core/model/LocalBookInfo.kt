package com.yuejing.reader.core.model

val SourceType.isLocalFile: Boolean
    get() = this == SourceType.LOCAL_TXT || this == SourceType.LOCAL_EPUB

private const val CHAPTER_COUNT = """(?:共[\s\p{Zs}]*)?[0-9０-９]{1,6}[\s\p{Zs}]*章节?"""
private val chapterCountSuffix = Regex(
    """(?:[\s\p{Zs}]$CHAPTER_COUNT|（\s*$CHAPTER_COUNT\s*）|\(\s*$CHAPTER_COUNT\s*\)|""" +
        """【\s*$CHAPTER_COUNT\s*】|\[\s*$CHAPTER_COUNT\s*\])$""",
)

/** Only suggest a correction for an isolated count. A digit in the title or an ordinal can be intentional. */
fun withoutTxtChapterCount(value: String): String {
    val name = value.trim()
    val match = chapterCountSuffix.find(name) ?: return name
    val prefix = name.take(match.range.first).trimEnd()
    return prefix.takeUnless { it.isEmpty() || it.endsWith("第") } ?: name
}
