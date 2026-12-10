package com.yuejing.reader.core.parser.txt

import org.mozilla.universalchardet.UniversalDetector
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.CharBuffer
import java.nio.charset.Charset
import java.util.Locale

internal data class TxtEncoding(val charset: Charset, val bomSize: Int) {
    companion object {
        private const val SAMPLE_SIZE = 64 * 1024

        fun detect(input: RandomAccessFile): TxtEncoding {
            val size = input.length()
            val sample = ByteArray(minOf(size, SAMPLE_SIZE.toLong()).toInt())
            var sampleLength = sample.size
            input.readFully(sample)
            if (sample.startsWithBytes(0xef, 0xbb, 0xbf)) return TxtEncoding(Charsets.UTF_8, 3)
            if (sample.startsWithBytes(0xff, 0xfe)) return TxtEncoding(Charsets.UTF_16LE, 2)
            if (sample.startsWithBytes(0xfe, 0xff)) return TxtEncoding(Charsets.UTF_16BE, 2)

            var firstNonAscii = sample.firstNonAscii(sampleLength)
            while (firstNonAscii < 0) {
                val remaining = size - input.filePointer
                if (remaining == 0L) return TxtEncoding(Charsets.UTF_8, 0)
                sampleLength = minOf(remaining, sample.size.toLong()).toInt()
                input.readFully(sample, 0, sampleLength)
                firstNonAscii = sample.firstNonAscii(sampleLength)
            }
            if (firstNonAscii > 0 && input.filePointer < size) {
                // Sample from the first non-ASCII byte even if it fell at the edge of a block.
                val sampleStart = input.filePointer - sampleLength + firstNonAscii
                input.seek(sampleStart)
                sampleLength = minOf(size - sampleStart, sample.size.toLong()).toInt()
                input.readFully(sample, 0, sampleLength)
            }

            val utf8 = Charsets.UTF_8.newDecoder().decode(
                ByteBuffer.wrap(sample, 0, sampleLength),
                CharBuffer.allocate(sampleLength),
                input.filePointer == size,
            )
            if (utf8.isUnderflow) return TxtEncoding(Charsets.UTF_8, 0)

            val detector = UniversalDetector(null)
            detector.handleData(sample, 0, sampleLength)
            detector.dataEnd()
            val name = when (val detected = detector.detectedCharset?.uppercase(Locale.ROOT)) {
                null, "GBK", "GB2312" -> "GB18030"
                else -> detected
            }
            val charset = if (Charset.isSupported(name)) Charset.forName(name) else Charset.forName("GB18030")
            return TxtEncoding(charset, 0)
        }

        private fun ByteArray.firstNonAscii(length: Int): Int {
            for (index in 0 until length) {
                if (this[index] < 0) return index
            }
            return -1
        }

        private fun ByteArray.startsWithBytes(vararg prefix: Int): Boolean =
            size >= prefix.size && prefix.indices.all { (this[it].toInt() and 0xff) == prefix[it] }
    }
}
