package com.yuejing.reader.core.data

import android.content.Context
import android.net.Uri
import androidx.room.withTransaction
import com.yuejing.reader.core.data.backup.BackupJson
import com.yuejing.reader.core.data.backup.BackupManifest
import com.yuejing.reader.core.data.backup.BackupMerge
import com.yuejing.reader.core.data.backup.BookDto
import com.yuejing.reader.core.data.backup.BookmarkDto
import com.yuejing.reader.core.data.backup.HighlightNoteDto
import com.yuejing.reader.core.data.backup.ReaderSettingsDto
import com.yuejing.reader.core.data.backup.ReadingProgressDto
import com.yuejing.reader.core.data.backup.ReadingSessionDto
import com.yuejing.reader.core.data.backup.ShelfGroupDto
import com.yuejing.reader.core.data.backup.toDto
import com.yuejing.reader.core.data.backup.toEntity
import com.yuejing.reader.core.database.BookDao
import com.yuejing.reader.core.database.BookFileDao
import com.yuejing.reader.core.database.BookmarkDao
import com.yuejing.reader.core.database.ChapterDao
import com.yuejing.reader.core.database.HighlightNoteDao
import com.yuejing.reader.core.database.ReadingProgressDao
import com.yuejing.reader.core.database.ReadingSessionDao
import com.yuejing.reader.core.database.ShelfGroupDao
import com.yuejing.reader.core.database.YueJingDatabase
import com.yuejing.reader.core.datastore.DeviceIdDataSource
import com.yuejing.reader.core.datastore.ReaderSettingsDataSource
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.InputStream
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.ListSerializer

data class RestoreSummary(val books: Int, val highlights: Int, val bookmarks: Int, val missingFileBooks: Int)

class BackupException(message: String) : Exception(message)

class BackupRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val database: YueJingDatabase,
    private val bookDao: BookDao,
    private val bookFileDao: BookFileDao,
    private val chapterDao: ChapterDao,
    private val shelfGroupDao: ShelfGroupDao,
    private val progressDao: ReadingProgressDao,
    private val bookmarkDao: BookmarkDao,
    private val highlightDao: HighlightNoteDao,
    private val sessionDao: ReadingSessionDao,
    private val settingsSource: ReaderSettingsDataSource,
    private val deviceId: DeviceIdDataSource,
    private val importer: BookImportRepository,
) {
    private val fontsDir get() = File(context.filesDir, "fonts")

    suspend fun estimateSize(includeBookFiles: Boolean, includeFonts: Boolean): Long = withContext(Dispatchers.IO) {
        var size = 0L
        if (includeBookFiles) size += bookFileDao.getAll().sumOf { it.fileSize }
        if (includeFonts) size += fontsDir.listFiles { f -> f.isFile }.orEmpty().sumOf { it.length() }
        size
    }

    suspend fun export(target: Uri, includeBookFiles: Boolean, includeFonts: Boolean) = withContext(Dispatchers.IO) {
        val device = deviceId.get()
        val settings = settingsSource.settings.first().toDto()
        // One transaction for a consistent snapshot; files are streamed afterwards.
        val snap = database.withTransaction {
            Snapshot(
                bookDao.getAll(), shelfGroupDao.getAll(), progressDao.getAll(), bookmarkDao.getAll(),
                highlightDao.getAll(), sessionDao.getAll(), bookFileDao.getAll(),
            )
        }
        val books = snap.books.map { it.toDto() }
        val tables = listOf(
            Table("books", ListSerializer(BookDto.serializer()), books),
            Table("shelf_groups", ListSerializer(ShelfGroupDto.serializer()), snap.groups.map { it.toDto() }),
            Table("reading_progress", ListSerializer(ReadingProgressDto.serializer()), snap.progress.map { it.toDto() }),
            Table("bookmarks", ListSerializer(BookmarkDto.serializer()), snap.bookmarks.map { it.toDto() }),
            Table("highlight_notes", ListSerializer(HighlightNoteDto.serializer()), snap.highlights.map { it.toDto() }),
            Table("reading_sessions", ListSerializer(ReadingSessionDto.serializer()), snap.sessions.map { it.toDto() }),
        )
        val manifest = BackupManifest(
            format = FORMAT,
            version = VERSION,
            createdAt = System.currentTimeMillis(),
            deviceId = device,
            appVersion = context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "",
            includesBookFiles = includeBookFiles,
            includesFonts = includeFonts,
            counts = tables.associate { it.name to it.rows.size },
        )
        val out = context.contentResolver.openOutputStream(target, "w") ?: throw BackupException("无法写入文件")
        ZipOutputStream(out.buffered()).use { zip ->
            zip.putJson("manifest.json", BackupJson.json.encodeToString(BackupManifest.serializer(), manifest))
            for (t in tables) zip.putJson("tables/${t.name}.json", t.encode())
            zip.putJson(
                "settings/reader_settings.json",
                BackupJson.json.encodeToString(ReaderSettingsDto.serializer(), settings),
            )
            if (includeBookFiles) {
                val rowById = snap.files.associateBy { it.bookId }
                for (book in snap.books) {
                    if (book.isDeleted) continue
                    val file = rowById[book.id]?.let { File(it.localFilePath) }?.takeIf { it.isFile } ?: continue
                    zip.putNextEntry(ZipEntry("files/${book.bookKey}.${file.extension}"))
                    file.inputStream().use { it.copyTo(zip) }
                    zip.closeEntry()
                }
            }
            if (includeFonts) {
                for (font in fontsDir.listFiles { f -> f.isFile }.orEmpty()) {
                    zip.putNextEntry(ZipEntry("fonts/${font.name}"))
                    font.inputStream().use { it.copyTo(zip) }
                    zip.closeEntry()
                }
            }
        }
    }

    suspend fun inspect(source: Uri): BackupManifest = withContext(Dispatchers.IO) {
        openZip(source).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                if (entry.name == "manifest.json") return@withContext parseManifest(zip.readBytes())
            }
            throw BackupException(INVALID)
        }
    }

    suspend fun restore(source: Uri, restoreSettings: Boolean): RestoreSummary = withContext(Dispatchers.IO) {
        val work = File(context.cacheDir, "restore-${UUID.randomUUID()}").apply { mkdirs() }
        try {
            val pack = readPackage(source, work)
            applyPackage(pack, restoreSettings)
        } finally {
            work.deleteRecursively()
        }
    }

    private class Pack(
        val books: List<BookDto>,
        val groups: List<ShelfGroupDto>,
        val progress: List<ReadingProgressDto>,
        val bookmarks: List<BookmarkDto>,
        val highlights: List<HighlightNoteDto>,
        val sessions: List<ReadingSessionDto>,
        val settings: ReaderSettingsDto?,
        val bookFiles: Map<String, File>,
        val fonts: List<File>,
    )

    /** Single streaming pass: JSON entries into memory, book and font files into [work]. */
    private suspend fun readPackage(source: Uri, work: File): Pack {
        var manifestSeen = false
        val json = BackupJson.json
        var books = emptyList<BookDto>()
        var groups = emptyList<ShelfGroupDto>()
        var progress = emptyList<ReadingProgressDto>()
        var bookmarks = emptyList<BookmarkDto>()
        var highlights = emptyList<HighlightNoteDto>()
        var sessions = emptyList<ReadingSessionDto>()
        var settings: ReaderSettingsDto? = null
        val bookFiles = mutableMapOf<String, File>()
        val fonts = mutableListOf<File>()
        val localKeys = bookDao.getAll().mapTo(HashSet()) { it.bookKey }
        try {
            openZip(source).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    if (entry.isDirectory) continue
                    val name = entry.name
                    if (name == "manifest.json") {
                        parseManifest(zip.readBytes())
                        manifestSeen = true
                        continue
                    }
                    if (!manifestSeen) throw BackupException(INVALID)
                    when {
                        name == "tables/books.json" -> books = zip.decode(ListSerializer(BookDto.serializer()))
                        name == "tables/shelf_groups.json" ->
                            groups = zip.decode(ListSerializer(ShelfGroupDto.serializer()))
                        name == "tables/reading_progress.json" ->
                            progress = zip.decode(ListSerializer(ReadingProgressDto.serializer()))
                        name == "tables/bookmarks.json" -> bookmarks = zip.decode(ListSerializer(BookmarkDto.serializer()))
                        name == "tables/highlight_notes.json" ->
                            highlights = zip.decode(ListSerializer(HighlightNoteDto.serializer()))
                        name == "tables/reading_sessions.json" ->
                            sessions = zip.decode(ListSerializer(ReadingSessionDto.serializer()))
                        name == "settings/reader_settings.json" ->
                            settings = zip.decode(ReaderSettingsDto.serializer())
                        name.startsWith("files/") -> {
                            val file = safeName(name.removePrefix("files/"))
                            val key = file?.substringBeforeLast('.')
                            val ext = file?.substringAfterLast('.', "")
                            // Only books missing locally need their file.
                            if (file != null && (ext == "txt" || ext == "epub") && key !in localKeys) {
                                val dest = File(work, "files").apply { mkdirs() }.resolve(file)
                                dest.outputStream().use { zip.copyTo(it) }
                                bookFiles[key!!] = dest
                            }
                        }
                        name.startsWith("fonts/") -> {
                            val file = safeName(name.removePrefix("fonts/"))
                            if (file != null && !File(fontsDir, file).exists()) {
                                val dest = File(work, "fonts").apply { mkdirs() }.resolve(file)
                                dest.outputStream().use { zip.copyTo(it) }
                                fonts += dest
                            }
                        }
                    }
                }
            }
        } catch (e: BackupException) {
            throw e
        } catch (e: java.io.IOException) {
            throw BackupException(INVALID)
        } catch (e: kotlinx.serialization.SerializationException) {
            throw BackupException(INVALID)
        }
        if (!manifestSeen) throw BackupException(INVALID)
        return Pack(books, groups, progress, bookmarks, highlights, sessions, settings, bookFiles, fonts)
    }

    private suspend fun applyPackage(pack: Pack, restoreSettings: Boolean): RestoreSummary {
        val plan = database.withTransaction {
            val groupMerge = BackupMerge.mergeById(
                shelfGroupDao.getAll().map { it.toDto() }, pack.groups, { it.id }, { it.updatedAt },
            )
            val groupIds = (shelfGroupDao.getAll().map { it.id } + pack.groups.map { it.id }).toSet()
            val existingBooks = bookDao.getAll()
            val bookMerge = BackupMerge.mergeBooks(
                existingBooks.map { it.toDto() }, pack.books, { it in pack.bookFiles },
            )
            val sessionKeyToId = sessionDao.getAll().associate { Triple(it.bookKey, it.dateEpochDay, it.deviceId) to it.id }
            val sessions = pack.sessions.map { s ->
                sessionKeyToId[Triple(s.bookKey, s.dateEpochDay, s.deviceId)]?.let { s.copy(id = it) } ?: s
            }
            val sessionMerge = BackupMerge.mergeSessions(sessionDao.getAll().map { it.toDto() }, sessions)
            val progressMerge = BackupMerge.mergeById(
                progressDao.getAll().map { it.toDto() }, pack.progress, { it.bookKey }, { it.updatedAt },
            )
            val bookmarkMerge = BackupMerge.mergeById(
                bookmarkDao.getAll().map { it.toDto() }, pack.bookmarks, { it.id }, { it.updatedAt },
            )
            val highlightMerge = BackupMerge.mergeById(
                highlightDao.getAll().map { it.toDto() }, pack.highlights, { it.id }, { it.updatedAt },
            )
            shelfGroupDao.upsertAll(groupMerge.upserts.map { it.toEntity() })
            val byId = existingBooks.associateBy { it.id }
            bookMerge.upserts.forEach { restored ->
                byId[restored.id]?.let { bookDao.invalidateIfRenamed(it, restored.title, restored.author) }
            }
            bookDao.upsertAll(
                bookMerge.upserts.map { b -> (if (b.groupId != null && b.groupId !in groupIds) b.copy(groupId = null) else b).toEntity() },
            )
            progressDao.upsertAll(progressMerge.upserts.map { it.toEntity() })
            bookmarkDao.upsertAll(bookmarkMerge.upserts.map { it.toEntity() })
            highlightDao.upsertAll(highlightMerge.upserts.map { it.toEntity() })
            sessionDao.upsertAll(sessionMerge.upserts.map { it.toEntity() })
            Applied(bookMerge, highlightMerge.upserts.count { !it.isDeleted }, bookmarkMerge.upserts.count { !it.isDeleted })
        }

        // Files after commit. A book whose file cannot be installed is removed again and counted as missing.
        var restored = 0
        var missing = plan.bookMerge.skippedNoFile.size
        for (key in plan.bookMerge.newBookKeys) {
            val dto = pack.books.first { it.bookKey == key }
            val file = pack.bookFiles.getValue(key)
            try {
                val installed = importer.installFile(file, file.name, file.extension, dto.id)
                database.withTransaction {
                    bookFileDao.upsert(installed.fileRow)
                    chapterDao.insertAll(installed.chapters)
                    bookDao.update(bookDao.getById(dto.id)!!.copy(totalChapters = installed.chapters.size))
                }
                restored++
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                bookDao.getById(dto.id)?.let { bookDao.update(it.copy(isDeleted = true)) }
                missing++
            }
        }

        val fonts = fontsDir.apply { mkdirs() }
        for (font in pack.fonts) font.copyTo(File(fonts, font.name), overwrite = false)
        if (restoreSettings && pack.settings != null) {
            settingsSource.update {
                val restoredSettings = pack.settings.toModel()
                val fontName = restoredSettings.fontId.removePrefix("file:")
                if (restoredSettings.fontId.startsWith("file:") && !File(fonts, fontName).exists()) {
                    restoredSettings.copy(fontId = DEFAULT_FONT)
                } else {
                    restoredSettings
                }
            }
        }
        return RestoreSummary(restored, plan.highlights, plan.bookmarks, missing)
    }

    private class Applied(val bookMerge: com.yuejing.reader.core.data.backup.BookMergePlan, val highlights: Int, val bookmarks: Int)

    private class Snapshot(
        val books: List<com.yuejing.reader.core.database.BookEntity>,
        val groups: List<com.yuejing.reader.core.database.ShelfGroupEntity>,
        val progress: List<com.yuejing.reader.core.database.ReadingProgressEntity>,
        val bookmarks: List<com.yuejing.reader.core.database.BookmarkEntity>,
        val highlights: List<com.yuejing.reader.core.database.HighlightNoteEntity>,
        val sessions: List<com.yuejing.reader.core.database.ReadingSessionEntity>,
        val files: List<com.yuejing.reader.core.database.BookFileEntity>,
    )

    private class Table<T>(val name: String, val serializer: KSerializer<List<T>>, val rows: List<T>) {
        fun encode(): String = BackupJson.json.encodeToString(serializer, rows)
    }

    private fun openZip(source: Uri): ZipInputStream =
        ZipInputStream((context.contentResolver.openInputStream(source) ?: throw BackupException(INVALID)).buffered())

    private fun parseManifest(bytes: ByteArray): BackupManifest {
        val manifest = try {
            BackupJson.json.decodeFromString(BackupManifest.serializer(), bytes.decodeToString())
        } catch (e: kotlinx.serialization.SerializationException) {
            throw BackupException(INVALID)
        }
        if (manifest.format != FORMAT) throw BackupException(INVALID)
        if (manifest.version > VERSION) throw BackupException("备份来自更新版本的阅境，请先升级")
        return manifest
    }

    /** Last path segment only; rejects empty names and traversal. */
    private fun safeName(raw: String): String? =
        raw.takeIf { it.isNotEmpty() && '/' !in it && '\\' !in it && it != ".." && it != "." }

    private fun ZipOutputStream.putJson(name: String, text: String) {
        putNextEntry(ZipEntry(name))
        write(text.toByteArray())
        closeEntry()
    }

    private fun <T> InputStream.decode(serializer: KSerializer<T>): T =
        BackupJson.json.decodeFromString(serializer, readBytes().decodeToString())

    private companion object {
        const val FORMAT = "yuejing-backup"
        const val VERSION = 1
        const val INVALID = "不是有效的阅境备份文件"
        const val DEFAULT_FONT = "hanyi_zhonghei_jian"
    }
}
