package com.yuejing.reader.core.data

import com.yuejing.reader.core.model.DiscoveryPlatform
import com.yuejing.reader.core.model.RankedBook
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.jsoup.Jsoup
import java.io.IOException
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resumeWithException

data class ReaderComment(
    val id: String,
    val author: String,
    val text: String,
    val chapter: Int? = null,
    val postedAt: String = "",
)

private val numericId = Regex("[0-9]{1,20}")

fun RankedBook.supportsComments(): Boolean = id.matches(numericId)

fun RankedBook.commentsUrl(): String {
    require(supportsComments())
    return when (platform) {
        DiscoveryPlatform.JJWXC -> "https://www.jjwxc.net/comment.php?novelid=$id"
        DiscoveryPlatform.QIDIAN -> "https://m.qidian.com/book/$id/"
    }
}

@Singleton
class ReaderCommentsRepository @Inject constructor(baseClient: OkHttpClient) {
    private val client = baseClient.newBuilder()
        .callTimeout(12, TimeUnit.SECONDS)
        .followRedirects(false)
        .build()

    private data class Entry(val saved: Long, val items: List<ReaderComment>)
    private val cache = LinkedHashMap<String, Entry>(32, 0.75f, true)

    suspend fun load(book: RankedBook): List<ReaderComment> = withContext(Dispatchers.Default) {
        val key = book.compositeId
        val cached = synchronized(cache) { cache[key] }
        if (cached != null && System.nanoTime() - cached.saved < TimeUnit.HOURS.toNanos(6)) {
            return@withContext cached.items
        }
        val bytes = fetch(book.commentsUrl())
        val items = when (book.platform) {
            DiscoveryPlatform.JJWXC -> parseJinjiangComments(bytes.toString(charset("GB18030")), book.id)
            DiscoveryPlatform.QIDIAN -> parseQidianPosts(bytes.decodeToString(), book.id)
        }
        synchronized(cache) {
            cache[key] = Entry(System.nanoTime(), items)
            if (cache.size > 64) cache.remove(cache.keys.first())
        }
        items
    }

    private suspend fun fetch(url: String): ByteArray = suspendCancellableCoroutine { continuation ->
        val call = client.newCall(Request.Builder().url(url).build())
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) = continuation.resumeWithException(e)

            override fun onResponse(call: Call, response: Response) {
                val result = runCatching {
                    response.use {
                        if (!it.isSuccessful) throw IOException("HTTP ${it.code}")
                        val source = it.body?.source() ?: throw IOException("Missing body")
                        if (source.request(3L * 1024 * 1024 + 1)) throw IOException("Page too large")
                        source.readByteArray()
                    }
                }
                continuation.resumeWith(result)
            }
        })
    }
}

private val posted = Regex("""发表时间[：:]\s*(\d{4}-\d{2}-\d{2} \d{2}:\d{2}:\d{2})""")
private val promotion = Regex("限时.{0,12}(折|售卖|领取)|起点活动|充值返|求月票|求推荐票")

private const val GIFT_NAME = "(?:营养液|地雷|手榴弹|火箭炮|浅水炸弹|深水鱼雷|霸王票)"

// Fixed gift messages Jinjiang posts with a gift icon, copied from real comment pages.
// {礼} stands for any gift name and {数} for an optional count; punctuation and spaces are normalized before matching.
private val jinjiangGiftMessages = listOf(
    "往小树坑里浇营养液，会长出参天大树吗？",
    "玫瑰开在九月里，我的心中只有你，好想和你在一起，一颗地雷送给你！",
    "给大大存了“加急营养液”，熬夜码字的时候记得喝一口～",
    "给作者投了“滋补营养液”，熬夜码字的时候记得喝一口～",
    "求更新，求速肥，来颗地雷激发作者潜能吧！",
    "前方高能！一大波营养液正在浇灌中……",
    "请用强大的更新向我开炮，投一颗地雷",
    "大大笔下的故事值得被灌溉！",
    "比烟花更炸的，是我为你投下的霸王票~",
    "码字加油，营养液管够！",
    "日更日更不是梦，地雷来一发！",
    "走，地雷来一发！",
    "营养液加满，续航码字有动力！",
    "新的营养液来咯~加油加油加油！",
    "作者大大的脑洞棒，快来一瓶营养液继续头脑风暴吧～",
    "码字区探测到营养液信号，请作者大大注意查收。",
    "（帅气壁咚）收到了这个地雷，今天你就是我的人了~",
    "新的一天！新的营养液！加油码字吧！",
    "新鲜出炉的营养液奉上！大大快接住，今天也要元气满满码字呀~",
    "不鸣则已，一鸣惊人，手榴弹就是我对你深深的热爱",
    "客官，您点的营养液，本店接受以更新来付款哦。",
    "注意注意，你的营养液来啦~",
    "你问我爱你有多深，{礼}代表我的心～",
    "问我爱你有多深，{礼}代表我的心～",
    "投一颗地雷，表达对你的爱如同滔滔江水连绵不决、又如黄河泛滥一发不可收拾！",
    "检测到营养液，请开启“疯狂码字”模式！",
    "瞄准！发射地雷！作者大大接住我对你深沉的爱！",
    "发射{礼}！带你看一场烟花大会！",
    "妙笔生花，给一颗手榴弹做奖励吧！",
    "大手一挥，手榴弹请查收！",
    "作者大大，营养液带着我的爱来啦~",
    "营养液（1/1）成就达成，有一定几率掉落更新，请侠士再接再厉",
    "正在为作者注入今日份灵感燃料，注意签收“营养液”哦~",
    "万水千山总是情，多给一瓶行不行？行！",
    "营养液已送达，码字记得补充能量呀~",
    "码字别停，我带着营养液补给来了！",
    "滴滴—您的营养液外卖已送达，请及时查收并爆更！",
    "这是你的营养液，快收下吧~",
    "营养液注入成功，更新能量条请拉满！",
    "营养液来啦~等更新哟~",
    "营养液来啦！给作者大大加油！",
    "给大大浇灌营养液，会长出万字大肥更咩？！",
    "床前明月光，更文上晋江，营养液浇灌，码字翻一番~",
    "喝了这{数}瓶营养液，明日再战三万三！",
    "你不更文，我怎么买文，我不买文，怎么会有营养液，你说咋办吧！",
    "轻轻地我走了，正如我轻轻地来，我挥一挥衣袖，砸下了一颗地雷",
    "请查收这个附带催更buff的地雷！",
    "营养液在手，加更有木有？！",
    "营养液+1！大大更新也+1！",
    "瓶瓶营养液，注入满满元气！",
    "我都抱着营养液来看你了，快把存稿君交出来！！！",
    "我用尽一生一世将你供养，愿营养液指引你前进的方向！",
    "将浅水炸弹投入存稿箱，会炸出好多好多存稿嘛？",
    "大大，这些营养液都给你！",
    "大大今天更新了吗？更了。营养液浇灌了吗？浇灌了。",
    "哼！！看，看在你更新的这么辛苦的份上，多给你浇些营养液！要，要加油哦！！！",
    "叮叮叮，您的营养液已到货，请更新查收！",
    "作者更文辛苦了，来一个地雷提提神吧！",
    "手动星星眼。多给你浇浇水，还请茁壮成长啊，小树苗。",
)

// Short count/verb shapes, written in normalized punctuation. A bare gift word ("地雷！") is never a template.
private val jinjiangGiftPatterns = listOf(
    "(?:前方高能!)?营养液加满",
    """\d*瓶?营养液已?灌溉(?:完成|成功)?""",
    """给(?:大大|作者)(?:灌溉|投喂|送)了?\d*瓶?营养液""",
    """灌溉营养液\+?\d*""",
    """营养液\+\d+""",
    """\d+瓶营养液""",
    """(?:大大快接住!)?(?:扔|投|砸)了(?:一|\d+)(?:颗|个|枚)?$GIFT_NAME""",
    "(?:一颗|一个|一枚)$GIFT_NAME(?:送上|奉上|砸向大大)?",
    "$GIFT_NAME(?:送上|奉上|砸向大大)",
    "(?:新的一天[,!。]?)?(?:加油码字吧|元气满满码字吧?)",
)

private val giftPunctuation = mapOf(
    '！' to '!', '，' to ',', '？' to '?', '～' to '~', '〜' to '~', '：' to ':', '；' to ';', '…' to '.',
    '“' to '"', '”' to '"', '‘' to '\'', '’' to '\'', '（' to '(', '）' to ')', '—' to '-', '－' to '-',
    '＋' to '+', '／' to '/',
)
private const val GIFT_BOUNDARY_CHARS = "!,?~:;.。、\"'()-"
private const val GIFT_BOUNDARY = """[!,?~:;.。、"'()\-]"""

/** Text without whitespace, punctuation unified and repeats collapsed; [starts] maps each char back to the original. */
private class GiftText(val text: String, val starts: IntArray)

private fun normalizeGift(original: String): GiftText {
    val text = StringBuilder()
    val starts = ArrayList<Int>()
    original.forEachIndexed { index, raw ->
        if (raw.isWhitespace()) return@forEachIndexed
        val char = giftPunctuation[raw] ?: raw
        if (char in GIFT_BOUNDARY_CHARS && text.isNotEmpty() && text.last() == char) return@forEachIndexed
        text.append(char)
        starts.add(index)
    }
    starts.add(original.length)
    return GiftText(text.toString(), starts.toIntArray())
}

private val giftMessageCore: String =
    jinjiangGiftMessages.map { message ->
        // Trailing punctuation is optional; {礼}/{数} become slots, everything else is literal.
        normalizeGift(message).text.trimEnd { it in GIFT_BOUNDARY_CHARS }
            .split("{礼}").joinToString(GIFT_NAME) { part ->
                part.split("{数}").joinToString("""\d*""") { if (it.isEmpty()) "" else Regex.escape(it) }
            }
    }.sortedByDescending { it.length }.joinToString("|")

private val giftCore: String = (listOf(giftMessageCore) + jinjiangGiftPatterns).joinToString("|")

private val pureGift = Regex("""^\d*(?:$giftCore)$GIFT_BOUNDARY*$""")
private val leadingGift = Regex("""^\d*(?:$giftCore)$GIFT_BOUNDARY+""")
private val trailingGift = Regex("""$GIFT_BOUNDARY(?:$giftCore)$GIFT_BOUNDARY*$""")
private val pureGiftMessage = Regex("""^\d*(?:$giftMessageCore)$GIFT_BOUNDARY*$""")

/**
 * With a gift icon: pure templates return empty; mixed comments lose only a template segment that is separated
 * by punctuation at the very start or end. Without an icon: only a whole text equal to a confirmed fixed message
 * is dropped (some readers post the messages without the icon). Anything else is kept as written.
 */
internal fun stripJinjiangGiftTemplate(original: String, hasGiftIcon: Boolean): String {
    var current = original.trim()
    if (!hasGiftIcon) return if (pureGiftMessage.matches(normalizeGift(current).text)) "" else current
    while (current.isNotEmpty()) {
        val normalized = normalizeGift(current)
        if (pureGift.matches(normalized.text)) return ""
        val leading = leadingGift.find(normalized.text)
        if (leading != null) {
            current = current.substring(normalized.starts[leading.range.last + 1]).trim()
            continue
        }
        // Keep the punctuation that ends the reader's own sentence.
        val trailing = trailingGift.find(normalized.text) ?: break
        current = current.substring(0, normalized.starts[trailing.range.first + 1]).trim()
    }
    return current
}

// Shown in place of comments from users who have not verified their real name; not reader content.
private const val JINJIANG_HIDDEN_NOTICE = "为营造更好的评论环境，网站要求发评必须进行实名认证"

internal fun parseJinjiangComments(html: String, bookId: String): List<ReaderComment> {
    val doc = Jsoup.parse(html)
    val rows = doc.select("div[id^=comment_][data-commentid]")
    if (rows.isEmpty()) {
        require("评论库" in doc.title() && doc.text().contains("暂无评论"))
        return emptyList()
    }
    var recognized = false
    val comments = rows.mapNotNull { row ->
        val id = row.attr("data-commentid")
        if (!id.matches(numericId) || row.id() != "comment_$id") return@mapNotNull null
        val header = row.selectFirst(".readtd > .tdtitle") ?: return@mapNotNull null
        val href = header.selectFirst("a[href*=onebook.php]")?.attr("href") ?: return@mapNotNull null
        if ("novelid=$bookId" !in href.substringAfter('?').split('&')) return@mapNotNull null
        val body = row.selectFirst(".readbody #mormalcomment_$id") ?: return@mapNotNull null
        recognized = true
        val hasGift = body.selectFirst("img[src*=nutrition_icon], img[src*=kingtickets]") != null
        val text = stripJinjiangGiftTemplate(body.text(), hasGift)
        if (text.none(Char::isLetterOrDigit) || text == "该评论已删除" || text.startsWith(JINJIANG_HIDDEN_NOTICE)) {
            return@mapNotNull null
        }
        ReaderComment(
            id, header.selectFirst(".redcommentreaderid")?.text().orEmpty().take(40), text.take(240),
            header.selectFirst(".redcommentchapter")?.attr("data-chapterid")?.toIntOrNull()?.takeIf { it > 0 },
            posted.find(header.text())?.groupValues?.get(1).orEmpty(),
        ) to hasGift
    }
    require(recognized)
    // Plain reader comments first, then gift comments that still carry reader text; stable within each group.
    return comments.distinctBy { it.first.id }.sortedBy { it.second }.take(3).map { it.first }
}

private fun JsonObject.field(name: String) = (get(name) as? JsonPrimitive)?.contentOrNull.orEmpty().trim()

internal fun parseQidianPosts(html: String, bookId: String): List<ReaderComment> {
    val script = requireNotNull(Jsoup.parse(html).getElementById("vite-plugin-ssr_pageContext"))
    val page = Json.parseToJsonElement(script.data()).jsonObject
        .getValue("pageContext").jsonObject.getValue("pageProps").jsonObject.getValue("pageData").jsonObject
    require(page.getValue("bookInfo").jsonObject.field("bookId") == bookId)
    val posts = page.getValue("seoBookCirclePost").jsonObject.getValue("bookCirclePostList").jsonArray
    return posts.mapNotNull { element ->
        val post = element.jsonObject
        val id = post.field("postId")
        if (!id.matches(numericId) || post.field("isJINGHUA") != "1") return@mapNotNull null
        val text = listOf(post.field("title"), post.field("circleReviewDesc"))
            .filter(String::isNotBlank).distinct().joinToString(" · ")
        if (text.none(Char::isLetterOrDigit) || promotion.containsMatchIn(text)) return@mapNotNull null
        ReaderComment(id, post.field("userName").take(40), text.take(240))
    }.distinctBy { it.id }.take(3)
}
