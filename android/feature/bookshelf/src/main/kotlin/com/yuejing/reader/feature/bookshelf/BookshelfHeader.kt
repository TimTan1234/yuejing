package com.yuejing.reader.feature.bookshelf

import androidx.compose.foundation.layout.height
import androidx.compose.ui.unit.Dp
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yuejing.reader.core.designsystem.theme.YueJingSpacing
import com.yuejing.reader.core.designsystem.theme.YueJingThemeTokens
import com.yuejing.reader.core.model.ReadStatus
import com.yuejing.reader.core.model.ShelfItem
import com.yuejing.reader.core.model.ShelfViewMode
import com.yuejing.reader.core.model.ShelfWallpaper

@Composable
internal fun BookshelfBrandHeader(
    headerHeight: Dp,
    viewMode: ShelfViewMode,
    wallpaper: ShelfWallpaper,
    recentBook: ShelfItem.BookItem?,
    onContinueReading: () -> Unit,
    moreMenuExpanded: Boolean,
    onOpenSearch: () -> Unit,
    onOpenMoreMenu: () -> Unit,
    onDismissMoreMenu: () -> Unit,
    onToggleViewMode: () -> Unit,
    onSelectWallpaper: (ShelfWallpaper) -> Unit,
) {
    val tokens = YueJingThemeTokens.extendedColors
    val ink = tokens.shelfWallpaperBackdrop
    val isLargeFont = LocalDensity.current.fontScale >= 1.25f
    val placeRecentBelowImage = isLargeFont || headerHeight < 190.dp

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(ink),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(headerHeight),
        ) {
            Image(
                painter = painterResource(wallpaper.drawableRes()),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                alignment = Alignment.TopCenter,
                modifier = Modifier.matchParentSize(),
            )
            // Subtle top scrim so status bar icons & brand title stay crisp
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .background(
                        Brush.verticalGradient(
                            0f to ink.copy(alpha = 0.45f),
                            0.28f to Color.Transparent,
                        ),
                    ),
            )
            // Bottom-up gradient scrim covering only the lower ~45% to keep face/eyes/hands/book clear
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .background(
                        if (recentBook != null && !placeRecentBelowImage) {
                            Brush.verticalGradient(
                                0f to Color.Transparent,
                                0.54f to Color.Transparent,
                                0.78f to ink.copy(alpha = 0.72f),
                                1f to ink.copy(alpha = 0.94f),
                            )
                        } else {
                            Brush.verticalGradient(
                                0f to Color.Transparent,
                                0.72f to Color.Transparent,
                                1f to ink,
                            )
                        },
                    ),
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.TopCenter)
                    .statusBarsPadding()
                    .padding(start = YueJingSpacing.ScreenHorizontal, end = 10.dp, top = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.bookshelf_brand_title),
                    style = TextStyle(
                        fontFamily = FontFamily.Serif,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 22.sp,
                        lineHeight = 28.sp,
                        letterSpacing = 1.sp,
                        color = tokens.shelfHeaderText,
                        shadow = Shadow(
                            color = ink.copy(alpha = 0.65f),
                            offset = Offset(0f, 1.5f),
                            blurRadius = 6f,
                        ),
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Box(
                    modifier = Modifier
                        .size(YueJingSpacing.MinTouchTarget)
                        .clip(CircleShape)
                        .clickable(onClick = onOpenSearch),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(tokens.shelfHeaderActionBackdrop),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Default.Search,
                            contentDescription = stringResource(R.string.bookshelf_action_search),
                            tint = tokens.shelfHeaderText,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
                Box {
                    Box(
                        modifier = Modifier
                            .size(YueJingSpacing.MinTouchTarget)
                            .clip(CircleShape)
                            .clickable(onClick = onOpenMoreMenu),
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .background(tokens.shelfHeaderActionBackdrop),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Default.MoreVert,
                                contentDescription = stringResource(R.string.bookshelf_action_more),
                                tint = tokens.shelfHeaderText,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                    BookshelfMoreMenu(
                        expanded = moreMenuExpanded,
                        viewMode = viewMode,
                        currentWallpaper = wallpaper,
                        onDismiss = onDismissMoreMenu,
                        onToggleViewMode = onToggleViewMode,
                        onSelectWallpaper = onSelectWallpaper,
                    )
                }
            }

            if (recentBook != null && !placeRecentBelowImage) {
                RecentReadingSection(
                    bookItem = recentBook,
                    onContinueReading = onContinueReading,
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.BottomCenter)
                        .padding(
                            start = YueJingSpacing.ScreenHorizontal,
                            end = YueJingSpacing.ScreenHorizontal,
                            bottom = 10.dp,
                        ),
                )
            }
        }

        if (recentBook != null && placeRecentBelowImage) {
            RecentReadingSection(
                bookItem = recentBook,
                onContinueReading = onContinueReading,
                modifier = Modifier
                    .fillMaxWidth()
                    .background(ink)
                    .padding(horizontal = YueJingSpacing.ScreenHorizontal, vertical = 10.dp),
            )
        }
    }
}

@Composable
internal fun BookshelfMoreMenu(
    expanded: Boolean,
    viewMode: ShelfViewMode,
    currentWallpaper: ShelfWallpaper,
    onDismiss: () -> Unit,
    onToggleViewMode: () -> Unit,
    onSelectWallpaper: (ShelfWallpaper) -> Unit,
) {
    val tokens = YueJingThemeTokens.extendedColors
    val isGrid = viewMode == ShelfViewMode.GRID
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        DropdownMenuItem(
            text = {
                Text(
                    text = stringResource(
                        if (isGrid) {
                            R.string.bookshelf_action_switch_to_list
                        } else {
                            R.string.bookshelf_action_switch_to_grid
                        },
                    ),
                    color = MaterialTheme.colorScheme.onSurface,
                )
            },
            leadingIcon = {
                Icon(
                    imageVector = if (isGrid) BookshelfIcons.ListView else BookshelfIcons.GridView,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurface,
                )
            },
            onClick = onToggleViewMode,
        )
        HorizontalDivider(
            thickness = 0.5.dp,
            color = tokens.divider,
            modifier = Modifier.padding(vertical = 4.dp),
        )
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = stringResource(R.string.bookshelf_wallpaper_title),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.Top,
            ) {
                ShelfWallpaper.entries.forEach { option ->
                    val selected = option == currentWallpaper
                    val label = stringResource(option.labelRes())
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier
                            .width(72.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { onSelectWallpaper(option) }
                            .padding(2.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(2f)
                                .clip(RoundedCornerShape(6.dp))
                                .border(
                                    width = if (selected) 2.dp else 0.5.dp,
                                    color = if (selected) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        tokens.divider
                                    },
                                    shape = RoundedCornerShape(6.dp),
                                ),
                        ) {
                            Image(
                                painter = painterResource(option.drawableRes()),
                                contentDescription = label,
                                contentScale = ContentScale.Crop,
                                alignment = Alignment.TopCenter,
                                modifier = Modifier.fillMaxSize(),
                            )
                            if (selected) {
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(3.dp)
                                        .size(14.dp)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.primary),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Check,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onPrimary,
                                        modifier = Modifier.size(10.dp),
                                    )
                                }
                            }
                        }
                        Text(
                            text = label,
                            fontSize = 11.sp,
                            lineHeight = 14.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (selected) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun RecentReadingSection(
    bookItem: ShelfItem.BookItem,
    onContinueReading: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val tokens = YueJingThemeTokens.extendedColors
    val chapterTitle = bookItem.lastChapterTitle?.trim()?.takeIf { it.isNotEmpty() }
    val statusText = bookReadStatusText(bookItem.book.readStatus, bookItem.progressPercent)
    val fontScale = LocalDensity.current.fontScale
    val cardShape = RoundedCornerShape(12.dp)

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .clip(cardShape)
            .background(tokens.shelfRecentCardBackground.copy(alpha = 0.56f))
            .border(0.5.dp, Color.White.copy(alpha = 0.16f), cardShape)
            .clickable(onClick = onContinueReading)
            .padding(horizontal = 10.dp, vertical = 8.dp),
    ) {
        val stackButtonBelow = maxWidth < 290.dp || fontScale >= 1.25f

        val infoRow: @Composable (Modifier) -> Unit = { rowModifier ->
            Row(
                modifier = rowModifier,
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                BookCover(
                    title = bookItem.book.title,
                    author = bookItem.book.author,
                    coverPath = bookItem.coverPath,
                    modifier = Modifier
                        .width(36.dp)
                        .clearAndSetSemantics {},
                    cornerRadius = 6.dp,
                    compact = true,
                )
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(vertical = 2.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = bookItem.book.title,
                            fontSize = 14.sp,
                            lineHeight = 18.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = tokens.shelfHeaderText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            text = statusText,
                            fontSize = 11.sp,
                            lineHeight = 16.sp,
                            color = tokens.shelfHeaderSubtext,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = androidx.compose.ui.text.style.TextAlign.End,
                            modifier = Modifier.widthIn(min = 64.dp),
                        )
                    }
                    Text(
                        text = chapterTitle ?: stringResource(R.string.bookshelf_recent_chapter_empty),
                        fontSize = 12.sp,
                        lineHeight = 16.sp,
                        color = tokens.shelfHeaderSubtext,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        val continueButton: @Composable () -> Unit = {
            Box(
                modifier = Modifier
                    .heightIn(min = YueJingSpacing.MinTouchTarget)
                    .clip(CircleShape)
                    .clickable(onClick = onContinueReading),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .heightIn(min = 32.dp)
                        .clip(CircleShape)
                        .background(tokens.shelfRecentButtonContainer)
                        .padding(horizontal = 14.dp, vertical = 6.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = stringResource(
                            if (bookItem.book.readStatus == ReadStatus.FINISHED) {
                                R.string.bookshelf_open
                            } else {
                                R.string.bookshelf_continue_reading
                            },
                        ),
                        color = tokens.shelfRecentButtonContent,
                        fontSize = 13.sp,
                        lineHeight = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                    )
                }
            }
        }

        if (stackButtonBelow) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                infoRow(Modifier.fillMaxWidth())
                Box(
                    modifier = Modifier.fillMaxWidth(),
                    contentAlignment = Alignment.CenterEnd,
                ) {
                    continueButton()
                }
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                infoRow(Modifier.weight(1f))
                Spacer(modifier = Modifier.width(10.dp))
                continueButton()
            }
        }
    }
}

@DrawableRes
internal fun ShelfWallpaper.drawableRes(): Int = when (this) {
    ShelfWallpaper.STARLIGHT -> R.drawable.shelf_starlight
    ShelfWallpaper.SAKURA -> R.drawable.shelf_sakura
    ShelfWallpaper.CYBER -> R.drawable.shelf_cyber
}

@StringRes
internal fun ShelfWallpaper.labelRes(): Int = when (this) {
    ShelfWallpaper.STARLIGHT -> R.string.bookshelf_wallpaper_starlight
    ShelfWallpaper.SAKURA -> R.string.bookshelf_wallpaper_sakura
    ShelfWallpaper.CYBER -> R.string.bookshelf_wallpaper_cyber
}
