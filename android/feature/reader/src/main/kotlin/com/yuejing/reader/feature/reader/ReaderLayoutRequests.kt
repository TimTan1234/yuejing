package com.yuejing.reader.feature.reader

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async

/** Main-thread confined. A foreground jump can join a preload without owning its lifetime. */
internal class ReaderLayoutRequests<K, V>(private val scope: CoroutineScope) {
    private class Request<V>(val result: Deferred<V>, var waiters: Int = 0)
    private val pending = mutableMapOf<K, Request<V>>()

    suspend fun await(key: K, load: suspend () -> V): V {
        val request = pending.getOrPut(key) {
            Request(scope.async(start = CoroutineStart.LAZY) { load() })
        }
        request.waiters++
        try {
            return request.result.await()
        } finally {
            request.waiters--
            if (request.waiters == 0 && pending[key] === request) {
                pending.remove(key)
                request.result.cancel()
            }
        }
    }

    fun cancelAll() {
        val obsolete = pending.values.toList()
        pending.clear()
        obsolete.forEach { it.result.cancel() }
    }
}
