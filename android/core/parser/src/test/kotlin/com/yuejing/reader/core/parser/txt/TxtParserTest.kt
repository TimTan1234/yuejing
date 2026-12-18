package com.yuejing.reader.core.parser.txt

import com.yuejing.reader.core.model.SourceType
import com.yuejing.reader.core.parser.ParseException
import com.yuejing.reader.core.parser.ParsedBook
import java.io.File
import java.nio.charset.Charset
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull

class TxtParserTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    @Test
    fun detectsUtf8AndUtf16WithBomAndPreservesMixedNewlines() {
        val text = "第一章 开始\r\n正文🙂\rChapter 2 Next\n结尾"
        val cases = listOf(
            Charsets.UTF_8 to byteArrayOf(),
            Charsets.UTF_8 to byteArrayOf(0xef.toByte(), 0xbb.toByte(), 0xbf.toByte()),
            Charsets.UTF_16LE to byteArrayOf(0xff.toByte(), 0xfe.toByte()),
            Charsets.UTF_16BE to byteArrayOf(0xfe.toByte(), 0xff.toByte()),
        )
        for ((charset, bom) in cases) {
            val book = parseAndCheckOffsets(
                text,
                charset,
                listOf(0, text.indexOf("Chapter 2")),
                bom,
            )
            assertEquals("长夜", book.title)
            assertEquals("张三", book.author)
            assertEquals(SourceType.LOCAL_TXT, book.sourceType)
            assertEquals(listOf("第一章 开始", "Chapter 2 Next"), book.chapters.map { it.title })
        }
    }

    @Test
    fun detectsGb18030AndBig5() {
        val simplified = "第一章 江湖\r\n" +
            "远处的山间传来鸟鸣，青石小路延伸到河边。风吹过树林，树叶纷纷落下。\r\n".repeat(80) +
            "第二章 雨夜\n他沿着长街向前走。"
        val traditional = "第一章 山徑\r\n" +
            "遠處的山間傳來鳥鳴，青石小路延伸到河邊。風吹過樹林，樹葉紛紛落下。\r\n".repeat(80) +
            "第二章 雨夜\n他沿著長街向前走。"
        for ((text, charset) in listOf(simplified to "GB18030", traditional to "Big5")) {
            val book = parseAndCheckOffsets(text, Charset.forName(charset), listOf(0, text.indexOf("第二章")))
            assertEquals(2, book.chapters.size)
        }
    }

    @Test
    fun allowsUtf8SequenceCutAtSampleAndDecodeBufferBoundaries() {
        val title = "第一章 开始\n"
        val text = title + "a".repeat(32767 - title.toByteArray().size) + "🙂" +
            "b".repeat(32764) + "🙂\r\n第二章 结尾\n完"
        assertEquals(65535, text.substringBeforeLast("🙂").toByteArray().size)
        parseAndCheckOffsets(text, Charsets.UTF_8, listOf(0, text.indexOf("第二章")))
    }

    @Test
    fun detectsGb18030AfterMultipleAsciiSampleBlocks() {
        val asciiPrefix = "a".repeat(3 * 64 * 1024 - 3) + "\r\n"
        val text = asciiPrefix + "第一章 山间\n" +
            "远处的山间传来鸟鸣，青石小路延伸到河边。风吹过树林，树叶纷纷落下。\r\n".repeat(80) +
            "第二章 雨夜\n他沿着长街向前走。"
        val book = parseAndCheckOffsets(
            text,
            Charset.forName("GB18030"),
            listOf(0, asciiPrefix.length, text.indexOf("第二章")),
        )
        assertEquals(listOf("序", "第一章 山间", "第二章 雨夜"), book.chapters.map { it.title })
    }

    @Test
    fun sentenceEndingsRuleOutBodyLinesWhileCompactTitlesStillMatch() {
        val text = "第二回合他又输了。  \r\n第三部分还没写完！”\n" +
            "第二回 风起\n第二回合又打了一次…\r\n第1章雪夜\n正文"
        val book = parseAndCheckOffsets(
            text,
            Charsets.UTF_8,
            listOf(0, text.indexOf("第二回 风起"), text.indexOf("第1章雪夜")),
        )
        assertEquals(listOf("序", "第二回 风起", "第1章雪夜"), book.chapters.map { it.title })
    }

    @Test
    fun recognizesMarkdownPrefixedAndExclamationChapterHeadings() {
        val text = "深空之影\n作者：虚伪王庭\n\n# 第一章：渊临\n正文一\n# 第六百零四章：完本感言！\n正文二"
        val book = parseAndCheckOffsets(
            text,
            Charsets.UTF_8,
            listOf(0, text.indexOf("# 第一章"), text.indexOf("# 第六百零四章")),
        )
        assertEquals(
            listOf("序", "第一章：渊临", "第六百零四章：完本感言！"),
            book.chapters.map { it.title },
        )
    }

    @Test
    fun keepsCrLfTogetherAcrossDecodeBlocks() {
        val heading = "第一章 起风\n"
        val text = heading + "a".repeat(65535 - heading.toByteArray().size) + "\r\n第二章 雪夜\r终"
        parseAndCheckOffsets(text, Charsets.UTF_8, listOf(0, text.indexOf("第二章")))
    }

    @Test
    fun handlesFourByteGb18030CharacterSplitAcrossBlocks() {
        val charset = Charset.forName("GB18030")
        val heading = "第一章 江湖\n" +
            "远处的山间传来鸟鸣，青石小路延伸到河边。风吹过树林，树叶纷纷落下。\n".repeat(80)
        val text = heading + "a".repeat(65535 - heading.toByteArray(charset).size) +
            "🙂\r\n第二章 雪夜\n终"
        parseAndCheckOffsets(text, charset, listOf(0, text.indexOf("第二章")))
    }

    @Test
    fun groupsVolumesAndKeepsNonblankPreface() {
        val first = "  第一回 初见  \r\n"
        val second = "番外 小记\n"
        val third = "尾声\n"
        val text = "\r\n前言🙂\r\n正文卷\r\n" + first +
            "正文\r\n卷二 新篇\n" + second + "正文\n第三卷 归途\n" + third + "完"
        val book = parseAndCheckOffsets(
            text,
            Charsets.UTF_8,
            listOf(0, text.indexOf(first), text.indexOf(second), text.indexOf(third)),
        )
        assertEquals(listOf("序", "第一回 初见", "番外 小记", "尾声"), book.chapters.map { it.title })
        assertEquals(listOf(null, "正文卷", "卷二 新篇", "第三卷 归途"), book.chapters.map { it.volumeTitle })
    }

    @Test
    fun blankIntroAndVolumeHeadingDoNotCreatePreface() {
        val text = "\r\n正文卷\n  序章\r接下来是正文"
        val book = parseAndCheckOffsets(text, Charsets.UTF_8, listOf(text.indexOf("  序章")))
        assertEquals("序章", book.chapters.single().title)
        assertEquals("正文卷", book.chapters.single().volumeTitle)
    }

    @Test
    fun customPatternOverridesBuiltInChapterPatternAndHonorsLengthLimit() {
        val text = "第一章 内容\n标题：${"甲".repeat(38)}\n  标题：正式  \r\n正文"
        val book = parseAndCheckOffsets(
            text,
            Charsets.UTF_8,
            listOf(0, text.indexOf("  标题")),
            tocRegex = "标题：",
        )
        assertEquals(listOf("序", "标题：正式"), book.chapters.map { it.title })
    }

    @Test
    fun virtualChaptersSplitAtNewlineAndDoNotCreateEmptyTail() {
        val first = "甲".repeat(7999) + "\n🙂\r\n"
        val second = "乙".repeat(9200) + "\r"
        val third = "丙".repeat(8001) + "\n"
        val book = parseAndCheckOffsets(
            first + second + third,
            Charsets.UTF_16LE,
            listOf(0, first.length, first.length + second.length),
            byteArrayOf(0xff.toByte(), 0xfe.toByte()),
        )
        assertEquals(listOf("第 1 节", "第 2 节", "第 3 节"), book.chapters.map { it.title })
    }

    @Test
    fun veryLongLineWithoutNewlinesStaysOneVirtualChapter() {
        val text = "甲".repeat(150_000)
        val book = parseAndCheckOffsets(text, Charsets.UTF_8, listOf(0))
        assertEquals("第 1 节", book.chapters.single().title)
    }

    @Test
    fun invalidInputsThrowParseException() {
        val empty = temporaryFolder.newFile()
        assertFailsWith<ParseException> { TxtParser.parse(empty, "空.txt") }
        val file = temporaryFolder.newFile().apply { writeText("正文") }
        assertFailsWith<ParseException> { TxtParser.parse(file, "正文.txt", "[") }
        assertFailsWith<ParseException> { TxtParser.readChapter(file, "UTF-8", 0, file.length() + 1) }
        file.writeBytes(byteArrayOf(0xef.toByte(), 0xbb.toByte(), 0xbf.toByte(), 0xc0.toByte()))
        assertFailsWith<ParseException> { TxtParser.parse(file, "损坏.txt") }
    }

    private fun parseAndCheckOffsets(
        text: String,
        charset: Charset,
        expectedStarts: List<Int>,
        bom: ByteArray = byteArrayOf(),
        tocRegex: String? = null,
    ): ParsedBook {
        val file: File = temporaryFolder.newFile().apply { writeBytes(bom + text.toByteArray(charset)) }
        val book = TxtParser.parse(file, "《长夜》 作者：张三.txt", tocRegex)
        assertEquals(charset.name(), book.charset)
        val full = file.readBytes().decodeWithoutBom(bom, charset)
        assertEquals(text, full)
        assertEquals(expectedStarts.map(Int::toLong), book.chapters.map { it.globalCharStart })
        book.chapters.forEachIndexed { index, chapter ->
            val start = assertNotNull(chapter.byteStart)
            val end = assertNotNull(chapter.byteEnd)
            val global = assertNotNull(chapter.globalCharStart).toInt()
            val next = expectedStarts.getOrElse(index + 1) { full.length }
            assertEquals(index, chapter.index)
            assertEquals(bom.size.toLong() + full.substring(0, global).toByteArray(charset).size, start)
            assertEquals(bom.size.toLong() + full.substring(0, next).toByteArray(charset).size, end)
            val actual = TxtParser.readChapter(file, assertNotNull(book.charset), start, end)
            assertEquals(next - global, actual.length)
            assertEquals(full.substring(global, global + actual.length), actual)
        }
        return book
    }

    private fun ByteArray.decodeWithoutBom(bom: ByteArray, charset: Charset): String =
        String(this, bom.size, size - bom.size, charset)

    @Test
    fun dropsSeparatedChapterCountsFromInferredNamesWithoutTouchingTheIndex() {
        val file = temporaryFolder.newFile().apply { writeText("第一章 夜\n山风🙂\n第二章 雨\n天亮了。") }
        val original = TxtParser.parse(file, "长夜.txt")
        for (name in listOf("长夜 164章", "长夜　１６４ 章", "长夜（共164章）", "长夜 [164章节]", "长夜【164章】")) {
            val parsed = TxtParser.parse(file, "$name.txt")
            assertEquals("长夜", parsed.title, name)
            assertEquals(original.chapters, parsed.chapters)
        }
    }

    @Test
    fun keepsNumbersChapterTitlesAndExplicitTitles() {
        val file = temporaryFolder.newFile().apply { writeText("第一章 开始\n正文\n") }
        for (name in listOf("1984", "长夜 2", "长夜164章", "长夜 第164章", "长夜 第 164章", "164章",
            "长夜 164章 后记", "长夜 第一章", "长夜（164）", "长夜 164章之谜")) {
            assertEquals(name, TxtParser.parse(file, "$name.txt").title, name)
        }
        assertEquals("长夜 164章", TxtParser.parse(file, "《长夜 164章》.txt").title)
    }

    @Test
    fun chapterCountsBeforeOrAfterAuthorDoNotPolluteEitherField() {
        val file = temporaryFolder.newFile().apply { writeText("第一章 开始\n正文\n") }
        for (name in listOf("长夜 164章 作者：张三", "长夜 作者 张三 164章", "《长夜》作者：张三（共164章）")) {
            val parsed = TxtParser.parse(file, "$name.txt")
            assertEquals("长夜" to "张三", parsed.title to parsed.author, name)
        }
    }

    @Test
    fun separatesAuthorFromFileNameWithoutBrackets() {
        val file = File.createTempFile("name", ".txt")
        try {
            file.writeText("第一章 开始\n正文\n")
            fun parsed(name: String) = TxtParser.parse(file, name).let { it.title to it.author }
            assertEquals("长夜" to "张三", parsed("长夜  作者 张三.txt"))
            assertEquals("长夜" to "张三", parsed("长夜 作者：张三.txt"))
            assertEquals("长夜" to "张三", parsed("《长夜》作者 张三.txt"))
            assertEquals("我是作者 他是读者" to "", parsed("我是作者 他是读者.txt"))
            assertEquals("作者：张三" to "张三", parsed("作者：张三.txt"))
        } finally {
            file.delete()
        }
    }
}
