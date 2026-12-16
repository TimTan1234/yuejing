package com.yuejing.reader.feature.reader

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ReaderLayoutRequestsTest {
    @Test
    fun jumpWaitsForPreloadEvenWhenOriginalCallerLeaves() = runBlocking {
        val requests = ReaderLayoutRequests<Int, String?>(this)
        val result = CompletableDeferred<String>()
        val preload = async(start = CoroutineStart.UNDISPATCHED) {
            requests.await(4) { result.await() }
        }
        val jump = async(start = CoroutineStart.UNDISPATCHED) {
            requests.await(4) { error("duplicate layout") }
        }
        preload.cancelAndJoin()
        result.complete("chapter")
        assertEquals("chapter", jump.await())
    }

    @Test
    fun cancelledConfigCannotRemoveItsReplacement() = runBlocking {
        val requests = ReaderLayoutRequests<Int, String>(this)
        val old = async(start = CoroutineStart.UNDISPATCHED) {
            requests.await(4) { CompletableDeferred<String>().await() }
        }
        requests.cancelAll()
        val result = CompletableDeferred<String>()
        val replacement = async(start = CoroutineStart.UNDISPATCHED) {
            requests.await(4) { result.await() }
        }
        old.join()
        assertTrue(old.isCancelled)
        val jump = async(start = CoroutineStart.UNDISPATCHED) {
            requests.await(4) { error("replacement lost") }
        }
        result.complete("new")
        assertEquals("new", replacement.await())
        assertEquals("new", jump.await())
    }

    @Test
    fun failedLayoutCanBeRetried() = runBlocking {
        val requests = ReaderLayoutRequests<Int, String?>(this)
        assertEquals(null, requests.await(4) { null })
        assertEquals("retry", requests.await(4) { "retry" })
    }
}
