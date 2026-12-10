package com.yuejing.reader.core.data

import android.content.Context
import android.graphics.Typeface
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.File
import java.io.RandomAccessFile
import javax.inject.Inject

data class ReaderFont(
    val id: String,
    val displayName: String,
    val filePath: String?,
    val isVariable: Boolean,
    val isBuiltIn: Boolean,
)

data class FontImportResult(val imported: List<ReaderFont>, val failedNames: List<String>)

class FontRepository @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val fontsDir get() = File(context.filesDir, "fonts")
    private val revision = MutableStateFlow(0)

    /** Built-in Hanyi Zhonghei (default), Source Han Sans, system font, then imported fonts by import time. */
    val fonts: Flow<List<ReaderFont>> = revision.map {
        withContext(Dispatchers.IO) { listOf(HANYI, BUILT_IN, SYSTEM) + importedFonts() }
    }

    suspend fun import(uris: List<Uri>): FontImportResult = withContext(Dispatchers.IO) {
        val imported = mutableListOf<ReaderFont>()
        val failed = mutableListOf<String>()
        fontsDir.mkdirs()
        for (uri in uris) {
            val name = displayName(uri)
            var target: File? = null
            try {
                val ext = name.substringAfterLast('.', "").lowercase()
                if (ext != "ttf" && ext != "otf") throw IllegalArgumentException("bad extension")
                target = uniqueFile(name)
                val input = context.contentResolver.openInputStream(uri) ?: throw IllegalStateException("no stream")
                input.use { src -> target.outputStream().use { src.copyTo(it) } }
                if (Typeface.Builder(target).build() == null) throw IllegalArgumentException("not loadable")
                imported += toFont(target)
            } catch (e: CancellationException) {
                target?.delete()
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Font import failed: $name", e)
                target?.delete()
                failed += name
            }
        }
        revision.value++
        FontImportResult(imported, failed)
    }

    suspend fun delete(fontId: String) {
        if (!fontId.startsWith(FILE_PREFIX)) return
        withContext(Dispatchers.IO) {
            val name = fontId.removePrefix(FILE_PREFIX)
            if ('/' !in name && name != "..") File(fontsDir, name).delete()
        }
        revision.value++
    }

    private fun importedFonts(): List<ReaderFont> =
        fontsDir.listFiles { f -> f.isFile }.orEmpty().sortedBy { it.lastModified() }.map { toFont(it) }

    private fun toFont(file: File): ReaderFont {
        val info = runCatching {
            RandomAccessFile(file, "r").use { raf ->
                parseSfnt { offset, length ->
                    if (offset >= raf.length()) return@parseSfnt ByteArray(0)
                    val buf = ByteArray(minOf(length.toLong(), raf.length() - offset).toInt())
                    raf.seek(offset)
                    raf.readFully(buf)
                    buf
                }
            }
        }.getOrNull()
        return ReaderFont(
            id = FILE_PREFIX + file.name,
            displayName = info?.familyName ?: file.nameWithoutExtension,
            filePath = file.absolutePath,
            isVariable = info?.isVariable ?: false,
            isBuiltIn = false,
        )
    }

    private fun uniqueFile(name: String): File {
        val safe = name.replace('/', '_')
        var file = File(fontsDir, safe)
        var n = 1
        while (file.exists()) {
            file = File(fontsDir, "${safe.substringBeforeLast('.')}-$n.${safe.substringAfterLast('.')}")
            n++
        }
        return file
    }

    private fun displayName(uri: Uri): String =
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        } ?: uri.lastPathSegment?.substringAfterLast('/') ?: "font.ttf"

    private companion object {
        const val TAG = "FontRepository"
        const val FILE_PREFIX = "file:"
        val HANYI = ReaderFont("hanyi_zhonghei_jian", "汉仪中黑", null, isVariable = false, isBuiltIn = true)
        val BUILT_IN = ReaderFont("source_han_sans_sc_vf", "思源黑体", null, isVariable = true, isBuiltIn = true)
        val SYSTEM = ReaderFont("system", "系统字体", null, isVariable = false, isBuiltIn = true)
    }
}
