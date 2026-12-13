package com.yuejing.reader.feature.library

import org.junit.Assert.assertEquals
import org.junit.Test

class DiscoveryBannerMapperTest {

    @Test
    fun mapsXianxiaAndWuxiaCategories() {
        listOf("仙侠", "修真", "修仙", "武侠", "洪荒", "古典仙侠", "现代修真").forEach { category ->
            assertEquals(
                "Expected banner_xianxia for $category",
                R.drawable.banner_xianxia,
                DiscoveryBannerMapper.bannerResFor(category),
            )
        }
    }

    @Test
    fun prioritizesXianxiaOverBroadFantasy() {
        assertEquals(R.drawable.banner_xianxia, DiscoveryBannerMapper.bannerResFor("幻想修仙"))
        assertEquals(R.drawable.banner_xianxia, DiscoveryBannerMapper.bannerResFor("玄幻仙侠"))
        assertEquals(R.drawable.banner_xianxia, DiscoveryBannerMapper.bannerResFor("奇幻", "修真"))
    }

    @Test
    fun mapsSpaceAndSciFiCategories() {
        listOf("科幻", "星际", "未来", "末世", "机甲", "赛博", "时空穿梭").forEach { category ->
            assertEquals(
                "Expected banner_space for $category",
                R.drawable.banner_space,
                DiscoveryBannerMapper.bannerResFor(category),
            )
        }
    }

    @Test
    fun mapsCampusAndLightNovelCategories() {
        listOf("校园", "青春", "轻小说", "二次元", "纯爱", "言情校园", "浪漫青春").forEach { category ->
            assertEquals(
                "Expected banner_campus for $category",
                R.drawable.banner_campus,
                DiscoveryBannerMapper.bannerResFor(category),
            )
        }
    }

    @Test
    fun mapsCityAndMysteryCategories() {
        listOf("都市", "现实", "职场", "官场", "娱乐", "商战", "悬疑", "推理", "刑侦").forEach { category ->
            assertEquals(
                "Expected banner_city for $category",
                R.drawable.banner_city,
                DiscoveryBannerMapper.bannerResFor(category),
            )
        }
    }

    @Test
    fun mapsFantasyCategories() {
        listOf("玄幻", "奇幻", "异世", "东方玄幻", "西方奇幻", "史诗", "魔法", "异界").forEach { category ->
            assertEquals(
                "Expected banner_fantasy for $category",
                R.drawable.banner_fantasy,
                DiscoveryBannerMapper.bannerResFor(category),
            )
        }
    }

    @Test
    fun fallsBackToLandscapeForNullBlankOrUnknown() {
        assertEquals(R.drawable.discovery_landscape, DiscoveryBannerMapper.bannerResFor(null))
        assertEquals(R.drawable.discovery_landscape, DiscoveryBannerMapper.bannerResFor(""))
        assertEquals(R.drawable.discovery_landscape, DiscoveryBannerMapper.bannerResFor("   "))
        assertEquals(R.drawable.discovery_landscape, DiscoveryBannerMapper.bannerResFor("历史"))
        assertEquals(R.drawable.discovery_landscape, DiscoveryBannerMapper.bannerResFor("未知分类"))
    }

    @Test
    fun isDeterministicAcrossRepeatedCalls() {
        val first = DiscoveryBannerMapper.bannerResFor("玄幻")
        repeat(20) {
            assertEquals(first, DiscoveryBannerMapper.bannerResFor("玄幻"))
        }
    }
}
