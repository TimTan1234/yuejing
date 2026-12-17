import com.yuejing.reader.core.source.*
import okhttp3.*
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.io.File
import java.io.IOException
import java.net.*
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlin.system.exitProcess

data class Sample(val host: String, val channel: String, val title: String, val author: String,
                  val baseline: Int, val start: Int = 0)

val samples = listOf(
    Sample("m.qidian.com", "男", "诡秘之主", "爱潜水的乌贼", 153),
    Sample("m.qidian.com", "男", "斗破苍穹", "天蚕土豆", 116),
    Sample("m.jjwxc.net", "女", "天官赐福", "墨香铜臭", 20),
    Sample("m.jjwxc.net", "女", "偷偷藏不住", "竹已", 15),
    Sample("h5.17k.com", "男", "全才相师", "水冷酒家", 28),
    Sample("h5.17k.com", "男", "修罗武神", "善良的蜜蜂", 6902, 17),
    Sample("www.xxsy.net", "女", "封心锁爱！重回2000当学霸", "伴树花开", 36),
    Sample("www.xxsy.net", "女", "亲子综艺上，豪门父母跪地求原谅", "云非非", 24),
    Sample("www.bqquge.org", "男", "诡秘之主", "爱潜水的乌贼", 1418),
    Sample("www.bqquge.org", "男", "都重生了谁考公务员啊", "柳岸花又明", 914),
    Sample("www.sswsk.com", "女", "天官赐福", "墨香铜臭", 244),
    Sample("www.sswsk.com", "女", "重生之人渣反派自救系统", "墨香铜臭", 81),
    Sample("m.bgnovel.com", "女", "重生七零，炮灰真千金当杠精改命", "这边的山", 175),
    Sample("m.bgnovel.com", "女", "穿越七十年代交换人生", "喜欢黄心菜的陈小凡", 108),
    Sample("m.hongxiu.com", "女", "春棠锦", "梵缺", 24),
    Sample("m.hongxiu.com", "女", "香归", "寂寞的清泉", 44),
)

// Only execute reviewed snapshots. Re-review scripts and destinations before changing hashes.
val packs = mapOf(
    "free" to "c0a616a36d1beb88cfdca1e8b399c52c1cbec404d13df1c285ed16e5ea8e03c9",
    "community" to "815dac0356a223bde01cf0734ebc4ef7ded05ece1bc8fd49928d79ff9df1e03f",
)
fun sources() = packs.flatMap { (pack, hash) ->
    val bytes = File("yuejing-$pack.json").readBytes()
    require(MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) } == hash)
    BookSourceJson.parse(bytes.decodeToString()).sources.map { it.source }
}.mapNotNull { s -> s.bookSourceUrl.toHttpUrlOrNull()?.host?.let { it to s } }.toMap()

class Budget(val host: String) : Interceptor {
    var reason = ""
    private var remaining = 40
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val url = request.url
        if (remaining-- <= 0) reason = "请求上限"
        if (reason.isNotEmpty() || !url.isHttps || url.host != host || url.port != 443)
            throw IOException("blocked")
        var response = chain.proceed(request)
        // Only follow same-origin GET redirects, never forward a POST body.
        repeat(3) {
            if (response.isRedirect && (request.method == "GET" || response.code in 301..303)) {
                val target = response.header("Location")?.let { response.request.url.resolve(it) }
                response.close()
                if (target == null || !target.isHttps || target.host != host || target.port != 443)
                    throw IOException("redirect")
                if (remaining-- <= 0) {
                    reason = "请求上限"
                    throw IOException("budget")
                }
                response = chain.proceed(request.newBuilder().get().url(target).build())
            }
        }
        if (response.code == 429) reason = "限流暂停"
        try {
            if (response.body?.source()?.request(4L * 1024 * 1024 + 1) == true)
                throw IOException("size")
        } catch (e: IOException) {
            response.close()
            throw e
        }
        return response
    }
}

fun client(budget: Budget) = OkHttpClient.Builder()
    .proxy(Proxy.NO_PROXY).followRedirects(false).retryOnConnectionFailure(false)
    .dns(object : Dns {
        override fun lookup(hostname: String) = Dns.SYSTEM.lookup(hostname).filter {
            it is Inet4Address && !it.isAnyLocalAddress && !it.isLoopbackAddress &&
                !it.isLinkLocalAddress && !it.isSiteLocalAddress && !it.isMulticastAddress &&
                !it.hostAddress.startsWith("0.") &&
                !(it.hostAddress.startsWith("100.") && it.address[1].toInt() in 64..127)
        }.ifEmpty { throw UnknownHostException() }
    })
    .callTimeout(20, TimeUnit.SECONDS).addInterceptor(budget).build()

private val number = Regex("""第\s*(\d+)\s*[章节页]""")
private val errorPage = Regex("404NotFound|页面不存在|章节不存在|访问过于频繁|请先登录|验证码|服务器错误", RegexOption.IGNORE_CASE)

data class Result(val stage: String, val status: String, val count: Int)

fun inspect(engine: SourceEngine, source: BookSource, sample: Sample): Result {
    var stage = "搜索"
    var count = 0
    fun review(reason: String) = Result(stage, reason, count)
    try {
        fun matches(name: String, author: String) = name.trim() == sample.title && author.trim() == sample.author
        val hit = engine.search(source, sample.title).firstOrNull { matches(it.name, it.author) }
            ?: return review("书名或作者未命中")
        stage = "详情"
        val detail = engine.bookDetail(source, hit.bookUrl)
        if (!matches(detail.name, detail.author)) return review("身份冲突")
        stage = "目录"
        val toc = engine.toc(source, detail).filterNot { it.isVolume }
        count = toc.size
        if (count <= sample.start + 2 || count < sample.baseline * 0.8) return review("目录缩减或不足")
        if (toc.distinctBy { it.url }.size != count) return review("重复链接")
        val chapters = toc.drop(sample.start).take(10).mapNotNull {
            number.find(it.title)?.groupValues?.get(1)?.toIntOrNull()
        }
        if (chapters.zipWithNext().any { (a,b) -> a > b }) return review("疑似倒序")
        val seen = mutableSetOf<String>()
        var early = 0
        val middle = maxOf(count / 2, sample.start + 2)
        for (i in (sample.start until minOf(sample.start + 5, middle)) + middle) {
            if (early == 2 && i != middle) continue
            stage = "正文第${i + 1}项"
            val body = engine.content(source, detail, toc[i], toc.getOrNull(i+1)?.url)
                .filterNot { it.isWhitespace() }
            if (errorPage.containsMatchIn(body)) return review("疑似错误页")
            if (body.length < 100) {
                if (i == middle) return review("中段过短")
                continue
            }
            if (!seen.add(body)) return review("正文重复")
            if (i != middle) early++
        }
        return if (early == 2) Result("正文", "通过", count) else review("开头样本不足")
    } catch (e: Exception) {
        val causes = generateSequence<Throwable>(e) { it.cause }.toList()
        val http = causes.filterIsInstance<SourceHttpException>().firstOrNull()
        return review(when {
            http != null -> "HTTP ${http.code}"
            causes.any { it is java.io.InterruptedIOException } -> "超时"
            causes.any { it is UnknownHostException } -> "域名解析异常"
            causes.any { it is javax.net.ssl.SSLException } -> "TLS 异常"
            causes.any { it is IOException } -> "网络或请求限制"
            else -> "解析异常"
        })
    }
}

fun main(args: Array<String>) {
    val rules = sources()
    require(args.all { it in rules }) { "只能指定已审核的站点" }
    var failed = false
    println("# 书源抽测 ${java.time.Instant.now()}")
    println("详情身份可能沿用搜索字段。免费包仅测开放章节，BG 按页计数。")
    println("|频道|站点|书名|阶段|结果|目录/基准|毫秒|")
    println("|---|---|---|---|---|---|---|")
    for ((host, group) in samples.groupBy { it.host }) {
        if (args.isNotEmpty() && host !in args) continue
        val budget = Budget(host)
        val http = client(budget)
        for (sample in group) {
            val start = System.nanoTime()
            val result = inspect(SourceEngine(http), rules.getValue(host), sample)
            val status = budget.reason.ifEmpty { result.status }
            if (status != "通过") failed = true
            println("|${sample.channel}|$host|${sample.title}|${result.stage}|$status|${result.count}/${sample.baseline}|${(System.nanoTime()-start)/1000000}|")
        }
        http.dispatcher.executorService.shutdown()
        http.connectionPool.evictAll()
    }
    if (failed) exitProcess(1)
}
