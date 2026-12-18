package com.yuejing.reader.core.data.telegram

import android.content.Context
import android.os.Build
import com.yuejing.reader.core.data.BookImportRepository
import com.yuejing.reader.core.data.CredentialCipher
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.drinkless.tdlib.TdApi
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

interface TelegramLibrary {
    val connection: StateFlow<TelegramConnection>
    suspend fun open()
    suspend fun configure(id: String, hash: String)
    suspend fun authenticate(step: TelegramStep, input: String)
    suspend fun logout()
    suspend fun addChannel(input: String)
    suspend fun removeChannel(channelId: Long)
    suspend fun search(input: String, previous: TelegramResults? = null): TelegramResults
    suspend fun searchBot(input: String): List<TelegramBotResult>
    suspend fun botDetail(result: TelegramBotResult): TelegramBotDetail
    suspend fun downloadBot(detail: TelegramBotDetail, progress: (TelegramProgress) -> Unit): TelegramImport
    suspend fun download(book: TelegramBook, progress: (TelegramProgress) -> Unit): TelegramImport
    suspend fun postLink(book: TelegramBook): String
}

@Singleton
class TelegramRepository @Inject internal constructor(
    @ApplicationContext context: Context,
    cipher: CredentialCipher,
    private val importer: BookImportRepository,
) : TelegramLibrary {
    private val store = TelegramStore(File(context.noBackupFilesDir, "telegram"), cipher::encrypt, cipher::decrypt)
    private val session = TelegramSession(
        store, CoroutineScope(SupervisorJob() + Dispatchers.IO), ::NativeTdTransport,
        Build.MODEL, "Android " + Build.VERSION.RELEASE,
        context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "1",
    )
    override val connection = session.state
    private val transfer = Mutex()

    override suspend fun open() = withContext(Dispatchers.IO) { session.start() }

    override suspend fun configure(id: String, hash: String) = withContext(Dispatchers.IO) {
        session.start(TelegramConfig.create(id, hash))
    }

    override suspend fun authenticate(step: TelegramStep, input: String) = withContext(Dispatchers.IO) {
        session.submit(step, input)
    }

    override suspend fun logout() = withContext(Dispatchers.IO) { transfer.withLock { session.logout() } }

    override suspend fun addChannel(input: String) = withContext(Dispatchers.IO) {
        val td = session.connected()
        val channel = td.resolveChannel(input)
        session.updateChannels(td) { it.adding(channel) }
    }

    override suspend fun removeChannel(channelId: Long) = withContext(Dispatchers.IO) {
        session.updateChannels(session.connected()) { list -> list.filterNot { it.id == channelId } }
    }

    override suspend fun search(input: String, previous: TelegramResults?): TelegramResults = withContext(Dispatchers.IO) {
        val td = session.connected()
        val channels = connection.value.channels
        val result = td.searchBooks(channels, input, previous)
        if (session.connected() !== td || connection.value.channels != channels) fail(TelegramProblem.AUTH_REQUIRED)
        result
    }

    override suspend fun searchBot(input: String) = withContext(Dispatchers.IO) {
        session.connected().searchBot(input)
    }

    override suspend fun botDetail(result: TelegramBotResult) = withContext(Dispatchers.IO) {
        session.connected().botDetail(result)
    }

    override suspend fun downloadBot(detail: TelegramBotDetail, progress: (TelegramProgress) -> Unit): TelegramImport =
        withContext(Dispatchers.IO) {
            transfer.withLock {
                val td = session.connected()
                val book = td.botDocument(detail)
                if (session.connected() !== td) fail(TelegramProblem.AUTH_REQUIRED)
                td.importBook(book, store, { progress(it.copy(total = book.bytes)) }) { tmp, name ->
                    // botDocument already checked this author against the selected reply and attachment.
                    importer.importLocalFileWithId(tmp, name, txtAuthor = detail.info.author)
                }
            }
        }

    override suspend fun postLink(book: TelegramBook): String = withContext(Dispatchers.IO) {
        val td = session.connected()
        if (book.source !in connection.value.channels) fail(TelegramProblem.NO_ACCESS)
        val link = td.request(TdApi.GetMessageLink().apply {
            chatId = book.source.id
            messageId = book.messageId
            pollOptionId = ""
        }).link
        if (!Regex("""https://t\.me/(?:c/[0-9]+|[A-Za-z0-9_]+)/[0-9]+""").matches(link)) {
            fail(TelegramProblem.NO_ACCESS)
        }
        link
    }

    override suspend fun download(book: TelegramBook, progress: (TelegramProgress) -> Unit): TelegramImport =
        withContext(Dispatchers.IO) {
            transfer.withLock {
                val td = session.connected()
                if (book.source !in connection.value.channels) fail(TelegramProblem.NO_ACCESS)
                td.importBook(book, store, progress, importer::importLocalFileWithId)
            }
        }
}
