package ru.fvkhweb.movies.ui.navigation

import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import kotlinx.coroutines.flow.Flow
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import ru.fvkhweb.movies.AppContainer
import ru.fvkhweb.movies.analytics.Analytics
import ru.fvkhweb.movies.ui.MainViewModel
import ru.fvkhweb.movies.ui.screens.CatalogScreen
import ru.fvkhweb.movies.ui.screens.AuthorScreen
import ru.fvkhweb.movies.ui.screens.CollectionDetailScreen
import ru.fvkhweb.movies.ui.screens.DirectorScreen
import ru.fvkhweb.movies.ui.screens.CollectionsScreen
import ru.fvkhweb.movies.ui.screens.FavoritesScreen
import ru.fvkhweb.movies.ui.screens.ForYouScreen
import ru.fvkhweb.movies.ui.screens.HomeScreen
import ru.fvkhweb.movies.ui.screens.MovieDetailScreen
import ru.fvkhweb.movies.ui.screens.PersonScreen
import ru.fvkhweb.movies.ui.screens.PublishedCollectionScreen
import ru.fvkhweb.movies.ui.screens.RailScreen
import ru.fvkhweb.movies.ui.screens.SettingsScreen
import ru.fvkhweb.movies.ui.screens.SettingsHelpScreen
import ru.fvkhweb.movies.ui.screens.SettingsNotificationsScreen
import ru.fvkhweb.movies.ui.screens.UserCollectionScreen
import ru.fvkhweb.movies.ui.theme.AppText
import ru.fvkhweb.movies.ui.theme.Bg
import ru.fvkhweb.movies.ui.theme.Blue
import ru.fvkhweb.movies.ui.theme.Blue2
import ru.fvkhweb.movies.ui.theme.Line
import ru.fvkhweb.movies.ui.theme.Panel

object Routes {
    const val HOME = "home"
    const val CATALOG = "catalog"
    const val FOR_YOU = "for_you"
    const val COLLECTIONS = "collections"
    const val FAVORITES = "favorites"
    const val SETTINGS = "settings"
    const val SETTINGS_HELP = "settings/help"
    const val SETTINGS_NOTIFICATIONS = "settings/notifications"
    const val MOVIE = "movie/{movieId}"
    const val PERSON = "person/{name}"
    const val DIRECTOR = "director/{name}"
    const val AUTHOR = "author/{name}"
    const val COLLECTION = "collection/{collectionId}"
    const val MY_COLLECTION = "mycollection/{collectionId}"
    const val PUBLISHED = "published/{collectionId}"
    const val RAIL = "rail/{type}"

    fun movie(id: Long) = "movie/$id"
    fun person(name: String) = "person/${Uri.encode(name)}"
    fun director(name: String) = "director/${Uri.encode(name)}"
    fun author(name: String) = "author/${Uri.encode(name)}"
    fun collection(id: String) = "collection/${Uri.encode(id)}"
    fun myCollection(id: String) = "mycollection/${Uri.encode(id)}"
    fun published(id: String) = "published/${Uri.encode(id)}"
    fun rail(type: String) = "rail/$type"
}

private data class TabSpec(val route: String, val icon: ImageVector, val label: String)

private val tabs = listOf(
    TabSpec(Routes.HOME, Icons.Filled.Home, "Главная"),
    TabSpec(Routes.CATALOG, Icons.Filled.Search, "Каталог"),
    TabSpec(Routes.FOR_YOU, Icons.Filled.ThumbUp, "Для вас"),
    TabSpec(Routes.COLLECTIONS, Icons.Filled.List, "Подборки"),
    TabSpec(Routes.FAVORITES, Icons.Filled.Favorite, "Избранное"),
)

private val tabRoutes = tabs.map { it.route }.toSet()

/** Экраны-детали: уход в них не считается выходом из раздела. */
private val detailRoutes = setOf(
    Routes.MOVIE,
    Routes.PERSON,
    Routes.DIRECTOR,
    Routes.AUTHOR,
    Routes.COLLECTION,
    Routes.MY_COLLECTION,
    Routes.PUBLISHED,
    Routes.RAIL,
)
private val tabInactive = Color(0xFF8B95A6)
private val dockShape = RoundedCornerShape(26.dp)
private val pillShape = RoundedCornerShape(20.dp)

@Composable
fun MoviesApp(
    viewModel: MainViewModel,
    container: AppContainer,
    movieEvents: Flow<Long>? = null,
    openCollectionsEvents: Flow<Unit>? = null,
) {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route

    // Переход из уведомления. Навигация ждёт, пока NavHost выставит граф:
    // navigate() до готовности хоста оставляет пустой экран.
    var pendingMovie by remember { mutableStateOf<Long?>(null) }
    if (movieEvents != null) {
        LaunchedEffect(movieEvents) {
            movieEvents.collect { id -> pendingMovie = id }
        }
        LaunchedEffect(pendingMovie, backStackEntry) {
            val id = pendingMovie
            if (id != null && backStackEntry != null) {
                pendingMovie = null
                navController.navigate(Routes.movie(id))
            }
        }
    }

    // Тап по напоминанию о подборках открывает вкладку «Подборки».
    var pendingCollections by remember { mutableStateOf(false) }
    if (openCollectionsEvents != null) {
        LaunchedEffect(openCollectionsEvents) {
            openCollectionsEvents.collect { pendingCollections = true }
        }
        LaunchedEffect(pendingCollections, backStackEntry) {
            if (pendingCollections && backStackEntry != null) {
                pendingCollections = false
                if (currentRoute != Routes.COLLECTIONS) {
                    navController.navigateTab(Routes.COLLECTIONS)
                }
            }
        }
    }

    LaunchedEffect(currentRoute) {
        Analytics.screen(
            when (currentRoute) {
                Routes.HOME -> "home"
                Routes.CATALOG -> "catalog"
                Routes.FOR_YOU -> "for_you"
                Routes.COLLECTIONS -> "collections"
                Routes.FAVORITES -> "favorites"
                Routes.MOVIE -> "movie_detail"
                Routes.PERSON -> "person"
                Routes.COLLECTION -> "collection_detail"
                Routes.RAIL -> "rail"
                else -> currentRoute
            },
        )
    }

    // Избранное: снятые сердечки применяются, когда человек уходит с раздела.
    // Переход в карточку фильма — не выход: вернувшись, он увидит тот же список.
    var focusCatalogSearch by remember { mutableStateOf(false) }
    var previousRoute by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(currentRoute) {
        val leftFavorites = previousRoute == Routes.FAVORITES &&
            currentRoute != Routes.FAVORITES &&
            currentRoute !in detailRoutes
        if (leftFavorites) viewModel.flushFavoriteRemovals()
        previousRoute = currentRoute
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = Bg,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        bottomBar = {
            AnimatedVisibility(
                visible = currentRoute == null || currentRoute in tabRoutes,
                enter = fadeIn(animationSpec = tween(180)) +
                    slideInVertically(animationSpec = spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessMediumLow)) { it },
                exit = fadeOut(animationSpec = tween(120)) +
                    slideOutVertically(animationSpec = tween(180)) { it },
            ) {
                AppTabBar(currentRoute) { route ->
                    if (route != currentRoute) navController.navigateTab(route)
                }
            }
        },
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = Routes.HOME,
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .background(Bg),
            enterTransition = {
                fadeIn(animationSpec = tween(150)) +
                    slideInVertically(animationSpec = tween(180)) { it / 40 }
            },
            exitTransition = {
                if (targetState.destination.route in tabRoutes) {
                    ExitTransition.None
                } else {
                    fadeOut(animationSpec = tween(100))
                }
            },
            popEnterTransition = {
                fadeIn(animationSpec = tween(150)) +
                    slideInHorizontally(animationSpec = tween(180)) { -it / 30 }
            },
            popExitTransition = {
                fadeOut(animationSpec = tween(100))
            },
        ) {
            composable(Routes.HOME) {
                HomeScreen(
                    viewModel = viewModel,
                    onOpenMovie = { navController.navigate(Routes.movie(it)) },
                    onOpenCatalog = { navController.navigateTab(Routes.CATALOG) },
                    onOpenSearch = {
                        focusCatalogSearch = true
                        navController.navigateTab(Routes.CATALOG)
                    },
                    onOpenRail = { type -> navController.navigate(Routes.rail(type)) },
                )
            }
            composable(Routes.CATALOG) {
                CatalogScreen(
                    viewModel = viewModel,
                    onOpenMovie = { navController.navigate(Routes.movie(it)) },
                    onOpenPerson = { navController.navigate(Routes.person(it)) },
                    onOpenDirector = { navController.navigate(Routes.director(it)) },
                    focusSearch = focusCatalogSearch,
                    onSearchFocused = { focusCatalogSearch = false },
                )
            }
            composable(Routes.FOR_YOU) {
                ForYouScreen(
                    viewModel = viewModel,
                    onOpenMovie = { navController.navigate(Routes.movie(it)) },
                    onOpenPublished = { navController.navigate(Routes.published(it)) },
                )
            }
            composable(Routes.COLLECTIONS) {
                CollectionsScreen(
                    viewModel = viewModel,
                    onOpenMovie = { navController.navigate(Routes.movie(it)) },
                    onOpenCollection = { navController.navigate(Routes.collection(it)) },
                    onOpenMyCollection = { navController.navigate(Routes.myCollection(it)) },
                    onOpenPublished = { navController.navigate(Routes.published(it)) },
                )
            }
            composable(Routes.FAVORITES) {
                FavoritesScreen(
                    viewModel = viewModel,
                    onOpenMovie = { navController.navigate(Routes.movie(it)) },
                    onOpenSettings = { navController.navigate(Routes.SETTINGS) },
                )
            }
            composable(Routes.SETTINGS) {
                SettingsScreen(
                    viewModel = viewModel,
                    onBack = { navController.popBackStack() },
                    onOpenHelp = { navController.navigate(Routes.SETTINGS_HELP) },
                    onOpenNotifications = { navController.navigate(Routes.SETTINGS_NOTIFICATIONS) },
                )
            }
            composable(Routes.SETTINGS_HELP) {
                SettingsHelpScreen(onBack = { navController.popBackStack() })
            }
            composable(Routes.SETTINGS_NOTIFICATIONS) {
                SettingsNotificationsScreen(onBack = { navController.popBackStack() })
            }
            composable(
                route = Routes.COLLECTION,
                arguments = listOf(navArgument("collectionId") { type = NavType.StringType }),
                enterTransition = {
                    slideInHorizontally(animationSpec = tween(240)) { it } + fadeIn(tween(160))
                },
                popExitTransition = {
                    slideOutHorizontally(animationSpec = tween(220)) { it } + fadeOut(tween(160))
                },
            ) { entry ->
                CollectionDetailScreen(
                    viewModel = viewModel,
                    collectionId = entry.arguments?.getString("collectionId").orEmpty(),
                    onBack = { navController.popBackStack() },
                    onOpenMovie = { navController.navigate(Routes.movie(it)) },
                )
            }
            composable(
                route = Routes.MY_COLLECTION,
                arguments = listOf(navArgument("collectionId") { type = NavType.StringType }),
                enterTransition = {
                    slideInHorizontally(animationSpec = tween(240)) { it } + fadeIn(tween(160))
                },
                popExitTransition = {
                    slideOutHorizontally(animationSpec = tween(220)) { it } + fadeOut(tween(160))
                },
            ) { entry ->
                UserCollectionScreen(
                    viewModel = viewModel,
                    collectionId = entry.arguments?.getString("collectionId").orEmpty(),
                    onBack = { navController.popBackStack() },
                    onOpenMovie = { navController.navigate(Routes.movie(it)) },
                )
            }
            composable(
                route = Routes.PUBLISHED,
                arguments = listOf(navArgument("collectionId") { type = NavType.StringType }),
                enterTransition = {
                    slideInHorizontally(animationSpec = tween(260)) { it } + fadeIn(tween(160))
                },
                popExitTransition = {
                    slideOutHorizontally(animationSpec = tween(240)) { it } + fadeOut(tween(160))
                },
            ) { entry ->
                PublishedCollectionScreen(
                    viewModel = viewModel,
                    collectionId = entry.arguments?.getString("collectionId").orEmpty(),
                    onBack = { navController.popBackStack() },
                    onOpenMovie = { navController.navigate(Routes.movie(it)) },
                    onOpenAuthor = { navController.navigate(Routes.author(it)) },
                )
            }
            composable(
                route = Routes.RAIL,
                arguments = listOf(navArgument("type") { type = NavType.StringType }),
                enterTransition = {
                    slideInHorizontally(animationSpec = tween(320)) { it } + fadeIn(animationSpec = tween(220))
                },
                popExitTransition = {
                    slideOutHorizontally(animationSpec = tween(300)) { it } + fadeOut(animationSpec = tween(220))
                },
            ) { entry ->
                RailScreen(
                    viewModel = viewModel,
                    type = entry.arguments?.getString("type").orEmpty(),
                    onBack = { navController.popBackStack() },
                    onOpenMovie = { navController.navigate(Routes.movie(it)) },
                )
            }
            composable(
                route = Routes.MOVIE,
                arguments = listOf(navArgument("movieId") { type = NavType.LongType }),
                enterTransition = {
                    slideInHorizontally(animationSpec = tween(320)) { it } + fadeIn(tween(220))
                },
                popExitTransition = {
                    slideOutHorizontally(animationSpec = tween(300)) { it } + fadeOut(tween(220))
                },
            ) { entry ->
                MovieDetailScreen(
                    viewModel = viewModel,
                    movieId = entry.arguments?.getLong("movieId") ?: 0L,
                    onBack = { navController.popBackStack() },
                    onOpenMovie = { navController.navigate(Routes.movie(it)) },
                    onOpenPerson = { navController.navigate(Routes.person(it)) },
                    onOpenDirector = { navController.navigate(Routes.director(it)) },
                )
            }

            composable(
                route = Routes.AUTHOR,
                arguments = listOf(navArgument("name") { type = NavType.StringType }),
                enterTransition = {
                    slideInHorizontally(animationSpec = tween(320)) { it } + fadeIn(tween(220))
                },
                popExitTransition = {
                    slideOutHorizontally(animationSpec = tween(300)) { it } + fadeOut(tween(220))
                },
            ) { entry ->
                AuthorScreen(
                    viewModel = viewModel,
                    authorName = entry.arguments?.getString("name").orEmpty(),
                    onBack = { navController.popBackStack() },
                    onOpenPublished = { navController.navigate(Routes.published(it)) },
                )
            }
            composable(
                route = Routes.PERSON,
                arguments = listOf(navArgument("name") { type = NavType.StringType }),
                enterTransition = {
                    slideInHorizontally(animationSpec = tween(320)) { it } + fadeIn(tween(220))
                },
                popExitTransition = {
                    slideOutHorizontally(animationSpec = tween(300)) { it } + fadeOut(tween(220))
                },
            ) { entry ->
                PersonScreen(
                    viewModel = viewModel,
                    personName = entry.arguments?.getString("name").orEmpty(),
                    onBack = { navController.popBackStack() },
                    onOpenMovie = { navController.navigate(Routes.movie(it)) },
                    onOpenDirector = { navController.navigate(Routes.director(it)) },
                )
            }
            composable(
                route = Routes.DIRECTOR,
                arguments = listOf(navArgument("name") { type = NavType.StringType }),
                enterTransition = {
                    slideInHorizontally(animationSpec = tween(320)) { it } + fadeIn(tween(220))
                },
                popExitTransition = {
                    slideOutHorizontally(animationSpec = tween(300)) { it } + fadeOut(tween(220))
                },
            ) { entry ->
                DirectorScreen(
                    viewModel = viewModel,
                    directorName = entry.arguments?.getString("name").orEmpty(),
                    onBack = { navController.popBackStack() },
                    onOpenMovie = { navController.navigate(Routes.movie(it)) },
                )
            }
        }
    }
}

private fun NavHostController.navigateTab(route: String) {
    navigate(route) {
        popUpTo(graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}

@Composable
private fun AppTabBar(currentRoute: String?, onSelect: (String) -> Unit) {
    // Панель во всю ширину, непрозрачная: карточки не должны просвечивать
    // сквозь неё при быстрой прокрутке (раньше прозрачная кромка давала
    // «чёрный квадрат» поверх правого пункта).
    Column(
        Modifier
            .fillMaxWidth()
            .background(Bg)
            .navigationBarsPadding(),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .height(58.dp)
                .padding(horizontal = 8.dp),
        ) {
            tabs.forEach { tab ->
                TabItem(
                    tab = tab,
                    active = tab.route == currentRoute,
                    onClick = { onSelect(tab.route) },
                )
            }
        }
    }
}

@Composable
private fun RowScope.TabItem(tab: TabSpec, active: Boolean, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val iconScale by animateFloatAsState(
        targetValue = if (pressed) 0.88f else 1f,
        animationSpec = spring(dampingRatio = 0.6f, stiffness = Spring.StiffnessMedium),
        label = "tab-icon-scale",
    )
    val iconTint by animateColorAsState(
        targetValue = if (active) Blue2 else tabInactive,
        animationSpec = tween(160),
        label = "tab-icon-tint",
    )
    val labelColor by animateColorAsState(
        targetValue = if (active) Blue2 else tabInactive,
        animationSpec = tween(160),
        label = "tab-label-color",
    )

    Column(
        Modifier
            .weight(1f)
            .fillMaxHeight()
            .clickable(
                interactionSource = interaction,
                indication = null,
                onClick = onClick,
            ),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            imageVector = tab.icon,
            contentDescription = tab.label,
            tint = iconTint,
            modifier = Modifier
                .size(23.dp)
                .graphicsLayer {
                    scaleX = iconScale
                    scaleY = iconScale
                },
        )
        Spacer(Modifier.height(4.dp))
        Text(
            tab.label,
            style = AppText.meta.copy(fontSize = 10.sp, letterSpacing = 0.2.sp),
            color = labelColor,
            maxLines = 1,
        )
    }
}
