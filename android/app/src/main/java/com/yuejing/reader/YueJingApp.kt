package com.yuejing.reader

import com.yuejing.reader.core.designsystem.theme.YueJingSpacing
import android.view.Window
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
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
import com.yuejing.reader.core.designsystem.theme.BottomBarVisibilityReporter
import com.yuejing.reader.core.designsystem.theme.LocalBottomBarVisibilityReporter
import com.yuejing.reader.core.designsystem.theme.LocalStatusBarAppearanceReporter
import com.yuejing.reader.core.designsystem.theme.StatusBarAppearanceReporter
import com.yuejing.reader.core.designsystem.theme.SystemBarRouteKeys
import com.yuejing.reader.core.designsystem.theme.YueJingThemeTokens
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.navigation.NavDestination
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.yuejing.reader.feature.bookshelf.BookshelfScreen
import com.yuejing.reader.feature.library.BookDetailRoute
import com.yuejing.reader.feature.library.CoverPage
import com.yuejing.reader.feature.library.CoverTransitions
import com.yuejing.reader.feature.library.BookDetailScreen
import com.yuejing.reader.feature.library.LibraryScreen
import com.yuejing.reader.feature.reader.ReaderRoute
import com.yuejing.reader.feature.reader.ReaderScreen
import com.yuejing.reader.feature.settings.MineScreen
import kotlinx.serialization.Serializable

@Serializable
object BookshelfRoute

@Serializable
data class LibraryRoute(
    val searchKeyword: String? = null,
    val manageSources: Boolean = false,
    val importLocal: Boolean = false,
    /** Conditions to open the find-books page with. */
    val catalog: String? = null,
)

@Serializable
object MineRoute

private data class TopLevelTab<T : Any>(
    val route: T,
    val labelRes: Int,
    val icon: Int,
)

private val tabs = listOf(
    TopLevelTab(BookshelfRoute, R.string.tab_bookshelf, R.drawable.nav_shelf),
    TopLevelTab(LibraryRoute(), R.string.tab_library, R.drawable.nav_featured),
    TopLevelTab(MineRoute, R.string.tab_mine, R.drawable.nav_mine),
)

private fun NavDestination.isTab() = tabs.any { hasRoute(it.route::class) }

@Composable
fun YueJingApp(window: Window, appearance: AppAppearance, onAppearance: (AppAppearance) -> Unit) {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val destination = backStackEntry?.destination

    // Keep at most one reader on the stack. A buried reader would hold a stale position and could save it later.
    fun openReader(route: ReaderRoute) = navController.navigate(route) {
        popUpTo<ReaderRoute> { inclusive = true }
    }

    val isFullScreen = destination?.hasRoute(ReaderRoute::class) == true ||
        destination?.hasRoute(BookDetailRoute::class) == true

    val activeRouteKey = when {
        destination?.hasRoute(ReaderRoute::class) == true -> SystemBarRouteKeys.READER
        destination?.hasRoute(BookDetailRoute::class) == true -> SystemBarRouteKeys.BOOK_DETAIL
        destination?.hasRoute(LibraryRoute::class) == true -> SystemBarRouteKeys.LIBRARY
        destination?.hasRoute(MineRoute::class) == true -> SystemBarRouteKeys.MINE
        else -> SystemBarRouteKeys.BOOKSHELF
    }
    val tokens = YueJingThemeTokens.extendedColors
    val view = LocalView.current
    val light = tokens.pageBackground.luminance() > 0.5f
    val lightNavBar = tokens.bottomBarBackground.luminance() > 0.5f

    val routeStatusBarOverrides = remember { mutableStateMapOf<String, Boolean>() }
    val statusBarReporter = remember {
        StatusBarAppearanceReporter { routeKey, darkIcons ->
            if (darkIcons == null) {
                routeStatusBarOverrides.remove(routeKey)
            } else if (routeStatusBarOverrides[routeKey] != darkIcons) {
                routeStatusBarOverrides[routeKey] = darkIcons
            }
        }
    }
    val routeBottomBarHidden = remember { mutableStateMapOf<String, Boolean>() }
    val bottomBarVisibilityReporter = remember {
        BottomBarVisibilityReporter { routeKey, hidden ->
            if (!hidden) {
                routeBottomBarHidden.remove(routeKey)
            } else if (routeBottomBarHidden[routeKey] != true) {
                routeBottomBarHidden[routeKey] = true
            }
        }
    }
    val hideBottomBar = isFullScreen || (routeBottomBarHidden[activeRouteKey] == true)
    val tabAlpha = animateFloatAsState(
        targetValue = if (isFullScreen) 0f else 1f,
        animationSpec = tween(240, easing = FastOutSlowInEasing),
        label = "returnTabs",
    )

    val defaultDarkStatusIcons = when (activeRouteKey) {
        SystemBarRouteKeys.LIBRARY -> light
        SystemBarRouteKeys.BOOKSHELF,
        SystemBarRouteKeys.MINE,
        SystemBarRouteKeys.BOOK_DETAIL,
        -> false
        else -> light
    }
    val resolvedDarkStatusIcons = routeStatusBarOverrides[activeRouteKey] ?: defaultDarkStatusIcons

    LaunchedEffect(activeRouteKey, resolvedDarkStatusIcons, lightNavBar) {
        if (activeRouteKey != SystemBarRouteKeys.READER) {
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = resolvedDarkStatusIcons
                isAppearanceLightNavigationBars = lightNavBar
            }
        }
    }

    CompositionLocalProvider(
        LocalStatusBarAppearanceReporter provides statusBarReporter,
        LocalBottomBarVisibilityReporter provides bottomBarVisibilityReporter,
    ) {
    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        containerColor = tokens.pageBackground,
        bottomBar = {
            if (!hideBottomBar) {
                Column(
                    Modifier.graphicsLayer { alpha = tabAlpha.value }
                        .background(tokens.bottomBarBackground)
                        .navigationBarsPadding(),
                ) {
                    HorizontalDivider(thickness = 0.5.dp, color = tokens.divider)
                    Row(Modifier.fillMaxWidth().selectableGroup()) {
                        tabs.forEach { tab ->
                            val selected = destination?.hasRoute(tab.route::class) == true
                            val tint = if (selected) MaterialTheme.colorScheme.primary
                                else tokens.onBottomBarBackground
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
                                            // The shelf is already the root. Restoring its saved stack
                                            // can reopen the library we just popped.
                                            restoreState = tab.route != BookshelfRoute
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
        // Keep the outgoing reader full-height while the tab bar fades back in.
        val tabInsets = Modifier
            .padding(innerPadding)
            .consumeWindowInsets(innerPadding)
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
        val contentWidth = Modifier.fillMaxSize().wrapContentWidth().widthIn(max = YueJingSpacing.ContentMaxWidth)
        CoverTransitions {
            NavHost(
                navController = navController,
                startDestination = BookshelfRoute,
                enterTransition = {
                    if (initialState.destination.isTab() && targetState.destination.isTab()) {
                        fadeIn(tween(170))
                    } else EnterTransition.None
                },
                exitTransition = {
                    if (initialState.destination.isTab() && targetState.destination.isTab()) {
                        fadeOut(tween(140))
                    } else ExitTransition.None
                },
            ) {
                composable<BookshelfRoute> {
                    BookshelfScreen(
                        modifier = tabInsets,
                        onImportLocal = { navController.navigate(LibraryRoute(importLocal = true)) },
                        onDiscover = { navController.navigate(LibraryRoute()) },
                        onOpenBook = { openReader(ReaderRoute(it)) },
                        onOpenDetails = { navController.navigate(BookDetailRoute(bookId = it)) },
                        onFindBooks = { navController.navigate(LibraryRoute(catalog = it)) },
                    )
                }
                composable<LibraryRoute>(
                    enterTransition = {
                        if (initialState.destination.isTab()) fadeIn(tween(170))
                        else fadeIn(tween(200)) +
                            slideInHorizontally(tween(240, easing = LinearOutSlowInEasing)) { it / 9 }
                    },
                    popEnterTransition = {
                        if (initialState.destination.isTab()) fadeIn(tween(170)) else EnterTransition.None
                    },
                    popExitTransition = {
                        if (targetState.destination.isTab()) fadeOut(tween(140))
                        else fadeOut(tween(230, easing = FastOutSlowInEasing)) +
                            slideOutHorizontally(tween(240, easing = LinearOutSlowInEasing)) { it / 9 }
                    },
                ) {
                    val route = it.toRoute<LibraryRoute>()
                    CoverPage(this) {
                        LibraryScreen(
                            initialSearchKeyword = route.searchKeyword,
                            manageSources = route.manageSources,
                            importLocal = route.importLocal,
                            modifier = tabInsets.then(contentWidth),
                            onReadBook = { openReader(ReaderRoute(it)) },
                            onOpenBookDetail = { bookId, rankedBookId ->
                                navController.navigate(BookDetailRoute(bookId = bookId, rankedBookId = rankedBookId))
                            },
                            onOpenWork = { navController.navigate(it) },
                            onCatalogBack = route.catalog?.let { { navController.popBackStack() } },
                        )
                    }
                }
                composable<MineRoute> {
                    MineScreen(
                        onReadBook = { openReader(ReaderRoute(it)) },
                        modifier = tabInsets.then(contentWidth),
                        appearance = appearance,
                        onAppearance = onAppearance,
                        onOpenNote = { bookId, chapterIndex, charOffset ->
                            openReader(ReaderRoute(bookId, chapterIndex, charOffset))
                        },
                    )
                }
                composable<ReaderRoute>(
                    enterTransition = {
                        fadeIn(tween(170)) +
                            slideInHorizontally(tween(220, easing = LinearOutSlowInEasing)) { it / 24 }
                    },
                    // Popping details already fades them away over the existing reading position.
                    popEnterTransition = { EnterTransition.None },
                    popExitTransition = {
                        fadeOut(tween(240, easing = FastOutSlowInEasing)) +
                            slideOutHorizontally(tween(240, easing = LinearOutSlowInEasing)) { it / 32 }
                    },
                ) {
                    ReaderScreen(
                        onBack = { navController.popBackStack() },
                        onDetails = { navController.navigate(BookDetailRoute(bookId = it)) },
                    )
                }
                composable<BookDetailRoute>(
                    enterTransition = { fadeIn(tween(260)) },
                    popEnterTransition = { EnterTransition.None },
                    popExitTransition = {
                        fadeOut(tween(230, easing = FastOutSlowInEasing)) +
                            slideOutHorizontally(tween(240, easing = LinearOutSlowInEasing)) { it / 16 }
                    },
                ) {
                    CoverPage(this) {
                        BookDetailScreen(
                            onOpenWork = { navController.navigate(it) },
                            onFindBooks = { navController.navigate(LibraryRoute(catalog = it)) },
                            onOpenRankedBook = { navController.navigate(BookDetailRoute(rankedBookId = it)) },
                            modifier = Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                                .then(contentWidth),
                            onBack = { navController.popBackStack() },
                            onReadBook = { openReader(ReaderRoute(it)) },
                            onManualSearch = { navController.navigate(LibraryRoute(searchKeyword = it)) },
                            onManageSources = { navController.navigate(LibraryRoute(manageSources = true)) },
                            onReadAnnotation = { bookId, chapterIndex, charOffset ->
                                openReader(ReaderRoute(bookId, chapterIndex, charOffset))
                            },
                            onReadChapter = { bookId, chapterIndex ->
                                openReader(ReaderRoute(bookId = bookId, chapterIndex = chapterIndex, charOffset = 0))
                            },
                        )
                    }
                }
            }
        }
    }
    }
}
