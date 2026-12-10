package com.yuejing.reader.core.parser

import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.security.MessageDigest

object BookKey {
    fun compute(file: File): String = try {
        RandomAccessFile(file, "r").use { input ->
            val size = input.length()
            val sample = ByteArray(minOf(64L * 1024, size).toInt())
            val digest = MessageDigest.getInstance("SHA-256")
            digest.update(ByteBuffer.allocate(Long.SIZE_BYTES).putLong(size).array())
            input.readFully(sample)
            digest.update(sample)
            input.seek(size - sample.size)
            input.readFully(sample)
            digest.update(sample)
            digest.digest().joinToString("", prefix = "sha256:") { "%02x".format(it.toInt() and 0xff) }
        }
    } catch (error: IOException) {
        throw ParseException("无法读取文件以计算书籍标识", error)
    }
}
