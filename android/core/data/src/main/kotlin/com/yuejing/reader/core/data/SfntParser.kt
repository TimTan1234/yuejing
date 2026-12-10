package com.yuejing.reader.core.data

/** Reads `length` bytes at `offset`; returns fewer (or empty) bytes when out of range. */
typealias SfntSource = (offset: Long, length: Int) -> ByteArray

data class SfntInfo(val isVariable: Boolean, val familyName: String?)

private data class TableEntry(val offset: Long, val length: Long)

private const val MAX_NAME_TABLE = 1 shl 20

private fun ByteArray.u16(i: Int) = ((this[i].toInt() and 0xFF) shl 8) or (this[i + 1].toInt() and 0xFF)
private fun ByteArray.u32(i: Int) = (u16(i).toLong() shl 16) or u16(i + 2).toLong()

/** Returns null when the source is not a TrueType/OpenType font. Reads only the directory and needed tables. */
fun parseSfnt(source: SfntSource): SfntInfo? {
    var base = 0L
    var head = source(0, 12)
    if (head.size < 12) return null
    if (String(head, 0, 4, Charsets.ISO_8859_1) == "ttcf") {
        val first = source(12, 4)
        if (first.size < 4) return null
        base = first.u32(0)
        head = source(base, 12)
        if (head.size < 12) return null
    }
    val version = head.u32(0)
    val tag = String(head, 0, 4, Charsets.ISO_8859_1)
    if (version != 0x00010000L && tag != "OTTO" && tag != "true") return null
    val numTables = head.u16(4)
    val dir = source(base + 12, numTables * 16)
    if (dir.size < numTables * 16) return null
    val tables = HashMap<String, TableEntry>()
    for (i in 0 until numTables) {
        val o = i * 16
        tables[String(dir, o, 4, Charsets.ISO_8859_1)] = TableEntry(dir.u32(o + 8), dir.u32(o + 12))
    }
    val variable = tables["fvar"]?.let { hasWghtAxis(source, it) } ?: false
    val family = tables["name"]?.let { familyName(source, it) }
    return SfntInfo(variable, family)
}

private fun hasWghtAxis(source: SfntSource, fvar: TableEntry): Boolean {
    val h = source(fvar.offset, 16)
    if (h.size < 16) return false
    val axesOffset = h.u16(4)
    val axisCount = h.u16(8)
    val axisSize = h.u16(10)
    if (axisSize < 4) return false
    val axes = source(fvar.offset + axesOffset, axisCount * axisSize)
    for (i in 0 until axisCount) {
        val o = i * axisSize
        if (o + 4 > axes.size) return false
        if (String(axes, o, 4, Charsets.ISO_8859_1) == "wght") return true
    }
    return false
}

private fun familyName(source: SfntSource, name: TableEntry): String? {
    val t = source(name.offset, minOf(name.length, MAX_NAME_TABLE.toLong()).toInt())
    if (t.size < 6) return null
    val count = t.u16(2)
    val stringOffset = t.u16(4)
    var best: String? = null
    var bestRank = Int.MAX_VALUE
    for (i in 0 until count) {
        val r = 6 + i * 12
        if (r + 12 > t.size) break
        val platform = t.u16(r)
        if (t.u16(r + 6) != 1 || (platform != 3 && platform != 0)) continue
        val lang = t.u16(r + 4)
        val rank = when {
            platform == 3 && (lang and 0xFF) == 0x04 -> 0 // any Chinese locale
            platform == 3 && lang == 0x0409 -> 1
            else -> 2
        }
        if (rank >= bestRank) continue
        val start = stringOffset + t.u16(r + 10)
        val len = t.u16(r + 8)
        if (start + len > t.size) continue
        val s = String(t, start, len, Charsets.UTF_16BE).trim()
        if (s.isNotEmpty()) {
            best = s
            bestRank = rank
        }
    }
    return best
}
