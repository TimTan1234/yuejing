package com.yuejing.reader.feature.library.telegram

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.yuejing.reader.core.data.telegram.TelegramBook
import com.yuejing.reader.core.data.telegram.TelegramBotDetail
import com.yuejing.reader.core.data.telegram.TelegramBotResult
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
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import javax.inject.Inject

internal enum class Operation { CONNECT, CHANNEL, SEARCH, DETAIL, DOWNLOAD, POST }

internal data class TelegramUiState(
    val connection: TelegramConnection,
    val query: String = "",
    val channelsEnabled: Boolean = true,
    val botEnabled: Boolean = false,
    val results: TelegramResults? = null,
    val botResults: List<TelegramBotResult>? = null,
    val botProblem: TelegramProblem? = null,
    val botDetail: TelegramBotDetail? = null,
    val operation: Operation? = null,
    val problem: TelegramProblem? = null,
    val activeKey: String? = null,
    val progress: TelegramProgress? = null,
    val imported: Map<String, TelegramImport> = emptyMap(),
    val postLink: String? = null,
) {
    val busy get() = operation != null
    val canPickResult get() = !busy || operation == Operation.SEARCH
    val searchChannels get() = channelsEnabled && connection.channels.isNotEmpty()
    val canSearch get() = connection.step == TelegramStep.READY && query.isNotBlank() && (searchChannels || botEnabled)

    fun withoutResults() = copy(results = null, botResults = null, botDetail = null, botProblem = null, problem = null)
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
                    mutable.update { it.withoutResults().copy(connection = connection) }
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
        if (!state.value.busy) mutable.update { it.withoutResults().copy(query = query.take(100)) }
    }

    fun setBotEnabled(enabled: Boolean) {
        if (state.value.busy || state.value.connection.step != TelegramStep.READY) return
        mutable.update { it.withoutResults().copy(botEnabled = enabled) }
    }

    fun toggleChannels() {
        if (state.value.busy || state.value.connection.channels.isEmpty()) return
        mutable.update { it.withoutResults().copy(channelsEnabled = !it.channelsEnabled) }
    }

    fun search(more: Boolean = false) {
        val current = state.value
        if (!current.canSearch || current.botDetail != null) return
        val previous = if (more) current.results?.takeIf { it.hasMore } ?: return else null
        run(Operation.SEARCH) {
            if (!more) mutable.update { it.withoutResults() }
            coroutineScope {
                if (current.searchChannels) launch {
                    searchSource(bot = false) {
                        val result = library.search(current.query, previous)
                        currentCoroutineContext().ensureActive()
                        mutable.update { it.copy(results = result) }
                    }
                }
                // Channel pagination must never send a second query to the bot.
                if (current.botEnabled && !more) launch {
                    searchSource(bot = true) {
                        val books = library.searchBot(current.query)
                        currentCoroutineContext().ensureActive()
                        mutable.update { it.copy(botResults = books) }
                    }
                }
            }
        }
    }

    private suspend fun searchSource(bot: Boolean, action: suspend () -> Unit) {
        try {
            action()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            currentCoroutineContext().ensureActive()
            val problem = (e as? TelegramException)?.problem ?: TelegramProblem.REQUEST
            mutable.update { if (bot) it.copy(botProblem = problem) else it.copy(problem = problem) }
        }
    }

    fun detail(result: TelegramBotResult) {
        val current = state.value
        if (!current.botEnabled || result !in current.botResults.orEmpty() || current.botDetail != null) return
        stopSearching()
        run(Operation.DETAIL) {
            mutable.update { it.copy(activeKey = result.key) }
            val detail = library.botDetail(result)
            currentCoroutineContext().ensureActive()
            mutable.update { it.copy(botDetail = detail) }
        }
    }

    fun closeDetail() {
        if (!state.value.busy) mutable.update { it.copy(botDetail = null, problem = null) }
    }

    fun downloadBot() {
        val detail = state.value.botDetail ?: return
        if (!state.value.botEnabled || !detail.canDownload) return
        download(detail.result.key) { library.downloadBot(detail, it) }
    }

    fun download(book: TelegramBook) {
        stopSearching()
        download(book.key) { library.download(book, it) }
    }

    private fun download(key: String, fetch: suspend ((TelegramProgress) -> Unit) -> TelegramImport) = run(Operation.DOWNLOAD) {
        val context = currentCoroutineContext()
        mutable.update { it.copy(activeKey = key, progress = TelegramProgress(0)) }
        val result = fetch { progress ->
            mutable.update { if (context.isActive) it.copy(progress = progress) else it }
        }
        context.ensureActive()
        mutable.update { it.copy(imported = it.imported + (key to result), botDetail = null) }
    }

    fun post(book: TelegramBook) {
        stopSearching()
        run(Operation.POST) {
            val url = library.postLink(book)
            currentCoroutineContext().ensureActive()
            mutable.update { it.copy(postLink = url) }
        }
    }

    fun postOpened(success: Boolean) {
        mutable.update { it.copy(postLink = null, problem = if (success) null else TelegramProblem.UNAVAILABLE) }
    }

    fun cancel() {
        job?.cancel()
        job = null
        clearOperation()
    }

    // A source that has already answered can be used while the other one is still pending.
    private fun stopSearching() {
        if (state.value.operation == Operation.SEARCH) cancel()
    }

    fun leave() {
        val current = state.value
        if (current.progress?.importing != true &&
            current.operation in setOf(Operation.DOWNLOAD, Operation.SEARCH, Operation.DETAIL, Operation.POST)
        ) cancel()
        mutable.update {
            if (it.botEnabled) it.withoutResults().copy(
                postLink = null, query = "", botEnabled = false, channelsEnabled = true, imported = emptyMap(),
            ) else it.copy(postLink = null, channelsEnabled = true)
        }
    }

    private fun clearOperation() {
        mutable.update { it.copy(operation = null, activeKey = null, progress = null) }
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
