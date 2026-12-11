package com.yuejing.reader

import android.app.Application
import com.yuejing.reader.core.data.AutomaticCoverScheduler
import com.yuejing.reader.core.data.BookSourceRepository
import com.yuejing.reader.core.data.OnlineBookRepository
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

@HiltAndroidApp
class YueJingApplication : Application() {
    @Inject
    lateinit var bookSources: BookSourceRepository

    @Inject
    lateinit var onlineBooks: OnlineBookRepository

    @Inject
    lateinit var automaticCovers: AutomaticCoverScheduler

    override fun onCreate() {
        super.onCreate()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        scope.launch { runQuietly { automaticCovers.run() } }
        scope.launch { runQuietly { onlineBooks.checkUpdates(false) } }
        scope.launch {
            runQuietly { bookSources.ensureBuiltinSources() }
            runQuietly { bookSources.refreshDueSubscriptions() }
        }
    }

    private suspend fun runQuietly(block: suspend () -> Unit) {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Startup maintenance is best-effort and must never crash the app.
        }
    }
}
