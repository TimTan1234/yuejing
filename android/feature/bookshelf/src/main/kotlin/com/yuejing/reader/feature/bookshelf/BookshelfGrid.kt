package com.yuejing.reader.feature.bookshelf

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitLongPressOrCancellation
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.toSize
import com.yuejing.reader.core.model.Book
import com.yuejing.reader.core.model.ShelfItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val MERGE_HOVER_DELAY_MS = 350L

private sealed interface DropTarget {
    data class BookTarget(val bookId: String) : DropTarget
    data class GroupTarget(val groupId: String) : DropTarget
}

private class ShelfGridDragState(
    private val scope: CoroutineScope,
    private val onMergeReadyHaptic: () -> Unit,
) {
    var gridRootInWindow: Offset = Offset.Zero
    val itemBounds = HashMap<String, Rect>()

    var draggedBook by mutableStateOf<ShelfItem.BookItem?>(null)
        private set
    var hasMoved by mutableStateOf(false)
        private set
    var dragOriginRect by mutableStateOf<Rect?>(null)
        private set
    var dragDelta by mutableStateOf(Offset.Zero)
        private set
    var mergeReadyTargetKey by mutableStateOf<String?>(null)
        private set

    private var startPointerInGrid: Offset = Offset.Zero
    private var currentPointerInGrid: Offset = Offset.Zero
    private var currentHoverKey: String? = null
    private var hoverJob: Job? = null

    fun start(bookItem: ShelfItem.BookItem, itemKey: String, localOffset: Offset) {
        val rect = itemBounds[itemKey] ?: return
        hoverJob?.cancel()
        draggedBook = bookItem
        hasMoved = false
        dragOriginRect = rect
        dragDelta = Offset.Zero
        mergeReadyTargetKey = null
        currentHoverKey = null
        startPointerInGrid = rect.topLeft + localOffset
        currentPointerInGrid = startPointerInGrid
    }

    fun updateDrag(delta: Offset, moveThresholdPx: Float) {
        if (draggedBook == null) return
        dragDelta += delta
        currentPointerInGrid += delta
        if (!hasMoved && dragDelta.getDistance() >= moveThresholdPx) {
            hasMoved = true
        }
        if (hasMoved) {
            updateHoverTarget()
        }
    }

    private fun updateHoverTarget() {
        val selfKey = draggedBook?.let { bookKey(it.book.id) } ?: return
        val hitKey = itemBounds.entries.firstOrNull { (key, rect) ->
            key != selfKey && rect.contains(currentPointerInGrid)
        }?.key

        if (hitKey != currentHoverKey) {
            hoverJob?.cancel()
            currentHoverKey = hitKey
            mergeReadyTargetKey = null
            if (hitKey != null) {
                hoverJob = scope.launch {
                    delay(MERGE_HOVER_DELAY_MS)
                    if (currentHoverKey == hitKey && draggedBook != null) {
                        mergeReadyTargetKey = hitKey
                        onMergeReadyHaptic()
                    }
                }
            }
        }
    }

    fun finish(): DragFinishResult {
        val book = draggedBook
        val moved = hasMoved
        val readyKey = mergeReadyTargetKey
        reset()
        if (book == null) return DragFinishResult.None
        if (!moved) return DragFinishResult.LongPressMenu(book)
        val target = readyKey?.let(::parseDropTarget)
        return if (target != null) {
            DragFinishResult.Merge(book.book.id, target)
        } else {
            DragFinishResult.None
        }
    }

    fun reset() {
        hoverJob?.cancel()
        hoverJob = null
        draggedBook = null
        hasMoved = false
        dragOriginRect = null
        dragDelta = Offset.Zero
        mergeReadyTargetKey = null
        currentHoverKey = null
    }

    companion object {
        fun bookKey(id: String): String = "book:$id"
        fun groupKey(id: String): String = "group:$id"

        private fun parseDropTarget(key: String): DropTarget? = when {
            key.startsWith("book:") -> DropTarget.BookTarget(key.removePrefix("book:"))
            key.startsWith("group:") -> DropTarget.GroupTarget(key.removePrefix("group:"))
            else -> null
        }
    }
}

private sealed interface DragFinishResult {
    data object None : DragFinishResult
    data class LongPressMenu(val bookItem: ShelfItem.BookItem) : DragFinishResult
    data class Merge(val draggedBookId: String, val target: DropTarget) : DragFinishResult
}

@Composable
internal fun BookshelfGridView(
    items: List<ShelfItem>,
    isManaging: Boolean,
    selectedBookIds: Set<String>,
    onBookClick: (Book) -> Unit,
    onBookLongClick: (ShelfItem.BookItem) -> Unit,
    onGroupClick: (ShelfItem.GroupItem) -> Unit,
    onGroupLongClick: (ShelfItem.GroupItem) -> Unit,
    onToggleBookSelection: (String) -> Unit,
    onToggleGroupSelection: (ShelfItem.GroupItem) -> Unit,
    onMergeIntoNewGroup: (String, String) -> Unit,
    onMoveToGroup: (String, String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val moveThresholdPx = remember(density) { with(density) { 10.dp.toPx() } }

    val dragState = remember(scope, haptic) {
        ShelfGridDragState(
            scope = scope,
            onMergeReadyHaptic = { haptic.performHapticFeedback(HapticFeedbackType.LongPress) },
        )
    }

    val currentOnBookLongClick by rememberUpdatedState(onBookLongClick)
    val currentOnMergeIntoNewGroup by rememberUpdatedState(onMergeIntoNewGroup)
    val currentOnMoveToGroup by rememberUpdatedState(onMoveToGroup)

    Box(
        modifier = modifier
            .fillMaxSize()
            .onGloballyPositioned { coords ->
                dragState.gridRootInWindow = coords.positionInWindow()
            },
    ) {
        LazyVerticalGrid(
            columns = GridCells.Fixed(3),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
            userScrollEnabled = !dragState.hasMoved,
            modifier = Modifier.fillMaxSize(),
        ) {
            items(
                items = items,
                key = { item ->
                    when (item) {
                        is ShelfItem.BookItem -> ShelfGridDragState.bookKey(item.book.id)
                        is ShelfItem.GroupItem -> ShelfGridDragState.groupKey(item.group.id)
                    }
                },
            ) { item ->
                when (item) {
                    is ShelfItem.BookItem -> {
                        val key = ShelfGridDragState.bookKey(item.book.id)
                        val isDragged = dragState.hasMoved && dragState.draggedBook?.book?.id == item.book.id
                        val isMergeTarget = dragState.mergeReadyTargetKey == key
                        val isSelected = item.book.id in selectedBookIds

                        DisposableEffect(key) {
                            onDispose { dragState.itemBounds.remove(key) }
                        }

                        ShelfGridBookCard(
                            item = item,
                            isManaging = isManaging,
                            isSelected = isSelected,
                            isDragged = isDragged,
                            isMergeTarget = isMergeTarget,
                            onBoundsChanged = { rect -> dragState.itemBounds[key] = rect },
                            gridRootProvider = { dragState.gridRootInWindow },
                            onClick = {
                                if (isManaging) {
                                    onToggleBookSelection(item.book.id)
                                } else {
                                    onBookClick(item.book)
                                }
                            },
                            onLongPressStart = { localOffset ->
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                dragState.start(item, key, localOffset)
                            },
                            onDragDelta = { delta ->
                                dragState.updateDrag(delta, moveThresholdPx)
                            },
                            onDragFinish = {
                                when (val res = dragState.finish()) {
                                    DragFinishResult.None -> Unit
                                    is DragFinishResult.LongPressMenu -> currentOnBookLongClick(res.bookItem)
                                    is DragFinishResult.Merge -> when (res.target) {
                                        is DropTarget.BookTarget ->
                                            currentOnMergeIntoNewGroup(res.draggedBookId, res.target.bookId)
                                        is DropTarget.GroupTarget ->
                                            currentOnMoveToGroup(res.draggedBookId, res.target.groupId)
                                    }
                                }
                            },
                            onDragCancel = { dragState.reset() },
                        )
                    }

                    is ShelfItem.GroupItem -> {
                        val key = ShelfGridDragState.groupKey(item.group.id)
                        val isMergeTarget = dragState.mergeReadyTargetKey == key
                        val allSelected = item.books.isNotEmpty() &&
                            item.books.all { it.book.id in selectedBookIds }

                        DisposableEffect(key) {
                            onDispose { dragState.itemBounds.remove(key) }
                        }

                        ShelfGridGroupCard(
                            item = item,
                            isManaging = isManaging,
                            isSelected = allSelected,
                            isMergeTarget = isMergeTarget,
                            onBoundsChanged = { rect -> dragState.itemBounds[key] = rect },
                            gridRootProvider = { dragState.gridRootInWindow },
                            onClick = {
                                if (isManaging) {
                                    onToggleGroupSelection(item)
                                } else {
                                    onGroupClick(item)
                                }
                            },
                            onLongClick = {
                                if (!isManaging) onGroupLongClick(item)
                            },
                        )
                    }
                }
            }
        }

        // 浮起跟手拖拽卡片（仅在 graphicsLayer 平移，零布局重测）
        val floatingBook = dragState.draggedBook
        val originRect = dragState.dragOriginRect
        if (floatingBook != null && originRect != null && dragState.hasMoved) {
            val widthDp = with(density) { originRect.width.toDp() }
            Box(
                modifier = Modifier
                    .width(widthDp)
                    .graphicsLayer {
                        translationX = originRect.left + dragState.dragDelta.x
                        translationY = originRect.top + dragState.dragDelta.y
                        scaleX = 1.06f
                        scaleY = 1.06f
                        shadowElevation = 16.dp.toPx()
                    },
            ) {
                BookGridCardVisual(
                    item = floatingBook,
                    isManaging = false,
                    isSelected = false,
                    isMergeTarget = false,
                )
            }
        }
    }
}

@Composable
private fun ShelfGridBookCard(
    item: ShelfItem.BookItem,
    isManaging: Boolean,
    isSelected: Boolean,
    isDragged: Boolean,
    isMergeTarget: Boolean,
    onBoundsChanged: (Rect) -> Unit,
    gridRootProvider: () -> Offset,
    onClick: () -> Unit,
    onLongPressStart: (Offset) -> Unit,
    onDragDelta: (Offset) -> Unit,
    onDragFinish: () -> Unit,
    onDragCancel: () -> Unit,
) {
    val scale by animateFloatAsState(
        targetValue = if (isMergeTarget) 1.06f else 1f,
        label = "bookMergeScale",
    )

    val dragModifier = if (!isManaging) {
        Modifier.pointerInput(item.book.id) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                val longPress = awaitLongPressOrCancellation(down.id)
                if (longPress != null) {
                    longPress.consume()
                    onLongPressStart(longPress.position)
                    val completed = drag(longPress.id) { change ->
                        val delta = change.positionChange()
                        if (delta != Offset.Zero) {
                            change.consume()
                            onDragDelta(delta)
                        }
                    }
                    if (completed) {
                        // Consume the final up so the clickable below does not also treat it as a tap.
                        currentEvent.changes.forEach { it.consume() }
                        onDragFinish()
                    } else {
                        onDragCancel()
                    }
                }
            }
        }
    } else {
        Modifier
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .onGloballyPositioned { coords ->
                val topLeft = coords.positionInWindow() - gridRootProvider()
                onBoundsChanged(Rect(topLeft, coords.size.toSize()))
            }
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                alpha = if (isDragged) 0.25f else 1f
            }
            // Clickable first so the drag handler is the inner node: it sees pointer events
            // before clickable in the main pass, and its consumption suppresses the tap.
            .clickable(onClick = onClick)
            .then(dragModifier),
    ) {
        BookGridCardVisual(
            item = item,
            isManaging = isManaging,
            isSelected = isSelected,
            isMergeTarget = isMergeTarget,
        )
    }
}

@Composable
internal fun BookGridCardVisual(
    item: ShelfItem.BookItem,
    isManaging: Boolean,
    isSelected: Boolean,
    isMergeTarget: Boolean,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .then(
                    if (isMergeTarget) {
                        Modifier
                            .shadow(6.dp, RoundedCornerShape(8.dp))
                            .border(2.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(8.dp))
                    } else {
                        Modifier
                    },
                ),
        ) {
            BookCover(
                title = item.book.title,
                author = item.book.author,
                coverPath = item.coverPath,
                modifier = Modifier.fillMaxWidth(),
            )
            BookCoverOverlayBadges(
                readStatus = item.book.readStatus,
                progressPercent = item.progressPercent,
                isPinned = item.book.isPinned,
                modifier = Modifier.matchParentSize(),
            )
            if (isManaging) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(2.dp),
                ) {
                    Checkbox(
                        checked = isSelected,
                        onCheckedChange = null,
                        colors = CheckboxDefaults.colors(
                            checkedColor = MaterialTheme.colorScheme.primary,
                            checkmarkColor = MaterialTheme.colorScheme.onPrimary,
                        ),
                        modifier = Modifier.size(24.dp),
                    )
                }
            }
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = item.book.title,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            lineHeight = 18.sp,
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = stringResource(R.string.bookshelf_chapter_count, item.book.totalChapters),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ShelfGridGroupCard(
    item: ShelfItem.GroupItem,
    isManaging: Boolean,
    isSelected: Boolean,
    isMergeTarget: Boolean,
    onBoundsChanged: (Rect) -> Unit,
    gridRootProvider: () -> Offset,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    val scale by animateFloatAsState(
        targetValue = if (isMergeTarget) 1.06f else 1f,
        label = "groupMergeScale",
    )

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .onGloballyPositioned { coords ->
                val topLeft = coords.positionInWindow() - gridRootProvider()
                onBoundsChanged(Rect(topLeft, coords.size.toSize()))
            }
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick,
            ),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .then(
                    if (isMergeTarget) {
                        Modifier
                            .shadow(6.dp, RoundedCornerShape(8.dp))
                            .border(2.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(8.dp))
                    } else {
                        Modifier
                    },
                ),
        ) {
            FolderThumbCover(
                books = item.books,
                modifier = Modifier.fillMaxWidth(),
            )
            if (item.group.isPinned) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(4.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(MaterialTheme.colorScheme.primary)
                        .padding(horizontal = 4.dp, vertical = 1.dp),
                ) {
                    Text(
                        text = stringResource(R.string.bookshelf_badge_pinned),
                        color = MaterialTheme.colorScheme.onPrimary,
                        fontSize = 9.sp,
                        lineHeight = 12.sp,
                        fontWeight = FontWeight.Medium,
                    )
                }
            }
            if (isManaging) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(2.dp),
                ) {
                    Checkbox(
                        checked = isSelected,
                        onCheckedChange = null,
                        colors = CheckboxDefaults.colors(
                            checkedColor = MaterialTheme.colorScheme.primary,
                            checkmarkColor = MaterialTheme.colorScheme.onPrimary,
                        ),
                        modifier = Modifier.size(24.dp),
                    )
                }
            }
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = item.group.name,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            lineHeight = 18.sp,
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = stringResource(R.string.bookshelf_book_count, item.books.size),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
