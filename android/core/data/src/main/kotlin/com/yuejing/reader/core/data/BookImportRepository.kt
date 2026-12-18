package com.yuejing.reader.core.data

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import androidx.room.withTransaction
import com.yuejing.reader.core.database.BookDao
import com.yuejing.reader.core.database.BookEntity
import com.yuejing.reader.core.database.BookFileDao
import com.yuejing.reader.core.database.BookFileEntity
import com.yuejing.reader.core.database.ChapterDao
import com.yuejing.reader.core.database.ChapterEntity
import com.yuejing.reader.core.database.YueJingDatabase
import com.yuejing.reader.core.model.ReadStatus
import com.yuejing.reader.core.model.SourceType
import com.yuejing.reader.core.parser.BookKey
import com.yuejing.reader.core.parser.ParseException
import com.yuejing.reader.core.parser.ParsedBook
import com.yuejing.reader.core.parser.epub.EpubParser
import com.yuejing.reader.core.parser.txt.TxtParser
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import javax.inject.Inject

data class ImportResult(
    val imported: Int,
    val reused: Int,
    val failures: List<ImportFailure>,
    val reusedTitles: List<String> = emptyList(),
)

data class ImportFailure(val fileName: String, val reason: String)

internal data class ImportedLocalBook(val bookId: String, val reusedTitle: String?)

class BookImportRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val database: YueJingDatabase,
    private val bookDao: BookDao,
    private val bookFileDao: BookFileDao,
    private val chapterDao: ChapterDao,
) {
    private val booksDir get() = File(context.filesDir, "books")
    private val coversDir get() = File(context.filesDir, "covers")

    suspend fun import(uris: List<Uri>): ImportResult = withContext(Dispatchers.IO) {
        var imported = 0
        val reusedTitles = mutableListOf<String>()
        val failures = mutableListOf<ImportFailure>()
        for (uri in uris) {
            val name = displayName(uri)
            try {
                val reusedTitle = importOne(uri, name)
                if (reusedTitle == null) imported++ else reusedTitles += reusedTitle
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failures += classifyFailure(name, e)
            }
        }
        ImportResult(imported, reusedTitles.size, failures, reusedTitles)
    }

    /** Maps an import exception to a [ImportFailure]; [ParseException] messages are user-facing. */
    internal fun classifyFailure(name: String, e: Exception): ImportFailure =
        if (e is ParseException) {
            ImportFailure(name, e.message ?: FAILED)
        } else {
            Log.w(TAG, "Import failed: $name", e)
            ImportFailure(name, FAILED)
        }

    /** Returns null when a new book was created, or the existing title when a record was reused. */
    private suspend fun importOne(uri: Uri, name: String): String? {
        checkSupportedName(name)
        val tmpDir = File(booksDir, "tmp").apply { mkdirs() }
        val tmp = File(tmpDir, "${UUID.randomUUID()}.tmp")
        try {
            val input = context.contentResolver.openInputStream(uri)
                ?: throw ParseException("无法读取文件")
            input.use { src -> tmp.outputStream().use { src.copyTo(it) } }
            return importLocalFile(tmp, name)
        } finally {
            tmp.delete()
        }
    }

    private fun checkSupportedName(name: String) {
        val ext = name.substringAfterLast('.', "").lowercase()
        if (ext != "txt" && ext != "epub") throw ParseException("仅支持 txt 和 epub 文件")
    }

    /**
     * Imports the already-downloaded [tmp] file (always deleted on return). Returns null when a new
     * book was created, or the existing title when a record was reused.
     */
    internal suspend fun importLocalFile(tmp: File, name: String): String? =
        importLocalFileWithId(tmp, name).reusedTitle

    internal suspend fun importLocalFileWithId(tmp: File, name: String, txtAuthor: String = ""): ImportedLocalBook {
        checkSupportedName(name)
        val ext = name.substringAfterLast('.', "").lowercase()
        var finalFile: File? = null
        var coverFile: File? = null
        var committed = false
        try {
            val key = BookKey.compute(tmp)
            val existing = bookDao.getByBookKey(key)
            val now = System.currentTimeMillis()

            if (existing != null) {
                val fileRow = bookFileDao.getByBookId(existing.id)
                val fileMissing = fileRow == null || !File(fileRow.localFilePath).exists()
                // The key ignores the file name and samples only part of the content, so a removed book
                // must take everything from the file picked now, not from the stored copy.
                if (fileMissing || existing.isDeleted) {
                    val installed = installFile(tmp, name, ext, existing.id, txtAuthor)
                    finalFile = installed.file
                    coverFile = installed.cover
                    val newFileRow = installed.fileRow.copy(
                        coverPath = fileRow?.coverPath?.takeIf { File(it).exists() } ?: installed.fileRow.coverPath,
                    )
                    val updated = existing.reimportedFrom(installed.parsed, now)
                    database.withTransaction {
                        bookFileDao.upsert(newFileRow)
                        // A record restored by sync has no local chapter rows yet; rebuild them from the file.
                        chapterDao.deleteByBookId(existing.id)
                        chapterDao.insertAll(installed.chapters)
                        bookDao.invalidateIfRenamed(existing, updated.title, updated.author)
                        bookDao.update(updated)
                    }
                    committed = true
                    return ImportedLocalBook(updated.id, updated.title)
                }
                committed = true
                return ImportedLocalBook(existing.id, existing.title)
            }

            val id = UUID.randomUUID().toString()
            val installed = installFile(tmp, name, ext, id, txtAuthor)
            val parsed = installed.parsed
            finalFile = installed.file
            coverFile = installed.cover
            val book = BookEntity(
                id = id,
                bookKey = key,
                title = parsed.title,
                author = parsed.author,
                sourceType = parsed.sourceType,
                totalChapters = parsed.chapters.size,
                tocRegex = null,
                readStatus = ReadStatus.UNREAD,
                groupId = null,
                isPinned = false,
                pinnedAt = null,
                lastReadAt = null,
                addedAt = now,
                updatedAt = now,
                isDeleted = false,
            )
            val fileRow = installed.fileRow
            val chapters = installed.chapters
            database.withTransaction {
                bookDao.insert(book)
                bookFileDao.upsert(fileRow)
                chapterDao.insertAll(chapters)
            }
            committed = true
            return ImportedLocalBook(id, null)
        } finally {
            tmp.delete()
            if (!committed) {
                finalFile?.delete()
                coverFile?.delete()
            }
        }
    }

    internal class InstalledBook(
        val parsed: ParsedBook,
        val file: File,
        val cover: File?,
        val fileRow: BookFileEntity,
        val chapters: List<ChapterEntity>,
    )

    /** Parses [tmp], moves it into the books dir as `<bookId>.<ext>`, writes the cover. Cleans up on failure. */
    internal fun installFile(tmp: File, name: String, ext: String, bookId: String, txtAuthor: String = ""): InstalledBook {
        val parsed = if (ext == "txt") {
            val txt = TxtParser.parse(tmp, name)
            if (txt.author.isBlank() && txtAuthor.isNotBlank()) txt.copy(author = txtAuthor.trim()) else txt
        } else EpubParser.parse(tmp)
        val file = File(booksDir, "$bookId.$ext")
        var cover: File? = null
        try {
            moveFile(tmp, file)
            cover = writeCover(bookId, parsed)
        } catch (e: Exception) {
            file.delete()
            cover?.delete()
            throw e
        }
        val fileRow = BookFileEntity(
            bookId = bookId,
            localFilePath = file.absolutePath,
            charset = parsed.charset,
            coverPath = cover?.absolutePath,
            fileSize = file.length(),
        )
        return InstalledBook(parsed, file, cover, fileRow, chapterEntities(bookId, parsed))
    }

    private fun chapterEntities(bookId: String, parsed: ParsedBook): List<ChapterEntity> =
        parsed.chapters.map {
            val start = it.byteStart
            val end = it.byteEnd
            ChapterEntity(
                bookId = bookId,
                chapterIndex = it.index,
                title = it.title,
                volumeTitle = it.volumeTitle,
                href = it.href,
                contentOffset = start,
                contentLength = if (start != null && end != null) end - start else null,
                globalCharStart = it.globalCharStart,
                sourceUrl = null,
                isCached = false,
            )
        }

    private fun writeCover(bookId: String, parsed: ParsedBook): File? {
        val bytes = parsed.coverImage ?: return null
        val extension = parsed.coverExtension ?: return null
        coversDir.mkdirs()
        return File(coversDir, "$bookId.$extension").also { it.writeBytes(bytes) }
    }

    private fun moveFile(from: File, to: File) {
        to.parentFile?.mkdirs()
        if (!from.renameTo(to)) {
            from.copyTo(to, overwrite = true)
            from.delete()
        }
    }

    private fun displayName(uri: Uri): String {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { c ->
                if (c.moveToFirst()) {
                    val i = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (i >= 0) c.getString(i)?.let { return it }
                }
            }
        return uri.lastPathSegment ?: "未知文件"
    }

    private companion object {
        const val FAILED = "导入失败"
        const val TAG = "BookImport"
    }
}

/** A removed book takes the new file's title and author; one still on the shelf keeps its own. */
internal fun BookEntity.reimportedFrom(parsed: ParsedBook, now: Long): BookEntity = copy(
    title = if (isDeleted) parsed.title else title,
    author = if (isDeleted) parsed.author else author,
    totalChapters = parsed.chapters.size,
    isDeleted = false,
    updatedAt = now,
)
