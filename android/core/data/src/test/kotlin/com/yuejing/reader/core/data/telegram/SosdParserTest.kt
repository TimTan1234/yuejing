package com.yuejing.reader.core.data.telegram

import kotlinx.coroutines.runBlocking
import org.drinkless.tdlib.TdApi
import org.junit.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull

internal const val testBot = 456L
internal const val testLink = "https://t.me/sosdbot?start=tsp_test-01"
internal const val testList = "🔍 月海\n共 2 本（1 组） · 第 1/1 页 · 0.02秒\n\n①月海 · 共 2 个版本 · 明川\nTXT·967KB·27.2万字·26年10月1"
internal const val testDetails = "书名：月海\n作者：🔎明川\n分级：频道 · 题材：未分类\n文件：简体中文 · TXT · 967KB · 27.2万字 · 111章节\n统计：20人下载\n热书 | 捐赠"
internal val testInfo = TelegramBotFile("月海", "明川", "TXT", "967KB", "27.2万字", "111章节")

internal fun botText(
    text: String = testList,
    links: List<Pair<String, String>> = listOf("TXT" to testLink),
    id: Long = 102,
): TdApi.Message = TdApi.Message().apply {
    this.id = id
    chatId = testBot
    senderId = TdApi.MessageSenderUser(testBot)
    canBeSaved = true
    val entities = links.map { (label, url) ->
        TdApi.TextEntity(text.indexOf(label), label.length, TdApi.TextEntityTypeTextUrl(url))
    }
    content = TdApi.MessageText(TdApi.FormattedText(text, entities.toTypedArray()), null, null)
}

internal fun button(label: String, type: TdApi.InlineKeyboardButtonType) =
    TdApi.InlineKeyboardButton(label, 0, null, type)

internal fun TdApi.Message.keyboard(vararg buttons: TdApi.InlineKeyboardButton) = apply {
    replyMarkup = TdApi.ReplyMarkupInlineKeyboard(arrayOf(buttons.toList().toTypedArray()), false)
}

internal fun botDetails() = botText(testDetails, emptyList(), 104).keyboard(
    button("➕书单", TdApi.InlineKeyboardButtonTypeCallback(byteArrayOf(9))),
    button("⬇️下载", TdApi.InlineKeyboardButtonTypeCallback(byteArrayOf(1, 2))),
    button("❌关闭", TdApi.InlineKeyboardButtonTypeCallback(byteArrayOf(3))),
    button("推广", TdApi.InlineKeyboardButtonTypeUrl("https://example.org")),
)

class SosdParserTest {
    @Test fun readsLinkedVersionAndDetailWithoutExposingLinkInLabels() {
        val result = SosdParser.results(botText(), "月海")!!.single()
        assertEquals(testInfo.copy(chapters = ""), result.info)
        assertEquals("tsp_test-01", result.parameter)
        assertFalse(result.key.contains("test-01"))
        assertFalse(result.toString().contains("test-01"))
        assertEquals(testInfo, SosdParser.details(testDetails))
        assertContentEquals(byteArrayOf(1, 2), SosdParser.download(botDetails()))
    }

    @Test fun usesUtf16EntitiesPerVersionAndKeepsDifferentFiles() {
        val text = testList + "\nEPUB · 1.2 MB · 27万字\n②《月海记》 · 乙\nTXT·21KB\n推荐其他频道"
        val links = listOf("TXT" to testLink, "1.2 MB" to testLink + "b",
            "月海记" to testLink + "c", "推荐其他频道" to testLink + "ad")
        val results = SosdParser.results(botText(text, links), "月海")!!
        assertEquals(listOf("月海", "月海", "月海记"), results.map { it.info.title })
        assertEquals(listOf("明川", "明川", "乙"), results.map { it.info.author })
        assertEquals(listOf("967KB", "1.2MB", "21KB"), results.map { it.info.size })
        assertEquals(listOf("tsp_test-01", "tsp_test-01b", "tsp_test-01c"), results.map { it.parameter })
        assertEquals(3, results.map { it.key }.distinct().size)
    }

    @Test fun acceptsOneUnambiguousTitleLinkAndIgnoresAds() {
        val result = SosdParser.results(botText(links = listOf("①月海" to testLink, "明川" to "https://example.org")), "月海")
        assertEquals("月海", result!!.single().info.title)
    }

    @Test fun acceptsOnlyMatchingNumberedDetailButtonsAndRefusesAmbiguousRows() = runBlocking {
        val target = button("①", TdApi.InlineKeyboardButtonTypeUrl(testLink))
        val ad = button("推荐频道", TdApi.InlineKeyboardButtonTypeUrl(testLink + "ad"))
        val wrong = button("②", TdApi.InlineKeyboardButtonTypeUrl(testLink + "wrong"))
        val original = botText(links = emptyList()).keyboard(ad, wrong, target)
        assertEquals("tsp_test-01", SosdParser.results(original, "月海")!!.single().parameter)
        val more = botText(testList + "\nEPUB·1MB", emptyList()).keyboard(target)
        expectProblem(TelegramProblem.BOT_RESPONSE) { SosdParser.results(more, "月海") }
        expectProblem(TelegramProblem.BOT_RESPONSE) {
            SosdParser.results(botText(links = listOf("明川" to testLink)).keyboard(ad, wrong), "月海")
        }
    }

    @Test fun keepsPunctuationInsideTheTitleAndAcceptsEmojiVariationSelectors() {
        val title = "月海·序:一"
        val text = testList.replace("月海", title).replace("🔍", "🔍\uFE0F")
        val row = SosdParser.results(botText(text), title)!!.single()
        assertEquals(title, row.info.title)
        assertEquals("明川", row.info.author)
        assertEquals(title, SosdParser.details(testDetails.replace("月海", title))!!.title)
    }

    @Test fun malformedLinksCannotBeUsedForDetailOrLaunchOtherBots() = runBlocking {
        for (link in listOf("http://t.me/sosdbot?start=tsp_a", testLink + "&x=1", testLink + "#",
            testLink.replace("sosdbot", "otherbot"), testLink.replace("t.me", "t.me.evil"),
            testLink.replace("tsp_", "ad_"), testLink + "a".repeat(65), testLink + "%20")) {
            expectProblem(TelegramProblem.BOT_RESPONSE) {
                SosdParser.results(botText(links = listOf("TXT" to link)), "月海")
            }
        }
    }

    @Test fun rejectsMissingAndAmbiguousEntitiesAndOverlappingInvalidOffsets() = runBlocking {
        val value = botText(links = listOf("TXT" to testLink, "KB" to testLink + "b"))
        expectProblem(TelegramProblem.BOT_RESPONSE) { SosdParser.results(value, "月海") }
        val invalid = botText()
        val entity = (invalid.content as TdApi.MessageText).text.entities.first()
        for (offset in listOf(-1, 0, Int.MAX_VALUE)) {
            entity.offset = offset
            expectProblem(TelegramProblem.BOT_RESPONSE) { SosdParser.results(invalid, "月海") }
        }
        entity.offset = 1
        entity.length = Int.MAX_VALUE
        expectProblem(TelegramProblem.BOT_RESPONSE) { SosdParser.results(invalid, "月海") }
    }

    @Test fun distinguishesEmptyResultWrongSearchAndUnrecognizedReply() {
        assertNull(SosdParser.results(botText(), "别的书"))
        assertNull(SosdParser.results(botText("加入频道", emptyList()), "月海"))
        assertEquals(emptyList(), SosdParser.results(botText("🔍 月海\n共 0 本", emptyList()), "月海"))
        assertNull(SosdParser.details(testDetails.replace("书名", "广告")))
        assertNull(SosdParser.details(testDetails.replace("TXT", "ZIP")))
        assertNull(SosdParser.details(testDetails + "\n书名：别的书"))
    }

    @Test fun onlyOneExactDataCallbackIsAllowed() {
        val callback = TdApi.InlineKeyboardButtonTypeCallback(byteArrayOf(1))
        val labeled = button("下载", callback)
        for (entry in listOf(button("下载", TdApi.InlineKeyboardButtonTypeUrl(testLink)),
            button("下载广告", callback), button("免费领取", callback),
            button("下载", TdApi.InlineKeyboardButtonTypeCallback(byteArrayOf())))) {
            assertNull(SosdParser.download(botDetails().keyboard(entry)))
        }
        assertNull(SosdParser.download(botDetails().keyboard(labeled, labeled)))
    }
}
