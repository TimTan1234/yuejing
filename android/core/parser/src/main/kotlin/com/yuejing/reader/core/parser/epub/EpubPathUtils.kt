package com.yuejing.reader.core.parser.epub

import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets
import java.util.zip.ZipEntry
import java.util.zip.ZipFile

internal object EpubPathUtils {

    /**
     * 剥离 fragment (#...) 与 query (?...)，做 URL 百分号解码并规范化路径分隔符与 ../。
     */
    fun normalizeZipPath(rawPath: String): String {
        val withoutFragment = rawPath.substringBefore('#').substringBefore('?').trim()
        val decoded = percentDecode(withoutFragment).replace('\\', '/')
        return collapseSegments(decoded)
    }

    /**
     * 将相对于 [baseFilePath]（如 "OEBPS/text/ch1.xhtml"）的 [relativeHref] 解析为 zip 内规范路径。
     */
    fun resolvePath(baseFilePath: String, relativeHref: String): String {
        val withoutFragment = relativeHref.substringBefore('#').substringBefore('?').trim()
        val decoded = percentDecode(withoutFragment).replace('\\', '/')
        if (decoded.startsWith("/")) {
            return collapseSegments(decoded)
        }
        val normalizedBase = normalizeZipPath(baseFilePath)
        val baseDir = normalizedBase.substringBeforeLast('/', "")
        val combined = if (baseDir.isEmpty()) decoded else "$baseDir/$decoded"
        return collapseSegments(combined)
    }

    /**
     * 安全百分号解码：仅解码合法的 %XX UTF-8 序列，不把 '+' 误转为空格。
     */
    fun percentDecode(input: String): String {
        if ('%' !in input) return input
        val out = ByteArrayOutputStream(input.length)
        var i = 0
        while (i < input.length) {
            val ch = input[i]
            if (ch == '%' && i + 2 < input.length) {
                val hi = Character.digit(input[i + 1], 16)
                val lo = Character.digit(input[i + 2], 16)
                if (hi >= 0 && lo >= 0) {
                    out.write((hi shl 4) or lo)
                    i += 3
                    continue
                }
            }
            val bytes = ch.toString().toByteArray(StandardCharsets.UTF_8)
            out.write(bytes)
            i++
        }
        return String(out.toByteArray(), StandardCharsets.UTF_8)
    }

    private fun collapseSegments(path: String): String {
        val stack = ArrayDeque<String>()
        for (segment in path.split('/')) {
            when {
                segment.isEmpty() || segment == "." -> Unit
                segment == ".." -> if (stack.isNotEmpty()) stack.removeLast()
                else -> stack.addLast(segment)
            }
        }
        return stack.joinToString("/")
    }

    /**
     * 在 ZipFile 中按规范路径查找条目，兼容未编码/已编码或大小写差异。
     */
    fun findEntry(zip: ZipFile, normalizedPath: String): ZipEntry? {
        if (normalizedPath.isEmpty()) return null
        zip.getEntry(normalizedPath)?.let { return it }
        val entries = zip.entries()
        while (entries.hasMoreElements()) {
            val entry = entries.nextElement()
            val candidate = normalizeZipPath(entry.name)
            if (candidate == normalizedPath || candidate.equals(normalizedPath, ignoreCase = true)) {
                return entry
            }
        }
        return null
    }
}
