package com.yuejing.reader

import android.app.Application
import com.yuejing.reader.core.data.BookSourceRepository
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

    override fun onCreate() {
        super.onCreate()
        CoroutineScope(SupervisorJob() + Dispatchers.Default).launch {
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
            // Source startup work is best-effort and must never crash the app.
        }
    }
}
