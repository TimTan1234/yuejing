package com.yuejing.reader.core.parser.txt

import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.CharBuffer
import java.nio.charset.Charset

internal interface TxtLineParts {
    fun text(chars: CharBuffer, from: Int, until: Int)
    fun newline(char: Char, byteEnd: Long)
}

/** Newlines in these encodings can be located directly in aligned source bytes. */
internal enum class NewlineBytes(private val width: Int) {
    SINGLE_BYTE(1),
    UTF16_LE(2),
    UTF16_BE(2);

    fun forEachLinePart(
        input: RandomAccessFile,
        charset: Charset,
        start: Long,
        end: Long,
        parts: TxtLineParts,
    ) {
        val newlines = if (charset.name() == "GB18030") NewlineOffsets() else null
        decodeBlocks(input, charset, start, end, newlines) { chars, bytes, blockStart ->
            if (newlines != null && newlines.available) {
                var textStart = 0
                for (line in 0 until newlines.size) {
                    val charIndex = newlines.charIndexes[line]
                    if (textStart < charIndex) parts.text(chars, textStart, charIndex)
                    parts.newline(chars[charIndex], blockStart + newlines.byteEnds[line])
                    textStart = charIndex + 1
                }
                if (textStart < chars.length) parts.text(chars, textStart, chars.length)
            } else {
                var textStart = 0
                var nextByte = 0
                val decoded = chars.array()
                val charCount = chars.length
                for (index in 0 until charCount) {
                    val char = decoded[index]
                    if (char != '\r' && char != '\n') continue
                    if (textStart < index) parts.text(chars, textStart, index)
                    // Neither CR nor LF is a trail byte in the supported byte encodings.
                    nextByte = afterNewline(bytes, nextByte, char.code)
                    parts.newline(char, blockStart + nextByte)
                    textStart = index + 1
                }
                if (textStart < charCount) parts.text(chars, textStart, charCount)
            }
        }
    }

    private fun afterNewline(bytes: ByteArray, start: Int, newline: Int): Int {
        var index = start
        if (this == SINGLE_BYTE) {
            while (bytes[index].toInt() != newline) index++
        } else {
            val low = if (this == UTF16_LE) 0 else 1
            val high = 1 - low
            while (bytes[index + low].toInt() != newline || bytes[index + high].toInt() != 0) index += width
        }
        return index + width
    }

    companion object {
        fun forCharset(charset: Charset): NewlineBytes? = when (charset.name()) {
            "UTF-8", "GB18030", "GBK", "GB2312", "Big5", "US-ASCII" -> SINGLE_BYTE
            "UTF-16LE" -> UTF16_LE
            "UTF-16BE" -> UTF16_BE
            else -> null
        }
    }
}

/** All supported fast-path decoders produce at most one UTF-16 unit per input byte. */
internal inline fun decodeBlocks(
    input: RandomAccessFile,
    charset: Charset,
    start: Long,
    end: Long,
    newlines: NewlineOffsets? = null,
    consume: (CharBuffer, ByteArray, Long) -> Unit,
) {
    val bufferSize = minOf(64L * 1024, end - start).toInt()
    if (bufferSize == 0) return

    val decoder = charset.newDecoder()
    val doubleByteTable = if (newlines != null && bufferSize == 64 * 1024) {
        Gb18030DoubleByte.table
    } else {
        null
    }
    val bytes = ByteArray(bufferSize)
    val source = ByteBuffer.wrap(bytes).apply { limit(0) }
    val chars = CharBuffer.allocate(bufferSize)
    var blockStart = start
    input.seek(start)
    while (true) {
        // Keep an incomplete character at the end of the block for the next decoder call.
        blockStart += source.position()
        source.compact()
        val buffered = source.position()
        val unread = end - blockStart - buffered
        val count = minOf(unread, source.remaining().toLong()).toInt()
        input.readFully(bytes, buffered, count)
        source.position(buffered + count)
        source.flip()
        chars.clear()
        val atEnd = count.toLong() == unread
        if (newlines != null) {
            newlines.size = 0
            newlines.available = doubleByteTable != null &&
                Gb18030DoubleByte.decode(source, chars, doubleByteTable, atEnd, newlines)
        }
        if (newlines?.available != true) {
            val result = decoder.decode(source, chars, atEnd)
            if (result.isError) result.throwException()
            if (atEnd) {
                val flushed = decoder.flush(chars)
                if (flushed.isError) flushed.throwException()
            }
        }
        chars.flip()
        consume(chars, bytes, blockStart)
        if (atEnd) return
    }
}

internal class NewlineOffsets {
    val charIndexes = IntArray(64 * 1024)
    val byteEnds = IntArray(64 * 1024)
    var size = 0
    var available = false
}

/** Reuses the platform's exact mappings for GB18030's common one- and two-byte characters. */
internal object Gb18030DoubleByte {
    private const val UNMAPPED = '\uD800'

    val table: CharArray by lazy {
        val mapping = CharArray(65536) { UNMAPPED }
        val decoder = Charset.forName("GB18030").newDecoder()
        val bytes = ByteBuffer.allocate(2)
        val chars = CharBuffer.allocate(2)
        for (lead in 0x81..0xfe) {
            for (trail in 0x40..0xfe) {
                if (trail == 0x7f) continue
                bytes.clear()
                bytes.put(lead.toByte()).put(trail.toByte()).flip()
                chars.clear()
                val result = decoder.reset().decode(bytes, chars, true)
                if (result.isUnderflow && !bytes.hasRemaining() && chars.position() == 1) {
                    mapping[(lead shl 8) or trail] = chars[0]
                }
            }
        }
        mapping
    }

    fun decode(
        source: ByteBuffer,
        target: CharBuffer,
        mapping: CharArray,
        atEnd: Boolean,
        newlines: NewlineOffsets,
    ): Boolean {
        val bytes = source.array()
        val chars = target.array()
        val limit = source.limit()
        var read = 0
        var written = 0
        var line = 0
        val charIndexes = newlines.charIndexes
        val byteEnds = newlines.byteEnds
        while (read < limit) {
            val lead = bytes[read].toInt()
            if (lead >= 0) {
                if (lead == 10 || lead == 13) {
                    charIndexes[line] = written
                    byteEnds[line++] = read + 1
                }
                chars[written++] = lead.toChar()
                read++
            } else {
                if (read + 1 == limit) {
                    if (atEnd) return false
                    break
                }
                val key = ((lead and 0xff) shl 8) or (bytes[read + 1].toInt() and 0xff)
                val char = mapping[key]
                // Four-byte sequences and unmapped pairs are handled by the platform decoder.
                if (char == UNMAPPED) return false
                chars[written++] = char
                read += 2
            }
        }
        source.position(read)
        target.position(written)
        newlines.size = line
        return true
    }
}
