package com.yuejing.reader.feature.reader

import android.content.Context
import android.graphics.Paint
import android.graphics.Typeface
import android.text.TextPaint
import com.yuejing.reader.core.data.ReaderFont
import com.yuejing.reader.core.readerengine.GlyphMeasurer
import java.io.File
import java.util.concurrent.ConcurrentHashMap

internal class ReaderFontManager(
    private val context: Context,
) {
    private val typefaceCache = ConcurrentHashMap<Pair<String, Int>, Typeface>()
    private val fontRegistry = ConcurrentHashMap<String, ReaderFont>()
    @Volatile
    private var cachedHanYiTypeface: Typeface? = null

    fun updateFonts(fonts: List<ReaderFont>) {
        fontRegistry.clear()
        for (font in fonts) {
            fontRegistry[font.id] = font
        }
    }

    fun isVariableFont(fontId: String): Boolean {
        return when {
            fontId == HANYI_ZHONGHEI_JIAN_ID -> false
            fontId == SOURCE_HAN_SANS_VF_ID -> true
            fontId == SYSTEM_FONT_ID -> false
            fontId.startsWith(FILE_FONT_PREFIX) -> fontRegistry[fontId]?.isVariable == true
            else -> false
        }
    }

    fun getTypeface(fontId: String, weight: Int): Typeface {
        val clampedWeight = weight.coerceIn(100, 900)
        val effectiveWeight = if (isVariableFont(fontId)) clampedWeight else 400
        return typefaceCache.getOrPut(fontId to effectiveWeight) {
            loadTypeface(fontId, effectiveWeight)
        }
    }

    fun getTitleTypeface(fontId: String): Typeface {
        if (isVariableFont(fontId)) {
            return getTypeface(fontId, TITLE_WEIGHT)
        }
        return typefaceCache.getOrPut(fontId to TITLE_WEIGHT) {
            val base = getTypeface(fontId, 400)
            Typeface.create(base, Typeface.BOLD)
        }
    }

    fun clearCacheForFont(fontId: String) {
        typefaceCache.keys.removeIf { it.first == fontId }
    }

    private fun loadTypeface(fontId: String, weight: Int): Typeface {
        return when {
            fontId == HANYI_ZHONGHEI_JIAN_ID -> getHanYiTypeface()

            fontId == SYSTEM_FONT_ID -> Typeface.DEFAULT

            fontId.startsWith(FILE_FONT_PREFIX) -> {
                val info = fontRegistry[fontId]
                val file = info?.filePath?.let(::File)
                    ?: File(File(context.filesDir, "fonts"), fontId.removePrefix(FILE_FONT_PREFIX))
                if (file.exists()) {
                    runCatching {
                        val builder = Typeface.Builder(file)
                        if (info?.isVariable == true) {
                            builder.setFontVariationSettings("'wght' $weight")
                        }
                        builder.build()
                    }.getOrNull() ?: getHanYiTypeface()
                } else {
                    getHanYiTypeface()
                }
            }

            fontId == SOURCE_HAN_SANS_VF_ID -> {
                runCatching {
                    Typeface.Builder(context.assets, SOURCE_HAN_SANS_VF_ASSET)
                        .setFontVariationSettings("'wght' $weight")
                        .build()
                }.getOrNull() ?: getHanYiTypeface()
            }

            else -> getHanYiTypeface()
        }
    }

    private fun getHanYiTypeface(): Typeface {
        cachedHanYiTypeface?.let { return it }
        return synchronized(this) {
            cachedHanYiTypeface ?: runCatching {
                Typeface.createFromAsset(context.assets, HANYI_ZHONGHEI_JIAN_ASSET)
            }.getOrElse { Typeface.DEFAULT }.also { cachedHanYiTypeface = it }
        }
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
        const val HANYI_ZHONGHEI_JIAN_ID = "hanyi_zhonghei_jian"
        const val SOURCE_HAN_SANS_VF_ID = "source_han_sans_sc_vf"
        const val SYSTEM_FONT_ID = "system"
        const val FILE_FONT_PREFIX = "file:"
        private const val HANYI_ZHONGHEI_JIAN_ASSET = "fonts/HanYiZhongHeiJian.ttf"
        private const val SOURCE_HAN_SANS_VF_ASSET = "fonts/SourceHanSansSC-VF.subset.ttf"
        const val TITLE_WEIGHT = 700
        const val COVER_BOOK_TITLE_WEIGHT = 500
    }
}
