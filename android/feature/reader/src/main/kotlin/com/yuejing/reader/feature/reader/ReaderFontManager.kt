package com.yuejing.reader.feature.reader

import android.content.Context
import android.graphics.Paint
import android.graphics.Typeface
import android.text.TextPaint
import com.yuejing.reader.core.readerengine.GlyphMeasurer
import java.util.concurrent.ConcurrentHashMap

internal class ReaderFontManager(
    private val context: Context,
) {
    private val typefaceCache = ConcurrentHashMap<Pair<String, Int>, Typeface>()

    fun getTypeface(fontId: String, weight: Int): Typeface {
        val clampedWeight = weight.coerceIn(100, 900)
        return typefaceCache.getOrPut(fontId to clampedWeight) {
            loadTypeface(fontId, clampedWeight)
        }
    }

    private fun loadTypeface(fontId: String, weight: Int): Typeface {
        if (fontId == SOURCE_HAN_SANS_VF_ID) {
            val loaded = runCatching {
                Typeface.Builder(context.assets, SOURCE_HAN_SANS_VF_ASSET)
                    .setFontVariationSettings("'wght' $weight")
                    .build()
            }.getOrNull()
            if (loaded != null) return loaded
        }
        return if (weight >= 600) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
    }

    fun createTextPaint(
        typeface: Typeface,
        textSizePx: Float,
        colorArgb: Int,
    ): TextPaint = TextPaint(
        Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG or Paint.LINEAR_TEXT_FLAG,
    ).apply {
        this.typeface = typeface
        this.textSize = textSizePx
        this.color = colorArgb
        this.letterSpacing = 0f
    }

    /**
     * 为后台线程排版创建独立 Paint 实例的测宽器，避免跨线程共享 Paint。
     */
    fun createMeasurer(typeface: Typeface, textSizePx: Float): GlyphMeasurer {
        val paint = createTextPaint(typeface, textSizePx, 0xFF000000.toInt())
        return GlyphMeasurer { text, out ->
            paint.getTextWidths(text, out)
        }
    }

    companion object {
        const val SOURCE_HAN_SANS_VF_ID = "source_han_sans_sc_vf"
        private const val SOURCE_HAN_SANS_VF_ASSET = "fonts/SourceHanSansSC-VF.subset.ttf"
        const val TITLE_WEIGHT = 700
        const val COVER_BOOK_TITLE_WEIGHT = 500
    }
}
