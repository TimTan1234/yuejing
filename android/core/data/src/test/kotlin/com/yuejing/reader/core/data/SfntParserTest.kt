package com.yuejing.reader.core.data

import java.io.ByteArrayOutputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SfntParserTest {
    private fun ByteArrayOutputStream.u16(v: Int) { write(v shr 8); write(v) }
    private fun ByteArrayOutputStream.u32(v: Int) { u16(v ushr 16); u16(v and 0xFFFF) }

    private fun fvar(vararg axes: String): ByteArray = ByteArrayOutputStream().apply {
        u16(1); u16(0); u16(16); u16(2); u16(axes.size); u16(20); u16(0); u16(0)
        axes.forEach { write(it.toByteArray(Charsets.ISO_8859_1)); u32(0); u32(0); u32(0); u32(0) }
    }.toByteArray()

    /** records: platform, language, text */
    private fun name(vararg records: Triple<Int, Int, String>): ByteArray {
        val strings = ByteArrayOutputStream()
        val offs = records.map { (_, _, s) ->
            val b = s.toByteArray(Charsets.UTF_16BE)
            (strings.size() to b.size).also { strings.write(b) }
        }
        return ByteArrayOutputStream().apply {
            u16(0); u16(records.size); u16(6 + 12 * records.size)
            records.forEachIndexed { i, (p, l, _) ->
                u16(p); u16(if (p == 3) 1 else 0); u16(l); u16(1); u16(offs[i].second); u16(offs[i].first)
            }
            write(strings.toByteArray())
        }.toByteArray()
    }

    private fun font(tables: Map<String, ByteArray>, tag: Int = 0x00010000): ByteArray {
        var off = 12 + 16 * tables.size
        val out = ByteArrayOutputStream()
        out.u32(tag); out.u16(tables.size); out.u16(0); out.u16(0); out.u16(0)
        tables.forEach { (n, d) ->
            out.write(n.toByteArray(Charsets.ISO_8859_1)); out.u32(0); out.u32(off); out.u32(d.size)
            off += d.size
        }
        tables.values.forEach { out.write(it) }
        return out.toByteArray()
    }

    private fun parse(b: ByteArray) = parseSfnt { o, l ->
        if (o >= b.size) ByteArray(0) else b.copyOfRange(o.toInt(), minOf(b.size.toLong(), o + l).toInt())
    }

    @Test fun variableWithWght() {
        assertTrue(parse(font(mapOf("fvar" to fvar("wdth", "wght"))))!!.isVariable)
    }

    @Test fun fvarWithoutWghtIsNotVariable() {
        assertFalse(parse(font(mapOf("fvar" to fvar("wdth"))))!!.isVariable)
    }

    @Test fun noFvarIsNotVariable() {
        val info = parse(font(mapOf("name" to name(Triple(3, 0x0409, "A")))))!!
        assertFalse(info.isVariable)
    }

    @Test fun prefersChineseName() {
        val n = name(Triple(3, 0x0409, "Source Han"), Triple(3, 0x0804, "思源黑体"))
        assertEquals("思源黑体", parse(font(mapOf("name" to n)))!!.familyName)
    }

    @Test fun fallsBackToEnglishThenNull() {
        val n = name(Triple(3, 0x0409, "Source Han"))
        assertEquals("Source Han", parse(font(mapOf("name" to n)))!!.familyName)
        assertNull(parse(font(mapOf("fvar" to fvar("wght"))))!!.familyName)
    }

    @Test fun otfTagAccepted() {
        assertTrue(parse(font(mapOf("fvar" to fvar("wght")), 0x4F54544F))!!.isVariable)
    }

    @Test fun garbageRejected() {
        assertNull(parse(ByteArray(40) { 7 }))
        assertNull(parse(ByteArray(3)))
    }
}
