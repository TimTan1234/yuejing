package com.yuejing.reader.core.parser.txt

import java.io.EOFException
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.CharBuffer
import java.nio.charset.Charset

/** Streams decoded characters and reports the source byte position after each Unicode code point. */
internal class DecodedRange(
    private val input: RandomAccessFile,
    charset: Charset,
    start: Long,
    private val end: Long,
) {
    private val decoder = charset.newDecoder()
    private val bytes = ByteBuffer.allocate(32 * 1024).apply { limit(0) }
    private val chars = CharBuffer.allocate(2)
    private var bufferStart = start
    private var endOfInput = start == end
    private var flushing = false

    init {
        input.seek(start)
    }

    fun forEach(consume: (CharBuffer, Long) -> Unit) {
        while (true) {
            chars.clear().limit(1)
            var result = if (flushing) decoder.flush(chars) else decoder.decode(bytes, chars, endOfInput)
            if (result.isOverflow && chars.position() == 0) {
                // A supplementary character needs two UTF-16 units in one decoder call.
                chars.limit(2)
                result = if (flushing) decoder.flush(chars) else decoder.decode(bytes, chars, endOfInput)
            }
            if (result.isError) result.throwException()
            if (chars.position() != 0) {
                chars.flip()
                consume(chars, bufferStart + bytes.position())
            }
            if (result.isUnderflow) {
                if (flushing) return
                if (endOfInput) flushing = true else refill()
            }
        }
    }

    private fun refill() {
        bufferStart += bytes.position()
        bytes.compact()
        val buffered = bytes.position()
        val remaining = end - bufferStart - buffered
        val count = minOf(remaining, bytes.remaining().toLong()).toInt()
        input.readFully(bytes.array(), buffered, count)
        bytes.position(buffered + count)
        bytes.flip()
        endOfInput = remaining == count.toLong()
        if (!endOfInput && count == 0) throw EOFException("解码器无法读取下一个字符")
    }
}
