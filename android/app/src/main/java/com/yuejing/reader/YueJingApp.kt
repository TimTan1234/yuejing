package com.yuejing.reader

import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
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
    val icon: ImageVector,
)

private val tabs = listOf(
    TopLevelTab(BookshelfRoute, R.string.tab_bookshelf, Icons.Filled.Home),
    TopLevelTab(LibraryRoute, R.string.tab_library, Icons.Filled.Search),
    TopLevelTab(MineRoute, R.string.tab_mine, Icons.Filled.Person),
)

@Composable
fun YueJingApp() {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val destination = backStackEntry?.destination

    val isFullScreen = destination?.hasRoute(ReaderRoute::class) == true ||
        destination?.hasRoute(BookDetailRoute::class) == true

    Scaffold(
        containerColor = MaterialTheme.colorScheme.surface,
        bottomBar = {
            if (!isFullScreen) {
                NavigationBar {
                    tabs.forEach { tab ->
                        NavigationBarItem(
                            selected = destination?.hasRoute(tab.route::class) == true,
                            onClick = {
                                navController.navigate(tab.route) {
                                    popUpTo(navController.graph.findStartDestination().id) {
                                        saveState = true
                                    }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            icon = { Icon(tab.icon, contentDescription = null) },
                            label = { Text(stringResource(tab.labelRes)) },
                        )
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
