package com.yuejing.reader.core.data.telegram

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeoutOrNull
import org.drinkless.tdlib.TdApi

internal const val MAX_BOOK_BYTES = 64L * 1024 * 1024
private const val MAX_PAGES = 5

data class TelegramBook(
    val source: TelegramSource,
    val messageId: Long,
    val name: String,
    val bytes: Long,
    internal val fileId: Int,
    internal val uniqueId: String,
) {
    val key: String get() = uniqueId.ifBlank { "local:$fileId" }
    val format: String get() = name.substringAfterLast('.').uppercase()
}

data class TelegramResults(
    val query: String,
    val books: List<TelegramBook>,
    val failures: Map<Long, TelegramProblem>,
    internal val cursors: Map<Long, Long>,
    internal val page: Int,
) {
    val hasMore: Boolean get() = cursors.isNotEmpty() && page < MAX_PAGES
}

private val forbiddenName = Regex("""[/\\\p{Cc}\p{Cf}]""")
private val punctuation = Regex("""[\s\p{Z}\p{P}]""")

internal fun TdApi.Message.asBook(source: TelegramSource): TelegramBook? {
    when (source) {
        is TelegramChannel -> if (!isChannelPost) return null
        is SosdBot -> if (!isBotReply(source)) return null
    }
    if (chatId != source.id || id <= 0 || !canBeSaved || selfDestructType != null ||
        autoDeleteIn > 0 || restrictionInfo != null
    ) return null
    val doc = (content as? TdApi.MessageDocument)?.document ?: return null
    val name = doc.fileName?.trim() ?: return null
    if (name.length !in 5..255 || name.substringBeforeLast('.').isBlank() || forbiddenName.containsMatchIn(name) ||
        name.substringAfterLast('.', "").lowercase() !in setOf("txt", "epub")
    ) return null
    val file = doc.document ?: return null
    if (file.id <= 0 || file.size !in 1..MAX_BOOK_BYTES) return null
    if (file.local?.canBeDownloaded != true && file.local?.isDownloadingCompleted != true) return null
    return TelegramBook(source, id, name, file.size, file.id, file.remote?.uniqueId.orEmpty())
}

private fun String.searchText(): String = lowercase().replace(punctuation, "")

private fun TelegramBook.rank(term: String): Int {
    val title = name.substringBeforeLast('.').searchText()
    return when {
        title == term -> 0
        title.startsWith(term) -> 1
        term in title -> 2
        else -> 3 // Telegram matched the caption.
    }
}

private class ChannelPage(
    val channel: TelegramChannel,
    val books: List<TelegramBook> = emptyList(),
    val next: Long = 0,
    val failure: TelegramProblem? = null,
)

private suspend fun TdTransport.searchPage(channel: TelegramChannel, query: String, cursor: Long): ChannelPage {
    return try {
        val result = withTimeoutOrNull(12_000) {
            checkMembership(channel)
            request(TdApi.SearchChatMessages(channel.id, null, query, null, cursor, 0, 20, TdApi.SearchMessagesFilterDocument()))
        } ?: fail(TelegramProblem.TIMEOUT)
        val next = result.nextFromMessageId.takeIf { it > 0 && (cursor == 0L || it < cursor) } ?: 0L
        ChannelPage(channel, result.messages.mapNotNull { it.asBook(channel) }, next)
    } catch (e: TelegramException) {
        ChannelPage(channel, failure = e.problem)
    }
}

internal suspend fun TdTransport.searchBooks(
    channels: List<TelegramChannel>,
    input: String,
    previous: TelegramResults? = null,
): TelegramResults = coroutineScope {
    val query = input.trim()
    if (query.length !in 1..100 || channels.isEmpty()) fail(TelegramProblem.REQUEST)
    if (previous != null && (!previous.hasMore || previous.query != query)) fail(TelegramProblem.REQUEST)
    val pending = channels.filter { previous == null || it.id in previous.cursors }
    val pages = mutableListOf<ChannelPage>()
    for (batch in pending.chunked(2)) {
        currentCoroutineContext().ensureActive()
        pages += batch.map { channel ->
            async { searchPage(channel, query, previous?.cursors?.get(channel.id) ?: 0L) }
        }.awaitAll()
        if (pages.any { it.failure == TelegramProblem.RATE_LIMIT || it.failure == TelegramProblem.AUTH_REQUIRED }) break
    }
    if (pages.none { it.failure == null }) {
        fail(pages.firstOrNull { it.failure == TelegramProblem.RATE_LIMIT }?.failure
            ?: pages.firstOrNull()?.failure ?: TelegramProblem.REQUEST)
    }
    val term = query.searchText()
    val books = (previous?.books.orEmpty() + pages.flatMap { it.books })
        .sortedBy { it.rank(term) }
        .distinctBy { it.key }
    TelegramResults(
        query, books,
        previous?.failures.orEmpty() + pages.mapNotNull { page -> page.failure?.let { page.channel.id to it } },
        pages.filter { it.next > 0 }.associate { it.channel.id to it.next },
        (previous?.page ?: 0) + 1,
    )
}
