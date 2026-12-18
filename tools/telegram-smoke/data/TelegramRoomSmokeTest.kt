package com.yuejing.reader.core.data.telegram

import androidx.room.Room
import com.yuejing.reader.core.data.BookImportRepository
import com.yuejing.reader.core.database.YueJingDatabase
import com.yuejing.reader.core.parser.epub.EpubParser
import com.yuejing.reader.core.parser.txt.TxtParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.drinkless.tdlib.TdApi
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import java.util.zip.ZipOutputStream
import java.util.zip.ZipEntry

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], manifest = Config.NONE)
class TelegramRoomSmokeTest {
    @Test fun botSearchToBookAndRepeatedImportUseTheSameLocalCopy() {
        val context = RuntimeEnvironment.getApplication()
        val db = Room.inMemoryDatabaseBuilder(context, YueJingDatabase::class.java).build()
        try {
            runBlocking(Dispatchers.IO) {
                val importer = BookImportRepository(context, db, db.bookDao(), db.bookFileDao(), db.chapterDao())
                val store = TelegramStore(File(context.noBackupFilesDir, "telegram"), { it }, { it })
                store.prepare()
                val source = store.downloads.resolve("test-file").apply {
                    writeText("第一章 夜晚\n海上升起了月亮。\n第二章 清晨\n" + "风声。\n".repeat(99_000))
                }
                // The verified author is present in the bot reply but absent from the filename.
                val document = botAttachment(name = "月海.txt", bytes = source.length())
                val file = (document.content as TdApi.MessageDocument).document.document
                val td = botClient { req ->
                    when (req) {
                        is TdApi.SendMessage -> {
                            accept(TdApi.UpdateNewMessage(botText().replyTo(101)))
                            sent(101)
                        }
                        is TdApi.SendBotStartMessage -> {
                            accept(TdApi.UpdateNewMessage(botDetails().replyTo(102)))
                            sent(103)
                        }
                        is TdApi.GetCallbackQueryAnswer -> {
                            accept(TdApi.UpdateNewMessage(document))
                            TdApi.CallbackQueryAnswer("", false, "")
                        }
                        is TdApi.GetMessage -> when (req.messageId) {
                            102L -> botText()
                            104L -> botDetails().replyTo(102)
                            105L -> document
                            else -> error("unexpected message")
                        }
                        is TdApi.GetMessageProperties -> TdApi.MessageProperties().apply { canBeSaved = true }
                        is TdApi.DownloadFile -> file.apply {
                            local = TdApi.LocalFile().apply {
                                path = source.absolutePath
                                isDownloadingCompleted = true
                            }
                        }
                        is TdApi.DeleteFile -> TdApi.Ok()
                        else -> error("unexpected action")
                    }
                }
                val detail = td.botDetail(td.searchBot("月海").single())
                val book = td.botDocument(detail)
                val first = td.importBook(book, store, {}) { tmp, name ->
                    importer.importLocalFileWithId(tmp, name, txtAuthor = detail.info.author)
                }
                val again = td.importBook(book, store, {}, importer::importLocalFileWithId)
                assertFalse(first.reused)
                assertTrue(again.reused)
                assertEquals(first.bookId, again.bookId)
                assertEquals(1, db.bookDao().getAll().size)
                val entry = db.bookDao().getById(first.bookId)!!
                assertEquals("月海", entry.title)
                assertEquals("明川", entry.author)
                val chapter = db.chapterDao().getByBookId(entry.id).first()
                val local = db.bookFileDao().getByBookId(entry.id)!!
                assertTrue(store.staging.listFiles()!!.isEmpty())
                store.clear()
                val start = chapter.contentOffset!!
                val text = TxtParser.readChapter(File(local.localFilePath), local.charset!!, start, start + chapter.contentLength!!)
                assertTrue(text.contains("海上升起了月亮"))
            }
        } finally {
            db.close()
        }
    }

    @Test fun importAndReadTwice() {
        val context = RuntimeEnvironment.getApplication()
        val db = Room.inMemoryDatabaseBuilder(context, YueJingDatabase::class.java).build()
        try {
            runBlocking(Dispatchers.IO) {
                val importer = BookImportRepository(context, db, db.bookDao(), db.bookFileDao(), db.chapterDao())
                val store = TelegramStore(File(context.noBackupFilesDir, "telegram"), { it }, { it })
                store.prepare()
                for (extension in listOf("txt", "epub")) {
                    val name = if (extension == "txt") "小船 164章 作者：甲.txt" else "《小船》作者：甲.epub"
                    val source = File(store.downloads, name)
                    if (extension == "txt") {
                        source.writeText("第一章 夜晚\n窗外灯光亮了。\n第二章 清晨\n小船回家。")
                    } else {
                        ZipOutputStream(source.outputStream()).use { z ->
                            fun insert(path: String, s: String) {
                                z.putNextEntry(ZipEntry(path))
                                z.write(s.toByteArray())
                                z.closeEntry()
                            }
                            insert("META-INF/container.xml", """<container><rootfiles><rootfile full-path="book.opf"/></rootfiles></container>""")
                            insert("book.opf", """<package><metadata><title>小船</title><creator>甲</creator></metadata>
                                <manifest><item id="one" href="1.xhtml" media-type="application/xhtml+xml"/></manifest>
                                <spine><itemref idref="one"/></spine></package>""")
                            insert("1.xhtml", "<html><body><p>窗外灯光亮了。</p></body></html>")
                        }
                    }
                    val message = documentMessage(name, bytes = source.length())
                    val file = (message.content as TdApi.MessageDocument).document.document
                    val book = message.asBook(testChannel)!!
                    val td = FakeTdTransport { req ->
                        when (req) {
                            is TdApi.GetMessage -> message
                            is TdApi.GetMessageProperties -> TdApi.MessageProperties().apply { canBeSaved = true }
                            is TdApi.DownloadFile -> file.apply {
                                local = TdApi.LocalFile().apply {
                                    path = source.absolutePath
                                    isDownloadingCompleted = true
                                }
                            }
                            is TdApi.DeleteFile -> TdApi.Ok()
                            else -> error("unexpected")
                        }
                    }
                    val initial = td.importBook(book, store, {}, importer::importLocalFileWithId)
                    assertFalse(initial.reused)
                    val exists = td.importBook(book, store, {}, importer::importLocalFileWithId)
                    assertTrue(exists.reused)
                    assertEquals(initial.bookId, exists.bookId)
                    val entry = db.bookDao().getById(initial.bookId)!!
                    assertEquals("小船", entry.title)
                    assertEquals("甲", entry.author)
                    val first = db.chapterDao().getByBookId(entry.id).first()
                    val local = db.bookFileDao().getByBookId(entry.id)!!
                    val actual = File(local.localFilePath)
                    assertNotEquals(source, actual)
                    assertArrayEquals(source.readBytes(), actual.readBytes())
                    if (extension == "epub") {
                        assertTrue(EpubParser.readChapter(actual, first.href!!).isNotEmpty())
                    } else {
                        val offset = first.contentOffset!!
                        val text = TxtParser.readChapter(actual, local.charset!!, offset, offset + first.contentLength!!)
                        assertTrue(text.contains("灯光"))
                    }
                    assertTrue(store.staging.listFiles()!!.isEmpty())
                }
                store.clear()
                assertEquals(2, db.bookDao().getAll().size)
                assertTrue(db.bookFileDao().getAll().all { File(it.localFilePath).isFile })
            }
        } finally {
            db.close()
        }
    }
}
