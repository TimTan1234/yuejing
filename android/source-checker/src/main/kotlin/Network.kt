package com.yuejing.checker

import okhttp3.Dns
import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.Response
import okhttp3.OkHttpClient
import okhttp3.ResponseBody.Companion.toResponseBody
import java.io.IOException
import java.net.InetAddress
import java.net.Proxy
import java.util.concurrent.TimeUnit

class Stop(val reason: String) : IOException(reason)

internal fun publicAddress(ip: InetAddress): Boolean {
    if (ip.isAnyLocalAddress || ip.isLinkLocalAddress || ip.isLoopbackAddress ||
        ip.isMulticastAddress || ip.isSiteLocalAddress) return false
    val b = ip.address.map { it.toInt() and 255 }
    if (b.size == 16) return b[0] in 32..63 &&
        !(b[0] == 32 && (b[1] == 2 || b[1] == 1 && (b[2] < 2 || b[2] == 13 && b[3] == 184)))
    return b[0] in 1..223 && !(b[0] == 100 && b[1] in 64..127) &&
        !(b[0] == 198 && b[1] in 18..19) && !(b[0] == 192 && b[1] == 0)
}

// One worker per host, shared limits for both books. No retries after rate limiting.
class Budget(private val host: String) {
    var requests = 0
        private set
    var bytes = 0L
        private set
    var paused = false
        private set
    private val deadline = System.nanoTime() + TimeUnit.MINUTES.toNanos(5)

    fun client(base: OkHttpClient): OkHttpClient = base.newBuilder()
        .proxy(Proxy.NO_PROXY)
        .dns(object : Dns {
            override fun lookup(hostname: String): List<InetAddress> {
                if (hostname != host) throw Stop("域名未批准")
                val addresses = Dns.SYSTEM.lookup(hostname)
                if (addresses.any { !publicAddress(it) }) throw Stop("地址未批准")
                return addresses
            }
        })
        .retryOnConnectionFailure(false)
        .followRedirects(false)
        .followSslRedirects(false)
        .callTimeout(25, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .addInterceptor(::fetch).build()

    private fun allowed(url: HttpUrl) = url.isHttps && url.port == 443 && url.host == host &&
        url.username.isEmpty() && url.password.isEmpty()

    private fun fetch(chain: Interceptor.Chain): Response {
        var request = chain.request()
        if (!allowed(request.url) || request.headers.names().any { it !in setOf("User-Agent", "Content-Type") }) {
            throw Stop("请求未批准")
        }
        repeat(4) {
            if (paused || requests >= 40 || System.nanoTime() > deadline) throw Stop("本站已暂停")
            requests++
            chain.proceed(request).use { response ->
                if (response.code == 429) paused = true
                if (response.isRedirect) {
                    // Search forms may POST then redirect to a relative result page.
                    val next = response.header("Location")?.let(request.url::resolve)
                    if (next == null || !allowed(next)) throw Stop("重定向待核查")
                    request = request.newBuilder().url(next).apply {
                        if (response.code !in listOf(307, 308)) get().removeHeader("Content-Type")
                    }.build()
                    return@repeat
                }
                if (!response.isSuccessful) throw Stop("HTTP ${response.code}")
                val body = response.body ?: throw Stop("无响应内容")
                // OkHttp application interceptors see the uncompressed stream.
                if (body.source().request(4L * 1024 * 1024 + 1)) throw Stop("响应过大")
                val content = body.source().readByteArray()
                bytes += content.size
                return response.newBuilder().body(content.toResponseBody(body.contentType())).build()
            }
        }
        throw Stop("重定向过多")
    }
}
