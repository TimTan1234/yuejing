package com.yuejing.reader.core.data

import android.content.Context
import android.graphics.Bitmap
import androidx.room.Room
import com.yuejing.reader.core.database.BookMetadataEntity
import com.yuejing.reader.core.database.BookmarkEntity
import com.yuejing.reader.core.database.HighlightNoteEntity
import com.yuejing.reader.core.database.ReadingProgressEntity
import com.yuejing.reader.core.database.YueJingDatabase
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.onEach
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class LocalBookEditRoomSmokeTest {
    private val context = RuntimeEnvironment.getApplication()
    private val db = Room.inMemoryDatabaseBuilder(context, YueJingDatabase::class.java).build()
    private val books = db.bookDao()
    private val files = db.bookFileDao()
    private val importer = BookImportRepository(context, db, books, files, db.chapterDao())
    private val details = BookDetailRepository(books, db.onlineBookDao(), db.chapterDao(), db.readingProgressDao(), db.bookSourceDao())
    private val receiving = CompletableDeferred<Unit>()
    private val release = CountDownLatch(1)
    private var multipleAuthors = false
    private val image by lazy {
        ByteArrayOutputStream().also {
            Bitmap.createBitmap(96, 128, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, it)
        }.toByteArray()
    }
    private val client = OkHttpClient.Builder().addInterceptor { chain ->
        val url = chain.request().url
        val bytes = when {
            url.host == "wap.jjwxc.net" ->
                """<div class="b module"><h2 class="big o"></h2><ul>暂无搜索结果</ul></div>""".toByteArray()
            url.host == "m.qidian.com" && url.pathSegments.first() == "soushu" ->
                buildString {
                    if (multipleAuthors) append("""<li class="y-list__item"><a data-bid="9912346"><h2>月海</h2>
                        <p class="searchBookAuthor">江南</p></a></li>""")
                    append("""<li class="y-list__item"><a data-bid="9912345"><h2>月海</h2>
                        <p class="searchBookAuthor">明川</p></a></li>""")
                }.toByteArray()
            url.host == "m.qidian.com" && url.encodedPath == "/book/9912345/" ->
                """<meta property="og:novel:book_name" content="月海"><meta property="og:novel:author" content="明川">
                    <meta property="og:description" content="新简介">""".toByteArray()
            url.host == "bookcover.yuewen.com" && "9912345" in url.pathSegments -> {
                receiving.complete(Unit)
                check(release.await(10, TimeUnit.SECONDS))
                image
            }
            else -> error("Unexpected request")
        }
        Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
            .body(bytes.toResponseBody()).build()
    }.build()
    // This data-module test intentionally has no app assets or ranked books.
    private val discovery = DiscoveryRepository(emptyMap(), client, emptyMap())
    private val insights = DiscoveryInsights("", context.noBackupFilesDir, { it }, { it }, client)
    private val covers = BookshelfCoverRepository(context, QidianCoverIndex(context, discovery, client),
        JinjiangCoverSource(client), insights, db, books, files, db.onlineBookDao(), client)

    @After fun close() = db.close()

    private suspend fun import(name: String) = importer.importLocalFileWithId(
        File.createTempFile("test", ".txt", context.cacheDir).apply {
            writeText("第一章 夜\n海上升起了月亮。\n第二章 风\n吹向远方。")
        }, name,
    ).bookId

    private fun scheduler(): AutomaticCoverScheduler {
        val online = OnlineBookRepository(context, db, books, db.chapterDao(), db.onlineBookDao(), db.bookSourceDao(), client)
        val shelf = BookshelfRepository(context, db.onlineBookDao(), db, books, files, db.chapterDao(), db.shelfGroupDao(),
            db.readingProgressDao(), online)
        return AutomaticCoverScheduler(context, books, files, db.onlineBookDao(), insights, shelf, discovery, covers)
    }

    @Test fun editKeepsTheLocalCopyCoverAndReadingAnchorsAcrossDuplicateImport() = runBlocking(Dispatchers.IO) {
        val id = import("月海 164章.txt")
        val original = details.load(id)!!.book
        assertEquals("月海", original.title)
        val key = original.bookKey
        val chapters = db.chapterDao().getByBookId(id)
        val cover = File(context.filesDir, "custom").apply { writeBytes(image) }
        val file = files.getByBookId(id)!!.copy(coverPath = cover.path)
        files.update(file)
        val progress = ReadingProgressEntity(key, 1, 3, 18, "第二章 风", 52f, "test", 1)
        val bookmark = BookmarkEntity("b", key, 1, 3, 18, "第二章 风", "摘录", 1, 1, false)
        val note = HighlightNoteEntity("n", key, 1, 3, 6, 18, 21, "第二章 风", "远方", "笔记", "#ffffff", 1, 1, false)
        db.readingProgressDao().insert(progress)
        db.bookmarkDao().insert(bookmark)
        db.highlightNoteDao().insert(note)
        books.saveMetadata(BookMetadataEntity(id, "jjwxc", "12345", "旧简介", null, null, 1))
        assertTrue(details.editLocalBook(original, " 远海 ", " 明川 "))
        assertEquals(id, import("月海 164章.txt"))
        val current = details.load(id)!!
        assertEquals("远海" to "明川", current.book.title to current.book.author)
        assertNull(current.intro)
        assertEquals(key, current.book.bookKey)
        assertEquals(ShelfCoverResult.SKIPPED_EXISTING, covers.scrape(id, automatic = true))
        assertEquals(file, files.getByBookId(id))
        assertArrayEquals(image, cover.readBytes())
        assertEquals(chapters, db.chapterDao().getByBookId(id))
        assertEquals(progress, db.readingProgressDao().getByBookKey(key))
        assertEquals(bookmark, db.bookmarkDao().getById("b"))
        assertEquals(note, db.highlightNoteDao().getById("n"))
    }

    @Test fun titleOnlyEditBypassesPriorMissAndOpenDetailReceivesMetadataAndCover() = runBlocking(Dispatchers.IO) {
        // Explicit brackets preserve the pre-fix shelf title for this fixture.
        val id = import("《月海 164章》.txt")
        val original = details.load(id)!!.book
        val attempts = context.getSharedPreferences("automatic_cover_attempts_v2", Context.MODE_PRIVATE)
        val worker = launch { scheduler().run() }
        try {
            withTimeout(20_000) {
                while (!attempts.contains("metadata:$id") || !attempts.contains(id)) delay(50)
                assertNull(details.load(id)!!.intro)
                val watching = CompletableDeferred<Unit>()
                val matched = async {
                    details.observeDetail(id).onEach {
                        if (it?.book?.title == original.title) watching.complete(Unit)
                    }.first { it?.book?.title == "月海" && it.intro != null && it.coverPath != null }!!
                }
                watching.await()
                assertTrue(details.editLocalBook(original, "月海", ""))
                receiving.await()
                assertEquals("新简介", details.load(id)!!.intro)
                release.countDown()
                val updated = matched.await()
                assertEquals("", updated.book.author)
                assertEquals("qidian:9912345", updated.platformKey)
                assertArrayEquals(image, File(updated.coverPath!!).readBytes())
            }
        } finally {
            release.countDown()
            worker.cancelAndJoin()
        }
    }

    @Test fun authorAloneResolvesAnAmbiguousTitleWithoutReplacingACustomCover() = runBlocking(Dispatchers.IO) {
        multipleAuthors = true
        val id = import("月海 164章.txt")
        val original = details.load(id)!!.book
        val cover = File(context.filesDir, "custom").apply { writeBytes(image) }
        files.update(files.getByBookId(id)!!.copy(coverPath = cover.path))
        val attempts = context.getSharedPreferences("automatic_cover_attempts_v2", Context.MODE_PRIVATE)
        val worker = launch { scheduler().run() }
        try {
            withTimeout(20_000) {
                while (!attempts.contains("metadata:$id")) delay(50)
                assertNull(details.load(id)!!.platformKey)
                assertTrue(details.editLocalBook(original, original.title, "明川"))
                val matched = details.observeDetail(id).first { it?.intro == "新简介" }!!
                assertEquals("qidian:9912345", matched.platformKey)
                assertEquals(cover.path, matched.coverPath)
                assertFalse(receiving.isCompleted)
                assertFalse(details.editLocalBook(original, original.title, "江南"))
                assertEquals("明川", details.load(id)!!.book.author)
            }
        } finally {
            worker.cancelAndJoin()
        }
    }

    @Test fun lateCoverForPreviousAuthorCannotBeInstalled() = runBlocking(Dispatchers.IO) {
        val id = import("月海 作者：明川.txt")
        val original = details.load(id)!!.book
        books.saveMetadata(BookMetadataEntity(id, "qidian", "9912345", "旧简介", null, null, 1))
        val pending = async { covers.scrape(id, automatic = true) }
        try {
            withTimeout(10_000) { receiving.await() }
            assertTrue(details.editLocalBook(original, "月海", "另一作者"))
        } finally {
            release.countDown()
        }
        assertEquals(ShelfCoverResult.BOOK_UNAVAILABLE, pending.await())
        assertNull(details.load(id)!!.coverPath)
        assertNull(details.load(id)!!.intro)
    }
}
