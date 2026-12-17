package com.yuejing.reader.core.data

import android.content.Context
import android.graphics.BitmapFactory
import androidx.room.withTransaction
import com.yuejing.reader.core.database.BookDao
import com.yuejing.reader.core.database.BookFileDao
import com.yuejing.reader.core.database.OnlineBookDao
import com.yuejing.reader.core.database.YueJingDatabase
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import javax.inject.Inject

enum class ShelfCoverResult { SAVED, SKIPPED_EXISTING, NOT_FOUND, DOWNLOAD_FAILED, INVALID_LINK, BOOK_UNAVAILABLE }

class BookshelfCoverRepository @Inject internal constructor(
    @ApplicationContext private val context: Context,
    private val qidianIndex: QidianCoverIndex,
    private val jinjiang: JinjiangCoverSource,
    private val database: YueJingDatabase,
    private val books: BookDao,
    private val files: BookFileDao,
    private val online: OnlineBookDao,
    client: OkHttpClient,
) {
    private val coverClient = client.newBuilder()
        .callTimeout(10, TimeUnit.SECONDS)
        .followSslRedirects(false)
        .build()

    suspend fun scrape(
        bookId: String,
        bookLink: String = "",
        automatic: Boolean = false,
    ): ShelfCoverResult = withContext(Dispatchers.IO) {
        val book = books.getById(bookId)?.takeUnless { it.isDeleted }
            ?: return@withContext ShelfCoverResult.BOOK_UNAVAILABLE
        val onlineBook = online.getByBookId(bookId)
        val bookFile = files.getByBookId(bookId)
        if (onlineBook == null && bookFile == null) return@withContext ShelfCoverResult.BOOK_UNAVAILABLE
        if (automatic && (onlineBook?.coverPath ?: bookFile?.coverPath).hasCoverFile()) {
            return@withContext ShelfCoverResult.SKIPPED_EXISTING
        }

        val directBook = if (bookLink.isBlank()) null else {
            coverBookReference(bookLink) ?: return@withContext ShelfCoverResult.INVALID_LINK
        }
        val sourceCover = if (directBook == null) onlineBook?.coverUrl?.toHttpUrlOrNull() else null
        val sourceImage = sourceCover?.let { downloadCover(it) }
        val image = sourceImage ?: try {
            val reference = directBook ?: onlineBook?.bookUrl?.let(::coverBookReference)
                ?: findBook(book.title, book.author, searchMobile = !automatic && onlineBook == null)
            if (reference == null) {
                return@withContext if (sourceCover == null) ShelfCoverResult.NOT_FOUND else ShelfCoverResult.DOWNLOAD_FAILED
            }
            fetchImage(reference) ?: return@withContext ShelfCoverResult.DOWNLOAD_FAILED
        } catch (_: IOException) {
            return@withContext ShelfCoverResult.DOWNLOAD_FAILED
        }

        ensureActive()
        saveCover(bookId, image, automatic)
    }

    private suspend fun findBook(title: String, author: String, searchMobile: Boolean): CoverBookReference? = coroutineScope {
        val jj = async { coverLookup { jinjiang.search(title, author) } }
        val qd = async { coverLookup { qidianIndex.lookup(title, author, searchMobile) } }
        val jinjiangMatches = jj.await()
        val qidianMatches = qd.await()
        val matches = jinjiangMatches.orEmpty().map { CoverBookReference(CoverPlatform.JINJIANG, it) } +
            qidianMatches.orEmpty().map { CoverBookReference(CoverPlatform.QIDIAN, it) }
        if (matches.isEmpty() && (jinjiangMatches == null || qidianMatches == null)) {
            throw IOException("Cover lookup temporarily unavailable")
        }
        matches.singleOrNull()
    }

    private suspend fun coverLookup(lookup: suspend () -> Collection<String>): Collection<String>? = try {
        lookup()
    } catch (_: IOException) {
        null
    }

    private suspend fun fetchImage(book: CoverBookReference): ByteArray? {
        if (book.platform == CoverPlatform.JINJIANG) {
            return jinjiang.coverUrl(book.id)?.let { downloadCover(it, staticHostOnly = true) }
        }
        val embedded = try {
            context.assets.open("qidian/covers/${book.id}.jpg").use { it.readBytes() }.takeIf(::isCoverImage)
        } catch (_: IOException) {
            null
        }
        return embedded ?: downloadCover("https://bookcover.yuewen.com/qdbimg/349573/${book.id}/150".toHttpUrl())
    }

    private val staticCoverClient = coverClient.newBuilder().followRedirects(false).build()

    private suspend fun downloadCover(url: HttpUrl, staticHostOnly: Boolean = false): ByteArray? = try {
        runInterruptible {
            val client = if (staticHostOnly) staticCoverClient else coverClient
            client.newCall(Request.Builder().url(url).build()).execute().use { response ->
                val body = response.body?.takeIf { response.isSuccessful } ?: return@use null
                val source = body.source()
                if (source.request(MAX_COVER_BYTES + 1)) null else source.readByteArray().takeIf(::isCoverImage)
            }
        }
    } catch (_: IOException) {
        null
    }

    private suspend fun saveCover(bookId: String, image: ByteArray, automatic: Boolean): ShelfCoverResult =
        withContext(NonCancellable) {
            val dir = File(context.filesDir, "scraped-covers")
            val target = try {
                dir.mkdirs()
                File.createTempFile("cover-", ".img", dir).also { file ->
                    try {
                        file.writeBytes(image)
                    } catch (e: IOException) {
                        file.delete()
                        throw e
                    }
                }
            } catch (_: IOException) {
                return@withContext ShelfCoverResult.DOWNLOAD_FAILED
            }
            var saved = false
            try {
                var previousPath: String? = null
                val result = database.withTransaction {
                    if (books.getById(bookId)?.isDeleted != false) return@withTransaction ShelfCoverResult.BOOK_UNAVAILABLE
                    val currentOnline = online.getByBookId(bookId)
                    val currentFile = files.getByBookId(bookId)
                    if (automatic && (currentOnline?.coverPath ?: currentFile?.coverPath).hasCoverFile()) {
                        return@withTransaction ShelfCoverResult.SKIPPED_EXISTING
                    }
                    when {
                        currentOnline != null -> {
                            online.setCoverPath(bookId, target.path)
                            previousPath = currentOnline.coverPath
                        }
                        currentFile != null -> {
                            files.update(currentFile.copy(coverPath = target.path))
                            previousPath = currentFile.coverPath
                        }
                        else -> return@withTransaction ShelfCoverResult.BOOK_UNAVAILABLE
                    }
                    ShelfCoverResult.SAVED
                }
                saved = result == ShelfCoverResult.SAVED
                previousPath?.let(::File)?.takeIf { it.parentFile == dir }?.delete()
                result
            } finally {
                if (!saved) target.delete()
            }
        }

    private fun isCoverImage(bytes: ByteArray): Boolean {
        // The CDN can return its generic cover with HTTP 200 for an unknown book ID.
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        if (digest.joinToString("") { "%02x".format(it) } == QIDIAN_PLACEHOLDER_SHA256) return false
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth !in 64..4096 || bounds.outHeight !in 64..4096) return false
        val sample = BitmapFactory.Options().apply { inSampleSize = 4 }
        val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, sample) ?: return false
        bitmap.recycle()
        return true
    }
}

private enum class CoverPlatform { JINJIANG, QIDIAN }

private data class CoverBookReference(val platform: CoverPlatform, val id: String)

private fun coverBookReference(link: String): CoverBookReference? =
    parseJinjiangBookId(link)?.let { CoverBookReference(CoverPlatform.JINJIANG, it) }
        ?: parseQidianBookId(link)?.let { CoverBookReference(CoverPlatform.QIDIAN, it) }

internal fun parseQidianBookId(link: String): String? {
    val url = link.trim().toHttpUrlOrNull() ?: return null
    if (!url.isHttps || url.port != 443 || url.host !in setOf("www.qidian.com", "m.qidian.com", "qidian.com")) return null
    val parts = url.pathSegments.dropLastWhile { it.isEmpty() }
    return parts.getOrNull(1)?.takeIf {
        parts.size == 2 && parts[0] == "book" && isQidianBookId(it)
    }
}

internal fun String?.hasCoverFile(): Boolean =
    !isNullOrBlank() && File(this).let { it.isFile && it.length() > 0 }

private const val MAX_COVER_BYTES = 5L * 1024 * 1024

private const val QIDIAN_PLACEHOLDER_SHA256 = "aa8e3dd7ef41827cf65d2eb9c2ae9e276fb799e914afa27970e7b0fa0631fcc1"
