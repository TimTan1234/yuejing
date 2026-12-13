package com.yuejing.reader.feature.library

import androidx.annotation.DrawableRes

/**
 * Deterministic mapper from a book's real genre/category metadata to a curated banner drawable.
 * Never uses randomness or rank indices; specific sub-genres are prioritized over broad ones,
 * and null/blank/unknown categories always fall back to [R.drawable.discovery_landscape].
 */
internal object DiscoveryBannerMapper {

    private val XIANXIA_KEYWORDS = listOf(
        "仙侠", "修真", "修仙", "武侠", "洪荒", "古典仙侠", "现代修真", "幻想修仙", "国术",
    )

    private val SPACE_KEYWORDS = listOf(
        "科幻", "星际", "未来", "末世", "机甲", "赛博", "时空穿梭", "进化变异", "超级科技",
    )

    private val CAMPUS_KEYWORDS = listOf(
        "言情校园", "校园", "青春", "轻小说", "二次元", "纯爱", "浪漫青春", "衍生同人", "动漫",
    )

    private val CITY_KEYWORDS = listOf(
        "都市", "现实", "职场", "官场", "娱乐", "商战", "悬疑", "推理", "刑侦",
    )

    private val FANTASY_KEYWORDS = listOf(
        "东方玄幻", "西方奇幻", "玄幻", "奇幻", "异世", "史诗", "魔法", "异界", "原生幻想", "幻想",
    )

    @DrawableRes
    fun bannerResFor(category: String?, subCategory: String? = null): Int {
        val primary = category?.trim().orEmpty()
        val secondary = subCategory?.trim().orEmpty()
        if (primary.isEmpty() && secondary.isEmpty()) {
            return R.drawable.discovery_landscape
        }

        val combined = if (secondary.isEmpty()) primary else "$primary $secondary"
        return when {
            XIANXIA_KEYWORDS.any { combined.contains(it) } -> R.drawable.banner_xianxia
            SPACE_KEYWORDS.any { combined.contains(it) } -> R.drawable.banner_space
            CAMPUS_KEYWORDS.any { combined.contains(it) } -> R.drawable.banner_campus
            CITY_KEYWORDS.any { combined.contains(it) } -> R.drawable.banner_city
            FANTASY_KEYWORDS.any { combined.contains(it) } -> R.drawable.banner_fantasy
            else -> R.drawable.discovery_landscape
        }
    }
}
