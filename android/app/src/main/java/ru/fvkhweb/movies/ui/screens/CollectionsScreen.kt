package ru.fvkhweb.movies.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.launch
import ru.fvkhweb.movies.data.Media
import ru.fvkhweb.movies.data.FeedCollection
import ru.fvkhweb.movies.data.UserCollection
import ru.fvkhweb.movies.data.model.Movie
import ru.fvkhweb.movies.ui.MainViewModel
import ru.fvkhweb.movies.ui.collectionWord
import ru.fvkhweb.movies.ui.components.EmptyState
import ru.fvkhweb.movies.ui.components.LoadingState
import ru.fvkhweb.movies.ui.components.PrimaryButton
import ru.fvkhweb.movies.ui.components.RemoteImage
import ru.fvkhweb.movies.ui.components.SecondaryButton
import ru.fvkhweb.movies.ui.components.SectionHead
import ru.fvkhweb.movies.ui.components.SegmentedTabs
import ru.fvkhweb.movies.ui.components.SyncStatus
import ru.fvkhweb.movies.ui.components.blockPagerSwipe
import ru.fvkhweb.movies.ui.components.clickScale
import ru.fvkhweb.movies.ui.components.staggerReveal
import ru.fvkhweb.movies.ui.filmsWord
import ru.fvkhweb.movies.ui.theme.AppText
import ru.fvkhweb.movies.ui.theme.Bg
import ru.fvkhweb.movies.ui.theme.Blue2
import ru.fvkhweb.movies.ui.theme.Line
import ru.fvkhweb.movies.ui.theme.Muted
import ru.fvkhweb.movies.ui.theme.Panel
import ru.fvkhweb.movies.ui.theme.Soft
import ru.fvkhweb.movies.ui.theme.White

@Composable
fun CollectionsScreen(
    viewModel: MainViewModel,
    onOpenMovie: (Long) -> Unit,
    onOpenCollection: (String) -> Unit,
    onOpenMyCollection: (String) -> Unit,
    onOpenPublished: (String) -> Unit,
) {
    val state by viewModel.catalog.collectAsState()
    val mine by viewModel.userCollections.collectAsState()
    val feed by viewModel.feed.collectAsState()
    val likedIds by viewModel.likedIds.collectAsState()

    val pager = rememberPagerState(pageCount = { 2 })
    val scope = rememberCoroutineScope()
    var createOpen by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) { viewModel.refreshFeed() }

    if (!state.hasData) {
        LoadingState()
        return
    }

    Box(Modifier.fillMaxSize().background(Bg)) {
        HorizontalPager(state = pager, modifier = Modifier.fillMaxSize()) { page ->
            if (page == 0) {
                CommonCollections(
                    state = state,
                    feed = feed,
                    liked = likedIds,
                    onLike = viewModel::toggleLike,
                    onOpenFeed = onOpenPublished,
                    onOpenMovie = onOpenMovie,
                    onOpenCollection = onOpenCollection,
                    refreshing = state.refreshing,
                    offline = state.offline,
                )
            } else {
                MyCollections(
                    mine = mine,
                    moviesById = state.moviesById,
                    refreshing = state.refreshing,
                    offline = state.offline,
                    onCreate = { createOpen = true },
                    onOpen = onOpenMyCollection,
                )
            }
        }

        // Капсула висит поверх контента: страница занимает весь экран.
        SegmentedTabs(
            options = listOf("ОБЩИЕ", "ЛИЧНЫЕ"),
            selectedIndex = pager.currentPage,
            onSelect = { index -> scope.launch { pager.animateScrollToPage(index) } },
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(top = 8.dp),
        )
    }

    if (createOpen) {
        NameDialog(
            title = "НОВАЯ ПОДБОРКА",
            initial = "",
            confirmText = "Создать",
            onConfirm = { name ->
                viewModel.createCollection(name)
                createOpen = false
            },
            onDismiss = { createOpen = false },
        )
    }
}

@Composable
private fun CommonCollections(
    state: ru.fvkhweb.movies.data.CatalogState,
    feed: List<FeedCollection>,
    liked: Set<String>,
    onLike: (FeedCollection) -> Unit,
    onOpenFeed: (String) -> Unit,
    onOpenMovie: (Long) -> Unit,
    onOpenCollection: (String) -> Unit,
    refreshing: Boolean,
    offline: Boolean,
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize().statusBarsPadding(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 64.dp, bottom = 28.dp),
    ) {
        item {
            Column(Modifier.staggerReveal(index = 0, duration = 320)) {
                Text(
                    "${state.collections.size} ${collectionWord(state.collections.size)}",
                    style = AppText.mono,
                    color = Muted,
                )
                SyncStatus(
                    refreshing = refreshing,
                    offline = offline,
                    modifier = Modifier.padding(top = 10.dp),
                )
            }
        }

        if (state.collections.isEmpty()) {
            item { EmptyState("Подборки появятся после следующего обновления базы.") }
        }

        items(state.collections, key = { it.id }) { collection ->
            val movies: List<Movie> = collection.items.mapNotNull { state.moviesById[it] }
            if (movies.isNotEmpty()) {
                Column(Modifier.staggerReveal(index = 1, duration = 260)) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(top = 24.dp, bottom = 12.dp)
                            .clickScale(scaleDown = 0.985f) { onOpenCollection(collection.id) },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = collection.title.uppercase(),
                                style = AppText.section,
                                color = White,
                            )
                            Text(
                                text = "${collection.total} ${filmsWord(collection.total)}",
                                style = AppText.meta,
                                color = Muted,
                                modifier = Modifier.padding(top = 6.dp),
                            )
                        }
                        Text(
                            text = "ВСЕ",
                            style = AppText.meta.copy(letterSpacing = 1.sp),
                            color = Blue2,
                        )
                    }
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.blockPagerSwipe(),
                    ) {
                        itemsIndexed(movies, key = { _, movie -> movie.id }) { index, movie ->
                            CollectionPoster(
                                movie = movie,
                                rank = index + 1,
                                revealIndex = index % 10,
                                onClick = { onOpenMovie(movie.id) },
                            )
                        }
                    }
                }
            }
        }

        item {
            Column(Modifier.padding(top = 30.dp)) {
                SectionHead("ОТ АВТОРОВ")

                if (feed.isEmpty()) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(Panel)
                            .border(1.dp, Line, RoundedCornerShape(12.dp))
                            .padding(16.dp),
                    ) {
                        Text(
                            "Здесь появятся подборки, которые опубликуют пользователи. " +
                                "Собери свою и отметь «Опубликовать для всех» — она попадёт в этот список.",
                            style = AppText.bodySmall,
                            color = Soft,
                        )
                    }
                } else {
                    feed.forEach { item ->
                        val movies = item.movieIds.mapNotNull { state.moviesById[it] }
                        Column(Modifier.padding(bottom = 22.dp)) {
                            Column(
                                Modifier
                                    .fillMaxWidth()
                                    .clickScale(scaleDown = 0.99f) { onOpenFeed(item.id) },
                            ) {
                                Text(
                                    item.title.uppercase(),
                                    style = AppText.section,
                                    color = White,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    "${item.authorName} · ${item.movieIds.size} ${filmsWord(item.movieIds.size).lowercase()}",
                                    style = AppText.meta,
                                    color = Blue2,
                                    modifier = Modifier.padding(top = 4.dp),
                                )
                                if (item.description.isNotBlank()) {
                                    Text(
                                        item.description,
                                        style = AppText.bodySmall,
                                        color = Soft,
                                        maxLines = 3,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.padding(top = 6.dp),
                                    )
                                }
                            }
                            Row(
                                Modifier.padding(top = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                val isLiked = item.id in liked
                                Row(
                                    Modifier
                                        .clip(RoundedCornerShape(100.dp))
                                        .clickable { onLike(item) }
                                        .padding(horizontal = 10.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Icon(
                                        if (isLiked) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                                        contentDescription = "Нравится",
                                        tint = if (isLiked) Blue2 else Muted,
                                        modifier = Modifier.size(16.dp),
                                    )
                                    Spacer(Modifier.width(5.dp))
                                    Text(
                                        "${item.likes}",
                                        style = AppText.meta,
                                        color = if (isLiked) Blue2 else Muted,
                                    )
                                }
                                Text(
                                    "· ${item.views} просмотров",
                                    style = AppText.meta,
                                    color = Muted,
                                )
                            }
                            if (movies.isNotEmpty()) {
                                LazyRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.padding(top = 10.dp).blockPagerSwipe(),
                                ) {
                                    itemsIndexed(movies, key = { _, movie -> movie.id }) { index, movie ->
                                        CollectionPoster(
                                            movie = movie,
                                            rank = index + 1,
                                            revealIndex = index % 10,
                                            onClick = { onOpenMovie(movie.id) },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MyCollections(
    mine: List<UserCollection>,
    moviesById: Map<Long, Movie>,
    refreshing: Boolean,
    offline: Boolean,
    onCreate: () -> Unit,
    onOpen: (String) -> Unit,
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize().statusBarsPadding(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 64.dp, bottom = 28.dp),
    ) {
        item {
            Column(Modifier.staggerReveal(index = 0, duration = 320)) {
                Text(
                    "${mine.size} ${collectionWord(mine.size)}",
                    style = AppText.mono,
                    color = Muted,
                )
                SyncStatus(
                    refreshing = refreshing,
                    offline = offline,
                    modifier = Modifier.padding(top = 10.dp),
                )
                Row(Modifier.fillMaxWidth().padding(top = 14.dp)) {
                    PrimaryButton("Создать подборку", onClick = onCreate, icon = Icons.Filled.Add)
                }
            }
        }

        if (mine.isEmpty()) {
            item {
                EmptyState(
                    "Личная подборка — это твой список фильмов: «Вечер с друзьями», " +
                        "«Для детей», «Пересмотреть». Создай первую и добавляй фильмы прямо в ней.",
                )
            }
        } else {
            items(mine, key = { it.id }) { collection ->
                MyCollectionRow(
                    collection = collection,
                    posters = collection.movieIds.mapNotNull { moviesById[it] }.take(3),
                    onClick = { onOpen(collection.id) },
                )
            }
        }
    }
}

@Composable
private fun MyCollectionRow(
    collection: UserCollection,
    posters: List<Movie>,
    onClick: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(top = 12.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(Panel)
            .border(1.dp, Line, RoundedCornerShape(12.dp))
            .clickScale(scaleDown = 0.98f, onClick = onClick)
            .padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CollectionCover(posters)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                collection.title,
                style = AppText.bodyBold,
                color = White,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                "${collection.movieIds.size} ${filmsWord(collection.movieIds.size).lowercase()}",
                style = AppText.meta,
                color = Muted,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
        Icon(
            Icons.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = Muted,
            modifier = Modifier.size(20.dp),
        )
    }
}

/** Обложка личной подборки: до трёх постеров веером. */
@Composable
private fun CollectionCover(posters: List<Movie>) {
    Box(
        Modifier
            .width(62.dp)
            .aspectRatio(2f / 3f)
            .clip(RoundedCornerShape(8.dp))
            .background(Color(0xFF10141B)),
        contentAlignment = Alignment.Center,
    ) {
        if (posters.isEmpty()) {
            Icon(
                Icons.Filled.Add,
                contentDescription = null,
                tint = Muted,
                modifier = Modifier.size(16.dp),
            )
        } else {
            val shifts = when (posters.size) {
                1 -> listOf(0f)
                2 -> listOf(-7f, 7f)
                else -> listOf(-11f, 0f, 11f)
            }
            val angles = when (posters.size) {
                1 -> listOf(0f)
                2 -> listOf(-8f, 8f)
                else -> listOf(-10f, 0f, 10f)
            }
            posters.forEachIndexed { index, movie ->
                Box(
                    Modifier
                        .width(44.dp)
                        .aspectRatio(2f / 3f)
                        .offset(x = shifts[index].dp)
                        .graphicsLayer {
                            rotationZ = angles[index]
                        }
                        .clip(RoundedCornerShape(5.dp))
                        .background(Panel)
                        .border(1.dp, Color.Black.copy(alpha = 0.25f), RoundedCornerShape(5.dp)),
                ) {
                    RemoteImage(
                        urls = Media.posterUrls(movie),
                        contentDescription = null,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
        }
    }
}

@Composable
fun NameDialog(
    title: String,
    initial: String,
    confirmText: String,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val shape = RoundedCornerShape(16.dp)
    var value by remember { mutableStateOf(initial) }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .clip(shape)
                .background(Panel)
                .border(1.dp, Line, shape)
                .padding(18.dp),
        ) {
            Text(title, style = AppText.eyebrow, color = Blue2)
            BasicTextField(
                value = value,
                onValueChange = { if (it.length <= 60) value = it },
                singleLine = true,
                textStyle = AppText.body.copy(color = White),
                cursorBrush = SolidColor(Blue2),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 14.dp)
                    .height(46.dp)
                    .clip(RoundedCornerShape(9.dp))
                    .background(Color(0xFF10141B))
                    .border(1.dp, Line, RoundedCornerShape(9.dp))
                    .padding(horizontal = 12.dp),
                decorationBox = { inner ->
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.CenterStart) {
                        if (value.isEmpty()) {
                            Text("Например, «Вечер с друзьями»", style = AppText.body, color = Color(0xFF667080))
                        }
                        inner()
                    }
                },
            )
            Row(
                Modifier.fillMaxWidth().padding(top = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                PrimaryButton(
                    confirmText,
                    onClick = { if (value.isNotBlank()) onConfirm(value.trim()) },
                )
                SecondaryButton("Отмена", onDismiss)
            }
        }
    }
}

@Composable
private fun CollectionPoster(movie: Movie, rank: Int, revealIndex: Int, onClick: () -> Unit) {
    Box(
        Modifier
            .width(96.dp)
            .staggerReveal(index = revealIndex, offsetY = 14f),
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(2f / 3f)
                .clip(RoundedCornerShape(8.dp))
                .clickScale(scaleDown = 0.94f, onClick = onClick),
        ) {
            RemoteImage(
                urls = Media.posterUrls(movie),
                contentDescription = movie.title,
                modifier = Modifier.fillMaxSize(),
            )
            Text(
                text = rank.toString().padStart(3, '0'),
                style = AppText.mono.copy(fontSize = 9.sp),
                color = Color.White.copy(alpha = 0.9f),
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(5.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(Color(0x99090B0F))
                    .padding(horizontal = 4.dp, vertical = 2.dp),
            )
        }
    }
}
