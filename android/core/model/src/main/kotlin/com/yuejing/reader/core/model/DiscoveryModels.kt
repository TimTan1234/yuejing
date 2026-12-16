package com.yuejing.reader.core.model

enum class DiscoveryPlatform(val id: String) {
    QIDIAN("qidian"),
    JJWXC("jjwxc"),
    ;

    fun bookUrl(rawId: String): String = when (this) {
        QIDIAN -> "https://www.qidian.com/book/$rawId/"
        JJWXC -> "https://www.jjwxc.net/onebook.php?novelid=$rawId"
    }

    companion object {
        fun fromId(id: String?): DiscoveryPlatform =
            entries.firstOrNull { it.id.equals(id?.trim(), ignoreCase = true) } ?: QIDIAN
    }
}

fun formatDiscoveryBookKey(platform: DiscoveryPlatform, rawId: String): String =
    "${platform.id}:$rawId"

fun parseDiscoveryBookKey(key: String): Pair<DiscoveryPlatform, String> {
    val idx = key.indexOf(':')
    if (idx > 0 && idx < key.lastIndex) {
        val prefix = key.substring(0, idx)
        val rawId = key.substring(idx + 1)
        val platform = DiscoveryPlatform.entries.firstOrNull { it.id.equals(prefix, ignoreCase = true) }
        if (platform != null) {
            return platform to rawId
        }
    }
    return DiscoveryPlatform.QIDIAN to key
}

data class DaoSearchEdition(
    val url: String,
    val latestChapter: String,
    val chapterCount: Int?,
)

data class RankedBook(
    val id: String,
    val title: String,
    val author: String,
    val category: String,
    val intro: String,
    val cover: String,
    val status: String,
    val rank: Int,
    val platform: DiscoveryPlatform = DiscoveryPlatform.QIDIAN,
    val url: String = "",
    val metricText: String = "",
    val wordCount: Int? = null,
    val wordCountText: String = "",
    val favoriteCount: Int? = null,
    val nutritionCount: Int? = null,
    val tags: List<String> = emptyList(),
    val protagonist: String = "",
    val viewpoint: String = "",
    val style: String = "",
    val lastChapterUpdatedAt: String = "",
    val daoSearch: DaoSearchEdition? = null,
) {
    val compositeId: String
        get() = formatDiscoveryBookKey(platform, id)

    val resolvedUrl: String
        get() = url.ifBlank { platform.bookUrl(id) }
}

data class BookBoard(
    val slug: String,
    val name: String,
    val channel: String,
    val date: String,
    val books: List<RankedBook>,
    val sourceUpdatedAt: String? = null,
    val platform: DiscoveryPlatform = DiscoveryPlatform.QIDIAN,
    val dateMeaning: String = "",
    val fetchedAt: String? = null,
)
