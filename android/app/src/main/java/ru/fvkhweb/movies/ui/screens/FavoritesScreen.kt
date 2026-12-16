package ru.fvkhweb.movies.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import ru.fvkhweb.movies.data.model.Movie
import ru.fvkhweb.movies.ui.MainViewModel
import ru.fvkhweb.movies.ui.components.AppDropdownMenu
import ru.fvkhweb.movies.ui.components.AppMenuItem
import ru.fvkhweb.movies.ui.components.EmptyState
import ru.fvkhweb.movies.ui.components.MovieCard
import ru.fvkhweb.movies.ui.components.ScrollToTop
import ru.fvkhweb.movies.ui.components.SecondaryButton
import ru.fvkhweb.movies.ui.components.SegmentedTabs
import ru.fvkhweb.movies.ui.components.SyncStatus as CatalogSyncStatus
import ru.fvkhweb.movies.ui.components.CompactPoster
import ru.fvkhweb.movies.ui.components.compactColumns
import ru.fvkhweb.movies.ui.components.gridColumns
import ru.fvkhweb.movies.ui.components.staggerReveal
import ru.fvkhweb.movies.ui.filmsWord
import ru.fvkhweb.movies.ui.theme.AppText
import ru.fvkhweb.movies.ui.theme.Bg
import ru.fvkhweb.movies.ui.theme.Blue2
import ru.fvkhweb.movies.ui.theme.Line
import ru.fvkhweb.movies.ui.theme.Muted
import ru.fvkhweb.movies.ui.theme.Panel
import ru.fvkhweb.movies.ui.theme.White

@Composable
fun FavoritesScreen(
    viewModel: MainViewModel,
    onOpenMovie: (Long) -> Unit,
    onOpenSettings: () -> Unit,
) {
    val state by viewModel.catalog.collectAsState()
    val favoriteOrder by viewModel.favoriteOrder.collectAsState()
    val watchedOrder by viewModel.watchedOrder.collectAsState()
    val watched by viewModel.watched.collectAsState()
    val pendingRemovals by viewModel.pendingFavoriteRemovals.collectAsState()
    val compact by viewModel.compactGrid.collectAsState()

    var sort by rememberSaveable { mutableStateOf(FavoriteSort.NEW) }
    var sortOpen by remember { mutableStateOf(false) }

    val pager = rememberPagerState(pageCount = { 2 })
    val scope = rememberCoroutineScope()

    // Открыли список — подтянули изменения с другого устройства.
    LaunchedEffect(Unit) { viewModel.syncNow() }

    // Порядок задаёт хранилище: последний добавленный фильм идёт первым.
    val want = remember(favoriteOrder, watched, state.moviesById) {
        favoriteOrder.filter { it !in watched }.mapNotNull { state.moviesById[it] }
    }
    val seen = remember(watchedOrder, watched, state.moviesById) {
        watchedOrder.filter { it in watched }.mapNotNull { state.moviesById[it] }
    }

    Box(Modifier.fillMaxSize().background(Bg)) {
        HorizontalPager(state = pager, modifier = Modifier.fillMaxSize()) { page ->
            val base = if (page == 0) want else seen
            val movies = remember(base, sort) { sort.apply(base) }
            val gridState = rememberLazyGridState()
            var showTop by remember { mutableStateOf(false) }
            var maxSeen by remember { mutableIntStateOf(0) }
            LaunchedEffect(gridState) {
                snapshotFlow { gridState.firstVisibleItemIndex }.collect { index ->
                    if (index > maxSeen) maxSeen = index
                    showTop = index > 6 && index < maxSeen
                }
            }

            Box(Modifier.fillMaxSize()) {
            LazyVerticalGrid(
                columns = GridCells.Fixed(if (compact) compactColumns() else gridColumns()),
                state = gridState,
                modifier = Modifier.fillMaxSize().statusBarsPadding(),
                contentPadding = PaddingValues(
                    start = if (compact) 10.dp else 16.dp,
                    end = if (compact) 10.dp else 16.dp,
                    top = 64.dp,
                    bottom = 28.dp,
                ),
                horizontalArrangement = Arrangement.spacedBy(if (compact) 6.dp else 12.dp),
                verticalArrangement = Arrangement.spacedBy(if (compact) 6.dp else 20.dp),
            ) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .staggerReveal(index = 0, duration = 300),
                    ) {
                        Text(
                            "${movies.size} ${filmsWord(movies.size)}",
                            style = AppText.meta,
                            color = Muted,
                        )
                        Box(Modifier.padding(top = 10.dp)) {
                            SecondaryButton(
                                text = sort.label,
                                onClick = { sortOpen = true },
                                trailingIcon = Icons.Filled.KeyboardArrowDown,
                            )
                            AppDropdownMenu(
                                expanded = sortOpen,
                                onDismissRequest = { sortOpen = false },
                            ) {
                                FavoriteSort.entries.forEach { option ->
                                    AppMenuItem(option.label) {
                                        sort = option
                                        sortOpen = false
                                    }
                                }
                            }
                        }
                        CatalogSyncStatus(
                            refreshing = state.refreshing,
                            offline = state.offline,
                            modifier = Modifier.padding(top = 12.dp),
                        )
                        if (pendingRemovals.isNotEmpty() && page == 0) {
                            PendingRemovalNote(
                                count = pendingRemovals.size,
                                onUndo = viewModel::cancelFavoriteRemovals,
                            )
                        }
                    }
                }

                if (movies.isEmpty()) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        EmptyState(
                            if (page == 1) {
                                "Здесь появятся фильмы из избранного, отмеченные просмотренными."
                            } else {
                                "Нажми на сердечко у фильма, чтобы сохранить его здесь."
                            },
                        )
                    }
                }

                itemsIndexed(movies, key = { _, movie -> movie.id }) { index, movie: Movie ->
                    val pendingOut = movie.id in pendingRemovals
                    if (compact) {
                        Box(Modifier.graphicsLayer { alpha = if (pendingOut) 0.38f else 1f }) {
                            CompactPoster(
                                movie = movie,
                                onClick = { onOpenMovie(movie.id) },
                                modifier = Modifier.staggerReveal(index = index % 12, offsetY = 10f),
                            )
                        }
                    } else {
                        Box(
                            Modifier.graphicsLayer { alpha = if (pendingOut) 0.38f else 1f },
                        ) {
                            MovieCard(
                                movie = movie,
                                genreName = state.genreName(movie.genres.firstOrNull() ?: 0),
                                isFavorite = !pendingOut,
                                onClick = { onOpenMovie(movie.id) },
                                onToggleFavorite = { viewModel.toggleFavoriteDeferred(movie.id) },
                                revealIndex = index % 10,
                                isWatched = movie.id in watched,
                                onToggleWatched = { viewModel.toggleWatched(movie.id) },
                            )
                        }
                    }
                }
            }

                ScrollToTop(
                    visible = showTop,
                    onClick = { scope.launch { gridState.scrollToItem(0) } },
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(end = 16.dp, bottom = 18.dp),
                )
            }
        }

        SegmentedTabs(
            options = listOf("ИЗБРАННОЕ", "ПРОСМОТРЕНО"),
            selectedIndex = pager.currentPage,
            onSelect = { index -> scope.launch { pager.animateScrollToPage(index) } },
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(top = 8.dp),
        )
        IconButton(
            onClick = onOpenSettings,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .statusBarsPadding()
                .padding(top = 6.dp, end = 12.dp)
                .size(40.dp),
        ) {
            Icon(
                Icons.Filled.Settings,
                contentDescription = "Настройки",
                tint = Muted,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

/** Пояснение к отложенному удалению: ничего не пропадает, пока не выйдешь с экрана. */
@Composable
private fun PendingRemovalNote(count: Int, onUndo: () -> Unit) {
    val shape = RoundedCornerShape(10.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .padding(top = 12.dp)
            .clip(shape)
            .background(Panel)
            .border(1.dp, Line, shape)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            "$count ${filmsWord(count).lowercase()} уберём при выходе",
            style = AppText.bodySmall,
            color = Muted,
            modifier = Modifier.weight(1f),
        )
        Text(
            "Вернуть",
            style = AppText.meta.copy(letterSpacing = 0.6.sp),
            color = Blue2,
            modifier = Modifier
                .clip(RoundedCornerShape(100.dp))
                .clickable(onClick = onUndo)
                .padding(horizontal = 10.dp, vertical = 6.dp),
        )
    }
}

/**
 * Сортировка списков «Избранное» и «Просмотрено» — как на сайте:
 * «Сначала новые» / «Сначала старые» по дате добавления (для просмотренного —
 * по дате отметки «просмотрено»). Исходный порядок задаёт хранилище.
 */
private enum class FavoriteSort(val label: String) {
    NEW("Сначала новые"),
    OLD("Сначала старые");

    fun apply(items: List<Movie>): List<Movie> = when (this) {
        NEW -> items
        OLD -> items.reversed()
    }
}
