package com.yuejing.reader.feature.reader

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.text.TextPaint
import android.text.TextUtils
import com.yuejing.reader.core.model.ReaderSettings
import com.yuejing.reader.core.readerengine.Line
import com.yuejing.reader.core.readerengine.Page
import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToInt

internal data class PageGeometry(
    val widthPx: Int,
    val heightPx: Int,
    val cutoutTopPx: Int,
    val density: Float,
    val scaledDensity: Float,
    val leftMarginPx: Float,
    val contentWidthPx: Float,
    val contentTopPx: Float,
    val contentHeightPx: Float,
    val headerTopPx: Float,
    val footerTopPx: Float,
) {
    companion object {
        fun compute(
            widthPx: Int,
            heightPx: Int,
            cutoutTopPx: Int,
            density: Float,
            scaledDensity: Float,
            horizontalMarginDp: Float?,
        ): PageGeometry {
            val w = widthPx.toFloat()
            val h = heightPx.toFloat()
            val leftMargin = horizontalMarginDp?.let { it * density } ?: (w * 0.056f)
            val contentWidth = (w - leftMargin * 2f).coerceAtLeast(1f)
            val contentTop = h * 0.102f
            val contentHeight = (h * 0.915f - contentTop).coerceAtLeast(1f)
            val headerTop = max(h * 0.058f, cutoutTopPx.toFloat())
            val footerTop = h * 0.9625f
            return PageGeometry(
                widthPx = widthPx,
                heightPx = heightPx,
                cutoutTopPx = cutoutTopPx,
                density = density,
                scaledDensity = scaledDensity,
                leftMarginPx = leftMargin,
                contentWidthPx = contentWidth,
                contentTopPx = contentTop,
                contentHeightPx = contentHeight,
                headerTopPx = headerTop,
                footerTopPx = footerTop,
            )
        }
    }
}

internal data class PageRenderData(
    val chapterIndex: Int,
    val pageIndex: Int,
    val page: Page,
    val chapterTitle: String,
    val pageInChapter: Int,
    val totalPagesInChapter: Int,
    val progressPercent: Float,
    val images: Map<String, Bitmap>,
)

internal class PageRenderer(
    private val fontManager: ReaderFontManager,
    private val brandName: String,
) {
    private var charBuffer = CharArray(256)
    private val imageRect = RectF()
    private val frameRect = RectF()
    private val batteryBodyRect = RectF()
    private val batteryFillRect = RectF()
    private val batteryTipRect = RectF()

    private val framePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
    }
    private val placeholderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val imagePaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val batteryStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
    }
    private val batteryFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val ruleLinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
    }

    fun render(
        canvas: Canvas,
        data: PageRenderData,
        settings: ReaderSettings,
        geometry: PageGeometry,
        timeText: String,
        batteryRatio: Float,
    ) {
        val preset = settings.colorPreset
        // 1. 背景
        canvas.drawColor(preset.backgroundArgb)

        when (val page = data.page) {
            is Page.Cover -> drawVolumeCover(canvas, page, settings, geometry)
            is Page.Content -> {
                // 2. 文字
                drawContentLines(canvas, page.lines, settings, geometry)
                // 3. 插图
                drawContentImages(canvas, page, data.images, settings, geometry)
                // 4. 页眉页脚
                drawHeader(canvas, data.chapterTitle, settings, geometry)
                drawFooter(canvas, data, settings, geometry, timeText, batteryRatio)
            }
        }
    }

    private fun drawContentLines(
        canvas: Canvas,
        lines: List<Line>,
        settings: ReaderSettings,
        geometry: PageGeometry,
    ) {
        if (lines.isEmpty()) return
        val preset = settings.colorPreset
        val bodyFontPx = settings.fontSizeSp * geometry.scaledDensity
        val titleFontPx = bodyFontPx * 1.4f

        val bodyPaint = fontManager.createTextPaint(
            typeface = fontManager.getTypeface(settings.fontId, settings.fontWeight),
            textSizePx = bodyFontPx,
            colorArgb = preset.bodyArgb,
        )
        val titlePaint = fontManager.createTextPaint(
            typeface = fontManager.getTypeface(settings.fontId, ReaderFontManager.TITLE_WEIGHT),
            textSizePx = titleFontPx,
            colorArgb = preset.bodyArgb,
        )

        val bodyFm = bodyPaint.fontMetrics
        val titleFm = titlePaint.fontMetrics

        for (line in lines) {
            val paint = if (line.isTitle) titlePaint else bodyPaint
            val fm = if (line.isTitle) titleFm else bodyFm
            val baseline = geometry.contentTopPx + line.top +
                (line.height - (fm.descent - fm.ascent)) / 2f - fm.ascent

            val len = line.end - line.start
            if (len <= 0) continue
            if (charBuffer.size < len) {
                charBuffer = CharArray(max(len, charBuffer.size * 2))
            }
            line.text.toCharArray(charBuffer, 0, line.start, line.end)

            var idx = 0
            while (idx < len) {
                val count = if (
                    idx + 1 < len &&
                    Character.isHighSurrogate(charBuffer[idx]) &&
                    Character.isLowSurrogate(charBuffer[idx + 1])
                ) {
                    2
                } else {
                    1
                }
                val drawX = geometry.leftMarginPx + line.x[idx]
                canvas.drawText(charBuffer, idx, count, drawX, baseline, paint)
                idx += count
            }
        }
    }

    private fun drawContentImages(
        canvas: Canvas,
        page: Page.Content,
        images: Map<String, Bitmap>,
        settings: ReaderSettings,
        geometry: PageGeometry,
    ) {
        if (page.images.isEmpty()) return
        val preset = settings.colorPreset
        placeholderPaint.color = lerpColor(preset.backgroundArgb, preset.bodyArgb, 0.08f)
        val corner = 4f * geometry.density

        for (img in page.images) {
            val left = geometry.leftMarginPx + img.left
            val top = geometry.contentTopPx + img.top
            imageRect.set(left, top, left + img.width, top + img.height)
            val bitmap = images[img.zipPath]
            if (bitmap != null && !bitmap.isRecycled) {
                canvas.drawBitmap(bitmap, null, imageRect, imagePaint)
            } else {
                canvas.drawRoundRect(imageRect, corner, corner, placeholderPaint)
            }
        }
    }

    private fun drawHeader(
        canvas: Canvas,
        chapterTitle: String,
        settings: ReaderSettings,
        geometry: PageGeometry,
    ) {
        val headerPaint = fontManager.createTextPaint(
            typeface = fontManager.getTypeface(settings.fontId, settings.fontWeight),
            textSizePx = 12.5f * geometry.scaledDensity,
            colorArgb = settings.colorPreset.headerArgb,
        )
        val fm = headerPaint.fontMetrics
        val baseline = geometry.headerTopPx - fm.ascent
        val rawText = "‹ $chapterTitle"
        val ellipsized = TextUtils.ellipsize(
            rawText,
            headerPaint,
            geometry.contentWidthPx,
            TextUtils.TruncateAt.END,
        )
        canvas.drawText(ellipsized, 0, ellipsized.length, geometry.leftMarginPx, baseline, headerPaint)
    }

    private fun drawFooter(
        canvas: Canvas,
        data: PageRenderData,
        settings: ReaderSettings,
        geometry: PageGeometry,
        timeText: String,
        batteryRatio: Float,
    ) {
        val footerPaint = fontManager.createTextPaint(
            typeface = fontManager.getTypeface(settings.fontId, settings.fontWeight),
            textSizePx = 11f * geometry.scaledDensity,
            colorArgb = settings.colorPreset.footerArgb,
        )
        val fm = footerPaint.fontMetrics
        val baseline = geometry.footerTopPx - fm.ascent

        // 左侧：页/总页 + 2.5em + 百分比%
        val pageLabel = "${data.pageInChapter}/${data.totalPagesInChapter}"
        canvas.drawText(pageLabel, geometry.leftMarginPx, baseline, footerPaint)
        val pageLabelWidth = footerPaint.measureText(pageLabel)
        val gap = footerPaint.textSize * 2.5f
        val percentLabel = String.format(Locale.US, "%.1f%%", data.progressPercent.coerceIn(0f, 100f))
        canvas.drawText(percentLabel, geometry.leftMarginPx + pageLabelWidth + gap, baseline, footerPaint)

        // 右侧：HH:mm + 电池图标，右边缘对齐 w - leftMargin
        val rightEdge = geometry.widthPx - geometry.leftMarginPx
        val textVisualHeight = fm.descent - fm.ascent
        val batteryHeight = textVisualHeight * 0.72f
        val batteryWidth = batteryHeight * 1.95f
        val tipWidth = max(1.5f * geometry.density, batteryHeight * 0.14f)
        val tipGap = max(0.8f * geometry.density, 1f)
        val tipHeight = batteryHeight * 0.44f
        val batteryCenterY = geometry.footerTopPx + textVisualHeight * 0.52f

        val bodyRight = rightEdge - tipWidth - tipGap
        val bodyLeft = bodyRight - batteryWidth
        val bodyTop = batteryCenterY - batteryHeight / 2f
        val bodyBottom = batteryCenterY + batteryHeight / 2f
        val strokeWidth = max(1f * geometry.density, 1f)
        val cornerRadius = batteryHeight * 0.22f

        batteryStrokePaint.color = settings.colorPreset.footerArgb
        batteryStrokePaint.strokeWidth = strokeWidth
        batteryBodyRect.set(bodyLeft, bodyTop, bodyRight, bodyBottom)
        canvas.drawRoundRect(batteryBodyRect, cornerRadius, cornerRadius, batteryStrokePaint)

        // 电池内部填充
        val fillInset = strokeWidth * 1.4f
        val maxFillWidth = (batteryWidth - fillInset * 2f).coerceAtLeast(0f)
        val fillWidth = maxFillWidth * batteryRatio.coerceIn(0f, 1f)
        batteryFillPaint.color = settings.colorPreset.footerArgb
        if (fillWidth > 0.5f) {
            batteryFillRect.set(
                bodyLeft + fillInset,
                bodyTop + fillInset,
                bodyLeft + fillInset + fillWidth,
                bodyBottom - fillInset,
            )
            val fillRadius = (cornerRadius - fillInset * 0.5f).coerceAtLeast(0.5f)
            canvas.drawRoundRect(batteryFillRect, fillRadius, fillRadius, batteryFillPaint)
        }

        // 右侧电极头
        val tipLeft = bodyRight + tipGap
        val tipTop = batteryCenterY - tipHeight / 2f
        batteryTipRect.set(tipLeft, tipTop, tipLeft + tipWidth, tipTop + tipHeight)
        canvas.drawRoundRect(batteryTipRect, tipWidth * 0.5f, tipWidth * 0.5f, batteryFillPaint)

        // 时间（电池左侧空 0.75em）
        val timeGap = footerPaint.textSize * 0.75f
        val timeWidth = footerPaint.measureText(timeText)
        canvas.drawText(timeText, bodyLeft - timeGap - timeWidth, baseline, footerPaint)
    }

    private fun drawVolumeCover(
        canvas: Canvas,
        coverPage: Page.Cover,
        settings: ReaderSettings,
        geometry: PageGeometry,
    ) {
        val preset = settings.colorPreset
        val w = geometry.widthPx.toFloat()
        val h = geometry.heightPx.toFloat()
        val density = geometry.density
        val bodyFontPx = settings.fontSizeSp * geometry.scaledDensity

        // 外框：左右 4.3%，上下 2.0%，1dp 描边，圆角 16dp，t = 0.02
        framePaint.strokeWidth = 1f * density
        framePaint.color = lerpColor(preset.backgroundArgb, preset.bodyArgb, 0.02f)
        frameRect.set(w * 0.043f, h * 0.020f, w * (1f - 0.043f), h * (1f - 0.020f))
        canvas.drawRoundRect(frameRect, 16f * density, 16f * density, framePaint)

        // 内框：左右 7.0%，上下 3.2%，1dp 描边，圆角 12dp，t = 0.055
        framePaint.color = lerpColor(preset.backgroundArgb, preset.bodyArgb, 0.055f)
        frameRect.set(w * 0.070f, h * 0.032f, w * (1f - 0.070f), h * (1f - 0.032f))
        canvas.drawRoundRect(frameRect, 12f * density, 12f * density, framePaint)

        val centerX = w / 2f
        val maxTextWidth = w * (1f - 0.070f * 2f) - 24f * density

        // 书名：y = 15.0%，字号 0.85 × bodyFontPx，Medium，正文色
        val bookTitlePaint = fontManager.createTextPaint(
            typeface = fontManager.getTypeface(settings.fontId, ReaderFontManager.COVER_BOOK_TITLE_WEIGHT),
            textSizePx = bodyFontPx * 0.85f,
            colorArgb = preset.bodyArgb,
        ).apply { textAlign = Paint.Align.CENTER }
        val bookTitleFm = bookTitlePaint.fontMetrics
        val bookTitleText = TextUtils.ellipsize(
            coverPage.cover.bookTitle,
            bookTitlePaint,
            maxTextWidth,
            TextUtils.TruncateAt.END,
        )
        canvas.drawText(
            bookTitleText,
            0,
            bookTitleText.length,
            centerX,
            h * 0.150f - bookTitleFm.ascent,
            bookTitlePaint,
        )

        // 卷名：y = 18.6%，字号 1.40 × bodyFontPx，Bold，正文色
        val volumeTitlePaint = fontManager.createTextPaint(
            typeface = fontManager.getTypeface(settings.fontId, ReaderFontManager.TITLE_WEIGHT),
            textSizePx = bodyFontPx * 1.40f,
            colorArgb = preset.bodyArgb,
        ).apply { textAlign = Paint.Align.CENTER }
        val volumeTitleFm = volumeTitlePaint.fontMetrics
        val volumeTitleText = TextUtils.ellipsize(
            coverPage.cover.volumeTitle,
            volumeTitlePaint,
            maxTextWidth,
            TextUtils.TruncateAt.END,
        )
        canvas.drawText(
            volumeTitleText,
            0,
            volumeTitleText.length,
            centerX,
            h * 0.186f - volumeTitleFm.ascent,
            volumeTitlePaint,
        )

        // 底部落款：——  阅境  ——，y = 92.2%，字号 0.70 × bodyFontPx，t = 0.25
        val brandColor = lerpColor(preset.backgroundArgb, preset.bodyArgb, 0.25f)
        val brandPaint = fontManager.createTextPaint(
            typeface = fontManager.getTypeface(settings.fontId, settings.fontWeight),
            textSizePx = bodyFontPx * 0.70f,
            colorArgb = brandColor,
        ).apply { textAlign = Paint.Align.CENTER }
        val brandFm = brandPaint.fontMetrics
        val brandBaseline = h * 0.922f - brandFm.ascent
        val brandTextWidth = brandPaint.measureText(brandName)
        canvas.drawText(brandName, centerX, brandBaseline, brandPaint)

        val lineY = brandBaseline + (brandFm.ascent + brandFm.descent) / 2f
        val lineGap = brandPaint.textSize * 0.75f
        val lineLength = brandPaint.textSize * 2.2f
        ruleLinePaint.color = brandColor
        ruleLinePaint.strokeWidth = max(1f * density, 1f)
        val leftLineEnd = centerX - brandTextWidth / 2f - lineGap
        canvas.drawLine(leftLineEnd - lineLength, lineY, leftLineEnd, lineY, ruleLinePaint)
        val rightLineStart = centerX + brandTextWidth / 2f + lineGap
        canvas.drawLine(rightLineStart, lineY, rightLineStart + lineLength, lineY, ruleLinePaint)
    }

    companion object {
        fun lerpColor(fromArgb: Int, toArgb: Int, t: Float): Int {
            val clamped = t.coerceIn(0f, 1f)
            val a = (Color.alpha(fromArgb) + (Color.alpha(toArgb) - Color.alpha(fromArgb)) * clamped).roundToInt()
            val r = (Color.red(fromArgb) + (Color.red(toArgb) - Color.red(fromArgb)) * clamped).roundToInt()
            val g = (Color.green(fromArgb) + (Color.green(toArgb) - Color.green(fromArgb)) * clamped).roundToInt()
            val b = (Color.blue(fromArgb) + (Color.blue(toArgb) - Color.blue(fromArgb)) * clamped).roundToInt()
            return Color.argb(a, r, g, b)
        }
    }
}
