package com.yuejing.reader.core.readerengine

fun interface GlyphMeasurer {
    /**
     * 把 text 中每个 UTF-16 单元的前进宽度写入 out（out.size >= text.length）。
     * 代理对的第二个单元写 0。不含字距。
     */
    fun advances(text: String, out: FloatArray)
}

data class TypesetSpec(
    val contentWidth: Float,
    val contentHeight: Float,
    val bodyFontPx: Float,
    val lineHeightPx: Float,
    val paragraphSpacingPx: Float,
    val letterSpacingPx: Float,
    val firstLineIndent: Boolean,
    val justify: Boolean,
    val titleFontPx: Float,
    val titleLineHeightPx: Float,
    val titleGapAfterPx: Float,
    val punctuationCompression: Boolean = false,
)

data class VolumeCover(val bookTitle: String, val volumeTitle: String)

class Line(
    val text: String,
    val start: Int,
    val end: Int,
    val x: FloatArray,
    val top: Float,
    val height: Float,
    val isTitle: Boolean,
    val rawStart: Int,
) {
    internal var lastGlyphAdvance: Float = Float.NaN
    internal var justificationGap: Float = 0f
}

class PlacedImage(
    val zipPath: String,
    val left: Float,
    val top: Float,
    val width: Float,
    val height: Float,
    val rawStart: Int,
)

sealed interface Page {
    val rawStart: Int

    class Cover(val cover: VolumeCover) : Page { override val rawStart = 0 }

    class Content(val lines: List<Line>, val images: List<PlacedImage>, override val rawStart: Int) : Page
}

class ChapterLayout(val chapterIndex: Int, val pages: List<Page>) {
    /** 返回 rawStart <= rawOffset 的最后一页；若没有这样的页，返回第一个内容页。 */
    fun pageIndexForOffset(rawOffset: Int): Int {
        for (index in pages.indices.reversed()) {
            if (pages[index].rawStart <= rawOffset) return index
        }
        return pages.indexOfFirst { it is Page.Content }.coerceAtLeast(0)
    }
}
