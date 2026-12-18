package com.yuejing.reader.core.data.telegram

import com.yuejing.reader.core.data.ImportedLocalBook
import com.yuejing.reader.core.parser.ParseException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.drinkless.tdlib.TdApi
import java.io.File
import java.io.IOException

data class TelegramImport(val bookId: String, val reused: Boolean)
data class TelegramProgress(val bytes: Long, val importing: Boolean = false, val total: Long? = null)

private suspend fun TdTransport.verifyDocument(book: TelegramBook): TdApi.File {
    if (authorization.value !is TdApi.AuthorizationStateReady) fail(TelegramProblem.AUTH_REQUIRED)
    when (val source = book.source) {
        is TelegramChannel -> checkMembership(source)
        is SosdBot -> if (resolveBot(source.id) != source) fail(TelegramProblem.CHANGED)
    }
    val message = request(TdApi.GetMessage(book.source.id, book.messageId))
    if (!message.canBeSaved || !request(TdApi.GetMessageProperties(book.source.id, book.messageId)).canBeSaved) {
        fail(TelegramProblem.PROTECTED)
    }
    if (message.asBook(book.source) != book) fail(TelegramProblem.CHANGED)
    return (message.content as TdApi.MessageDocument).document.document
}

private suspend fun TdTransport.download(book: TelegramBook, progress: (TelegramProgress) -> Unit): String {
    var file = request(TdApi.DownloadFile(book.fileId, 16, 0, book.bytes, false))
    while (true) {
        if (file.id != book.fileId || file.size != book.bytes || file.remote?.uniqueId.orEmpty() != book.uniqueId) {
            fail(TelegramProblem.CHANGED)
        }
        val local = file.local ?: fail(TelegramProblem.DOWNLOAD)
        if (local.isDownloadingCompleted) return local.path
        if (!local.isDownloadingActive) fail(TelegramProblem.DOWNLOAD)
        progress(TelegramProgress(local.downloadedSize.coerceIn(0L, book.bytes)))
        delay(400)
        // GetFile consults TDLib's local state. No chat-wide update stream is kept by the UI.
        file = request(TdApi.GetFile(book.fileId))
    }
}

internal suspend fun TdTransport.importBook(
    book: TelegramBook,
    store: TelegramStore,
    progress: (TelegramProgress) -> Unit,
    import: suspend (File, String) -> ImportedLocalBook,
): TelegramImport {
    val file = verifyDocument(book)
    val cached = file.local.isDownloadingCompleted
    if (store.staging.usableSpace < book.bytes * (if (cached) 1 else 2) + 8L * 1024 * 1024) {
        fail(TelegramProblem.STORAGE)
    }
    var complete = cached
    try {
        val path = if (cached) file.local.path else {
            withTimeoutOrNull(300_000) { download(book, progress) } ?: fail(TelegramProblem.TIMEOUT)
        }
        complete = true
        progress(TelegramProgress(book.bytes))
        return store.stage(path, book) { tmp ->
            // A channel may have edited the message or restricted saving during transfer.
            verifyDocument(book)
            currentCoroutineContext().ensureActive()
            progress(TelegramProgress(book.bytes, importing = true))
            // Once installation starts, let the file move and Room transaction finish together.
            // A cancelled caller must not delete a book file after its row has been committed.
            val installed = withContext(NonCancellable) { import(tmp, book.name) }
            TelegramImport(installed.bookId, installed.reusedTitle != null)
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: TelegramException) {
        throw e
    } catch (_: ParseException) {
        fail(TelegramProblem.INVALID_FILE)
    } catch (_: IOException) {
        fail(TelegramProblem.STORAGE)
    } catch (_: Exception) {
        fail(TelegramProblem.IMPORT)
    } finally {
        // Never unlink a TDLib path ourselves. Cleanup must not mask a successful Room commit.
        withContext(NonCancellable) {
            if (!complete) cleanup(TdApi.CancelDownloadFile(book.fileId, false))
            if (!cached || file.local.canBeDeleted) cleanup(TdApi.DeleteFile(book.fileId))
        }
    }
}

private suspend fun TdTransport.cleanup(function: TdApi.Function<TdApi.Ok>) {
    try {
        withTimeoutOrNull(2_000) { request(function) }
    } catch (_: Exception) {
        // A closed client can no longer accept requests. Logout also removes its private tree.
    }
}
