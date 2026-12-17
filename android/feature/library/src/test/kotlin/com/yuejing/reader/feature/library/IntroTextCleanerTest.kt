package com.yuejing.reader.feature.library

import com.yuejing.reader.core.model.sourceKindLabels
import org.junit.Assert.assertEquals
import org.junit.Test

class IntroTextCleanerTest {

    @Test
    fun stripsTrailingPromoAndSeoKeepingFirstSentence() {
        val raw =
            "那一天太阳落下再也没有升起…… 各位书友要是觉得《夜无疆》还不错的话请不要忘记向您QQ群和微博里的朋友推荐哦！夜无疆最新章节，夜无疆全文阅读。"
        assertEquals("那一天太阳落下再也没有升起……", cleanIntro(raw))
        assertEquals("那一天太阳落下再也没有升起……", cleanIntro(raw, bookTitle = "夜无疆"))
    }

    @Test
    fun preservesConfirmedFalsePositiveCase1() {
        val prose = "他追到了最新章节，又打开手机阅读。"
        assertEquals(prose, cleanIntro(prose))
        assertEquals(prose, cleanIntro(prose, bookTitle = "都市追书人"))
    }

    @Test
    fun preservesConfirmedFalsePositiveCase2() {
        val prose = "少年失踪了。她找到了最新章节，决定在线阅读。"
        assertEquals(prose, cleanIntro(prose))
        assertEquals(prose, cleanIntro(prose, bookTitle = "迷雾档案"))
    }

    @Test
    fun preservesNormalNarrativeMentioningWeiboRecommendAndBookTitle() {
        val prose = "林舟在微博上推荐了一本名叫《山海异闻录》的旧书，没想到引来了一场风波。"
        assertEquals(prose, cleanIntro(prose, bookTitle = "山海异闻录"))
    }

    @Test
    fun preservesNarrativeEndingWithSingleLatestChapterOrPhoneReading() {
        val prose1 = "熬夜写完大纲后，他终于更新了最新章节。"
        assertEquals(prose1, cleanIntro(prose1, bookTitle = "码字人生"))

        val prose2 = "通勤路上她习惯用手机阅读。"
        assertEquals(prose2, cleanIntro(prose2, bookTitle = "地铁日记"))
    }

    @Test
    fun stripsPairedSeoMatchingRealBookTitle() {
        val raw = "青冥剑出，山河动色。剑来最新章节，剑来在线阅读。"
        assertEquals("青冥剑出，山河动色。", cleanIntro(raw, bookTitle = "剑来"))
    }

    @Test
    fun stripsSingleSeoMatchingRealBookTitle() {
        val raw = "大雾弥漫的港口，无人船悄然靠岸。宿命之环全文阅读。"
        assertEquals("大雾弥漫的港口，无人船悄然靠岸。", cleanIntro(raw, bookTitle = "宿命之环"))
    }

    @Test
    fun stripsBracketedPairedSeoWithoutBookTitle() {
        val raw = "少年背剑下山。《玄鉴仙族》最新章节，《玄鉴仙族》全文阅读。"
        assertEquals("少年背剑下山。", cleanIntro(raw))
    }

    @Test
    fun stripsBarePairedSeoKeywordsAtEnd() {
        val raw = "长夜将尽，星火重燃。最新章节，全文阅读，无弹窗。"
        assertEquals("长夜将尽，星火重燃。", cleanIntro(raw))
    }

    @Test
    fun stripsMultilinePromoAndSiteTags() {
        val raw = "第一段正文，讲述少年出山。\n\n第二段正文，江湖风起云涌。\n各位书友如果觉得《长夜余火》不错的话请别忘了向您微信和微博里的朋友推荐哦！\n长夜余火最新章节，长夜余火无弹窗，笔趣阁"
        assertEquals(
            "第一段正文，讲述少年出山。\n\n第二段正文，江湖风起云涌。",
            cleanIntro(raw, bookTitle = "长夜余火"),
        )
    }

    @Test
    fun stripsStandaloneUltraHighConfidenceSeoSuffix() {
        val raw = "星海尽头传来微弱回声。全文免费阅读，无弹窗全文阅读。"
        assertEquals("星海尽头传来微弱回声。", cleanIntro(raw))
    }

    @Test
    fun preservesProseWithMixedKeywordsAndDifferentSubjects() {
        val prose = "主编催更最新章节，读者却在评论区呼吁免费阅读。"
        assertEquals(prose, cleanIntro(prose, bookTitle = "编辑部故事"))
    }

    @Test
    fun preservesProseWhereBookTitleAppearsInMiddleNotTrailingSeo() {
        val prose = "有人说《夜无疆》是一本奇书，但真正的秘密藏在下一页。"
        assertEquals(prose, cleanIntro(prose, bookTitle = "夜无疆"))
    }

    @Test
    fun handlesNullBlankAndWhitespaceOnlyInputs() {
        assertEquals("", cleanIntro(null))
        assertEquals("", cleanIntro(""))
        assertEquals("", cleanIntro("   \n\t\u3000  "))
    }

    @Test
    fun normalizesMultiParagraphWhitespaceAndLongEllipsis() {
        val raw = "  第一段   有很多空格......\n\n\n\n\t第二段\u3000继续叙事。  "
        assertEquals("第一段 有很多空格……\n\n第二段 继续叙事。", cleanIntro(raw))
    }

    @Test
    fun isIdempotentAcrossRepeatedCalls() {
        val raw =
            "那一天太阳落下再也没有升起…… 各位书友要是觉得《夜无疆》还不错的话请不要忘记向您QQ群和微博里的朋友推荐哦！夜无疆最新章节，夜无疆全文阅读。"
        val once = cleanIntro(raw, bookTitle = "夜无疆")
        val twice = cleanIntro(once, bookTitle = "夜无疆")
        assertEquals(once, twice)
    }

    @Test
    fun removesStandaloneDecorationAndExplicitTemplateLinesWithoutChangingProse() {
        val raw = """明日清晨，林舟推开了旧书店的门。
            |★★★★★★★★
            |他没有想到，书架后面竟藏着一封警告信。
            |本书由星河整理制作
            |———
            |各位书友如果觉得《旧书店》还不错，请不要忘记向QQ群和微博里的朋友推荐哦！""".trimMargin()
        assertEquals(
            "明日清晨，林舟推开了旧书店的门。\n他没有想到，书架后面竟藏着一封警告信。",
            cleanIntro(raw, "旧书店"),
        )
    }

    @Test
    fun preservesDialogueNumbersAndWarningLinesAroundDecorations() {
        val raw = """“第 37 号档案在哪里？”她问。
            |※※※※※※
            |【作品警告：涉及失踪案件与虚构地点】
            |“在三楼。”他回答。""".trimMargin()
        assertEquals(
            "“第 37 号档案在哪里？”她问。\n【作品警告：涉及失踪案件与虚构地点】\n“在三楼。”他回答。",
            cleanIntro(raw, "档案室"),
        )
    }

    @Test
    fun sourceKindKeepsOnlyCategoryWords() {
        assertEquals(listOf("玄幻奇幻", "完结"), sourceKindLabels("玄幻奇幻\n完结\n23:07:58"))
        assertEquals(listOf("都市", "连载"), sourceKindLabels("都市，连载 / 12.3万字 2026-12-12"))
        assertEquals(emptyList<String>(), sourceKindLabels(null))
    }
}
