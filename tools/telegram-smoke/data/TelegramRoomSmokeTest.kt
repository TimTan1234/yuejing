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
    @Test fun importAndReadTwice() {
        val context = RuntimeEnvironment.getApplication()
        val db = Room.inMemoryDatabaseBuilder(context, YueJingDatabase::class.java).build()
        try {
            runBlocking(Dispatchers.IO) {
                val importer = BookImportRepository(context, db, db.bookDao(), db.bookFileDao(), db.chapterDao())
                val store = TelegramStore(File(context.noBackupFilesDir, "telegram"), { it }, { it })
                store.prepare()
                for (extension in listOf("txt", "epub")) {
                    val name = "《小船》作者：甲.$extension"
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
