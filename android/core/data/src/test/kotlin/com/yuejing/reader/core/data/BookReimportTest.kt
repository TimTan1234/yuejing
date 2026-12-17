package com.yuejing.reader.core.data

import com.yuejing.reader.core.database.BookEntity
import com.yuejing.reader.core.model.ReadStatus
import com.yuejing.reader.core.model.SourceType
import com.yuejing.reader.core.parser.BookKey
import com.yuejing.reader.core.parser.txt.TxtParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import java.io.File

class BookReimportTest {
    @Test
    fun renamedFileUpdatesTitleOfRemovedBookOnly() {
        val file = File.createTempFile("reimport", ".txt")
        try {
            file.writeText("第一章 开始\n正文内容\n第二章 继续\n正文内容\n")
            val before = TxtParser.parse(file, "旧书名.txt")
            val book = BookEntity(
                id = "id", bookKey = BookKey.compute(file), title = before.title, author = before.author,
                sourceType = SourceType.LOCAL_TXT, totalChapters = 0, tocRegex = null,
                readStatus = ReadStatus.READING, groupId = null, isPinned = false, pinnedAt = null,
                lastReadAt = null, addedAt = 1, updatedAt = 1, isDeleted = true,
            )
            val renamed = TxtParser.parse(file, "《新书名》作者：某人.txt")

            val restored = book.reimportedFrom(renamed, now = 2)
            kotlinx.coroutines.runBlocking {
                val dao = FakeBookDao()
                dao.saveMetadata(com.yuejing.reader.core.database.BookMetadataEntity(book.id, "jjwxc", "12345", "旧", null, null, 1))
                dao.invalidateIfRenamed(book, restored.title, restored.author)
                assertFalse(dao.metadata.containsKey(book.id))
            }
            assertEquals("新书名", restored.title)
            assertEquals("某人", restored.author)
            assertEquals(renamed.chapters.size, restored.totalChapters)
            assertEquals(book.bookKey, restored.bookKey)
            assertFalse(restored.isDeleted)

            assertEquals("旧书名", book.copy(isDeleted = false).reimportedFrom(renamed, now = 2).title)
        } finally {
            file.delete()
        }
    }
}
