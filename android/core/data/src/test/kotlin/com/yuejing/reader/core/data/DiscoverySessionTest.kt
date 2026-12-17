package com.yuejing.reader.core.data

import java.io.IOException
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.*
import okhttp3.*
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import kotlin.test.*

class DiscoverySessionTest {
    @get:Rule val temp = TemporaryFolder()

    // Fake ciphertext never contains the generated session value.
    private val vault = mutableMapOf<String, String>()
    private fun api(client: OkHttpClient) = DiscoveryInsights("https://example.invalid", temp.root,
        { plain -> UUID.randomUUID().toString().also { vault[it] = plain } }, vault::get, client)

    private fun Interceptor.Chain.reply(status: Int) = Response.Builder().request(request())
        .protocol(Protocol.HTTP_1_1).message("test").code(status).body("{}".toResponseBody()).build()

    @Test fun onlyUnauthorizedClearsSavedSession() = runBlocking {
        var code = 0
        val client = OkHttpClient.Builder().addInterceptor {
            if (code == 0) throw IOException()
            it.reply(code)
        }.build()
        assertTrue(api(client).connect(UUID.randomUUID().toString()))
        val restored = api(client)
        for (status in listOf(0, 429, 401)) {
            code = status
            assertFailsWith<IOException> { restored.load("usage", emptyMap()) }
            assertEquals(status != 401, api(client).connected)
        }
        assertTrue(restored.rejected)
    }

    @Test fun lateUnauthorizedCannotClearNewSession() = runBlocking {
        val entered = CompletableDeferred<Unit>()
        val release = CountDownLatch(1)
        val api = api(OkHttpClient.Builder().addInterceptor {
            entered.complete(Unit)
            release.await(5, TimeUnit.SECONDS)
            it.reply(401)
        }.build())
        assertTrue(api.connect(UUID.randomUUID().toString()))
        val old = async { api.catalog(CatalogQuery("fanqie")) }
        withTimeout(5000) { entered.await() }
        api.disconnect()
        assertTrue(api.connect(UUID.randomUUID().toString()))
        release.countDown()
        assertFailsWith<CancellationException> { old.await() }
        assertTrue(api.connected)
    }

    @Test fun recommendationsOnlySendThreeIdsOnceAndKeepTitlesLocal() = runBlocking {
        val bodies = mutableListOf<String>()
        val service = api(OkHttpClient.Builder().addInterceptor {
            val buffer = okio.Buffer()
            it.request().body!!.writeTo(buffer)
            bodies += buffer.readUtf8()
            it.reply(200)
        }.build())
        val ids = (1..5).map { "fanqie:$it" }
        assertTrue(service.recommendations(ids).isEmpty())
        assertTrue(bodies.isEmpty())
        assertTrue(service.connect(UUID.randomUUID().toString()))
        repeat(2) { service.recommendations(ids) }
        assertEquals(3, bodies.size)
        assertTrue(bodies.all { "prefetch" in it })
        service.catalog(CatalogQuery("fanqie", action = "like", id = "1", title = "仅本机"))
        assertFalse("title" in bodies.last())
    }
}
