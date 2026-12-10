package com.yuejing.reader.core.parser

import java.nio.ByteBuffer
import java.security.MessageDigest
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

class BookKeyTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    @Test
    fun smallFileHashesItsFullContentTwice() {
        val bytes = "第一章\n正文🙂".toByteArray()
        val file = temporaryFolder.newFile().apply { writeBytes(bytes) }
        val expected = reference(bytes.size, bytes, bytes)
        assertEquals(expected, BookKey.compute(file))
        assertEquals(expected, BookKey.compute(file))
    }

    @Test
    fun largeFileHashesOnlyTheTwoEndsAndTheSize() {
        val sampleSize = 64 * 1024
        val bytes = ByteArray(2 * sampleSize + 4096) { (it % 251).toByte() }
        val file = temporaryFolder.newFile().apply { writeBytes(bytes) }
        val expected = reference(
            bytes.size,
            bytes.copyOfRange(0, sampleSize),
            bytes.copyOfRange(bytes.size - sampleSize, bytes.size),
        )
        assertEquals(expected, BookKey.compute(file))

        bytes[sampleSize] = (bytes[sampleSize] + 1).toByte()
        file.writeBytes(bytes)
        assertEquals(expected, BookKey.compute(file))

        bytes[bytes.lastIndex] = (bytes.last() + 1).toByte()
        file.writeBytes(bytes)
        assertNotEquals(expected, BookKey.compute(file))
    }

    private fun reference(size: Int, head: ByteArray, tail: ByteArray): String {
        val sizeBytes = ByteBuffer.allocate(8).putLong(size.toLong()).array()
        val digest = MessageDigest.getInstance("SHA-256").digest(sizeBytes + head + tail)
        return "sha256:" + digest.joinToString("") { "%02x".format(it) }
    }
}
