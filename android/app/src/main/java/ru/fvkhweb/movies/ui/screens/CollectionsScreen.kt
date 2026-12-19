package ru.fvkhweb.movies.ui.screens

import android.content.Context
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
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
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
import ru.fvkhweb.movies.ui.components.Chip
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
    val feedLoading by viewModel.feedLoading.collectAsState()
    val likedIds by viewModel.likedIds.collectAsState()
    val compact by viewModel.compactGrid.collectAsState()

    val pager = rememberPagerState(pageCount = { 2 })
    val scope = rememberCoroutineScope()
    var createOpen by remember { mutableStateOf(false) }
    // Просмотр подборки засчитывается, как только она показалась в ленте.
    val seenInFeed = remember { mutableSetOf<String>() }

    LaunchedEffect(Unit) { viewModel.refreshFeedIfStale() }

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
                    feedLoading = feedLoading,
                    liked = likedIds,
                    onLike = viewModel::toggleLike,
                    onOpenFeed = onOpenPublished,
                    onOpenMovie = onOpenMovie,
                    onOpenCollection = onOpenCollection,
                    refreshing = state.refreshing,
                    offline = state.offline,
                    onCreate = { createOpen = true },
                    onOpenMine = { scope.launch { pager.animateScrollToPage(1) } },
                    compact = compact,
                    onImpression = { item -> if (seenInFeed.add(item.id)) viewModel.markViewed(item) },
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
private fun CollectionsIntro(
    onCreate: () -> Unit,
    onOpenMine: () -> Unit,
    onDismiss: () -> Unit,
) {
    val shape = RoundedCornerShape(14.dp)
    Column(
        Modifier
            .fillMaxWidth()
            .padding(top = 16.dp)
            .clip(shape)
            .background(Panel)
            .border(1.dp, Line, shape)
            .padding(16.dp),
    ) {
        Text("ЧТО ТАКОЕ ПОДБОРКИ", style = AppText.eyebrow, color = Blue2)
        Text(
            "Подборка — это список фильмов на один повод: вечер с друзьями, " +
                "для детей, «пересмотреть». Собери свою и, если захочешь, опубликуй её.",
            style = AppText.bodySmall,
            color = Soft,
            modifier = Modifier.padding(top = 8.dp),
        )
        IntroRow("Тап по подборке — все фильмы списком")
        IntroRow("❤ у подборки автора — лайк; счётчик видят все")
        IntroRow("Свои подборки — на вкладке «Личные»")
        Row(
            Modifier.fillMaxWidth().padding(top = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PrimaryButton("Создать свою", onClick = onCreate)
            Text(
                "Понятно",
                style = AppText.meta.copy(letterSpacing = 0.6.sp),
                color = Muted,
                modifier = Modifier
                    .clip(RoundedCornerShape(100.dp))
                    .clickable(onClick = onDismiss)
                    .padding(horizontal = 10.dp, vertical = 8.dp),
            )
        }
        Text(
            "Все свои подборки",
            style = AppText.meta,
            color = Blue2,
            modifier = Modifier
                .padding(top = 4.dp)
                .clip(RoundedCornerShape(100.dp))
                .clickable(onClick = onOpenMine)
                .padding(vertical = 6.dp),
        )
    }
}

@Composable
private fun IntroRow(text: String) {
    Row(Modifier.padding(top = 7.dp), verticalAlignment = Alignment.Top) {
        Text("•", style = AppText.bodySmall, color = Blue2)
        Spacer(Modifier.width(7.dp))
        Text(text, style = AppText.bodySmall, color = Muted)
    }
}

@Composable
private fun CommonCollections(
    state: ru.fvkhweb.movies.data.CatalogState,
    feed: List<FeedCollection>,
    feedLoading: Boolean,
    liked: Set<String>,
    onLike: (FeedCollection) -> Unit,
    onOpenFeed: (String) -> Unit,
    onOpenMovie: (Long) -> Unit,
    onOpenCollection: (String) -> Unit,
    refreshing: Boolean,
    offline: Boolean,
    onCreate: () -> Unit,
    onOpenMine: () -> Unit,
    compact: Boolean,
    onImpression: (FeedCollection) -> Unit,
) {
    val context = LocalContext.current
    val hints = remember { context.getSharedPreferences(HINTS, Context.MODE_PRIVATE) }
    var showIntro by remember { mutableStateOf(!hints.getBoolean(KEY_INTRO, false)) }
    var query by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableStateOf(CollectionsFilter.ALL) }

    val rows = remember(feed, state.collections, state.moviesById, query, filter) {
        val all = buildList {
            feed.forEach { item ->
                add(
                    CollectionRow(
                        key = "feed-" + item.id,
                        title = item.title,
                        author = item.authorName,
                        description = item.description,
                        movieIds = item.movieIds.distinct(),
                        likes = item.likes,
                        views = item.views,
                        service = false,
                        filmMatch = null,
                    ),
                )
            }
            state.collections.forEach { collection ->
                add(
                    CollectionRow(
                        key = "base-" + collection.id,
                        title = collection.title,
                        author = "",
                        description = "",
                        movieIds = collection.items.distinct(),
                        likes = 0,
                        views = 0,
                        service = true,
                        filmMatch = null,
                    ),
                )
            }
        }.distinctBy { row -> row.key }
        all.mapNotNull { row ->
            if (filter == CollectionsFilter.AUTHORS && row.service) return@mapNotNull null
            if (filter == CollectionsFilter.SERVICE && !row.service) return@mapNotNull null
            val text = query.trim().lowercase()
            if (text.isEmpty()) return@mapNotNull row
            val hit = row.movieIds.asSequence()
                .mapNotNull { state.moviesById[it] }
                .firstOrNull { it.title.lowercase().contains(text) }
            val byText = row.title.lowercase().contains(text) ||
                row.author.lowercase().contains(text) ||
                (row.service && "сервис".startsWith(text))
            if (!byText && hit == null) null else row.copy(filmMatch = hit?.title)
        }
    }

    val suggestions = remember(query, feed, state.collections, state.moviesById) {
        val text = query.trim()
        if (text.length < 2) {
            emptyList()
        } else {
            buildList {
                // Подсказываем только фильмы, которые реально есть в подборках.
                state.movies.asSequence()
                    .filter { it.title.contains(text, ignoreCase = true) }
                    .map { film ->
                        film to (
                            feed.count { film.id in it.movieIds } +
                                state.collections.count { film.id in it.items }
                        )
                    }
                    .filter { it.second > 0 }
                    .sortedByDescending { it.first.popularity ?: 0.0 }
                    .take(4)
                    .forEach { (film, count) ->
                        add(
                            CollectionSuggestion(
                                title = film.title,
                                hint = "в $count ${collectionWord(count).lowercase()}",
                                value = film.title,
                            ),
                        )
                    }
                (feed.map { it.title } + state.collections.map { it.title })
                    .distinct()
                    .filter { it.contains(text, ignoreCase = true) }
                    .take(3)
                    .forEach { add(CollectionSuggestion(it, "подборка", it)) }
                feed.map { it.authorName }
                    .distinct()
                    .filter { it.isNotBlank() && it.contains(text, ignoreCase = true) }
                    .take(2)
                    .forEach { add(CollectionSuggestion(it, "автор", it)) }
            }
        }
    }
    LazyColumn(
        modifier = Modifier.fillMaxSize().statusBarsPadding(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 64.dp, bottom = 28.dp),
    ) {
        item {
            Column(Modifier.staggerReveal(index = 0, duration = 320)) {
                Text(
                    if (feed.isEmpty() && feedLoading) {
                        "Загружаем подборки…"
                    } else {
                        "${rows.size} ${collectionWord(rows.size)}"
                    },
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

        if (showIntro) {
            item {
                CollectionsIntro(
                    onCreate = {
                        showIntro = false
                        hints.edit().putBoolean(KEY_INTRO, true).apply()
                        onCreate()
                    },
                    onOpenMine = {
                        showIntro = false
                        hints.edit().putBoolean(KEY_INTRO, true).apply()
                        onOpenMine()
                    },
                    onDismiss = {
                        showIntro = false
                        hints.edit().putBoolean(KEY_INTRO, true).apply()
                    },
                )
            }
        }

        item {
            Column(Modifier.padding(top = 16.dp)) {
                CollectionsSearch(value = query, onValueChange = { query = it })
                if (suggestions.isNotEmpty()) {
                    CollectionsSuggestions(suggestions, query) { value -> query = value }
                }
                Row(
                    Modifier.fillMaxWidth().padding(top = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    CollectionsFilter.entries.forEach { option ->
                        Chip(
                            text = option.label,
                            selected = filter == option,
                            onClick = { filter = option },
                        )
                    }
                }
            }
        }

        if (rows.isEmpty()) {
            item {
                if (feedLoading) {
                    LoadingState("Загружаем подборки…")
                } else {
                    EmptyState(
                        if (query.isNotBlank()) {
                            "Ничего не нашлось. Попробуй название подборки, автора или фильм."
                        } else {
                            "Подборки появятся после следующего обновления базы."
                        },
                    )
                }
            }
        }

        items(rows, key = { it.key }) { row ->
            if (!row.service) {
                val feedItem = feed.firstOrNull { it.id == row.key.removePrefix("feed-") }
                if (feedItem != null) {
                    LaunchedEffect(feedItem.id) { onImpression(feedItem) }
                }
            }
            CollectionRowView(
                row = row,
                moviesById = state.moviesById,
                liked = row.key.removePrefix("feed-") in liked,
                onLike = { feed.firstOrNull { it.id == row.key.removePrefix("feed-") }?.let(onLike) },
                onOpen = {
                    if (row.service) onOpenCollection(row.key.removePrefix("base-"))
                    else onOpenFeed(row.key.removePrefix("feed-"))
                },
                onOpenMovie = onOpenMovie,
                compact = compact,
            )
        }

    }
}

@Composable
private fun CollectionsSearch(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(10.dp)
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        singleLine = true,
        textStyle = AppText.body.copy(color = White),
        cursorBrush = SolidColor(Blue2),
        modifier = modifier.fillMaxWidth(),
        decorationBox = { inner ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .height(46.dp)
                    .clip(shape)
                    .background(Color(0xFF10141B))
                    .border(1.dp, Line, shape)
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    Icons.Filled.Search,
                    contentDescription = null,
                    tint = Muted,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(Modifier.width(8.dp))
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    if (value.isEmpty()) {
                        Text(
                            "Подборка, автор или фильм",
                            style = AppText.body,
                            color = Color(0xFF667080),
                        )
                    }
                    inner()
                }
                if (value.isNotEmpty()) {
                    Box(
                        Modifier
                            .size(34.dp)
                            .clip(RoundedCornerShape(100.dp))
                            .clickable { onValueChange("") },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            Icons.Filled.Close,
                            contentDescription = "Очистить",
                            tint = Muted,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            }
        },
    )
}

@Composable
private fun CollectionRowView(
    row: CollectionRow,
    moviesById: Map<Long, Movie>,
    liked: Boolean,
    onLike: () -> Unit,
    onOpen: () -> Unit,
    onOpenMovie: (Long) -> Unit,
    compact: Boolean,
) {
    val movies = row.movieIds.mapNotNull { moviesById[it] }
    Column(Modifier.staggerReveal(index = 1, duration = 260)) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(top = 22.dp)
                .clickScale(scaleDown = 0.99f, onClick = onOpen),
        ) {
            Text(
                row.title.uppercase(),
                style = AppText.section,
                color = White,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                if (row.service) {
                    "Подборка сервиса · ${row.movieIds.size} ${filmsWord(row.movieIds.size).lowercase()}"
                } else {
                    "${row.author} · ${row.movieIds.size} ${filmsWord(row.movieIds.size).lowercase()}"
                },
                style = AppText.meta,
                color = if (row.service) Muted else Blue2,
                modifier = Modifier.padding(top = 4.dp),
            )
            if (row.description.isNotBlank()) {
                Text(
                    row.description,
                    style = AppText.bodySmall,
                    color = Soft,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
            row.filmMatch?.let { title ->
                Text(
                    "Есть фильм «$title»",
                    style = AppText.meta,
                    color = Blue2,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
        }
        if (!row.service) {
            Row(
                Modifier.padding(top = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    Modifier
                        .clip(RoundedCornerShape(100.dp))
                        .clickable(onClick = onLike)
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        if (liked) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                        contentDescription = "Нравится",
                        tint = if (liked) Blue2 else Muted,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(5.dp))
                    Text(
                        "${row.likes}",
                        style = AppText.meta,
                        color = if (liked) Blue2 else Muted,
                    )
                }
                Text(
                    "· ${row.views} просмотров",
                    style = AppText.meta,
                    color = Muted,
                )
            }
        }
        if (movies.isNotEmpty()) {
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(if (compact) 6.dp else 8.dp),
                modifier = Modifier.padding(top = 10.dp).blockPagerSwipe(),
            ) {
                itemsIndexed(movies, key = { _, movie -> movie.id }) { index, movie ->
                    CollectionPoster(
                        movie = movie,
                        rank = index + 1,
                        revealIndex = index % 10,
                        width = if (compact) 72.dp else 96.dp,
                        onClick = { onOpenMovie(movie.id) },
                    )
                }
            }
        }
        Spacer(Modifier.height(6.dp))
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
private fun CollectionPoster(
    movie: Movie,
    rank: Int,
    revealIndex: Int,
    width: Dp = 96.dp,
    onClick: () -> Unit,
) {
    Box(
        Modifier
            .width(width)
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

private enum class CollectionsFilter(val label: String) {
    ALL("Все"),
    AUTHORS("Авторы"),
    SERVICE("Сервис"),
}

private data class CollectionRow(
    val key: String,
    val title: String,
    val author: String,
    val description: String,
    val movieIds: List<Long>,
    val likes: Int,
    val views: Int,
    val service: Boolean,
    val filmMatch: String?,
)

/** Подсвечивает совпавшие с запросом символы в подсказке. */
private fun highlightMatch(text: String, query: String): AnnotatedString {
    val needle = query.trim()
    if (needle.isEmpty()) return AnnotatedString(text)
    return buildAnnotatedString {
        val lowerText = text.lowercase()
        val lowerNeedle = needle.lowercase()
        var index = 0
        while (index < text.length) {
            val hit = lowerText.indexOf(lowerNeedle, index)
            if (hit < 0) {
                append(text.substring(index))
                break
            }
            append(text.substring(index, hit))
            withStyle(SpanStyle(color = Blue2)) {
                append(text.substring(hit, hit + needle.length))
            }
            index = hit + needle.length
        }
    }
}
private data class CollectionSuggestion(
    val title: String,
    val hint: String,
    val value: String,
)

/** Подсказки под полем поиска: фильм, подборка или автор. */
@Composable
private fun CollectionsSuggestions(
    items: List<CollectionSuggestion>,
    query: String,
    onPick: (String) -> Unit,
) {
    Box(
        Modifier
            .fillMaxWidth()
            .padding(top = 8.dp)
            .clip(RoundedCornerShape(9.dp))
            .background(Color(0xFF10141B))
            .border(1.dp, Line, RoundedCornerShape(9.dp)),
    ) {
        Column(
            Modifier
                .heightIn(max = 260.dp)
                .verticalScroll(rememberScrollState()),
        ) {
            items.forEach { item ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable { onPick(item.value) }
                        .padding(horizontal = 12.dp, vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        highlightMatch(item.title, query),
                        style = AppText.body,
                        color = White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(item.hint, style = AppText.meta, color = Muted)
                }
            }
        }
    }
}
private const val HINTS = "ui_hints"
private const val KEY_INTRO = "collections_intro_v1"
