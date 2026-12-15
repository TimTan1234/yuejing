package com.yuejing.reader.core.designsystem.component

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * Lightweight right-edge draggable fast-scroller for long [LazyListState] lists (TOC, book sources).
 * Appears while scrolling or dragging and fades out after [idleHideDelayMs].
 */
@Composable
fun YueJingLazyListFastScroller(
    listState: LazyListState,
    itemCount: Int,
    modifier: Modifier = Modifier,
    thumbColor: Color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.48f),
    activeThumbColor: Color = MaterialTheme.colorScheme.primary,
    bubbleContainerColor: Color = MaterialTheme.colorScheme.inverseSurface,
    bubbleContentColor: Color = MaterialTheme.colorScheme.inverseOnSurface,
    labelForIndex: ((Int) -> String?)? = null,
    idleHideDelayMs: Long = 1_400L,
) {
    val canScroll by remember(listState, itemCount) {
        derivedStateOf {
            itemCount > 10 && (listState.canScrollForward || listState.canScrollBackward)
        }
    }
    if (!canScroll) return

    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    var trackHeightPx by remember { mutableIntStateOf(0) }
    var isDragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableFloatStateOf(0f) }
    var visible by remember { mutableStateOf(false) }

    LaunchedEffect(listState.isScrollInProgress, isDragging) {
        if (listState.isScrollInProgress || isDragging) {
            visible = true
        } else {
            delay(idleHideDelayMs)
            visible = false
        }
    }

    val listFraction by remember(listState, itemCount) {
        derivedStateOf {
            val layoutInfo = listState.layoutInfo
            val total = layoutInfo.totalItemsCount.coerceAtLeast(itemCount)
            val visibleCount = layoutInfo.visibleItemsInfo.size
            val maxFirst = (total - visibleCount).coerceAtLeast(1)
            (listState.firstVisibleItemIndex.toFloat() / maxFirst.toFloat()).coerceIn(0f, 1f)
        }
    }

    val effectiveFraction = if (isDragging) dragFraction else listFraction
    val alpha by animateFloatAsState(
        targetValue = if (visible || isDragging) 1f else 0f,
        animationSpec = tween(durationMillis = if (visible || isDragging) 120 else 280),
        label = "fastScrollerAlpha",
    )
    val thumbWidth by animateDpAsState(
        targetValue = if (isDragging) 8.dp else 5.dp,
        animationSpec = tween(durationMillis = 120),
        label = "fastScrollerWidth",
    )

    val thumbHeightDp = 48.dp
    val thumbHeightPx = with(density) { thumbHeightDp.toPx() }
    val verticalPaddingPx = with(density) { 8.dp.toPx() }
    val usableHeightPx = (trackHeightPx - thumbHeightPx - verticalPaddingPx * 2f).coerceAtLeast(1f)
    val thumbOffsetY = (verticalPaddingPx + effectiveFraction * usableHeightPx).roundToInt()

    fun scrollToY(yPx: Float) {
        val fraction = ((yPx - verticalPaddingPx - thumbHeightPx / 2f) / usableHeightPx).coerceIn(0f, 1f)
        dragFraction = fraction
        val targetIndex = (fraction * (itemCount - 1).coerceAtLeast(0)).roundToInt()
            .coerceIn(0, (itemCount - 1).coerceAtLeast(0))
        scope.launch {
            listState.scrollToItem(targetIndex)
        }
    }

    Box(
        modifier = modifier
            .fillMaxHeight()
            .onSizeChanged { trackHeightPx = it.height },
        contentAlignment = Alignment.TopEnd,
    ) {
        // Floating preview bubble while dragging
        if (isDragging && labelForIndex != null) {
            val currentIndex = (effectiveFraction * (itemCount - 1).coerceAtLeast(0))
                .roundToInt()
                .coerceIn(0, (itemCount - 1).coerceAtLeast(0))
            val label = labelForIndex(currentIndex)?.takeIf { it.isNotBlank() }
            if (label != null) {
                Surface(
                    color = bubbleContainerColor,
                    shape = RoundedCornerShape(8.dp),
                    shadowElevation = 4.dp,
                    modifier = Modifier
                        .offset {
                            IntOffset(
                                x = with(density) { (-36).dp.roundToPx() },
                                y = thumbOffsetY,
                            )
                        }
                        .widthIn(max = 220.dp),
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelMedium,
                        color = bubbleContentColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    )
                }
            }
        }

        // Right-edge touch track + pill thumb
        Box(
            modifier = Modifier
                .fillMaxHeight()
                .width(28.dp)
                .alpha(alpha)
                .pointerInput(itemCount, trackHeightPx) {
                    detectTapGestures { offset ->
                        visible = true
                        scrollToY(offset.y)
                    }
                }
                .pointerInput(itemCount, trackHeightPx) {
                    detectVerticalDragGestures(
                        onDragStart = { offset ->
                            isDragging = true
                            visible = true
                            scrollToY(offset.y)
                        },
                        onVerticalDrag = { change, _ ->
                            change.consume()
                            scrollToY(change.position.y)
                        },
                        onDragEnd = { isDragging = false },
                        onDragCancel = { isDragging = false },
                    )
                },
            contentAlignment = Alignment.TopEnd,
        ) {
            Box(
                modifier = Modifier
                    .offset { IntOffset(x = with(density) { (-4).dp.roundToPx() }, y = thumbOffsetY) }
                    .size(width = thumbWidth, height = thumbHeightDp)
                    .clip(CircleShape)
                    .background(if (isDragging) activeThumbColor else thumbColor),
            )
        }
    }
}
