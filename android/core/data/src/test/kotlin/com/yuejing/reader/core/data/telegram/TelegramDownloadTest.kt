package com.yuejing.reader.core.data.telegram

import com.yuejing.reader.core.data.ImportedLocalBook
import com.yuejing.reader.core.parser.BookKey
import com.yuejing.reader.core.parser.epub.EpubParser
import com.yuejing.reader.core.parser.txt.TxtParser
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.drinkless.tdlib.TdApi
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class TelegramDownloadTest {
    @get:Rule val tmp = TemporaryFolder()
    private val store by lazy { TelegramStore(tmp.newFolder("td"), { it }, { it }).apply { prepare() } }
    private val source by lazy {
        store.downloads.resolve("original").apply { writeText("第一章 测试\n山上的灯亮了。\n第二章 新的一天\n天亮了。") }
    }
    private val file get() = (message.content as TdApi.MessageDocument).document.document
    private val message by lazy { documentMessage(bytes = source.length()) }
    private val book get() = message.asBook(testChannel)!!
    private val downloaded get() = TdApi.LocalFile().apply {
        path = source.absolutePath
        isDownloadingCompleted = true
        canBeDeleted = true
        downloadedSize = source.length()
    }

    private fun client(canSave: () -> Boolean = { true }) = FakeTdTransport { request ->
        when (request) {
            is TdApi.GetMessage -> message
            is TdApi.GetMessageProperties -> TdApi.MessageProperties().apply { canBeSaved = canSave() }
            is TdApi.DownloadFile -> {
                assertEquals(book.bytes, request.limit)
                file.apply { local = downloaded }
            }
            is TdApi.DeleteFile -> TdApi.Ok()
            else -> error("unexpected operation")
        }
    }

    @Test fun completedDownloadParsesSeparateCopyAndCleansIt() = runBlocking {
        val td = client()
        val states = mutableListOf<TelegramProgress>()
        val result = td.importBook(book, store, states::add) { copy, name ->
            assertNotEquals(source, copy)
            assertEquals(BookKey.compute(source), BookKey.compute(copy))
            val parsed = TxtParser.parse(copy, name)
            assertEquals("书名", parsed.title)
            assertEquals(2, parsed.chapters.size)
            copy.delete()
            ImportedLocalBook("new", null)
        }
        assertEquals(TelegramImport("new", false), result)
        assertTrue(source.exists())
        assertTrue(states.last().importing)
        assertTrue(store.staging.listFiles()!!.isEmpty())
        assertEquals(2, td.requests.count { it is TdApi.GetMessageProperties })
        assertTrue(td.requests.last() is TdApi.DeleteFile)
    }

    @Test fun cacheHitSkipsTransferAndReturnsReusedBookId() = runBlocking {
        file.local = downloaded
        val td = client()
        val result = td.importBook(book, store, {}) { _, _ -> ImportedLocalBook("existing", "原书") }
        assertEquals(TelegramImport("existing", true), result)
        assertFalse(td.requests.any { it is TdApi.DownloadFile })
    }

    @Test fun revokedPermissionDoesNotStartDownload() = runBlocking {
        val td = client { false }
        expectProblem(TelegramProblem.PROTECTED) {
            td.importBook(book, store, {}) { _, _ -> error("must not import") }
        }
        assertFalse(td.requests.any { it is TdApi.DownloadFile })
    }

    @Test fun savingRestrictedDuringTransferDropsTheCopy() = runBlocking {
        var checks = 0
        val td = client { ++checks == 1 }
        expectProblem(TelegramProblem.PROTECTED) {
            td.importBook(book, store, {}) { _, _ -> error("must not import") }
        }
        assertEquals(2, checks)
        assertTrue(store.staging.listFiles()!!.isEmpty())
        assertTrue(td.requests.last() is TdApi.DeleteFile)
    }

    @Test fun editedMessageCannotSubstituteAnotherFile() = runBlocking {
        val selected = book
        file.remote.uniqueId = "replacement"
        expectProblem(TelegramProblem.CHANGED) {
            client().importBook(selected, store, {}) { _, _ -> error("must not import") }
        }
    }

    @Test fun cancelledTransferSendsCancelAndCleanup() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val td = FakeTdTransport {
            when (it) {
                is TdApi.GetMessage -> message
                is TdApi.GetMessageProperties -> TdApi.MessageProperties().apply { canBeSaved = true }
                is TdApi.DownloadFile -> {
                    started.complete(Unit)
                    awaitCancellation()
                }
                else -> TdApi.Ok()
            }
        }
        val job = launch { td.importBook(book, store, {}) { _, _ -> error("must not import") } }
        started.await()
        job.cancelAndJoin()
        assertTrue(td.requests.takeLast(2).first() is TdApi.CancelDownloadFile)
        assertTrue(td.requests.last() is TdApi.DeleteFile)
        assertTrue(store.staging.listFiles()!!.isEmpty())
    }

    @Test fun rejectsFilesOutsideDownloadTreeAndTruncatedContent() = runBlocking {
        val outside = source.copyTo(tmp.root.resolve("other.txt"))
        expectProblem(TelegramProblem.INVALID_FILE) { store.stage(outside.path, book) {} }
        val selected = book
        source.writeText("truncated")
        expectProblem(TelegramProblem.INVALID_FILE) { store.stage(source.path, selected) {} }
        assertTrue(store.staging.listFiles()!!.isEmpty())
    }

    @Test fun leavingDuringCommitLetsTheInstallationFinishAndCleansTheCopy() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val finish = CompletableDeferred<Unit>()
        var committed = false
        val job = launch {
            client().importBook(book, store, {}) { _, _ ->
                started.complete(Unit)
                finish.await()
                committed = true
                ImportedLocalBook("new", null)
            }
        }
        started.await()
        job.cancel()
        finish.complete(Unit)
        job.join()
        assertTrue(committed)
        assertTrue(store.staging.listFiles()!!.isEmpty())
    }

    @Test fun binaryAndBrokenZipCannotBeImported() = runBlocking {
        source.writeBytes(byteArrayOf(0, 1, 2))
        expectProblem(TelegramProblem.INVALID_FILE) { store.stage(source.path, book) {} }
        val epub = documentMessage("书名.epub", bytes = source.length()).asBook(testChannel)!!
        expectProblem(TelegramProblem.INVALID_FILE) { store.stage(source.path, epub) {} }
        assertTrue(store.staging.listFiles()!!.isEmpty())
    }

    @Test fun epubRoundTripParsesMetadataAndCleansTemporaryFile() = runBlocking {
        ZipOutputStream(source.outputStream()).use { zip ->
            fun entry(path: String, text: String) {
                zip.putNextEntry(ZipEntry(path))
                zip.write(text.toByteArray())
                zip.closeEntry()
            }
            entry("META-INF/container.xml", """<container><rootfiles><rootfile full-path="book.opf"/></rootfiles></container>""")
            entry("book.opf", """<package><metadata><title>小船</title><creator>甲</creator></metadata>
                <manifest><item id="one" href="1.xhtml" media-type="application/xhtml+xml"/></manifest>
                <spine><itemref idref="one"/></spine></package>""")
            entry("1.xhtml", "<html><body><p>小船回家了。</p></body></html>")
        }
        val epub = documentMessage("书名.epub", bytes = source.length()).asBook(testChannel)!!
        store.stage(source.path, epub) {
            val parsed = EpubParser.parse(it)
            assertEquals("小船", parsed.title)
            assertEquals("甲", parsed.author)
            assertEquals(1, parsed.chapters.size)
        }
        assertTrue(store.staging.listFiles()!!.isEmpty())
    }

    @Test fun oversizedZipEntryRejectedBeforeParsing() = runBlocking {
        ZipOutputStream(source.outputStream()).use { zip ->
            zip.putNextEntry(ZipEntry("META-INF/container.xml"))
            val zeros = ByteArray(1024 * 1024)
            repeat(17) { zip.write(zeros) }
            zip.closeEntry()
        }
        val epub = documentMessage("书名.epub", bytes = source.length()).asBook(testChannel)!!
        expectProblem(TelegramProblem.INVALID_FILE) { store.stage(source.path, epub) {} }
        assertTrue(store.staging.listFiles()!!.isEmpty())
    }

    @Test fun failedImportDoesNotLeakTheTemporaryCopy() = runBlocking {
        expectProblem(TelegramProblem.IMPORT) {
            client().importBook(book, store, {}) { _, _ -> error("private diagnostic") }
        }
        assertTrue(store.staging.listFiles()!!.isEmpty())
    }
}
