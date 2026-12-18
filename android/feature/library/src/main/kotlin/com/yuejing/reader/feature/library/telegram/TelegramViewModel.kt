package com.yuejing.reader.feature.library.telegram

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.yuejing.reader.core.data.telegram.TelegramBook
import com.yuejing.reader.core.data.telegram.TelegramConnection
import com.yuejing.reader.core.data.telegram.TelegramException
import com.yuejing.reader.core.data.telegram.TelegramImport
import com.yuejing.reader.core.data.telegram.TelegramLibrary
import com.yuejing.reader.core.data.telegram.TelegramProblem
import com.yuejing.reader.core.data.telegram.TelegramProgress
import com.yuejing.reader.core.data.telegram.TelegramRepository
import com.yuejing.reader.core.data.telegram.TelegramResults
import com.yuejing.reader.core.data.telegram.TelegramStep
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import javax.inject.Inject

internal enum class Operation { CONNECT, CHANNEL, SEARCH, DOWNLOAD, POST }

internal data class TelegramUiState(
    val connection: TelegramConnection,
    val query: String = "",
    val results: TelegramResults? = null,
    val operation: Operation? = null,
    val problem: TelegramProblem? = null,
    val downloading: String? = null,
    val progress: TelegramProgress? = null,
    val imported: Map<String, TelegramImport> = emptyMap(),
    val postLink: String? = null,
) {
    val busy get() = operation != null
}

@HiltViewModel
internal class TelegramViewModel @Inject constructor(repository: TelegramRepository) : ViewModel() {
    val page = TelegramController(repository, viewModelScope)
}

/** All commands run on the view model's main scope. Only progress callbacks arrive on IO. */
internal class TelegramController(private val library: TelegramLibrary, private val scope: CoroutineScope) {
    private val mutable = MutableStateFlow(TelegramUiState(library.connection.value))
    val state = mutable.asStateFlow()
    private var job: Job? = null

    init {
        scope.launch {
            library.connection.collect { connection ->
                val previous = state.value.connection
                if (previous == connection) return@collect
                if (previous.step == TelegramStep.READY && connection.step != TelegramStep.READY) {
                    cancel()
                    mutable.value = TelegramUiState(connection)
                } else {
                    mutable.update { it.copy(connection = connection, results = null, problem = null) }
                }
            }
        }
        open()
    }

    fun open() = run(Operation.CONNECT) { library.open() }

    fun configure(id: String, hash: String) = run(Operation.CONNECT) { library.configure(id, hash) }

    fun submit(step: TelegramStep, input: String) = run(Operation.CONNECT) { library.authenticate(step, input) }

    fun logout() = run(Operation.CONNECT) { library.logout() }

    fun addChannel(input: String) = run(Operation.CHANNEL) { library.addChannel(input) }

    fun removeChannel(id: Long) = run(Operation.CHANNEL) { library.removeChannel(id) }

    fun edit(query: String) {
        if (state.value.operation == Operation.SEARCH) cancel()
        if (!state.value.busy) mutable.update { it.copy(query = query.take(100), results = null, problem = null) }
    }

    fun search(more: Boolean = false) {
        val current = state.value
        if (current.query.isBlank() || current.connection.channels.isEmpty()) return
        val previous = if (more) current.results?.takeIf { it.hasMore } ?: return else null
        run(Operation.SEARCH) {
            mutable.update { it.copy(results = previous) }
            val result = library.search(current.query, previous)
            currentCoroutineContext().ensureActive()
            mutable.update { it.copy(results = result) }
        }
    }

    fun download(book: TelegramBook) = run(Operation.DOWNLOAD) {
        val context = currentCoroutineContext()
        mutable.update { it.copy(downloading = book.key, progress = TelegramProgress(0)) }
        val result = library.download(book) { progress ->
            mutable.update { if (context.isActive) it.copy(progress = progress) else it }
        }
        context.ensureActive()
        mutable.update { it.copy(imported = it.imported + (book.key to result)) }
    }

    fun post(book: TelegramBook) = run(Operation.POST) {
        val url = library.postLink(book)
        currentCoroutineContext().ensureActive()
        mutable.update { it.copy(postLink = url) }
    }

    fun postOpened(success: Boolean) {
        mutable.update { it.copy(postLink = null, problem = if (success) null else TelegramProblem.UNAVAILABLE) }
    }

    fun cancel() {
        job?.cancel()
        job = null
        clearOperation()
    }

    fun leave() {
        val current = state.value
        if (current.progress?.importing != true &&
            current.operation in setOf(Operation.DOWNLOAD, Operation.SEARCH, Operation.POST)
        ) cancel()
        mutable.update { it.copy(postLink = null) }
    }

    private fun clearOperation() {
        mutable.update { it.copy(operation = null, downloading = null, progress = null) }
    }

    private fun run(operation: Operation, action: suspend () -> Unit) {
        if (state.value.busy) return
        mutable.update { it.copy(operation = operation, problem = null) }
        job = scope.launch {
            try {
                action()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                currentCoroutineContext().ensureActive()
                mutable.update { it.copy(problem = (e as? TelegramException)?.problem ?: TelegramProblem.REQUEST) }
            } finally {
                // cancel() already cleared the old request. Its completion must not clear a replacement.
                if (isActive) clearOperation()
            }
        }
    }
}
