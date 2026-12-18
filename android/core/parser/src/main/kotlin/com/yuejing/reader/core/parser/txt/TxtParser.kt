package com.yuejing.reader.core.parser.txt

import com.yuejing.reader.core.model.SourceType
import com.yuejing.reader.core.model.withoutTxtChapterCount
import com.yuejing.reader.core.parser.ParseException
import com.yuejing.reader.core.parser.ParsedBook
import com.yuejing.reader.core.parser.ParsedChapter
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.CharBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.util.regex.PatternSyntaxException

object TxtParser {
    private const val NUMERAL = "[零〇一二两三四五六七八九十百千万0-9]+"
    private const val HEADING_PREFIX = "(?:#{1,6}\\s*|[☆★◆◇■□●○※•·]+\\s*)?"
    private val markdownHeadingPrefix = Regex("^#{1,6}\\s*")
    private val chapterPattern = Regex(
        "${HEADING_PREFIX}(?:第${NUMERAL}[章回节集部篇]|Chapter\\s+\\d+|番外|楔子|序章|序言|尾声|后记)",
        RegexOption.IGNORE_CASE,
    )
    private val volumePattern = Regex("${HEADING_PREFIX}(?:第${NUMERAL}卷|卷${NUMERAL}|(?:正文卷|序卷|番外卷|终卷)$)")
    private val titleInBrackets = Regex("《([^》]+)》")
    private val authorInName = Regex("(?:作者\\s*[:：]|(?<=[\\s》])作者\\s)\\s*([^《]+)")

    fun parse(file: File, fileName: String, tocRegex: String? = null): ParsedBook = readTxt(file) { input ->
        val pattern = try {
            tocRegex?.takeIf { it.isNotEmpty() }?.let(::Regex) ?: chapterPattern
        } catch (error: PatternSyntaxException) {
            throw ParseException("分章正则表达式无效", error)
        }

        val encoding = TxtEncoding.detect(input)
        val size = input.length()
        val start = Position(encoding.bomSize.toLong(), 0)
        if (size <= start.byte) throw ParseException("TXT 文件为空")

        val chapters = ChapterIndex(start, pattern)
        val newlineBytes = NewlineBytes.forCharset(encoding.charset)
        if (newlineBytes != null) {
            newlineBytes.forEachLinePart(input, encoding.charset, start.byte, size, chapters)
        } else {
            DecodedRange(input, encoding.charset, start.byte, size).forEach { chars, byteEnd ->
                val char = chars[0]
                if (char == '\r' || char == '\n') chapters.newline(char, byteEnd) else chapters.text(chars, 0, chars.length)
            }
        }

        val baseName = fileName.substringBeforeLast('.').trim()
        val author = authorInName.find(baseName)
        val inferred = author?.let { baseName.removeRange(it.range).trim() }?.ifEmpty { null } ?: baseName
        ParsedBook(
            title = titleInBrackets.find(baseName)?.groupValues?.get(1)
                ?: withoutTxtChapterCount(inferred),
            author = author?.groupValues?.get(1)?.let(::withoutTxtChapterCount).orEmpty(),
            sourceType = SourceType.LOCAL_TXT,
            charset = encoding.charset.name(),
            chapters = chapters.finish(size),
            coverImage = null,
            coverExtension = null,
        )
    }

    fun readChapter(file: File, charset: String, byteStart: Long, byteEnd: Long): String =
        readTxt(file) { input ->
            if (byteStart < 0 || byteEnd < byteStart || byteEnd > input.length()) {
                throw ParseException("TXT 章节字节范围无效")
            }
            val encoding = try {
                Charset.forName(charset)
            } catch (error: IllegalArgumentException) {
                throw ParseException("TXT 字符编码不受支持", error)
            }
            if (NewlineBytes.forCharset(encoding) != null) {
                return@readTxt buildString {
                    decodeBlocks(input, encoding, byteStart, byteEnd) { chars, _, _ -> append(chars) }
                }
            }
            // ISO-2022 escape sequences can carry decoder state across chapter boundaries.
            val decodeStart = if (encoding.name().contains("ISO-2022", ignoreCase = true)) 0L else byteStart
            buildString {
                DecodedRange(input, encoding, decodeStart, byteEnd).forEach { chars, nextByte ->
                    if (nextByte > byteStart) append(chars)
                }
            }
        }

    private inline fun <T> readTxt(file: File, read: (RandomAccessFile) -> T): T = try {
        RandomAccessFile(file, "r").use(read)
    } catch (error: CharacterCodingException) {
        throw ParseException("TXT 内容与检测到的字符编码不符，或文件已损坏", error)
    } catch (error: IOException) {
        throw ParseException("无法读取 TXT 文件", error)
    }

    private data class Position(val byte: Long, val chars: Long)

    private class TitleCandidate {
        private val prefix = StringBuilder(MAX_LENGTH + 1)
        private var trimmedLength = 0

        val hasText: Boolean get() = trimmedLength > 0

        fun append(chars: CharBuffer, from: Int, until: Int) {
            if (trimmedLength > MAX_LENGTH) return
            var first = from
            if (prefix.isEmpty()) {
                while (first < until && chars[first].isWhitespace()) first++
                if (first == until) return
            }
            var last = until
            while (last > first && chars[last - 1].isWhitespace()) last--
            if (last > first) trimmedLength = minOf(MAX_LENGTH + 1, prefix.length + last - first)
            if (trimmedLength <= MAX_LENGTH) {
                val limit = minOf(until, first + MAX_LENGTH + 1 - prefix.length)
                prefix.append(chars, first, limit)
            }
        }

        fun title(): CharSequence? {
            if (trimmedLength !in 1..MAX_LENGTH || prefix[trimmedLength - 1] in SENTENCE_ENDINGS) return null
            prefix.setLength(trimmedLength)
            return prefix
        }

        fun clear() {
            prefix.setLength(0)
            trimmedLength = 0
        }

        private companion object {
            const val MAX_LENGTH = 40
            const val SENTENCE_ENDINGS = "。…”」』"
        }
    }

    private class ChapterIndex(private val start: Position, pattern: Regex) : TxtLineParts {
        private data class Entry(val position: Position, val title: String, val volume: String? = null)

        private val volumeMatcher = volumePattern.toPattern().matcher("")
        private val chapterMatcher = pattern.toPattern().matcher("")
        private val entries = mutableListOf<Entry>()
        private val virtualEntries = mutableListOf(Entry(start, "第 1 节"))
        private var volume: String? = null
        private var hasPreface = false

        private val line = TitleCandidate()
        private var lineStartByte = start.byte
        private var lineStartChar = start.chars
        private var bytePosition = start.byte
        private var charPosition = start.chars
        private var pendingCr = false

        override fun text(chars: CharBuffer, from: Int, until: Int) {
            finishPendingCr()
            charPosition += until - from
            line.append(chars, from, until)
        }

        override fun newline(char: Char, byteEnd: Long) {
            if (char == '\r') finishPendingCr()
            bytePosition = byteEnd
            charPosition++
            if (char == '\r') {
                pendingCr = true
            } else {
                finishLine(newlineLength = if (pendingCr) 2 else 1)
                pendingCr = false
            }
        }

        private fun finishPendingCr() {
            if (pendingCr) {
                finishLine(newlineLength = 1)
                pendingCr = false
            }
        }

        private fun finishLine(newlineLength: Int) {
            val title = line.title()
            when {
                title != null && volumeMatcher.reset(title).lookingAt() ->
                    volume = title.toString().replace(markdownHeadingPrefix, "")
                title != null && chapterMatcher.reset(title).lookingAt() -> {
                    if (entries.isEmpty()) {
                        virtualEntries.clear()
                        if (hasPreface) entries.add(Entry(start, "序"))
                    }
                    val cleanTitle = title.toString().replace(markdownHeadingPrefix, "")
                    entries.add(Entry(Position(lineStartByte, lineStartChar), cleanTitle, volume))
                }
                entries.isEmpty() && line.hasText -> hasPreface = true
            }
            if (entries.isEmpty() && newlineLength > 0) {
                val charsBeforeNewline = charPosition - newlineLength - virtualEntries.last().position.chars
                if (charsBeforeNewline >= 8000) {
                    virtualEntries.add(Entry(Position(bytePosition, charPosition), "第 ${virtualEntries.size + 1} 节", volume))
                }
            }
            line.clear()
            lineStartByte = bytePosition
            lineStartChar = charPosition
        }

        fun finish(fileSize: Long): List<ParsedChapter> {
            finishPendingCr()
            if (charPosition == 0L) throw ParseException("TXT 文件为空")
            if (lineStartChar < charPosition) {
                bytePosition = fileSize
                finishLine(newlineLength = 0)
            }
            val starts = entries.ifEmpty {
                virtualEntries.takeWhile { it.position.chars < charPosition }
            }
            return starts.mapIndexed { index, entry ->
                ParsedChapter(
                    index = index,
                    title = entry.title,
                    volumeTitle = entry.volume,
                    byteStart = entry.position.byte,
                    byteEnd = starts.getOrNull(index + 1)?.position?.byte ?: fileSize,
                    globalCharStart = entry.position.chars,
                    href = null,
                )
            }
        }
    }
}
