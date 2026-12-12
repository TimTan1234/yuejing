package com.yuejing.reader

import android.view.Window
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import com.yuejing.reader.core.designsystem.theme.AppAppearance
import com.yuejing.reader.core.designsystem.theme.YueJingThemeTokens
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.yuejing.reader.feature.bookshelf.BookshelfScreen
import com.yuejing.reader.feature.library.BookDetailRoute
import com.yuejing.reader.feature.library.BookDetailScreen
import com.yuejing.reader.feature.library.LibraryScreen
import com.yuejing.reader.feature.reader.ReaderRoute
import com.yuejing.reader.feature.reader.ReaderScreen
import com.yuejing.reader.feature.settings.MineScreen
import kotlinx.serialization.Serializable

@Serializable
object BookshelfRoute

@Serializable
object LibraryRoute

@Serializable
object MineRoute

private data class TopLevelTab<T : Any>(
    val route: T,
    val labelRes: Int,
    val icon: Int,
)

private val tabs = listOf(
    TopLevelTab(BookshelfRoute, R.string.tab_bookshelf, R.drawable.nav_shelf),
    TopLevelTab(LibraryRoute, R.string.tab_library, R.drawable.nav_featured),
    TopLevelTab(MineRoute, R.string.tab_mine, R.drawable.nav_mine),
)

@Composable
fun YueJingApp(window: Window, appearance: AppAppearance, onAppearance: (AppAppearance) -> Unit) {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val destination = backStackEntry?.destination

    val isFullScreen = destination?.hasRoute(ReaderRoute::class) == true ||
        destination?.hasRoute(BookDetailRoute::class) == true

    val shelf = destination?.hasRoute(BookshelfRoute::class) == true
    val tokens = YueJingThemeTokens.extendedColors
    val view = LocalView.current
    val light = tokens.pageBackground.luminance() > 0.5f
    LaunchedEffect(destination, light) {
        if (destination?.hasRoute(ReaderRoute::class) != true) {
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = light && !shelf && !isFullScreen
                isAppearanceLightNavigationBars = light
            }
        }
    }

    Scaffold(
        containerColor = if (shelf) tokens.shelfWallpaperBackdrop else tokens.pageBackground,
        bottomBar = {
            if (!isFullScreen) {
                Column(Modifier.background(tokens.cardSurface).navigationBarsPadding()) {
                    HorizontalDivider(thickness = 0.5.dp, color = tokens.divider)
                    Row(Modifier.fillMaxWidth().selectableGroup()) {
                        tabs.forEach { tab ->
                            val selected = destination?.hasRoute(tab.route::class) == true
                            val tint = if (selected) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.onSurfaceVariant
                            val scale by animateFloatAsState(if (selected) 1.1f else 1f, label = "tab")
                            Column(
                                modifier = Modifier.weight(1f).selectable(
                                    selected = selected,
                                    role = Role.Tab,
                                    onClick = {
                                        navController.navigate(tab.route) {
                                            popUpTo(navController.graph.findStartDestination().id) {
                                                saveState = true
                                            }
                                            launchSingleTop = true
                                            restoreState = true
                                        }
                                    },
                                ).heightIn(min = 58.dp).padding(vertical = 5.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center,
                            ) {
                                Icon(painterResource(tab.icon), null, Modifier.size(24.dp).scale(scale), tint)
                                Text(stringResource(tab.labelRes), color = tint, fontSize = 11.sp, lineHeight = 17.sp)
                            }
                        }
                    }
                }
            }
        },
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = BookshelfRoute,
            modifier = if (isFullScreen) {
                Modifier
            } else {
                Modifier
                    .padding(innerPadding)
                    .consumeWindowInsets(innerPadding)
            },
        ) {
            composable<BookshelfRoute> {
                BookshelfScreen(
                    onOpenBook = { navController.navigate(ReaderRoute(it)) },
                    onOpenDetails = { navController.navigate(BookDetailRoute(bookId = it)) },
                )
            }
            composable<LibraryRoute> {
                LibraryScreen(
                    onReadBook = { navController.navigate(ReaderRoute(it)) },
                    onOpenBookDetail = { bookId, rankedBookId ->
                        navController.navigate(BookDetailRoute(bookId = bookId, rankedBookId = rankedBookId))
                    },
                )
            }
            composable<MineRoute> {
                MineScreen(
                    appearance = appearance,
                    onAppearance = onAppearance,
                    onOpenNote = { bookId, chapterIndex, charOffset ->
                        navController.navigate(ReaderRoute(bookId, chapterIndex, charOffset))
                    },
                )
            }
            composable<ReaderRoute> { ReaderScreen(onBack = { navController.popBackStack() }) }
            composable<BookDetailRoute> {
                BookDetailScreen(
                    onBack = { navController.popBackStack() },
                    onReadBook = { navController.navigate(ReaderRoute(it)) },
                )
            }
        }
    }
}
