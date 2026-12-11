package com.yuejing.reader.feature.library

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.yuejing.reader.core.designsystem.theme.YueJingThemeTokens
import com.yuejing.reader.core.model.BookBoard
import com.yuejing.reader.core.model.RankedBook

private enum class DiscoveryChannel(@StringRes val labelRes: Int) {
    NEW(R.string.discovery_channel_new),
    MALE(R.string.discovery_channel_male),
    FEMALE(R.string.discovery_channel_female),
    FINISHED(R.string.discovery_channel_finished),
}

private enum class QuickAction(
    @StringRes val labelRes: Int,
    @StringRes val badgeRes: Int,
) {
    CATEGORY(R.string.discovery_action_category, R.string.discovery_badge_category),
    YUEPIAO(R.string.discovery_action_yuepiao, R.string.discovery_badge_yuepiao),
    HOTSALES(R.string.discovery_action_hotsales, R.string.discovery_badge_hotsales),
    NEWBOOK(R.string.discovery_action_newbook, R.string.discovery_badge_newbook),
}

private val FINISHED_BOOK_STATUSES = setOf("完结", "完本", "已完结")

@Composable
internal fun DiscoveryScreen(
    onLibrary: () -> Unit,
    onSearchSources: (String) -> Unit,
    onRead: (String) -> Unit,
) {
    val vm: DiscoveryViewModel = hiltViewModel()
    val uiState by vm.uiState.collectAsStateWithLifecycle()
    val loaded = uiState.boards
    val boards = loaded.orEmpty()
    var channel by rememberSaveable { mutableStateOf(DiscoveryChannel.MALE) }
    var query by rememberSaveable { mutableStateOf("") }
    var category by rememberSaveable { mutableStateOf("") }
    var pickCategory by rememberSaveable { mutableStateOf(false) }
    var expanded by rememberSaveable { mutableStateOf("") }
    var selected by rememberSaveable { mutableStateOf("") }

    val all = remember(boards) { boards.flatMap { it.books }.distinctBy { it.id } }
    val sections = remember(boards, channel) {
        boards.filter {
            when (channel) {
                DiscoveryChannel.MALE -> it.channel == "male"
                DiscoveryChannel.FEMALE -> it.channel == "female"
                DiscoveryChannel.NEW -> it.slug.contains("new")
                DiscoveryChannel.FINISHED -> true
            }
        }.map { board ->
            if (channel == DiscoveryChannel.FINISHED) {
                board.copy(books = board.books.filter { it.status in FINISHED_BOOK_STATUSES })
            } else {
                board
            }
        }.filter { it.books.isNotEmpty() }
    }
    val focused = boards.find { it.slug == expanded }
    val filtering = query.isNotBlank() || category.isNotEmpty()
    val rows = remember(filtering, all, category, query, focused, channel) {
        if (filtering) {
            val trimmed = query.trim()
            all.filter {
                (category.isEmpty() || it.category == category) &&
                    (it.title.contains(trimmed, true) || it.author.contains(trimmed, true))
            }
        } else {
            focused?.books.orEmpty().filter {
                channel != DiscoveryChannel.FINISHED || it.status in FINISHED_BOOK_STATUSES
            }
        }
    }
    val list = rememberLazyListState()
    LaunchedEffect(channel, query, category, expanded) { list.scrollToItem(0) }
    BackHandler(enabled = filtering || focused != null) {
        query = ""
        category = ""
        expanded = ""
    }

    val colors = MaterialTheme.colorScheme
    val tokens = YueJingThemeTokens.extendedColors
    val metaSeparator = stringResource(R.string.discovery_meta_separator)
    val keyboardController = LocalSoftwareKeyboardController.current

    Column(Modifier.fillMaxSize().background(colors.background)) {
        Row(
            Modifier.fillMaxWidth().padding(start = 14.dp, end = 6.dp, top = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it; expanded = "" },
                modifier = Modifier.weight(1f),
                placeholder = {
                    Text(
                        stringResource(R.string.discovery_search_placeholder),
                        fontSize = 14.sp,
                        color = colors.onSurfaceVariant,
                    )
                },
                leadingIcon = {
                    Icon(
                        Icons.Default.Search,
                        contentDescription = null,
                        tint = colors.onSurfaceVariant,
                    )
                },
                singleLine = true,
                shape = CircleShape,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(
                    onSearch = {
                        val trimmed = query.trim()
                        if (trimmed.isNotEmpty()) {
                            keyboardController?.hide()
                            onSearchSources(trimmed)
                        }
                    },
                ),
                colors = OutlinedTextFieldDefaults.colors(
                    unfocusedBorderColor = Color.Transparent,
                    unfocusedContainerColor = colors.surfaceContainerHigh,
                    focusedContainerColor = colors.surfaceContainerHigh,
                ),
            )
            TextButton(onClick = onLibrary) {
                Text(stringResource(R.string.discovery_library_entry))
            }
        }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp)) {
            DiscoveryChannel.entries.forEach { tab ->
                val active = !filtering && focused == null && channel == tab
                Column(
                    Modifier
                        .clickable {
                            channel = tab
                            category = ""
                            query = ""
                            expanded = ""
                        }
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = stringResource(tab.labelRes),
                        fontSize = 18.sp,
                        fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                        color = if (active) colors.onSurface else colors.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(3.dp))
                    Box(
                        Modifier
                            .size(18.dp, 3.dp)
                            .background(if (active) colors.primary else Color.Transparent, CircleShape),
                    )
                }
            }
        }
        LazyColumn(
            state = list,
            contentPadding = PaddingValues(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (loaded == null) {
                item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
            } else if (filtering || focused != null) {
                item {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = category.ifEmpty {
                                    focused?.name ?: stringResource(R.string.discovery_search_results)
                                },
                                style = MaterialTheme.typography.titleLarge,
                                color = colors.onSurface,
                            )
                            focused?.let {
                                Text(
                                    text = stringResource(R.string.discovery_board_date, it.date),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colors.onSurfaceVariant,
                                )
                            }
                        }
                        TextButton(onClick = { category = ""; query = ""; expanded = "" }) {
                            Text(stringResource(R.string.discovery_back_to_featured))
                        }
                    }
                }
                if (rows.isEmpty()) {
                    item {
                        Text(
                            text = stringResource(R.string.discovery_empty_search),
                            color = colors.onSurfaceVariant,
                        )
                    }
                }
                items(rows, key = { it.id }) { book ->
                    Surface(shape = RoundedCornerShape(12.dp), color = colors.surface) {
                        BookRow(book = book, metaSeparator = metaSeparator) { selected = book.id }
                    }
                }
            } else {
                val first = sections.firstOrNull()
                val hero = first?.books?.firstOrNull()
                if (first != null && hero != null) {
                    item {
                        HeroCard(
                            board = first,
                            hero = hero,
                            onClick = { selected = hero.id },
                        )
                    }
                }
                item {
                    QuickActionRow(
                        onAction = { action ->
                            if (action == QuickAction.CATEGORY) {
                                pickCategory = true
                            } else {
                                if (channel == DiscoveryChannel.FINISHED) {
                                    channel = DiscoveryChannel.MALE
                                }
                                val prefix = if (channel == DiscoveryChannel.FEMALE) "female-" else ""
                                expanded = when (action) {
                                    QuickAction.YUEPIAO -> prefix + "yuepiao"
                                    QuickAction.HOTSALES -> prefix + "hotsales"
                                    QuickAction.NEWBOOK -> if (prefix.isEmpty()) "pubnewbook" else "female-newsign"
                                    QuickAction.CATEGORY -> ""
                                }
                            }
                        },
                    )
                }
                if (sections.isEmpty()) {
                    item {
                        Text(
                            text = stringResource(R.string.discovery_empty_channel),
                            color = colors.onSurfaceVariant,
                        )
                    }
                }
                items(sections, key = { it.slug }) { board ->
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        color = colors.surface,
                    ) {
                        Column(Modifier.fillMaxWidth()) {
                            Row(
                                Modifier.padding(start = 14.dp, end = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = board.name,
                                    modifier = Modifier.weight(1f),
                                    fontSize = 19.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = colors.onSurface,
                                )
                                TextButton(onClick = { expanded = board.slug }) {
                                    Text(stringResource(R.string.discovery_more))
                                }
                            }
                            board.books.take(3).forEach { book ->
                                BookRow(book = book, metaSeparator = metaSeparator) { selected = book.id }
                            }
                            Text(
                                text = stringResource(R.string.discovery_board_date, board.date),
                                modifier = Modifier.padding(start = 14.dp, bottom = 12.dp),
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }

    if (pickCategory) {
        val categories = remember(all) {
            all.map { it.category }.filter { it.isNotBlank() }.distinct().sorted()
        }
        AlertDialog(
            onDismissRequest = { pickCategory = false },
            containerColor = colors.surface,
            title = {
                Text(
                    stringResource(R.string.discovery_action_category),
                    color = colors.onSurface,
                )
            },
            text = {
                LazyColumn {
                    items(categories) { name ->
                        TextButton(
                            onClick = {
                                query = ""
                                category = name
                                expanded = ""
                                pickCategory = false
                            },
                        ) {
                            Text(name)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { pickCategory = false }) {
                    Text(stringResource(R.string.discovery_close))
                }
            },
        )
    }

    all.find { it.id == selected }?.let { book ->
        val uri = LocalUriHandler.current
        val localBookId = uiState.matchedLocalBookIds[book.id]
        val context = LocalContext.current
        AlertDialog(
            onDismissRequest = { selected = "" },
            containerColor = colors.surface,
            title = { Text(book.title, color = colors.onSurface) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text(
                        text = listOf(book.author, book.category, book.status)
                            .filter(String::isNotBlank)
                            .joinToString(metaSeparator),
                        color = colors.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(12.dp))
                    Text(book.intro, color = colors.onSurface)
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        selected = ""
                        if (localBookId != null) {
                            onRead(localBookId)
                        } else {
                            onSearchSources(book.title)
                        }
                    },
                ) {
                    Text(
                        stringResource(
                            if (localBookId != null) {
                                R.string.discovery_continue_reading
                            } else {
                                R.string.discovery_search_in_sources
                            },
                        ),
                    )
                }
            },
            dismissButton = {
                if (localBookId != null) {
                    TextButton(onClick = { selected = "" }) {
                        Text(
                            stringResource(R.string.discovery_close),
                            color = colors.onSurfaceVariant,
                        )
                    }
                } else {
                    TextButton(
                        onClick = {
                            runCatching { uri.openUri("https://www.qidian.com/book/${book.id}/") }
                                .onFailure {
                                    Toast.makeText(
                                        context,
                                        context.getString(R.string.discovery_open_url_failed),
                                        Toast.LENGTH_SHORT,
                                    ).show()
                                }
                        },
                    ) {
                        Text(
                            stringResource(R.string.discovery_view_source),
                            color = colors.onSurfaceVariant,
                        )
                    }
                }
            },
        )
    }
}

@Composable
private fun HeroCard(
    board: BookBoard,
    hero: RankedBook,
    onClick: () -> Unit,
) {
    val tokens = YueJingThemeTokens.extendedColors
    Box(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(tokens.discoveryHeroBackground)
            .clickable(onClick = onClick),
    ) {
        AsyncImage(
            model = coverModel(hero),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            alignment = Alignment.TopCenter,
            modifier = Modifier.matchParentSize(),
        )
        Box(
            Modifier
                .matchParentSize()
                .background(
                    Brush.horizontalGradient(
                        listOf(
                            tokens.discoveryHeroScrimStart,
                            tokens.discoveryHeroScrimMid,
                            tokens.discoveryHeroScrimEnd,
                        ),
                    ),
                ),
        )
        Row(
            Modifier.fillMaxWidth().padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f).padding(end = 12.dp)) {
                Text(
                    text = stringResource(R.string.discovery_hero_rank, board.name, hero.rank),
                    color = tokens.discoveryHeroAccent,
                    fontSize = 12.sp,
                )
                Text(
                    text = hero.title,
                    fontFamily = FontFamily.Serif,
                    fontSize = 26.sp,
                    fontWeight = FontWeight.Bold,
                    lineHeight = 31.sp,
                    color = tokens.discoveryHeroOnBackground,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = hero.author,
                    color = tokens.discoveryHeroOnBackground,
                    fontSize = 13.sp,
                )
            }
            DiscoveryCover(hero, Modifier.width(70.dp))
        }
    }
}

@Composable
private fun QuickActionRow(onAction: (QuickAction) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val tokens = YueJingThemeTokens.extendedColors
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = colors.surface,
    ) {
        Row(
            Modifier.fillMaxWidth().padding(vertical = 4.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
        ) {
            QuickAction.entries.forEach { action ->
                val tint = when (action) {
                    QuickAction.CATEGORY -> tokens.discoveryCategoryBadge
                    QuickAction.YUEPIAO -> tokens.discoveryYuepiaoBadge
                    QuickAction.HOTSALES -> tokens.discoveryHotsalesBadge
                    QuickAction.NEWBOOK -> tokens.discoveryNewbookBadge
                }
                Column(
                    Modifier
                        .clickable { onAction(action) }
                        .padding(8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(
                        Modifier.size(30.dp).background(tint, RoundedCornerShape(9.dp)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = stringResource(action.badgeRes),
                            color = tokens.discoveryOnBadge,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    Text(
                        text = stringResource(action.labelRes),
                        fontSize = 12.sp,
                        color = colors.onSurface,
                    )
                }
            }
        }
    }
}

@Composable
private fun BookRow(
    book: RankedBook,
    metaSeparator: String,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        DiscoveryCover(book, Modifier.width(65.dp))
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(
                text = book.title,
                fontSize = 16.sp,
                fontWeight = FontWeight.Medium,
                color = colors.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = book.intro,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                color = colors.onSurfaceVariant,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = listOf(book.category, book.author)
                    .filter(String::isNotBlank)
                    .joinToString(metaSeparator),
                style = MaterialTheme.typography.labelSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                color = colors.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun coverModel(book: RankedBook): String {
    val context = LocalContext.current
    val covers = remember(context) { context.assets.list("qidian/covers").orEmpty().toSet() }
    return if ("${book.id}.jpg" in covers) "file:///android_asset/qidian/covers/${book.id}.jpg" else book.cover
}

@Composable
private fun DiscoveryCover(book: RankedBook, modifier: Modifier) {
    val tokens = YueJingThemeTokens.extendedColors
    Box(
        modifier
            .aspectRatio(.75f)
            .clip(RoundedCornerShape(4.dp))
            .background(tokens.discoveryCoverPlaceholder),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = book.title,
            modifier = Modifier.padding(5.dp),
            color = tokens.discoveryOnCoverPlaceholder,
            fontFamily = FontFamily.Serif,
            maxLines = 3,
            fontSize = 12.sp,
            overflow = TextOverflow.Ellipsis,
        )
        AsyncImage(
            model = coverModel(book),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
    }
}
