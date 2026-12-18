package com.yuejing.reader.core.data.telegram

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.File
import java.util.zip.CRC32
import java.util.zip.ZipException
import java.util.zip.ZipFile

/** TDLib owns its cache. Only a separate, size-checked file may be moved by the local importer. */
internal suspend fun <T> TelegramStore.stage(path: String, book: TelegramBook, consume: suspend (File) -> T): T {
    val source = File(path).canonicalFile
    if (!source.toPath().startsWith(downloads.canonicalFile.toPath()) ||
        !source.isFile || source.length() != book.bytes || book.bytes !in 1..MAX_BOOK_BYTES
    ) fail(TelegramProblem.INVALID_FILE)
    val tmp = File.createTempFile("book-", ".tmp", staging)
    try {
        source.inputStream().use { input ->
            tmp.outputStream().use { output ->
                val buffer = ByteArray(64 * 1024)
                var copied = 0L
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val count = input.read(buffer)
                    if (count < 0) break
                    copied += count
                    if (copied > book.bytes) fail(TelegramProblem.INVALID_FILE)
                    output.write(buffer, 0, count)
                }
                if (copied != book.bytes) fail(TelegramProblem.INVALID_FILE)
            }
        }
        when (book.format) {
            "TXT" -> tmp.checkText()
            "EPUB" -> tmp.checkArchive()
            else -> fail(TelegramProblem.INVALID_FILE)
        }
        currentCoroutineContext().ensureActive()
        return consume(tmp)
    } finally {
        tmp.delete()
    }
}

private fun File.checkText() {
    val bytes = ByteArray(minOf(8192L, length()).toInt())
    inputStream().use { java.io.DataInputStream(it).readFully(bytes) }
    val header = bytes.toString(Charsets.ISO_8859_1)
    val utf16 = header.startsWith("\u00ff\u00fe") || header.startsWith("\u00fe\u00ff")
    if (header.startsWith("PK\u0003\u0004") || header.startsWith("%PDF-") || header.startsWith("\u007fELF") ||
        (!utf16 && '\u0000' in header)
    ) fail(TelegramProblem.INVALID_FILE)
}

// The EPUB parser loads some entries in memory. Verify actual expanded sizes before parsing.
private suspend fun File.checkArchive() {
    try {
        ZipFile(this).use { zip ->
            if (zip.size() > 20_000 || zip.getEntry("META-INF/container.xml") == null) {
                fail(TelegramProblem.INVALID_FILE)
            }
            val buffer = ByteArray(64 * 1024)
            var total = 0L
            val entries = zip.entries()
            while (entries.hasMoreElements()) {
                val entry = entries.nextElement()
                if (entry.isDirectory) continue
                if (entry.size !in 0..16L * 1024 * 1024) fail(TelegramProblem.INVALID_FILE)
                val checksum = CRC32()
                var expanded = 0L
                zip.getInputStream(entry).use { input ->
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val n = input.read(buffer)
                        if (n < 0) break
                        total += n
                        expanded += n
                        if (expanded > entry.size || total > 256L * 1024 * 1024) fail(TelegramProblem.INVALID_FILE)
                        checksum.update(buffer, 0, n)
                    }
                }
                if (expanded != entry.size || checksum.value != entry.crc) fail(TelegramProblem.INVALID_FILE)
            }
        }
    } catch (_: ZipException) {
        fail(TelegramProblem.INVALID_FILE)
    }
}
