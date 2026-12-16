package com.yuejing.reader.feature.library

import com.yuejing.reader.core.model.DiscoveryPlatform

private val decoration = Regex("""[＊*★☆·.…\s]+""")
private val heading = Regex("""(?:【文案】|文案)\s*[:：]?""")
private val bareMetric = Regex("""[\d.,，+\s]+[万亿]?""")

internal fun rankedIntro(raw: String?, title: String): String =
    cleanIntro(raw, title).lineSequence()
        .filterNot { it.matches(decoration) || it.matches(heading) || it == "暂无简介" }
        .joinToString("\n")
        .trim()

// Keep paragraph breaks in details, but use both preview lines for text.
internal fun rankedPreview(raw: String?, title: String): String =
    rankedIntro(raw, title).lineSequence().filter(String::isNotBlank).joinToString(" ")

// Corresponds to BoardSpec.metric in tools/qidian/catalog_service/models.py.
internal fun rankedMetric(platform: DiscoveryPlatform, board: String, raw: String): String? {
    val value = raw.trim()
    if (value.none { it.isDigit() }) return null
    val label = when (platform) {
        DiscoveryPlatform.QIDIAN -> when {
            board.endsWith("月票榜") -> "月票"
            board.endsWith("畅销榜") -> "畅销指数"
            board.endsWith("新书榜") -> "新书指数"
            else -> null
        }
        DiscoveryPlatform.JJWXC -> when {
            board.endsWith("月榜") -> "作品积分"
            board.endsWith("收入金榜") -> "七日销量"
            board.endsWith("完结金榜") -> "完结收益"
            else -> null
        }
    }
    if (label == null) return value.takeUnless { it.matches(bareMetric) }
    return if (value.contains(label)) value else "$label $value"
}
