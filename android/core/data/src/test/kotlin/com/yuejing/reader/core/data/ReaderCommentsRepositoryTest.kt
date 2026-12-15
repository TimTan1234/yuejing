package com.yuejing.reader.core.data

import com.yuejing.reader.core.model.DiscoveryPlatform
import com.yuejing.reader.core.model.RankedBook
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class ReaderCommentsRepositoryTest {
    private fun row(id: Int, text: String) = """
        <div id="comment_$id" data-commentid="$id"><div class="readtd">
          <div class="tdtitle"><span class="redcommentreaderid">小林</span>
            <a href="onebook.php?novelid=42&amp;chapterid=12">作品</a>
            发表时间：2026-02-03 12:35:09 <span class="redcommentchapter" data-chapterid="12">12</span>
          </div>
          <div class="readbody"><span id="mormalcomment_$id">$text</span></div>
          <div class="reply">这是回复</div></div></div>
    """

    private fun page(posts: String) = """
        <script id="vite-plugin-ssr_pageContext" type="application/json">
        {"pageContext":{"pageProps":{"pageData":{"bookInfo":{"bookId":42},
        "seoBookCirclePost":{"bookCirclePostList":[$posts]}}}}}
        </script>
    """

    private val post = """{"postId":"9876543210123456789","userName":"读者","isJINGHUA":1,"title":"伏笔","circleReviewDesc":"伏笔"}"""

    @Test fun mainCommentsOnly() {
        val gift = "<img src='/images/nutrition_icon.png'>"
        val html = row(1, gift + "前方高能！营养液加满！") + row(2, gift + "结尾有惊喜<script>bad()</script>") +
            row(2, "重复") + row(3, "🌈") + row(4, "该评论已删除")
        assertEquals(
            listOf(ReaderComment("2", "小林", "结尾有惊喜", 12, "2026-02-03 12:35:09")),
            parseJinjiangComments(html, "42"),
        )
        assertEquals(
            "结尾很喜欢！",
            parseJinjiangComments(row(5, gift + "营养液加满！结尾很喜欢！"), "42").single().text,
        )
        assertEquals(3, parseJinjiangComments((1..8).joinToString("") { row(it, "正文$it") }, "42").size)
    }

    @Test fun giftTemplateFilteringPreservesReaderMeaning() {
        val gift = "<img src='/images/nutrition_icon.png'>"
        val mine = "<img src='/images/kingtickets.png'>"

        // Pure known template with gift icon -> skipped
        assertTrue(parseJinjiangComments(row(10, gift + "营养液加满！") + row(11, "保留"), "42").map { it.id } == listOf("11"))

        // Mixed gift template + reader comment -> strips only the template segment
        assertEquals(
            "结尾很喜欢！",
            parseJinjiangComments(row(12, gift + "营养液加满！结尾很喜欢！"), "42").single().text,
        )

        // Reader comment mentioning "地雷" with gift icon -> preserved intact without deleting or stitching
        assertEquals(
            "这个角色踩中了我的地雷，但结局让我改观。",
            parseJinjiangComments(row(13, mine + "这个角色踩中了我的地雷，但结局让我改观。"), "42").single().text,
        )

        // Reader comment mentioning "灌溉" with gift icon -> preserved intact
        assertEquals(
            "作者把灌溉系统写得很真实。",
            parseJinjiangComments(row(14, gift + "作者把灌溉系统写得很真实。"), "42").single().text,
        )

        // Without gift icon, mentioning "营养液" -> preserved intact
        assertEquals(
            "营养液加满！今天剧情真好。",
            parseJinjiangComments(row(15, "营养液加满！今天剧情真好。"), "42").single().text,
        )
    }

    @Test fun giftFilterKeepsBareKeywordsMiddleTemplatesAndUnseparatedText() {
        fun strip(text: String) = stripJinjiangGiftTemplate(text, hasGiftIcon = true)
        // A bare gift word is not a template and must not cut the reader's sentence.
        assertEquals("地雷！但这章写得真好。", strip("地雷！但这章写得真好。"))
        // Only a cleanly separated leading or trailing template is removed; never stitch around a middle one.
        assertEquals("结尾很喜欢！营养液加满！还有番外吗", strip("结尾很喜欢！营养液加满！还有番外吗"))
        assertEquals("这章太好哭了。", strip("这章太好哭了。投了一颗地雷！"))
        // No separator between template and text -> keep the original.
        assertEquals("营养液+1好看", strip("营养液+1好看"))
        // Templates without a gift icon are always kept.
        assertEquals("营养液加满！", stripJinjiangGiftTemplate("营养液加满！", hasGiftIcon = false))
        assertEquals("", strip("一颗地雷送上！"))
    }

    private val giftIcon = "<img width='20px' src=\"//static.jjwxc.net/images/nutrition_icon.png?var=20220822\" >"

    private val confirmedGiftMessages = listOf(
        "往小树坑里浇营养液，会长出参天大树吗？",
        "玫瑰开在九月里，我的心中只有你，好想和你在一起，一颗地雷送给你！",
        "给大大存了“加急营养液”，熬夜码字的时候记得喝一口～",
        "求更新，求速肥，来颗地雷激发作者潜能吧！",
        "前方高能！一大波营养液正在浇灌中……",
        "请用强大的更新向我开炮，投一颗地雷",
        "大大笔下的故事值得被灌溉！",
        "比烟花更炸的，是我为你投下的霸王票~",
        "码字加油，营养液管够！",
        "日更日更不是梦，地雷来一发！",
        "营养液加满，续航码字有动力！",
        "新的营养液来咯~加油加油加油！",
        "作者大大的脑洞棒，快来一瓶营养液继续头脑风暴吧～",
        "码字区探测到营养液信号，请作者大大注意查收。",
        // Further fixed messages from real pages, including gift-name and count slots.
        "你问我爱你有多深，深水鱼雷代表我的心",
        "你问我爱你有多深，火箭炮代表我的心",
        "发射火箭炮！带你看一场烟花大会！",
        "喝了这22瓶营养液，明日再战三万三！",
        "5  新的一天！新的营养液！加油码字吧！",
        "3瓶营养液",
        "滴滴—您的营养液外卖已送达，请及时查收并爆更！",
    )

    @Test fun confirmedGiftMessagesAreSkippedAcrossPunctuationAndSpacing() {
        for (message in confirmedGiftMessages) {
            assertEquals("", stripJinjiangGiftTemplate(message, hasGiftIcon = true), message)
            val variant = message.replace('，', ',').replace('！', '!').replace('～', '~').replace("……", "...")
                .replace("，", " , ") + "！！\n"
            assertEquals("", stripJinjiangGiftTemplate(variant, hasGiftIcon = true), variant)
        }
        val html = confirmedGiftMessages.mapIndexed { i, m -> row(100 + i, giftIcon + m) }.joinToString("")
        assertEquals(emptyList(), parseJinjiangComments(html, "42"))
    }

    @Test fun mixedGiftAndReaderTextKeepsOnlyTheReaderText() {
        fun strip(text: String) = stripJinjiangGiftTemplate(text, hasGiftIcon = true)
        assertEquals("二刷还是哭了。", strip("码字加油，营养液管够！二刷还是哭了。"))
        assertEquals("这章的伏笔太妙了！", strip("这章的伏笔太妙了！往小树坑里浇营养液，会长出参天大树吗？"))
        assertEquals("结局好圆满", strip("营养液加满，续航码字有动力！ 结局好圆满"))
        // Template in the middle or without a separator is kept as written.
        assertEquals("好看！码字加油，营养液管够！再看一遍", strip("好看！码字加油，营养液管够！再看一遍"))
        assertEquals("码字加油营养液管够真好看", strip("码字加油营养液管够真好看"))
        // Sentences that only mention gifts, or alter a template, stay intact.
        assertEquals("这个角色踩中了我的地雷，但结局让我改观。", strip("这个角色踩中了我的地雷，但结局让我改观。"))
        assertEquals("作者把灌溉系统写得很真实。", strip("作者把灌溉系统写得很真实。"))
        assertEquals("往小树坑里浇营养液的那段好好笑", strip("往小树坑里浇营养液的那段好好笑"))
        assertEquals("你问我爱你有多深，丞哥代表我的心", strip("你问我爱你有多深，丞哥代表我的心"))
        // Without a gift icon only a whole confirmed fixed message is dropped; no stripping, no short patterns.
        fun plain(text: String) = stripJinjiangGiftTemplate(text, hasGiftIcon = false)
        assertEquals("", plain("喝了这瓶营养液，明日再战三万三！"))
        assertEquals("", plain("码字加油, 营养液管够!"))
        assertEquals("码字加油，营养液管够！二刷还是哭了。", plain("码字加油，营养液管够！二刷还是哭了。"))
        assertEquals("营养液加满！", plain("营养液加满！"))
        assertEquals("投了一颗地雷！", plain("投了一颗地雷！"))
        assertEquals("3瓶营养液", plain("3瓶营养液"))
        assertEquals(
            listOf("2"),
            parseJinjiangComments(row(1, "码字加油，营养液管够！") + row(2, "营养液加满！"), "42").map { it.id },
        )
    }

    @Test fun plainCommentsRankBeforeGiftCommentsAndNothingIsPadded() {
        val html = row(1, giftIcon + "营养液加满，续航码字有动力！结尾很喜欢") +
            row(2, giftIcon + "码字加油，营养液管够！") +
            row(3, "嗑到了") +
            row(4, giftIcon + "一刷结束，我好喜欢") +
            row(5, "我们还会有很多很多年") +
            row(3, giftIcon + "重复 ID 不再出现") +
            row(6, "为营造更好的评论环境，网站要求发评必须进行实名认证，未实名用户评论暂时仅在发评用户后台自己可见。")
        val picked = parseJinjiangComments(html, "42")
        assertEquals(listOf("3", "5", "1"), picked.map { it.id })
        assertEquals(listOf("嗑到了", "我们还会有很多很多年", "结尾很喜欢"), picked.map { it.text })
        assertTrue(picked.all { it.chapter == 12 })

        // Only two valid comments: return two, never refill with gift templates.
        val few = row(7, giftIcon + "日更日更不是梦，地雷来一发！") + row(8, giftIcon + "幸福得想哭。") +
            row(9, giftIcon + "比烟花更炸的，是我为你投下的霸王票~") + row(10, "最真实的写照")
        assertEquals(listOf("10", "8"), parseJinjiangComments(few, "42").map { it.id })
    }

    @Test fun postsPreserveIdsAndSkipPromos() {
        val html = page("""$post,$post,{"postId":6,"isJINGHUA":1,"title":"起点活动，限时领取"},{"postId":7,"isJINGHUA":1,"postImage":"pic"},{"postId":8,"isJINGHUA":0,"title":"普通帖"}""")
        assertEquals(listOf(ReaderComment("9876543210123456789", "读者", "伏笔")), parseQidianPosts(html, "42"))
        assertTrue(parseQidianPosts(page(""), "42").isEmpty())
    }

    @Test fun wrongBookAndChallengeAreNotEmptyResults() {
        assertFails { parseJinjiangComments(row(1, "评价"), "4") }
        assertFails { parseQidianPosts(page(post), "43") }
        assertFails { parseQidianPosts("<title>WAF拦截页面</title>", "42") }
        assertFails { parseJinjiangComments("<title>验证</title>", "42") }
        assertFails { parseQidianPosts(page(post).replace("bookCirclePostList", "changed"), "42") }
    }

    @Test fun cancellationStopsActiveCall() = runBlocking {
        val started = CompletableDeferred<Call>()
        val release = CountDownLatch(1)
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            started.complete(chain.call())
            release.await(5, TimeUnit.SECONDS)
            throw IOException("Stopped")
        }.build()
        val repo = ReaderCommentsRepository(client)
        val job = launch { repo.load(RankedBook("42", "书", "作者", "", "", "", "", 1)) }
        try {
            val call = withTimeout(5000) { started.await() }
            job.cancelAndJoin()
            assertTrue(call.isCanceled())
        } finally {
            release.countDown()
        }
    }

    @Test fun platformCacheAndRetry() = runBlocking {
        val requests = mutableListOf<String>()
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            requests.add(request.url.toString())
            val bytes = if (request.url.host == "www.jjwxc.net") {
                row(1, "章节评论").toByteArray(charset("GB18030"))
            } else page(post).toByteArray()
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
                .code(if (requests.size == 1) 403 else 200).message("response")
                .body(bytes.toResponseBody()).build()
        }.build()
        val repo = ReaderCommentsRepository(client)
        val book = RankedBook("42", "书", "作者", "", "", "", "", 1)
        val other = book.copy(platform = DiscoveryPlatform.JJWXC)
        assertTrue(requests.isEmpty())
        assertFailsWith<IOException> { repo.load(book) }
        repeat(2) {
            assertEquals("伏笔", repo.load(book).single().text)
            assertEquals("章节评论", repo.load(other).single().text)
        }
        assertEquals(listOf(book.commentsUrl(), book.commentsUrl(), other.commentsUrl()), requests)
        assertFailsWith<IllegalArgumentException> { repo.load(book.copy(id = "../invalid")) }
        Unit
    }
}
