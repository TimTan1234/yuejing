import kotlin.test.*
import okhttp3.*
import okhttp3.ResponseBody.Companion.toResponseBody
import com.yuejing.reader.core.source.SourceEngine

class MonitorTest {
    @Test fun inventory() {
        // 8 sampled sites plus 15 hosts from the owner-added Yiove entries, which have no samples and are never executed.
        assertEquals(23, sources().size)
        assertTrue(samples.groupBy { it.host }.keys.all { it in sources() })
        assertEquals(8, samples.groupBy { it.host }.size)
        assertTrue(samples.groupBy { it.host }.values.all { it.size == 2 })
    }

    private fun runCase(author: String = "爱潜水的乌贼", reverse: Boolean = false,
                        body: (String) -> String = { it.repeat(100) }): String {
        val sample = samples.first().copy(baseline = 8)
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            val path = chain.request().url.encodedPath
            val html = when {
                path.startsWith("/so/") -> """<a data-bid="1" href="/chapter/1"><h2>诡秘之主</h2><p class="searchBookAuthor">$author</p></a>"""
                path.startsWith("/book/") -> """<a href="/catalog/1">目录</a>"""
                path.startsWith("/catalog/") -> (1..8).joinToString("") {
                    """<div class="y-list__item"><a data-cid="$it" href="/read/$it"><h2>第${if(reverse) 9-it else it}章</h2><span>免费</span></a></div>"""
                }
                else -> """<main class="content"><p>${body(path)}</p></main>"""
            }
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(200).message("OK").body(html.toResponseBody()).build()
        }.build()
        return try {
            inspect(SourceEngine(http), sources().getValue(sample.host), sample).status
        } finally {
            http.dispatcher.executorService.shutdown()
        }
    }

    @Test fun wrongAuthor() = assertEquals("书名或作者未命中", runCase("其他作者"))
    @Test fun reverse() = assertEquals("疑似倒序", runCase(reverse = true))
    @Test fun fake404() = assertEquals("疑似错误页", runCase { "404 Not Found" })
    @Test fun duplicate() = assertEquals("正文重复", runCase { "文".repeat(200) })
    @Test fun notice() = assertEquals("通过", runCase { if(it.endsWith("/1")) "公告" else it.repeat(100) })
    @Test fun timeout() = assertEquals("超时", runCase { throw java.net.SocketTimeoutException() })
}
