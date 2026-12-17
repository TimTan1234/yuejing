package com.yuejing.reader.feature.reader

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.os.BatteryManager
import android.os.Build
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowInsets
import android.view.animation.DecelerateInterpolator
import android.widget.Magnifier
import com.yuejing.reader.core.model.HighlightNote
import com.yuejing.reader.core.model.PageTurnMode
import com.yuejing.reader.core.model.ReaderSettings
import com.yuejing.reader.core.model.TapAction
import com.yuejing.reader.core.model.tapActionAt
import com.yuejing.reader.core.readerengine.Page
import com.yuejing.reader.core.readerengine.caretOf
import com.yuejing.reader.core.readerengine.hitTest
import com.yuejing.reader.feature.reader.curl.CurlCorner
import com.yuejing.reader.feature.reader.curl.CurlGeometry
import com.yuejing.reader.feature.reader.curl.CurlRenderer
import com.yuejing.reader.feature.reader.curl.dragCorner
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.hypot

internal data class ReaderPageTriple(
    val prev: PageRenderData?,
    val curr: PageRenderData?,
    val next: PageRenderData?,
    val settings: ReaderSettings,
    val imagesVersion: Int,
    val annotationsVersion: Int = 0,
    val selection: ActiveSelection? = null,
)

internal class ReaderCanvasView(
    context: Context,
    fontManager: ReaderFontManager,
    brandName: String,
) : View(context) {

    var onViewportChanged: ((widthPx: Int, heightPx: Int, cutoutTopPx: Int) -> Unit)? = null
    var onPullBookmark: (() -> Unit)? = null
    private var verticalSwipe = false
    private var canBookmark = false
    var onTurnNext: (() -> Unit)? = null
    var onTurnPrev: (() -> Unit)? = null
    var onToggleMenu: (() -> Unit)? = null
    var onLongPressSelect: ((chapterIndex: Int, rawOffset: Int) -> Unit)? = null
    var onSelectionDragUpdate: ((chapterIndex: Int, startOffset: Int, endOffset: Int) -> Unit)? = null
    var onClearSelection: (() -> Unit)? = null
    var onHighlightClick: ((HighlightNote) -> Unit)? = null
    var onSelectionBoundsChanged: ((SelectionAnchorBounds?) -> Unit)? = null

    private val renderer = PageRenderer(fontManager, brandName)
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop.toFloat()
    private val density = resources.displayMetrics.density
    private val scaledDensity = resources.displayMetrics.scaledDensity
    private val shadowWidthPx = 16f * density
    private val flingVelocityThresholdPx = 1000f * density
    private val curlRenderer = CurlRenderer(density)
    private var curlGeometry: CurlGeometry? = null

    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val timeFormat = SimpleDateFormat("HH:mm", Locale.getDefault())

    private var cutoutTopPx = 0
    private var timeText: String = formatNow()
    private var batteryRatio: Float = 1f

    // 3 张复用的屏幕尺寸离屏 Bitmap
    private var prevBitmap: Bitmap? = null
    private var currBitmap: Bitmap? = null
    private var nextBitmap: Bitmap? = null
    private var prevCanvas: Canvas? = null
    private var currCanvas: Canvas? = null
    private var nextCanvas: Canvas? = null

    private var prevSlotKey: SlotRenderKey? = null
    private var currSlotKey: SlotRenderKey? = null
    private var nextSlotKey: SlotRenderKey? = null

    private var pageTriple: ReaderPageTriple? = null

    // 覆盖翻页手势与动画状态
    private enum class DragDirection { NONE, NEXT, PREV }
    private enum class SelectionHandle { NONE, START, END }

    private var dragDirection = DragDirection.NONE
    private var dragOffsetX = 0f
    private var curlTouchX = 0f
    private var curlTouchY = 0f
    private var curlCorner = CurlCorner.MIDDLE
    private var downX = 0f
    private var downY = 0f
    private var isDragging = false
    private var velocityTracker: VelocityTracker? = null
    private var pageAnimator: ValueAnimator? = null

    // 长按选字与水滴手柄状态
    private var longPressTriggered = false
    private var draggingHandle = SelectionHandle.NONE
    private var magnifier: Magnifier? = null
    private val handleHitRadiusPx = 28f * density
    private val magnifierOffsetYPx = (48f * density).toInt()
    private val longPressRunnable = Runnable {
        triggerLongPressSelection()
    }

    private val isCurlMode: Boolean
        get() = pageTriple?.settings?.pageTurnMode == PageTurnMode.CURL

    private val systemStatusReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_TIME_TICK -> {
                    val now = formatNow()
                    if (now != timeText) {
                        timeText = now
                        rerenderAllDirtySlots()
                        invalidate()
                    }
                }
                Intent.ACTION_BATTERY_CHANGED -> {
                    val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
                    val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
                    if (level >= 0 && scale > 0) {
                        val ratio = (level.toFloat() / scale.toFloat()).coerceIn(0f, 1f)
                        if (abs(ratio - batteryRatio) >= 0.01f) {
                            batteryRatio = ratio
                            rerenderAllDirtySlots()
                            invalidate()
                        }
                    }
                }
            }
        }
    }
    private var receiverRegistered = false

    init {
        isClickable = true
        isFocusable = true
        shadowPaint.shader = LinearGradient(
            0f,
            0f,
            shadowWidthPx,
            0f,
            0x55000000,
            0x00000000,
            Shader.TileMode.CLAMP,
        )
    }

    fun updatePages(triple: ReaderPageTriple) {
        pageTriple = triple
        if (width > 0 && height > 0) {
            ensureBitmaps(width, height)
            rerenderAllDirtySlots()
            notifySelectionBounds(triple)
            invalidate()
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        timeText = formatNow()
        registerSystemReceiver()
        requestApplyInsets()
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        removeCallbacks(longPressRunnable)
        dismissMagnifier()
        unregisterSystemReceiver()
        pageAnimator?.cancel()
        pageAnimator = null
        velocityTracker?.recycle()
        velocityTracker = null
        releaseBitmaps()
    }

    override fun onApplyWindowInsets(insets: WindowInsets): WindowInsets {
        val top = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            insets.displayCutout?.safeInsetTop ?: 0
        } else {
            0
        }
        if (top != cutoutTopPx) {
            cutoutTopPx = top
            if (width > 0 && height > 0) {
                onViewportChanged?.invoke(width, height, cutoutTopPx)
                rerenderAllDirtySlots()
                invalidate()
            }
        }
        return super.onApplyWindowInsets(insets)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w > 0 && h > 0) {
            curlGeometry = CurlGeometry(w.toFloat(), h.toFloat())
            ensureBitmaps(w, h)
            onViewportChanged?.invoke(w, h, cutoutTopPx)
            rerenderAllDirtySlots()
            invalidate()
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val triple = pageTriple
        if (triple == null || currBitmap == null) {
            canvas.drawColor(triple?.settings?.colorPreset?.backgroundArgb ?: 0xFF181818.toInt())
            return
        }

        val curr = currBitmap ?: return
        val w = width.toFloat()

        if (isCurlMode && dragDirection != DragDirection.NONE) {
            val geom = curlGeometry
            if (geom != null) {
                val bg = triple.settings.colorPreset.backgroundArgb
                when (dragDirection) {
                    DragDirection.NEXT -> {
                        val under = nextBitmap
                        if (triple.next != null && under != null) {
                            geom.update(curlCorner, curlTouchX, curlTouchY)
                            curlRenderer.draw(canvas, curr, under, geom, bg)
                            return
                        }
                    }

                    DragDirection.PREV -> {
                        val prev = prevBitmap
                        if (triple.prev != null && prev != null) {
                            geom.update(CurlCorner.MIDDLE, curlTouchX, curlTouchY)
                            curlRenderer.draw(canvas, prev, curr, geom, bg)
                            return
                        }
                    }

                    DragDirection.NONE -> Unit
                }
            }
        }

        when (dragDirection) {
            DragDirection.NEXT -> {
                if (triple.next != null) {
                    nextBitmap?.let { canvas.drawBitmap(it, 0f, 0f, null) }
                } else {
                    canvas.drawColor(triple.settings.colorPreset.backgroundArgb)
                }
                canvas.drawBitmap(curr, dragOffsetX, 0f, null)
                val edgeX = w + dragOffsetX
                if (edgeX > 0f && edgeX < w) {
                    drawEdgeShadow(canvas, edgeX)
                }
            }

            DragDirection.PREV -> {
                canvas.drawBitmap(curr, 0f, 0f, null)
                val prev = prevBitmap
                if (triple.prev != null && prev != null) {
                    val left = -w + dragOffsetX
                    canvas.drawBitmap(prev, left, 0f, null)
                    if (dragOffsetX > 0f && dragOffsetX < w) {
                        drawEdgeShadow(canvas, dragOffsetX)
                    }
                }
            }

            DragDirection.NONE -> {
                canvas.drawBitmap(curr, 0f, 0f, null)
                // 选区与水滴手柄实时叠加绘制（拖动手柄不重绘离屏 Bitmap）
                val selection = triple.selection
                val currData = triple.curr
                val currContent = currData?.page as? Page.Content
                if (selection != null && currContent != null && currData.chapterIndex == selection.chapterIndex) {
                    val geometry = currentGeometry(triple.settings)
                    renderer.drawSelectionOverlay(
                        canvas = canvas,
                        content = currContent,
                        selection = selection,
                        offsetYPx = 0f,
                        settings = triple.settings,
                        geometry = geometry,
                        drawBackground = true,
                    )
                }
            }
        }
    }

    private fun drawEdgeShadow(canvas: Canvas, edgeX: Float) {
        canvas.save()
        canvas.translate(edgeX, 0f)
        canvas.drawRect(0f, 0f, shadowWidthPx, height.toFloat(), shadowPaint)
        canvas.restore()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (width <= 0) return false

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                removeCallbacks(longPressRunnable)
                longPressTriggered = false
                draggingHandle = SelectionHandle.NONE

                // Finish (not cancel) a running turn so rapid taps never drop a page.
                // end() on a finished animator replays onAnimationEnd, so guard with isRunning.
                pageAnimator?.takeIf { it.isRunning }?.end()
                pageAnimator = null
                dragDirection = DragDirection.NONE
                dragOffsetX = 0f
                verticalSwipe = false
                canBookmark = onPullBookmark != null && pageTriple?.selection == null &&
                    event.x in 32f * density..width - 32f * density &&
                    event.y in 48f * density..height - 48f * density
                downX = event.x
                downY = event.y
                curlCorner = dragCorner(event.y, height)
                isDragging = false

                // 选区存在时优先检测是否命中水滴手柄
                val hitHandle = hitTestSelectionHandle(event.x, event.y)
                if (hitHandle != SelectionHandle.NONE) {
                    draggingHandle = hitHandle
                    showMagnifierAt(event.x, event.y)
                    return true
                }

                velocityTracker?.recycle()
                velocityTracker = VelocityTracker.obtain().apply { addMovement(event) }

                // 无选区时启动 400ms 长按计时器
                if (pageTriple?.selection == null) {
                    postDelayed(longPressRunnable, LONG_PRESS_TIMEOUT_MS)
                }
                return true
            }

            MotionEvent.ACTION_POINTER_DOWN -> {
                canBookmark = false
                removeCallbacks(longPressRunnable)
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (draggingHandle != SelectionHandle.NONE) {
                    updateSelectionFromDrag(event.x, event.y)
                    showMagnifierAt(event.x, event.y)
                    return true
                }
                if (longPressTriggered) {
                    return true
                }
                val dx = event.x - downX
                val dy = event.y - downY
                if (abs(dx) > touchSlop || abs(dy) > touchSlop) {
                    removeCallbacks(longPressRunnable)
                }
                // 选择状态下（未拖手柄）禁止拖动翻页
                if (pageTriple?.selection != null) {
                    return true
                }

                if (!isDragging && !verticalSwipe && abs(dy) > touchSlop && abs(dy) > abs(dx)) {
                    verticalSwipe = true
                    canBookmark = canBookmark && dy > 1.5f * abs(dx)
                }
                if (verticalSwipe) {
                    if (abs(dx) > 48f * density || dy < 0) canBookmark = false
                    return true
                }
                velocityTracker?.addMovement(event)
                if (!isDragging) {
                    if (abs(dx) > touchSlop && abs(dx) >= abs(dy)) {
                        isDragging = true
                        dragDirection = if (dx < 0f) DragDirection.NEXT else DragDirection.PREV
                    }
                }
                if (isDragging) {
                    val triple = pageTriple
                    val w = width.toFloat()
                    val h = height.toFloat()
                    dragOffsetX = when (dragDirection) {
                        DragDirection.NEXT -> {
                            if (triple?.next != null) {
                                dx.coerceIn(-w, 0f)
                            } else {
                                // 末页允许轻微阻尼拖动，松手回弹
                                (dx * 0.2f).coerceIn(-w * 0.12f, 0f)
                            }
                        }

                        DragDirection.PREV -> {
                            if (triple?.prev != null) {
                                dx.coerceIn(0f, w)
                            } else {
                                // 全书首页拖不动
                                0f
                            }
                        }

                        DragDirection.NONE -> 0f
                    }
                    if (isCurlMode) {
                        when (dragDirection) {
                            DragDirection.NEXT -> {
                                // The paper corner follows the finger's travel; a full turn ends at x = -w.
                                curlTouchX = if (triple?.next != null) {
                                    w + dragOffsetX
                                } else {
                                    (w + dragOffsetX).coerceIn(w * 0.88f, w)
                                }
                                curlTouchY = event.y.coerceIn(0f, h)
                            }

                            DragDirection.PREV -> {
                                // 上一页从左侧 (0) 反向卷回到右侧 (w)
                                // Previous page starts fully turned (-w) and flattens at w.
                                curlTouchX = -w + 2f * dragOffsetX.coerceIn(0f, w)
                                curlCorner = CurlCorner.MIDDLE
                                curlTouchY = h / 2f
                            }

                            DragDirection.NONE -> Unit
                        }
                    }
                    invalidate()
                }
                return true
            }

            MotionEvent.ACTION_UP -> {
                removeCallbacks(longPressRunnable)
                if (draggingHandle != SelectionHandle.NONE) {
                    draggingHandle = SelectionHandle.NONE
                    dismissMagnifier()
                    pageTriple?.let(::notifySelectionBounds)
                    return true
                }
                if (longPressTriggered) {
                    longPressTriggered = false
                    velocityTracker?.recycle()
                    velocityTracker = null
                    return true
                }
                if (pageTriple?.selection != null) {
                    velocityTracker?.recycle()
                    velocityTracker = null
                    // 选区状态下点击空白只清除选区，不触发翻页
                    onClearSelection?.invoke()
                    return true
                }

                velocityTracker?.addMovement(event)
                velocityTracker?.computeCurrentVelocity(1000)
                val vx = velocityTracker?.xVelocity ?: 0f
                velocityTracker?.recycle()
                velocityTracker = null

                if (verticalSwipe) {
                    if (canBookmark && event.y - downY >= 88f * density && abs(event.x - downX) <= 48f * density) {
                        onPullBookmark?.invoke()
                    }
                } else if (isDragging) {
                    finishDrag(vx)
                } else {
                    handleTap(event.x, event.y)
                }
                isDragging = false
                return true
            }

            MotionEvent.ACTION_CANCEL -> {
                removeCallbacks(longPressRunnable)
                longPressTriggered = false
                draggingHandle = SelectionHandle.NONE
                dismissMagnifier()
                velocityTracker?.recycle()
                velocityTracker = null
                isDragging = false
                if (dragDirection != DragDirection.NONE && dragOffsetX != 0f) {
                    if (isCurlMode) {
                        val w = width.toFloat()
                        val resetX = if (dragDirection == DragDirection.PREV) -w else w
                        val resetY = when (curlCorner) {
                            CurlCorner.TOP_RIGHT -> 0f
                            CurlCorner.BOTTOM_RIGHT -> height.toFloat()
                            CurlCorner.MIDDLE -> height / 2f
                        }
                        animateCurlTo(resetX, resetY, turnAction = null)
                    } else {
                        animateTo(0f, turnAction = null)
                    }
                } else {
                    dragDirection = DragDirection.NONE
                    dragOffsetX = 0f
                    invalidate()
                }
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    fun animateNext() {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        pageAnimator?.takeIf { it.isRunning }?.end()
        pageAnimator = null
        if (pageTriple?.next != null) {
            dragDirection = DragDirection.NEXT
            dragOffsetX = 0f
            if (isCurlMode) {
                curlCorner = CurlCorner.MIDDLE
                curlTouchX = w
                curlTouchY = h / 2f
                animateCurlTo(-w, h / 2f) { commitTurnNext() }
            } else {
                animateTo(-w) { commitTurnNext() }
            }
        }
    }

    fun animatePrev() {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        pageAnimator?.takeIf { it.isRunning }?.end()
        pageAnimator = null
        if (pageTriple?.prev != null) {
            dragDirection = DragDirection.PREV
            dragOffsetX = 0f
            if (isCurlMode) {
                curlCorner = CurlCorner.MIDDLE
                curlTouchX = -w
                curlTouchY = h / 2f
                animateCurlTo(w, h / 2f) { commitTurnPrev() }
            } else {
                animateTo(w) { commitTurnPrev() }
            }
        }
    }

    private fun handleTap(x: Float, y: Float) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val triple = pageTriple ?: return

        // 优先检测是否点击了已有划线
        val currData = triple.curr
        val currContent = currData?.page as? Page.Content
        if (currContent != null && currData.highlights.isNotEmpty()) {
            val geometry = currentGeometry(triple.settings)
            val hitOffset = currContent.hitTest(x - geometry.leftMarginPx, y - geometry.contentTopPx)
            if (hitOffset != null) {
                val matched = currData.highlights.firstOrNull {
                    hitOffset in it.startOffset until it.endOffset
                }
                if (matched != null) {
                    onHighlightClick?.invoke(matched)
                    return
                }
            }
        }

        val settings = triple.settings
        when (settings.tapActionAt((x / w).coerceIn(0f, 1f), (y / h).coerceIn(0f, 1f))) {
            TapAction.PREV -> animatePrev()
            TapAction.NEXT -> animateNext()
            TapAction.MENU -> onToggleMenu?.invoke()
        }
    }

    private fun triggerLongPressSelection() {
        val triple = pageTriple ?: return
        val currData = triple.curr ?: return
        val currContent = currData.page as? Page.Content ?: return
        val geometry = currentGeometry(triple.settings)
        val rawOffset = currContent.hitTest(downX - geometry.leftMarginPx, downY - geometry.contentTopPx) ?: return
        longPressTriggered = true
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        onLongPressSelect?.invoke(currData.chapterIndex, rawOffset)
    }

    private fun hitTestSelectionHandle(x: Float, y: Float): SelectionHandle {
        val triple = pageTriple ?: return SelectionHandle.NONE
        val sel = triple.selection ?: return SelectionHandle.NONE
        val currData = triple.curr ?: return SelectionHandle.NONE
        val currContent = currData.page as? Page.Content ?: return SelectionHandle.NONE
        if (currData.chapterIndex != sel.chapterIndex) return SelectionHandle.NONE

        val geometry = currentGeometry(triple.settings)
        val r = 8f * density
        val startCaret = currContent.caretOf(sel.startOffset)
        val endCaret = currContent.caretOf(sel.endOffset)

        val distStart = if (startCaret != null) {
            val cx = geometry.leftMarginPx + startCaret.x - r
            val cy = geometry.contentTopPx + startCaret.lineBottom + r
            hypot(x - cx, y - cy)
        } else {
            Float.MAX_VALUE
        }
        val distEnd = if (endCaret != null) {
            val cx = geometry.leftMarginPx + endCaret.x + r
            val cy = geometry.contentTopPx + endCaret.lineBottom + r
            hypot(x - cx, y - cy)
        } else {
            Float.MAX_VALUE
        }

        return when {
            distStart <= handleHitRadiusPx && distStart <= distEnd -> SelectionHandle.START
            distEnd <= handleHitRadiusPx -> SelectionHandle.END
            else -> SelectionHandle.NONE
        }
    }

    private fun updateSelectionFromDrag(x: Float, y: Float) {
        val triple = pageTriple ?: return
        val sel = triple.selection ?: return
        val currData = triple.curr ?: return
        val currContent = currData.page as? Page.Content ?: return
        if (currData.chapterIndex != sel.chapterIndex) return

        val geometry = currentGeometry(triple.settings)
        val cx = (x - geometry.leftMarginPx).coerceIn(0f, geometry.contentWidthPx)
        val cy = (y - geometry.contentTopPx).coerceIn(0f, geometry.contentHeightPx)
        val hitOffset = currContent.hitTest(cx, cy) ?: return

        var newStart = sel.startOffset
        var newEnd = sel.endOffset
        if (draggingHandle == SelectionHandle.START) {
            if (hitOffset < newEnd) {
                newStart = hitOffset
            } else if (hitOffset >= newEnd) {
                newStart = newEnd
                newEnd = hitOffset + 1
                draggingHandle = SelectionHandle.END
            }
        } else if (draggingHandle == SelectionHandle.END) {
            val candidateEnd = hitOffset + 1
            if (candidateEnd > newStart) {
                newEnd = candidateEnd
            } else {
                newEnd = newStart
                newStart = hitOffset
                draggingHandle = SelectionHandle.START
            }
        }
        if (newStart < newEnd && (newStart != sel.startOffset || newEnd != sel.endOffset)) {
            onSelectionDragUpdate?.invoke(sel.chapterIndex, newStart, newEnd)
        }
    }

    private fun notifySelectionBounds(triple: ReaderPageTriple) {
        val sel = triple.selection
        val currData = triple.curr
        val currContent = currData?.page as? Page.Content
        if (sel == null || currContent == null || currData.chapterIndex != sel.chapterIndex || width <= 0 || height <= 0) {
            onSelectionBoundsChanged?.invoke(null)
            return
        }
        val geometry = currentGeometry(triple.settings)
        val bounds = renderer.computeSelectionBounds(currContent, sel.startOffset, sel.endOffset, 0f, geometry)
        onSelectionBoundsChanged?.invoke(bounds)
    }

    private fun showMagnifierAt(x: Float, y: Float) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return
        if (magnifier == null) {
            magnifier = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                Magnifier.Builder(this)
                    .setDefaultSourceToMagnifierOffset(0, -magnifierOffsetYPx)
                    .build()
            } else {
                @Suppress("DEPRECATION")
                Magnifier(this)
            }
        }
        magnifier?.show(x, y)
    }

    private fun dismissMagnifier() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            magnifier?.dismiss()
        }
    }

    private fun currentGeometry(settings: ReaderSettings): PageGeometry = PageGeometry.compute(
        widthPx = width,
        heightPx = height,
        cutoutTopPx = cutoutTopPx,
        density = density,
        scaledDensity = scaledDensity,
        horizontalMarginDp = settings.horizontalMarginDp,
    )

    private fun finishDrag(velocityX: Float) {
        val w = width.toFloat()
        val h = height.toFloat()
        val triple = pageTriple
        when (dragDirection) {
            DragDirection.NEXT -> {
                val canTurn = triple?.next != null &&
                    (abs(dragOffsetX) > w / 4f || velocityX < -flingVelocityThresholdPx)
                if (isCurlMode) {
                    if (canTurn) {
                        val anchorY = when (curlCorner) {
                            CurlCorner.TOP_RIGHT -> 0f
                            CurlCorner.BOTTOM_RIGHT -> h
                            CurlCorner.MIDDLE -> h / 2f
                        }
                        animateCurlTo(-w, anchorY) { commitTurnNext() }
                    } else {
                        val anchorY = when (curlCorner) {
                            CurlCorner.TOP_RIGHT -> 0f
                            CurlCorner.BOTTOM_RIGHT -> h
                            CurlCorner.MIDDLE -> h / 2f
                        }
                        animateCurlTo(w, anchorY, turnAction = null)
                    }
                } else {
                    if (canTurn) {
                        animateTo(-w) { commitTurnNext() }
                    } else {
                        animateTo(0f, turnAction = null)
                    }
                }
            }

            DragDirection.PREV -> {
                val canTurn = triple?.prev != null &&
                    (dragOffsetX > w / 4f || velocityX > flingVelocityThresholdPx)
                if (isCurlMode) {
                    if (canTurn) {
                        animateCurlTo(w, h / 2f) { commitTurnPrev() }
                    } else {
                        animateCurlTo(-w, h / 2f, turnAction = null)
                    }
                } else {
                    if (canTurn) {
                        animateTo(w) { commitTurnPrev() }
                    } else {
                        animateTo(0f, turnAction = null)
                    }
                }
            }

            DragDirection.NONE -> Unit
        }
    }

    private fun animateCurlTo(targetX: Float, targetY: Float, turnAction: (() -> Unit)?) {
        pageAnimator?.cancel()
        val startX = curlTouchX
        val startY = curlTouchY
        if (!ValueAnimator.areAnimatorsEnabled()) {
            curlTouchX = targetX
            curlTouchY = targetY
            dragOffsetX = 0f
            dragDirection = DragDirection.NONE
            turnAction?.invoke()
            invalidate()
            return
        }
        if (abs(targetX - startX) < 0.5f && abs(targetY - startY) < 0.5f) {
            dragOffsetX = 0f
            dragDirection = DragDirection.NONE
            turnAction?.invoke()
            invalidate()
            return
        }
        pageAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = (CURL_ANIMATION_DURATION_MS *
                (hypot(targetX - startX, targetY - startY) / maxOf(width.toFloat(), height.toFloat(), 1f)))
                .toLong().coerceIn(120L, CURL_ANIMATION_DURATION_MS)
            interpolator = DecelerateInterpolator()
            addUpdateListener { anim ->
                val f = anim.animatedValue as Float
                curlTouchX = startX + (targetX - startX) * f
                curlTouchY = startY + (targetY - startY) * f
                invalidate()
            }
            addListener(object : AnimatorListenerAdapter() {
                private var cancelled = false
                override fun onAnimationCancel(animation: Animator) {
                    cancelled = true
                }

                override fun onAnimationEnd(animation: Animator) {
                    if (!cancelled) {
                        dragOffsetX = 0f
                        dragDirection = DragDirection.NONE
                        turnAction?.invoke()
                        invalidate()
                    }
                }
            })
            start()
        }
    }

    private fun animateTo(targetOffsetX: Float, turnAction: (() -> Unit)?) {
        pageAnimator?.cancel()
        val start = dragOffsetX
        if (!ValueAnimator.areAnimatorsEnabled() || abs(targetOffsetX - start) < 0.5f) {
            dragOffsetX = 0f
            dragDirection = DragDirection.NONE
            turnAction?.invoke()
            invalidate()
            return
        }
        pageAnimator = ValueAnimator.ofFloat(start, targetOffsetX).apply {
            duration = coverSettleDuration(abs(targetOffsetX - start), width)
            interpolator = DecelerateInterpolator()
            addUpdateListener { anim ->
                dragOffsetX = anim.animatedValue as Float
                invalidate()
            }
            addListener(object : AnimatorListenerAdapter() {
                private var cancelled = false
                override fun onAnimationCancel(animation: Animator) {
                    cancelled = true
                }

                override fun onAnimationEnd(animation: Animator) {
                    if (!cancelled) {
                        dragOffsetX = 0f
                        dragDirection = DragDirection.NONE
                        turnAction?.invoke()
                        invalidate()
                    }
                }
            })
            start()
        }
    }

    private fun commitTurnNext() {
        // 轮换复用 Bitmap：原 next 变成新 curr，原 curr 变成新 prev，原 prev 回收给新 next
        val oldPrev = prevBitmap
        val oldPrevCanvas = prevCanvas
        val oldCurr = currBitmap
        val oldCurrCanvas = currCanvas
        val oldCurrKey = currSlotKey
        val oldNext = nextBitmap
        val oldNextCanvas = nextCanvas
        val oldNextKey = nextSlotKey

        prevBitmap = oldCurr
        prevCanvas = oldCurrCanvas
        prevSlotKey = oldCurrKey

        currBitmap = oldNext
        currCanvas = oldNextCanvas
        currSlotKey = oldNextKey

        nextBitmap = oldPrev
        nextCanvas = oldPrevCanvas
        nextSlotKey = null

        onTurnNext?.invoke()
    }

    private fun commitTurnPrev() {
        // 轮换复用 Bitmap：原 prev 变成新 curr，原 curr 变成新 next，原 next 回收给新 prev
        val oldPrev = prevBitmap
        val oldPrevCanvas = prevCanvas
        val oldPrevKey = prevSlotKey
        val oldCurr = currBitmap
        val oldCurrCanvas = currCanvas
        val oldCurrKey = currSlotKey
        val oldNext = nextBitmap
        val oldNextCanvas = nextCanvas

        nextBitmap = oldCurr
        nextCanvas = oldCurrCanvas
        nextSlotKey = oldCurrKey

        currBitmap = oldPrev
        currCanvas = oldPrevCanvas
        currSlotKey = oldPrevKey

        prevBitmap = oldNext
        prevCanvas = oldNextCanvas
        prevSlotKey = null

        onTurnPrev?.invoke()
    }

    private fun ensureBitmaps(w: Int, h: Int) {
        if (currBitmap != null && currBitmap?.width == w && currBitmap?.height == h) return
        releaseBitmaps()
        prevBitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { prevCanvas = Canvas(it) }
        currBitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { currCanvas = Canvas(it) }
        nextBitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { nextCanvas = Canvas(it) }
        prevSlotKey = null
        currSlotKey = null
        nextSlotKey = null
    }

    private fun releaseBitmaps() {
        prevBitmap?.recycle()
        currBitmap?.recycle()
        nextBitmap?.recycle()
        prevBitmap = null
        currBitmap = null
        nextBitmap = null
        prevCanvas = null
        currCanvas = null
        nextCanvas = null
        prevSlotKey = null
        currSlotKey = null
        nextSlotKey = null
    }

    private fun rerenderAllDirtySlots() {
        val triple = pageTriple ?: return
        if (width <= 0 || height <= 0) return
        val geometry = PageGeometry.compute(
            widthPx = width,
            heightPx = height,
            cutoutTopPx = cutoutTopPx,
            density = density,
            scaledDensity = scaledDensity,
            horizontalMarginDp = triple.settings.horizontalMarginDp,
        )
        val batteryBucket = (batteryRatio * 100f).toInt()

        prevSlotKey = renderSlotIfDirty(
            canvas = prevCanvas,
            data = triple.prev,
            previousKey = prevSlotKey,
            settings = triple.settings,
            geometry = geometry,
            imagesVersion = triple.imagesVersion,
            annotationsVersion = triple.annotationsVersion,
            batteryBucket = batteryBucket,
        )
        currSlotKey = renderSlotIfDirty(
            canvas = currCanvas,
            data = triple.curr,
            previousKey = currSlotKey,
            settings = triple.settings,
            geometry = geometry,
            imagesVersion = triple.imagesVersion,
            annotationsVersion = triple.annotationsVersion,
            batteryBucket = batteryBucket,
        )
        nextSlotKey = renderSlotIfDirty(
            canvas = nextCanvas,
            data = triple.next,
            previousKey = nextSlotKey,
            settings = triple.settings,
            geometry = geometry,
            imagesVersion = triple.imagesVersion,
            annotationsVersion = triple.annotationsVersion,
            batteryBucket = batteryBucket,
        )
    }

    private fun renderSlotIfDirty(
        canvas: Canvas?,
        data: PageRenderData?,
        previousKey: SlotRenderKey?,
        settings: ReaderSettings,
        geometry: PageGeometry,
        imagesVersion: Int,
        annotationsVersion: Int,
        batteryBucket: Int,
    ): SlotRenderKey? {
        if (canvas == null || data == null) return null
        val newKey = SlotRenderKey(
            chapterIndex = data.chapterIndex,
            pageIndex = data.pageIndex,
            pageIdentity = System.identityHashCode(data.page),
            settings = settings,
            widthPx = geometry.widthPx,
            heightPx = geometry.heightPx,
            cutoutTopPx = geometry.cutoutTopPx,
            imagesVersion = imagesVersion,
            annotationsVersion = annotationsVersion,
            hasBookmark = data.hasBookmark,
            tempHighlight = data.tempHighlight,
            timeText = timeText,
            batteryBucket = batteryBucket,
        )
        if (newKey == previousKey) return previousKey
        renderer.render(canvas, data, settings, geometry, timeText, batteryRatio)
        return newKey
    }

    private fun registerSystemReceiver() {
        if (receiverRegistered) return
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_TIME_TICK)
            addAction(Intent.ACTION_BATTERY_CHANGED)
        }
        val sticky = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.registerReceiver(systemStatusReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            context.registerReceiver(systemStatusReceiver, filter)
        }
        if (sticky != null) {
            val level = sticky.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
            val scale = sticky.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
            if (level >= 0 && scale > 0) {
                batteryRatio = (level.toFloat() / scale.toFloat()).coerceIn(0f, 1f)
            }
        }
        receiverRegistered = true
    }

    private fun unregisterSystemReceiver() {
        if (!receiverRegistered) return
        runCatching { context.unregisterReceiver(systemStatusReceiver) }
        receiverRegistered = false
    }

    private fun formatNow(): String = timeFormat.format(Date())

    private data class SlotRenderKey(
        val chapterIndex: Int,
        val pageIndex: Int,
        val pageIdentity: Int,
        val settings: ReaderSettings,
        val widthPx: Int,
        val heightPx: Int,
        val cutoutTopPx: Int,
        val imagesVersion: Int,
        val annotationsVersion: Int,
        val hasBookmark: Boolean,
        val tempHighlight: TempSearchHighlight?,
        val timeText: String,
        val batteryBucket: Int,
    )

    private companion object {
        const val CURL_ANIMATION_DURATION_MS = 300L
        const val LONG_PRESS_TIMEOUT_MS = 400L
    }
}

internal fun coverSettleDuration(distancePx: Float, widthPx: Int): Long =
    (250f * distancePx / widthPx.coerceAtLeast(1)).toLong().coerceIn(100L, 250L)
