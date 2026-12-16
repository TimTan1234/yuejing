package com.yuejing.reader.feature.reader

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.text.TextPaint
import android.text.TextUtils
import com.yuejing.reader.core.model.HighlightNote
import com.yuejing.reader.core.model.ReaderColorPreset
import com.yuejing.reader.core.model.ReaderSettings
import com.yuejing.reader.core.readerengine.Line
import com.yuejing.reader.core.readerengine.Page
import com.yuejing.reader.core.readerengine.PlacedImage
import com.yuejing.reader.core.readerengine.caretOf
import com.yuejing.reader.core.readerengine.selectionRects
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
    val pagesIncludingCover: Int,
    val page: Page,
    val chapterTitle: String,
    val pageInChapter: Int,
    val totalPagesInChapter: Int,
    val progressPercent: Float,
    val images: Map<String, Bitmap>,
    val highlights: List<HighlightNote> = emptyList(),
    val hasBookmark: Boolean = false,
    val tempHighlight: TempSearchHighlight? = null,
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
    private val highlightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val ribbonPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val handlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val highlightRectF = RectF()
    private val ribbonPath = Path()
    private val handlePath = Path()

    // 复用 TextPaint，确保滚动模式 onDraw 中零对象分配
    private var cachedPaintKey: PaintCacheKey? = null
    private var cachedBodyPaint: TextPaint? = null
    private var cachedTitlePaint: TextPaint? = null
    private var cachedHeaderPaint: TextPaint? = null
    private var cachedFooterPaint: TextPaint? = null
    private val bodyFm = Paint.FontMetrics()
    private val titleFm = Paint.FontMetrics()
    private val headerFm = Paint.FontMetrics()
    private val footerFm = Paint.FontMetrics()

    private var cachedHeaderSource: String? = null
    private var cachedHeaderWidth: Float = -1f
    private var cachedHeaderEllipsized: CharSequence = ""

    private fun ensurePaints(settings: ReaderSettings, geometry: PageGeometry) {
        val key = PaintCacheKey(
            fontId = settings.fontId,
            fontWeight = settings.fontWeight,
            fontSizeSp = settings.fontSizeSp,
            scaledDensity = geometry.scaledDensity,
            colorPreset = settings.colorPreset,
        )
        if (key == cachedPaintKey && cachedBodyPaint != null) return

        val preset = settings.colorPreset
        val bodyFontPx = settings.fontSizeSp * geometry.scaledDensity
        val titleFontPx = bodyFontPx * 1.4f
        val bodyTypeface = fontManager.getTypeface(settings.fontId, settings.fontWeight)
        val titleTypeface = fontManager.getTitleTypeface(settings.fontId)

        cachedBodyPaint = fontManager.createTextPaint(bodyTypeface, bodyFontPx, preset.bodyArgb).also {
            it.getFontMetrics(bodyFm)
        }
        cachedTitlePaint = fontManager.createTextPaint(titleTypeface, titleFontPx, preset.bodyArgb).also {
            it.getFontMetrics(titleFm)
        }
        cachedHeaderPaint = fontManager.createTextPaint(
            bodyTypeface,
            12.5f * geometry.scaledDensity,
            preset.headerArgb,
        ).also { it.getFontMetrics(headerFm) }
        cachedFooterPaint = fontManager.createTextPaint(
            bodyTypeface,
            11f * geometry.scaledDensity,
            preset.footerArgb,
        ).also { it.getFontMetrics(footerFm) }

        cachedPaintKey = key
        cachedHeaderSource = null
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
                ensurePaints(settings, geometry)
                // 2. 划线背景
                drawHighlightsBackground(canvas, page, data.highlights, 0f, settings, geometry)
                // 3. 临时搜索高亮（主色 0.40）
                data.tempHighlight?.let { temp ->
                    drawTempHighlight(canvas, page, temp, 0f, settings, geometry)
                }
                // 4. 文字
                drawContentLines(canvas, page.lines, 0f, geometry, clipToViewport = false)
                // 5. 插图
                drawContentImages(canvas, page.images, data.images, 0f, settings, geometry, clipToViewport = false)
                // 6. 想法角标
                drawNoteBadges(canvas, page, data.highlights, 0f, geometry)
                // 7. 书签丝带（页面右上角）
                if (data.hasBookmark) {
                    val rightEdge = geometry.widthPx - geometry.leftMarginPx
                    drawBookmarkRibbon(canvas, rightEdge, geometry.headerTopPx, geometry.density, accentArgb(settings))
                }
                // 8. 页眉页脚
                drawHeader(canvas, data.chapterTitle, geometry)
                drawFooter(
                    canvas = canvas,
                    pageInChapter = data.pageInChapter,
                    totalPagesInChapter = data.totalPagesInChapter,
                    progressPercent = data.progressPercent,
                    showPageNumber = true,
                    settings = settings,
                    geometry = geometry,
                    timeText = timeText,
                    batteryRatio = batteryRatio,
                )
            }
        }
    }

    /**
     * 滚动模式专用：按纵向偏移 [offsetYPx] 只绘制视口 [0, contentHeightPx] 内可见的行、插图、划线、选区、临时高亮与书签丝带。
     * 调用方需先对 canvas 裁剪到 [contentTopPx, contentTopPx + contentHeightPx]。
     */
    fun drawScrollChapterViewport(
        canvas: Canvas,
        content: Page.Content,
        imageBitmaps: Map<String, Bitmap>,
        annotations: ChapterAnnotationData,
        selection: ActiveSelection?,
        offsetYPx: Float,
        settings: ReaderSettings,
        geometry: PageGeometry,
    ) {
        ensurePaints(settings, geometry)
        // 1. 划线背景
        drawHighlightsBackground(canvas, content, annotations.highlights, offsetYPx, settings, geometry)
        // 2. 选区背景
        if (selection != null) {
            drawSelectionBackground(canvas, content, selection.startOffset, selection.endOffset, offsetYPx, settings, geometry)
        }
        // 3. 临时搜索高亮
        annotations.tempHighlight?.let { temp ->
            drawTempHighlight(canvas, content, temp, offsetYPx, settings, geometry)
        }
        // 4. 文字与插图
        drawContentLines(canvas, content.lines, offsetYPx, geometry, clipToViewport = true)
        drawContentImages(canvas, content.images, imageBitmaps, offsetYPx, settings, geometry, clipToViewport = true)
        // 5. 想法角标
        drawNoteBadges(canvas, content, annotations.highlights, offsetYPx, geometry)
        // 6. 滚动模式书签丝带（画在书签所在行右侧）
        if (annotations.bookmarkOffsets.isNotEmpty()) {
            val accent = accentArgb(settings)
            val rightEdge = geometry.widthPx - 4f * geometry.density
            val viewportH = geometry.contentHeightPx
            for (offset in annotations.bookmarkOffsets) {
                val caret = content.caretOf(offset) ?: continue
                val topInViewport = caret.lineTop + offsetYPx
                if (topInViewport + 20f * geometry.density < 0f || topInViewport > viewportH) continue
                drawBookmarkRibbon(canvas, rightEdge, geometry.contentTopPx + topInViewport, geometry.density, accent)
            }
        }
    }

    /**
     * 翻页模式叠加绘制选区与水滴手柄（实时跟手，不重绘离屏 Bitmap）。
     */
    fun drawSelectionOverlay(
        canvas: Canvas,
        content: Page.Content,
        selection: ActiveSelection,
        offsetYPx: Float,
        settings: ReaderSettings,
        geometry: PageGeometry,
        drawBackground: Boolean,
    ) {
        ensurePaints(settings, geometry)
        if (drawBackground) {
            drawSelectionBackground(canvas, content, selection.startOffset, selection.endOffset, offsetYPx, settings, geometry)
        }
        drawSelectionHandles(canvas, content, selection.startOffset, selection.endOffset, offsetYPx, settings, geometry)
    }

    fun computeSelectionBounds(
        content: Page.Content,
        startOffset: Int,
        endOffset: Int,
        offsetYPx: Float,
        geometry: PageGeometry,
    ): SelectionAnchorBounds? {
        val rects = content.selectionRects(startOffset, endOffset)
        if (rects.isEmpty()) return null
        var minL = Float.MAX_VALUE
        var minT = Float.MAX_VALUE
        var maxR = -Float.MAX_VALUE
        var maxB = -Float.MAX_VALUE
        for (r in rects) {
            val l = geometry.leftMarginPx + r.left
            val t = geometry.contentTopPx + offsetYPx + r.top
            val right = geometry.leftMarginPx + r.right
            val b = geometry.contentTopPx + offsetYPx + r.bottom
            if (l < minL) minL = l
            if (t < minT) minT = t
            if (right > maxR) maxR = right
            if (b > maxB) maxB = b
        }
        return SelectionAnchorBounds(minL, minT, maxR, maxB)
    }

    private fun accentArgb(settings: ReaderSettings): Int {
        val isDark = settings.colorPreset == ReaderColorPreset.CHARCOAL_DARK ||
            settings.colorPreset == ReaderColorPreset.AMOLED_BLACK
        return if (isDark) 0xFFE05248.toInt() else 0xFFD43C33.toInt()
    }

    private fun drawHighlightsBackground(
        canvas: Canvas,
        content: Page.Content,
        highlights: List<HighlightNote>,
        offsetYPx: Float,
        settings: ReaderSettings,
        geometry: PageGeometry,
    ) {
        if (highlights.isEmpty()) return
        val isDark = settings.colorPreset == ReaderColorPreset.CHARCOAL_DARK ||
            settings.colorPreset == ReaderColorPreset.AMOLED_BLACK
        val alpha = if (isDark) 0.28f else 0.35f
        val corner = 2f * geometry.density
        val textVisualHeight = bodyFm.descent - bodyFm.ascent

        for (i in highlights.indices) {
            val h = highlights[i]
            val rects = content.selectionRects(h.startOffset, h.endOffset)
            if (rects.isEmpty()) continue
            highlightPaint.color = HighlightColors.withAlpha(HighlightColors.parseArgb(h.colorHex), alpha)
            for (j in rects.indices) {
                val r = rects[j]
                val lineCenterY = geometry.contentTopPx + offsetYPx + (r.top + r.bottom) / 2f
                val top = lineCenterY - textVisualHeight / 2f
                val bottom = lineCenterY + textVisualHeight / 2f
                highlightRectF.set(
                    geometry.leftMarginPx + r.left,
                    top,
                    geometry.leftMarginPx + r.right,
                    bottom,
                )
                canvas.drawRoundRect(highlightRectF, corner, corner, highlightPaint)
            }
        }
    }

    private fun drawSelectionBackground(
        canvas: Canvas,
        content: Page.Content,
        startOffset: Int,
        endOffset: Int,
        offsetYPx: Float,
        settings: ReaderSettings,
        geometry: PageGeometry,
    ) {
        val rects = content.selectionRects(startOffset, endOffset)
        if (rects.isEmpty()) return
        val corner = 2f * geometry.density
        val textVisualHeight = bodyFm.descent - bodyFm.ascent
        highlightPaint.color = HighlightColors.withAlpha(accentArgb(settings), 0.30f)
        for (i in rects.indices) {
            val r = rects[i]
            val lineCenterY = geometry.contentTopPx + offsetYPx + (r.top + r.bottom) / 2f
            highlightRectF.set(
                geometry.leftMarginPx + r.left,
                lineCenterY - textVisualHeight / 2f,
                geometry.leftMarginPx + r.right,
                lineCenterY + textVisualHeight / 2f,
            )
            canvas.drawRoundRect(highlightRectF, corner, corner, highlightPaint)
        }
    }

    private fun drawTempHighlight(
        canvas: Canvas,
        content: Page.Content,
        temp: TempSearchHighlight,
        offsetYPx: Float,
        settings: ReaderSettings,
        geometry: PageGeometry,
    ) {
        val rects = content.selectionRects(temp.startOffset, temp.endOffset)
        if (rects.isEmpty()) return
        val corner = 2f * geometry.density
        val textVisualHeight = bodyFm.descent - bodyFm.ascent
        highlightPaint.color = HighlightColors.withAlpha(accentArgb(settings), 0.40f)
        for (i in rects.indices) {
            val r = rects[i]
            val lineCenterY = geometry.contentTopPx + offsetYPx + (r.top + r.bottom) / 2f
            highlightRectF.set(
                geometry.leftMarginPx + r.left,
                lineCenterY - textVisualHeight / 2f,
                geometry.leftMarginPx + r.right,
                lineCenterY + textVisualHeight / 2f,
            )
            canvas.drawRoundRect(highlightRectF, corner, corner, highlightPaint)
        }
    }

    private fun drawNoteBadges(
        canvas: Canvas,
        content: Page.Content,
        highlights: List<HighlightNote>,
        offsetYPx: Float,
        geometry: PageGeometry,
    ) {
        if (highlights.isEmpty()) return
        val radius = 3f * geometry.density // 直径 6dp
        val textVisualHeight = bodyFm.descent - bodyFm.ascent
        for (i in highlights.indices) {
            val h = highlights[i]
            if (h.noteContent.isNullOrBlank()) continue
            val rects = content.selectionRects(h.startOffset, h.endOffset)
            val lastRect = rects.lastOrNull() ?: continue
            val lineCenterY = geometry.contentTopPx + offsetYPx + (lastRect.top + lastRect.bottom) / 2f
            val cx = geometry.leftMarginPx + lastRect.right + radius * 0.4f
            val cy = lineCenterY - textVisualHeight / 2f
            highlightPaint.color = HighlightColors.parseArgb(h.colorHex)
            canvas.drawCircle(cx, cy, radius, highlightPaint)
        }
    }

    private fun drawBookmarkRibbon(
        canvas: Canvas,
        rightX: Float,
        topY: Float,
        density: Float,
        colorArgb: Int,
    ) {
        val w = 12f * density
        val h = 20f * density
        val notchDepth = 5f * density
        val leftX = rightX - w
        val bottomY = topY + h
        val midX = leftX + w / 2f

        ribbonPath.reset()
        ribbonPath.moveTo(leftX, topY)
        ribbonPath.lineTo(rightX, topY)
        ribbonPath.lineTo(rightX, bottomY)
        ribbonPath.lineTo(midX, bottomY - notchDepth)
        ribbonPath.lineTo(leftX, bottomY)
        ribbonPath.close()

        ribbonPaint.color = colorArgb
        canvas.drawPath(ribbonPath, ribbonPaint)
    }

    private fun drawSelectionHandles(
        canvas: Canvas,
        content: Page.Content,
        startOffset: Int,
        endOffset: Int,
        offsetYPx: Float,
        settings: ReaderSettings,
        geometry: PageGeometry,
    ) {
        val accent = accentArgb(settings)
        handlePaint.color = accent
        val r = 8f * geometry.density
        val textVisualHeight = bodyFm.descent - bodyFm.ascent

        val startCaret = content.caretOf(startOffset)
        if (startCaret != null) {
            val tipX = geometry.leftMarginPx + startCaret.x
            val lineCenterY = geometry.contentTopPx + offsetYPx + (startCaret.lineTop + startCaret.lineBottom) / 2f
            val tipY = lineCenterY + textVisualHeight / 2f
            drawTeardropHandle(canvas, tipX, tipY, r, isLeft = true)
        }

        val endCaret = content.caretOf(endOffset)
        if (endCaret != null) {
            val tipX = geometry.leftMarginPx + endCaret.x
            val lineCenterY = geometry.contentTopPx + offsetYPx + (endCaret.lineTop + endCaret.lineBottom) / 2f
            val tipY = lineCenterY + textVisualHeight / 2f
            drawTeardropHandle(canvas, tipX, tipY, r, isLeft = false)
        }
    }

    private fun drawTeardropHandle(
        canvas: Canvas,
        tipX: Float,
        tipY: Float,
        radius: Float,
        isLeft: Boolean,
    ) {
        val cx = if (isLeft) tipX - radius else tipX + radius
        val cy = tipY + radius
        canvas.drawCircle(cx, cy, radius, handlePaint)
        handlePath.reset()
        handlePath.moveTo(tipX, tipY)
        if (isLeft) {
            handlePath.lineTo(cx, tipY)
            handlePath.lineTo(cx, cy)
            handlePath.lineTo(tipX, cy)
        } else {
            handlePath.lineTo(cx, tipY)
            handlePath.lineTo(cx, cy)
            handlePath.lineTo(tipX, cy)
        }
        handlePath.close()
        canvas.drawPath(handlePath, handlePaint)
    }

    /**
     * 滚动模式专用：绘制固定页眉（当前视口顶部章节名）与固定页脚（左仅百分比，右时间+电量）。
     */
    fun drawScrollChrome(
        canvas: Canvas,
        chapterTitle: String,
        progressPercent: Float,
        settings: ReaderSettings,
        geometry: PageGeometry,
        timeText: String,
        batteryRatio: Float,
    ) {
        ensurePaints(settings, geometry)
        drawHeader(canvas, chapterTitle, geometry)
        drawFooter(
            canvas = canvas,
            pageInChapter = 0,
            totalPagesInChapter = 0,
            progressPercent = progressPercent,
            showPageNumber = false,
            settings = settings,
            geometry = geometry,
            timeText = timeText,
            batteryRatio = batteryRatio,
        )
    }

    private fun drawContentLines(
        canvas: Canvas,
        lines: List<Line>,
        offsetYPx: Float,
        geometry: PageGeometry,
        clipToViewport: Boolean,
    ) {
        if (lines.isEmpty()) return
        val bodyPaint = cachedBodyPaint ?: return
        val titlePaint = cachedTitlePaint ?: return

        val startIndex = if (clipToViewport) {
            findFirstVisibleLineIndex(lines, offsetYPx)
        } else {
            0
        }

        val viewportHeight = geometry.contentHeightPx
        for (i in startIndex until lines.size) {
            val line = lines[i]
            val lineTopInViewport = line.top + offsetYPx
            if (clipToViewport) {
                if (lineTopInViewport > viewportHeight) break
                if (lineTopInViewport + line.height < 0f) continue
            }

            val paint = if (line.isTitle) titlePaint else bodyPaint
            val fm = if (line.isTitle) titleFm else bodyFm
            val baseline = geometry.contentTopPx + lineTopInViewport +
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

    private fun findFirstVisibleLineIndex(lines: List<Line>, offsetYPx: Float): Int {
        var lo = 0
        var hi = lines.size - 1
        var ans = lines.size
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            val line = lines[mid]
            if (line.top + line.height + offsetYPx >= 0f) {
                ans = mid
                hi = mid - 1
            } else {
                lo = mid + 1
            }
        }
        return ans
    }

    private fun drawContentImages(
        canvas: Canvas,
        images: List<PlacedImage>,
        bitmaps: Map<String, Bitmap>,
        offsetYPx: Float,
        settings: ReaderSettings,
        geometry: PageGeometry,
        clipToViewport: Boolean,
    ) {
        if (images.isEmpty()) return
        val preset = settings.colorPreset
        placeholderPaint.color = lerpColor(preset.backgroundArgb, preset.bodyArgb, 0.08f)
        val corner = 4f * geometry.density
        val viewportHeight = geometry.contentHeightPx

        for (i in images.indices) {
            val img = images[i]
            val topInViewport = img.top + offsetYPx
            if (clipToViewport && (topInViewport > viewportHeight || topInViewport + img.height < 0f)) {
                continue
            }
            val left = geometry.leftMarginPx + img.left
            val top = geometry.contentTopPx + topInViewport
            imageRect.set(left, top, left + img.width, top + img.height)
            val bitmap = bitmaps[img.zipPath]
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
        geometry: PageGeometry,
    ) {
        val headerPaint = cachedHeaderPaint ?: return
        val baseline = geometry.headerTopPx - headerFm.ascent
        if (cachedHeaderSource != chapterTitle || cachedHeaderWidth != geometry.contentWidthPx) {
            cachedHeaderSource = chapterTitle
            cachedHeaderWidth = geometry.contentWidthPx
            cachedHeaderEllipsized = TextUtils.ellipsize(
                "‹ $chapterTitle",
                headerPaint,
                geometry.contentWidthPx,
                TextUtils.TruncateAt.END,
            )
        }
        canvas.drawText(
            cachedHeaderEllipsized,
            0,
            cachedHeaderEllipsized.length,
            geometry.leftMarginPx,
            baseline,
            headerPaint,
        )
    }

    private fun drawFooter(
        canvas: Canvas,
        pageInChapter: Int,
        totalPagesInChapter: Int,
        progressPercent: Float,
        showPageNumber: Boolean,
        settings: ReaderSettings,
        geometry: PageGeometry,
        timeText: String,
        batteryRatio: Float,
    ) {
        val footerPaint = cachedFooterPaint ?: return
        val textVisualHeight = footerFm.descent - footerFm.ascent
        val top = minOf(geometry.footerTopPx, geometry.heightPx - textVisualHeight - 3f * geometry.density)
        val baseline = top - footerFm.ascent
        val percentLabel = String.format(Locale.US, "%.1f%%", com.yuejing.reader.core.model.readingProgressDisplay(progressPercent).readerPercent)

        // 右侧：HH:mm + 电池图标，右边缘对齐 w - leftMargin
        val rightEdge = geometry.widthPx - geometry.leftMarginPx
        val batteryHeight = textVisualHeight * 0.72f
        val batteryWidth = batteryHeight * 1.95f
        val tipWidth = max(1.5f * geometry.density, batteryHeight * 0.14f)
        val tipGap = max(0.8f * geometry.density, 1f)
        val tipHeight = batteryHeight * 0.44f
        val batteryCenterY = top + textVisualHeight * 0.52f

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
        val timeLeft = bodyLeft - timeGap - timeWidth
        val pageLabel = if (showPageNumber) "$pageInChapter/$totalPagesInChapter" else ""
        val gap = footerPaint.textSize
        val left = geometry.leftMarginPx
        val pageWidth = footerPaint.measureText(pageLabel)
        val percentWidth = footerPaint.measureText(percentLabel)
        val showTime = left + percentWidth + gap <= timeLeft
        val available = (if (showTime) timeLeft else bodyLeft) - gap - left
        if (showPageNumber && pageWidth + gap + percentWidth <= available) {
            canvas.drawText(pageLabel, left, baseline, footerPaint)
            canvas.drawText(percentLabel, left + pageWidth + gap, baseline, footerPaint)
        } else if (percentWidth <= available) {
            canvas.drawText(percentLabel, left, baseline, footerPaint)
        }
        if (showTime) canvas.drawText(timeText, timeLeft, baseline, footerPaint)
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
            typeface = fontManager.getTitleTypeface(settings.fontId),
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

    private data class PaintCacheKey(
        val fontId: String,
        val fontWeight: Int,
        val fontSizeSp: Float,
        val scaledDensity: Float,
        val colorPreset: com.yuejing.reader.core.model.ReaderColorPreset,
    )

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
