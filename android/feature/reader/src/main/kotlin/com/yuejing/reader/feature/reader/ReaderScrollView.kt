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
import android.os.BatteryManager
import android.os.Build
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowInsets
import android.view.animation.DecelerateInterpolator
import android.widget.OverScroller
import com.yuejing.reader.core.model.ReaderSettings
import com.yuejing.reader.core.model.TapAction
import com.yuejing.reader.core.model.tapActionAt
import com.yuejing.reader.core.readerengine.Page
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

internal data class ScrollChapterItem(
    val chapterIndex: Int,
    val title: String,
    val content: Page.Content,
    val contentHeightPx: Float,
    val images: Map<String, Bitmap>,
)

internal data class ScrollJumpTarget(
    val token: Long,
    val chapterIndex: Int,
    val rawOffset: Int,
)

internal data class ReaderScrollSnapshot(
    val chapters: List<ScrollChapterItem>,
    val totalChapters: Int,
    val settings: ReaderSettings,
    val chapterGapPx: Float,
    val bodyLineHeightPx: Float,
    val targetJump: ScrollJumpTarget?,
    val imagesVersion: Int,
)

internal class ReaderScrollView(
    context: Context,
    fontManager: ReaderFontManager,
    brandName: String,
) : View(context) {

    var onViewportChanged: ((widthPx: Int, heightPx: Int, cutoutTopPx: Int) -> Unit)? = null
    var onToggleMenu: (() -> Unit)? = null
    var onNeedPreloadPrev: ((firstLoadedChapterIndex: Int) -> Unit)? = null
    var onNeedPreloadNext: ((lastLoadedChapterIndex: Int) -> Unit)? = null
    var onScrollSettled: ((chapterIndex: Int, anchorRawOffset: Int, progressPercent: Float, finished: Boolean) -> Unit)? = null

    private val renderer = PageRenderer(fontManager, brandName)
    private val viewConfig = ViewConfiguration.get(context)
    private val touchSlop = viewConfig.scaledTouchSlop.toFloat()
    private val minFlingVelocity = viewConfig.scaledMinimumFlingVelocity
    private val maxFlingVelocity = viewConfig.scaledMaximumFlingVelocity
    private val density = resources.displayMetrics.density
    private val scaledDensity = resources.displayMetrics.scaledDensity

    private val scroller = OverScroller(context)
    private val timeFormat = SimpleDateFormat("HH:mm", Locale.getDefault())

    private var cutoutTopPx = 0
    private var timeText: String = formatNow()
    private var batteryRatio: Float = 1f
    private var cachedGeometry: PageGeometry? = null

    private var snapshot: ReaderScrollSnapshot? = null
    private var chapterTops = FloatArray(0)
    private var totalDocHeight = 0f
    private var scrollOffsetY = 0f
    private var lastAppliedJumpToken = -1L

    private var downX = 0f
    private var downY = 0f
    private var lastY = 0f
    private var isDragging = false
    private var velocityTracker: VelocityTracker? = null
    private var smoothAnimator: ValueAnimator? = null
    private var isFlinging = false

    private val systemStatusReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_TIME_TICK -> {
                    val now = formatNow()
                    if (now != timeText) {
                        timeText = now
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
        isFocusable = false
    }

    fun updateSnapshot(newSnapshot: ReaderScrollSnapshot) {
        val oldSnapshot = snapshot
        val oldTops = chapterTops

        // 在替换前先记录当前视口顶部所在章节的索引与旧 top，用于向上跨章/裁剪时无跳动补偿
        val anchorChapterIndex = if (oldSnapshot != null && oldSnapshot.chapters.isNotEmpty()) {
            findTopChapterIndexIn(oldSnapshot, oldTops, scrollOffsetY)
        } else {
            -1
        }
        val oldAnchorChapterTop = if (anchorChapterIndex >= 0 && oldSnapshot != null) {
            val idx = oldSnapshot.chapters.indexOfFirst { it.chapterIndex == anchorChapterIndex }
            if (idx in oldTops.indices) oldTops[idx] else 0f
        } else {
            0f
        }

        snapshot = newSnapshot
        recomputeChapterTops(newSnapshot)
        updateGeometryIfReady()

        val jump = newSnapshot.targetJump
        if (jump != null && jump.token != lastAppliedJumpToken) {
            lastAppliedJumpToken = jump.token
            stopMotion()
            applyJumpTarget(newSnapshot, jump)
            checkPreloadThresholds()
            reportSettled()
        } else if (anchorChapterIndex >= 0) {
            val newIdx = newSnapshot.chapters.indexOfFirst { it.chapterIndex == anchorChapterIndex }
            if (newIdx in chapterTops.indices) {
                val deltaY = chapterTops[newIdx] - oldAnchorChapterTop
                if (abs(deltaY) > 0.5f) {
                    val wasFlinging = isFlinging && !scroller.isFinished
                    val remainingVelocity = if (wasFlinging) {
                        val dir = if (scroller.finalY >= scroller.startY) 1f else -1f
                        scroller.currVelocity * dir
                    } else {
                        0f
                    }
                    scrollOffsetY = (scrollOffsetY + deltaY).coerceIn(0f, maxScrollY())
                    if (wasFlinging) {
                        scroller.forceFinished(true)
                        scroller.fling(
                            0,
                            scrollOffsetY.roundToInt(),
                            0,
                            remainingVelocity.roundToInt(),
                            0,
                            0,
                            0,
                            maxScrollY().roundToInt(),
                        )
                    }
                }
            }
            scrollOffsetY = scrollOffsetY.coerceIn(0f, maxScrollY())
        } else {
            scrollOffsetY = scrollOffsetY.coerceIn(0f, maxScrollY())
        }

        invalidate()
    }

    fun animateScrollNext() {
        val snap = snapshot ?: return
        val geom = cachedGeometry ?: return
        val step = (geom.contentHeightPx - snap.bodyLineHeightPx).coerceAtLeast(1f)
        animateScrollBy(step)
    }

    fun animateScrollPrev() {
        val snap = snapshot ?: return
        val geom = cachedGeometry ?: return
        val step = (geom.contentHeightPx - snap.bodyLineHeightPx).coerceAtLeast(1f)
        animateScrollBy(-step)
    }

    private fun animateScrollBy(deltaY: Float) {
        scroller.forceFinished(true)
        isFlinging = false
        smoothAnimator?.takeIf { it.isRunning }?.end()
        smoothAnimator = null

        val start = scrollOffsetY
        val target = (start + deltaY).coerceIn(0f, maxScrollY())
        if (abs(target - start) < 0.5f) {
            checkPreloadThresholds()
            reportSettled()
            return
        }

        smoothAnimator = ValueAnimator.ofFloat(start, target).apply {
            duration = SCROLL_STEP_ANIMATION_MS
            interpolator = DecelerateInterpolator()
            addUpdateListener { anim ->
                scrollOffsetY = (anim.animatedValue as Float).coerceIn(0f, maxScrollY())
                checkPreloadThresholds()
                invalidate()
            }
            addListener(object : AnimatorListenerAdapter() {
                private var cancelled = false
                override fun onAnimationCancel(animation: Animator) {
                    cancelled = true
                }

                override fun onAnimationEnd(animation: Animator) {
                    if (!cancelled) {
                        checkPreloadThresholds()
                        reportSettled()
                        invalidate()
                    }
                }
            })
            start()
        }
    }

    private fun stopMotion() {
        scroller.forceFinished(true)
        isFlinging = false
        smoothAnimator?.takeIf { it.isRunning }?.cancel()
        smoothAnimator = null
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        timeText = formatNow()
        registerSystemReceiver()
        requestApplyInsets()
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        unregisterSystemReceiver()
        stopMotion()
        velocityTracker?.recycle()
        velocityTracker = null
    }

    override fun onApplyWindowInsets(insets: WindowInsets): WindowInsets {
        val top = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            insets.displayCutout?.safeInsetTop ?: 0
        } else {
            0
        }
        if (top != cutoutTopPx) {
            cutoutTopPx = top
            updateGeometryIfReady()
            if (width > 0 && height > 0) {
                onViewportChanged?.invoke(width, height, cutoutTopPx)
                invalidate()
            }
        }
        return super.onApplyWindowInsets(insets)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w > 0 && h > 0) {
            updateGeometryIfReady()
            onViewportChanged?.invoke(w, h, cutoutTopPx)
            invalidate()
        }
    }

    override fun computeScroll() {
        if (scroller.computeScrollOffset()) {
            scrollOffsetY = scroller.currY.toFloat().coerceIn(0f, maxScrollY())
            checkPreloadThresholds()
            postInvalidateOnAnimation()
        } else if (isFlinging) {
            isFlinging = false
            checkPreloadThresholds()
            reportSettled()
            invalidate()
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val snap = snapshot
        val geom = cachedGeometry
        if (snap == null || geom == null || snap.chapters.isEmpty()) {
            canvas.drawColor(snap?.settings?.colorPreset?.backgroundArgb ?: 0xFF181818.toInt())
            return
        }

        // 1. 背景
        canvas.drawColor(snap.settings.colorPreset.backgroundArgb)

        // 2. 视口内裁剪绘制可见章节与行
        canvas.save()
        canvas.clipRect(0f, geom.contentTopPx, geom.widthPx.toFloat(), geom.contentTopPx + geom.contentHeightPx)
        val viewportBottom = scrollOffsetY + geom.contentHeightPx
        for (i in snap.chapters.indices) {
            val ch = snap.chapters[i]
            val chTop = chapterTops[i]
            val chBottom = chTop + ch.contentHeightPx
            if (chBottom < scrollOffsetY) continue
            if (chTop > viewportBottom) break
            renderer.drawScrollChapterViewport(
                canvas = canvas,
                lines = ch.content.lines,
                images = ch.content.images,
                imageBitmaps = ch.images,
                offsetYPx = chTop - scrollOffsetY,
                settings = snap.settings,
                geometry = geom,
            )
        }
        canvas.restore()

        // 3. 固定页眉（视口顶部所在章节名）与固定页脚（左仅全书百分比，右时间+电量）
        val topIdx = findTopChapterListIndex(snap, chapterTops, scrollOffsetY)
        val topChapter = snap.chapters[topIdx]
        val progressPercent = computeProgressPercent(snap, topIdx, scrollOffsetY)
        renderer.drawScrollChrome(
            canvas = canvas,
            chapterTitle = topChapter.title,
            progressPercent = progressPercent,
            settings = snap.settings,
            geometry = geom,
            timeText = timeText,
            batteryRatio = batteryRatio,
        )
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (width <= 0 || height <= 0) return false

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                stopMotion()
                downX = event.x
                downY = event.y
                lastY = event.y
                isDragging = false
                velocityTracker?.recycle()
                velocityTracker = VelocityTracker.obtain().apply { addMovement(event) }
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                velocityTracker?.addMovement(event)
                val dx = event.x - downX
                val dyTotal = event.y - downY
                if (!isDragging) {
                    if (abs(dyTotal) > touchSlop || abs(dx) > touchSlop) {
                        isDragging = true
                    }
                }
                if (isDragging) {
                    val dy = event.y - lastY
                    scrollOffsetY = (scrollOffsetY - dy).coerceIn(0f, maxScrollY())
                    checkPreloadThresholds()
                    invalidate()
                }
                lastY = event.y
                return true
            }

            MotionEvent.ACTION_UP -> {
                velocityTracker?.addMovement(event)
                velocityTracker?.computeCurrentVelocity(1000, maxFlingVelocity.toFloat())
                val vy = velocityTracker?.yVelocity ?: 0f
                velocityTracker?.recycle()
                velocityTracker = null

                if (isDragging) {
                    if (abs(vy) >= minFlingVelocity) {
                        isFlinging = true
                        scroller.fling(
                            0,
                            scrollOffsetY.roundToInt(),
                            0,
                            (-vy).roundToInt(),
                            0,
                            0,
                            0,
                            maxScrollY().roundToInt(),
                        )
                        postInvalidateOnAnimation()
                    } else {
                        checkPreloadThresholds()
                        reportSettled()
                    }
                } else {
                    handleTap(event.x, event.y)
                }
                isDragging = false
                return true
            }

            MotionEvent.ACTION_CANCEL -> {
                velocityTracker?.recycle()
                velocityTracker = null
                isDragging = false
                reportSettled()
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun handleTap(x: Float, y: Float) {
        val w = width.toFloat()
        val h = height.toFloat()
        val settings = snapshot?.settings ?: return
        when (settings.tapActionAt((x / w).coerceIn(0f, 1f), (y / h).coerceIn(0f, 1f))) {
            TapAction.PREV -> animateScrollPrev()
            TapAction.NEXT -> animateScrollNext()
            TapAction.MENU -> onToggleMenu?.invoke()
        }
    }

    private fun recomputeChapterTops(snap: ReaderScrollSnapshot) {
        val n = snap.chapters.size
        if (chapterTops.size != n) {
            chapterTops = FloatArray(n)
        }
        var y = 0f
        for (i in 0 until n) {
            chapterTops[i] = y
            y += snap.chapters[i].contentHeightPx
            if (i + 1 < n) {
                y += snap.chapterGapPx
            }
        }
        totalDocHeight = y
    }

    private fun applyJumpTarget(snap: ReaderScrollSnapshot, jump: ScrollJumpTarget) {
        val idx = snap.chapters.indexOfFirst { it.chapterIndex == jump.chapterIndex }
        if (idx < 0) {
            scrollOffsetY = 0f
            return
        }
        val ch = snap.chapters[idx]
        val lines = ch.content.lines
        var targetLineTop = 0f
        for (i in lines.indices) {
            val line = lines[i]
            if (line.rawStart <= jump.rawOffset) {
                targetLineTop = line.top
            } else {
                break
            }
        }
        scrollOffsetY = (chapterTops[idx] + targetLineTop).coerceIn(0f, maxScrollY())
    }

    private fun maxScrollY(): Float {
        val viewportH = cachedGeometry?.contentHeightPx ?: height.toFloat()
        return max(0f, totalDocHeight - viewportH)
    }

    private fun checkPreloadThresholds() {
        val snap = snapshot ?: return
        val geom = cachedGeometry ?: return
        if (snap.chapters.isEmpty()) return

        val screenH = geom.contentHeightPx
        val firstChapter = snap.chapters.first()
        val lastChapter = snap.chapters.last()

        // 视口顶部距当前已加载开头不足 1 屏 -> 预排上一章
        if (firstChapter.chapterIndex > 0 && scrollOffsetY < screenH) {
            onNeedPreloadPrev?.invoke(firstChapter.chapterIndex)
        }
        // 视口底部距当前已加载末尾不足 1 屏 -> 预排下一章
        if (lastChapter.chapterIndex + 1 < snap.totalChapters &&
            totalDocHeight - (scrollOffsetY + screenH) < screenH
        ) {
            onNeedPreloadNext?.invoke(lastChapter.chapterIndex)
        }
    }

    private fun reportSettled() {
        val snap = snapshot ?: return
        val geom = cachedGeometry ?: return
        if (snap.chapters.isEmpty()) return

        // 找视口内第一条底边超过视口顶边的行
        var foundChapterIndex = snap.chapters.first().chapterIndex
        var foundRawOffset = 0
        var found = false
        for (i in snap.chapters.indices) {
            val ch = snap.chapters[i]
            val chTop = chapterTops[i]
            val lines = ch.content.lines
            for (j in lines.indices) {
                val line = lines[j]
                if (chTop + line.top + line.height > scrollOffsetY) {
                    foundChapterIndex = ch.chapterIndex
                    foundRawOffset = line.rawStart
                    found = true
                    break
                }
            }
            if (found) break
        }
        if (!found) {
            val lastCh = snap.chapters.last()
            foundChapterIndex = lastCh.chapterIndex
            foundRawOffset = lastCh.content.lines.lastOrNull()?.rawStart ?: 0
        }

        val topListIdx = snap.chapters.indexOfFirst { it.chapterIndex == foundChapterIndex }
            .coerceIn(0, snap.chapters.lastIndex)
        val progressPercent = computeProgressPercent(snap, topListIdx, scrollOffsetY)
        val finished = snap.chapters.last().chapterIndex == snap.totalChapters - 1 &&
            scrollOffsetY + geom.contentHeightPx >= totalDocHeight - 2f

        onScrollSettled?.invoke(foundChapterIndex, foundRawOffset, progressPercent, finished)
    }

    private fun findTopChapterListIndex(
        snap: ReaderScrollSnapshot,
        tops: FloatArray,
        offsetY: Float,
    ): Int {
        var result = 0
        for (i in snap.chapters.indices) {
            if (tops[i] <= offsetY + 1f) {
                result = i
            } else {
                break
            }
        }
        return result
    }

    private fun findTopChapterIndexIn(
        snap: ReaderScrollSnapshot,
        tops: FloatArray,
        offsetY: Float,
    ): Int {
        val listIdx = findTopChapterListIndex(snap, tops, offsetY)
        return snap.chapters[listIdx].chapterIndex
    }

    private fun computeProgressPercent(
        snap: ReaderScrollSnapshot,
        chapterListIdx: Int,
        offsetY: Float,
    ): Float {
        val ch = snap.chapters[chapterListIdx]
        val chTop = chapterTops[chapterListIdx]
        val ratioInChapter = ((offsetY - chTop) / ch.contentHeightPx.coerceAtLeast(1f)).coerceIn(0f, 1f)
        val total = snap.totalChapters.coerceAtLeast(1)
        return ((ch.chapterIndex + ratioInChapter) / total) * 100f
    }

    private fun updateGeometryIfReady() {
        if (width <= 0 || height <= 0) return
        val marginDp = snapshot?.settings?.horizontalMarginDp
        cachedGeometry = PageGeometry.compute(
            widthPx = width,
            heightPx = height,
            cutoutTopPx = cutoutTopPx,
            density = density,
            scaledDensity = scaledDensity,
            horizontalMarginDp = marginDp,
        )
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

    private companion object {
        const val SCROLL_STEP_ANIMATION_MS = 250L
    }
}
