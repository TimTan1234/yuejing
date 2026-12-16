package com.yuejing.reader.feature.library

import com.yuejing.reader.core.model.DiscoveryPlatform.JJWXC
import com.yuejing.reader.core.model.DiscoveryPlatform.QIDIAN
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RankedBookDisplayTest {
    @Test fun removesStandaloneDecorationsButKeepsProse() {
        val raw = "＊\r\n【文案】：\n……\n文案里写着……\n★\n*请注意*"
        assertEquals("文案里写着……\n*请注意*", rankedIntro(raw, "书"))
        assertEquals("", rankedIntro("文案：\n*\n...\n暂无简介", "书"))
    }

    @Test fun shortFirstParagraphDoesNotLeaveAnEmptyPreviewLine() {
        val raw = "每日更新。\n\n清晨，渡船靠岸。"
        assertEquals("每日更新。 清晨，渡船靠岸。", rankedPreview(raw, "渡口"))
        assertEquals(raw, rankedIntro(raw, "渡口"))
    }

    @Test fun labelsKnownBoardsWithoutDuplicatingUnits() {
        assertEquals("月票 1.9万", rankedMetric(QIDIAN, "女频月票榜", "1.9万"))
        assertEquals("1.9万月票", rankedMetric(QIDIAN, "月票榜", "1.9万月票"))
        assertEquals("畅销指数 43", rankedMetric(QIDIAN, "畅销榜", "43"))
        assertEquals("新书指数 123", rankedMetric(QIDIAN, "公众作者新书榜", "123"))
        assertEquals("作品积分 12,345", rankedMetric(JJWXC, "纯爱月榜", "12,345"))
        assertEquals("七日销量 12", rankedMetric(JJWXC, "现代言情 · 收入金榜", "12"))
        assertEquals("完结收益 34元", rankedMetric(JJWXC, "现代言情 · 完结金榜", "34元"))
        assertEquals("完结收益 34", rankedMetric(JJWXC, "现代言情 · 完结金榜", "34"))
    }

    @Test fun hidesUnknownNumbersAndPlaceholders() {
        assertNull(rankedMetric(JJWXC, "月票榜", "1.9万"))
        assertNull(rankedMetric(QIDIAN, "畅销榜", "--"))
    }
}
