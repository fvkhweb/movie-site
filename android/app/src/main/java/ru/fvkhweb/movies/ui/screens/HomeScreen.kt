package ru.fvkhweb.movies.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowForward
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ru.fvkhweb.movies.data.Media
import ru.fvkhweb.movies.data.model.Movie
import ru.fvkhweb.movies.ui.MainViewModel
import ru.fvkhweb.movies.ui.components.ErrorState
import ru.fvkhweb.movies.ui.components.LoadingState
import ru.fvkhweb.movies.ui.components.PrimaryButton
import ru.fvkhweb.movies.ui.components.RailCard
import ru.fvkhweb.movies.ui.components.RatingBadge
import ru.fvkhweb.movies.ui.components.RemoteImage
import ru.fvkhweb.movies.ui.components.SecondaryButton
import ru.fvkhweb.movies.ui.components.SectionHead
import ru.fvkhweb.movies.ui.components.SyncStatus
import ru.fvkhweb.movies.ui.components.clickScale
import ru.fvkhweb.movies.ui.components.gridColumns
import ru.fvkhweb.movies.ui.components.staggerReveal
import ru.fvkhweb.movies.ui.countryLabel
import ru.fvkhweb.movies.ui.formatDateRu
import ru.fvkhweb.movies.ui.runtimeLabel
import ru.fvkhweb.movies.ui.theme.AppText
import ru.fvkhweb.movies.ui.theme.Bg
import ru.fvkhweb.movies.ui.theme.Blue
import ru.fvkhweb.movies.ui.theme.Blue2
import ru.fvkhweb.movies.ui.theme.Line
import ru.fvkhweb.movies.ui.theme.Muted
import ru.fvkhweb.movies.ui.theme.Panel
import ru.fvkhweb.movies.ui.theme.Soft
import ru.fvkhweb.movies.ui.theme.White

@Composable
fun HomeScreen(
    viewModel: MainViewModel,
    onOpenMovie: (Long) -> Unit,
    onOpenCatalog: () -> Unit,
    onOpenSearch: () -> Unit,
    onOpenRail: (String) -> Unit,
) {
    val state by viewModel.catalog.collectAsState()
    val favorites by viewModel.favorites.collectAsState()
    val taste by viewModel.taste.collectAsState()
    val feed by viewModel.feed.collectAsState()
    val likedIds by viewModel.likedIds.collectAsState()
    val watched by viewModel.watched.collectAsState()

    if (!state.hasData) {
        when {
            state.error != null -> ErrorState(state.error!!, viewModel::refresh)
            else -> LoadingState()
        }
        return
    }

    val movies = state.movies
    // Кинопоиск добавляется только в каталог: на главной — фильмы TMDB.
    val homeMovies = remember(movies) { movies.filter { it.source != "kp" } }
    val popular = remember(homeMovies) {
        homeMovies.sortedWith(compareByDescending<Movie> { it.popularity ?: 0.0 }).take(18)
    }
    val featured = remember(homeMovies) { pickFeatured(homeMovies) }

    // «Для тебя»: профиль вкуса из избранного, лайкнутых подборок и выбранных жанров.
    val forYou = remember(homeMovies, taste, favorites, watched, feed, likedIds, state.moviesById) {
        val seeds = buildList {
            favorites.mapNotNull { state.moviesById[it] }.forEach { add(it) }
            feed.filter { it.id in likedIds }
                .flatMap { it.movieIds }
                .mapNotNull { state.moviesById[it] }
                .forEach { add(it) }
        }
        if (!taste.hasAny && seeds.isEmpty()) {
            emptyList()
        } else {
            val genreWeight = HashMap<Int, Int>()
            val directorWeight = HashMap<String, Int>()
            val countryWeight = HashMap<String, Int>()
            taste.genres.forEach { genreWeight[it] = (genreWeight[it] ?: 0) + 3 }
            seeds.forEach { movie ->
                movie.genres.forEach { genreWeight[it] = (genreWeight[it] ?: 0) + 2 }
                movie.director?.split(',')?.forEach { part ->
                    val name = part.trim().lowercase()
                    if (name.isNotEmpty()) directorWeight[name] = (directorWeight[name] ?: 0) + 2
                }
                movie.countries.forEach { country ->
                    countryWeight[country] = (countryWeight[country] ?: 0) + 1
                }
            }

            homeMovies.asSequence()
                .filter { it.id !in favorites && it.id !in watched }
                .filter { movie ->
                    if (taste.decades.isEmpty()) {
                        true
                    } else {
                        val year = movie.year?.toIntOrNull()
                        year != null && taste.decades.any { d -> if (d == 0) year < 1990 else year in d..(d + 9) }
                    }
                }
                .map { movie ->
                    var score = movie.weightedRating * 1.5
                    score += movie.genres.sumOf { (genreWeight[it] ?: 0).toDouble() }
                    val directors = movie.director?.split(',')?.sumOf {
                        (directorWeight[it.trim().lowercase()] ?: 0).toDouble()
                    } ?: 0.0
                    score += directors * 1.5
                    score += movie.countries.sumOf { (countryWeight[it] ?: 0).toDouble() } * 0.5
                    movie to score
                }
                .sortedByDescending { it.second }
                .take(18)
                .map { it.first }
                .toList()
        }
    }

    val upcoming = remember(state.lists.upcoming, state.moviesById) {
        val raw = state.lists.upcoming.mapNotNull { state.moviesById[it] }
        val today = java.time.LocalDate.now().toString()
        raw.filter { !it.releaseDate.isNullOrBlank() && it.releaseDate.take(10) >= today }
            .sortedBy { it.releaseDate } + raw.filter { it.releaseDate.isNullOrBlank() }
    }

    LazyVerticalGrid(
        columns = GridCells.Fixed(gridColumns()),
        modifier = Modifier
            .fillMaxSize()
            .background(Bg)
            .statusBarsPadding(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 30.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            HomeHeader(refreshing = state.refreshing, offline = state.offline)
        }

        item(span = { GridItemSpan(maxLineSpan) }) {
            HomeSearchBar(onClick = onOpenSearch)
        }

        if (featured != null) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                FeatureCard(
                    movie = featured,
                    genreName = state.genreName(featured.genres.firstOrNull() ?: 0),
                    isFavorite = featured.id in favorites,
                    onOpen = { onOpenMovie(featured.id) },
                    onToggleFavorite = { viewModel.toggleFavorite(featured.id) },
                )
            }
        }

        if (forYou.isNotEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                SectionHead(title = "ДЛЯ ТЕБЯ")
            }
            item(span = { GridItemSpan(maxLineSpan) }) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                    itemsIndexed(forYou, key = { _, movie -> movie.id }) { index, movie ->
                        RailCard(
                            movie = movie,
                            onClick = { onOpenMovie(movie.id) },
                            revealIndex = index % 8,
                        )
                    }
                }
            }
        }

        if (popular.isNotEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                SectionHead(
                    title = "ПОПУЛЯРНОЕ СЕЙЧАС",
                )
            }
            item(span = { GridItemSpan(maxLineSpan) }) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                    itemsIndexed(popular, key = { _, movie -> movie.id }) { index, movie ->
                        RailCard(
                            movie = movie,
                            onClick = { onOpenMovie(movie.id) },
                            revealIndex = index % 8,
                        )
                    }
                }
            }
            item(span = { GridItemSpan(maxLineSpan) }) {
                Box(Modifier.padding(top = 4.dp)) {
                    SecondaryButton(
                        "Смотреть весь каталог",
                        onOpenCatalog,
                        trailingIcon = Icons.Filled.ArrowForward,
                    )
                }
            }
        }

        if (upcoming.isNotEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                SectionHead(
                    title = "СКОРО В КИНО",
                    onClick = { onOpenRail("upcoming") },
                    trailingIcon = Icons.Filled.ArrowForward,
                )
            }
            item(span = { GridItemSpan(maxLineSpan) }) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                    itemsIndexed(upcoming, key = { _, movie -> movie.id }) { index, movie ->
                        RailCard(
                            movie = movie,
                            onClick = { onOpenMovie(movie.id) },
                            subtitle = "В КИНО " + formatDateRu(movie.releaseDate).uppercase(),
                            revealIndex = index % 8,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun HomeHeader(refreshing: Boolean, offline: Boolean) {
    Column(
        Modifier
            .fillMaxWidth()
            .staggerReveal(index = 0, duration = 320),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(top = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("ЧТО ПОСМОТРЕТЬ", style = AppText.brand, color = White)
            Text("?", style = AppText.brand, color = Blue)
        }

        SyncStatus(refreshing = refreshing, offline = offline, modifier = Modifier.padding(top = 14.dp))

        Text(
            "ВАШ КИНОНАВИГАТОР",
            style = AppText.eyebrow,
            color = Blue2,
            modifier = Modifier.padding(top = 28.dp),
        )
        Text(
            buildAnnotatedString {
                append("ИЩИ СВОЁ\n")
                withStyle(SpanStyle(color = Blue)) { append("СЛЕДУЮЩЕЕ") }
                append(" КИНО.")
            },
            style = AppText.display,
            color = White,
            modifier = Modifier.padding(top = 10.dp),
        )
    }
}

@Composable
private fun HomeSearchBar(onClick: () -> Unit) {
    val shape = RoundedCornerShape(9.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .height(48.dp)
            .clip(shape)
            .background(Color(0xFF10141B))
            .border(1.dp, Line, shape)
            .clickScale(scaleDown = 0.98f, onClick = onClick)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Filled.Search, contentDescription = null, tint = Muted, modifier = Modifier.size(17.dp))
        Spacer(Modifier.width(10.dp))
        Text("Поиск фильмов и сериалов…", style = AppText.body, color = Color(0xFF667080))
    }
}

@Composable
private fun FeatureCard(
    movie: Movie,
    genreName: String,
    isFavorite: Boolean,
    onOpen: () -> Unit,
    onToggleFavorite: () -> Unit,
) {
    val shape = RoundedCornerShape(14.dp)
    val country = movie.countries.firstOrNull()
    val tag = listOfNotNull(
        genreName.uppercase().takeIf { it.isNotBlank() },
        country?.let { countryLabel(it).uppercase() },
    ).joinToString(" · ")

    Column(
        Modifier
            .fillMaxWidth()
            .staggerReveal(index = 1, duration = 520)
            .clip(shape)
            .background(Panel)
            .border(1.dp, Line, shape)
            .clickScale(scaleDown = 0.985f, onClick = onOpen),
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f)) {
            RemoteImage(
                urls = Media.heroUrls(movie),
                contentDescription = movie.title,
                modifier = Modifier.fillMaxSize(),
            )
            Box(
                Modifier
                    .matchParentSize()
                    .background(
                        Brush.verticalGradient(
                            0f to Color.Transparent,
                            0.55f to Bg.copy(alpha = 0.35f),
                            1f to Bg.copy(alpha = 0.92f),
                        ),
                    ),
            )
            Column(Modifier.align(Alignment.BottomStart).padding(14.dp)) {
                Text(tag.ifBlank { "ВЫБОР РЕДАКЦИИ" }, style = AppText.monoWide, color = Blue2)
                Text(
                    movie.title.ifBlank { "Без названия" },
                    style = AppText.h1.copy(fontSize = 21.sp),
                    color = White,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 6.dp),
                )
                Row(
                    Modifier.padding(top = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    movie.year?.takeIf { it.isNotBlank() }?.let {
                        Text(it, style = AppText.monoMedium, color = Soft)
                    }
                    movie.runtime?.takeIf { it > 0 }?.let {
                        Text(runtimeLabel(it).uppercase(), style = AppText.monoMedium, color = Soft)
                    }
                    movie.displayRating?.let { RatingBadge(it) }
                }
            }
        }

        Column(Modifier.padding(14.dp)) {
            Text(
                movie.descriptionText.ifBlank { "Описание появится позже." },
                style = AppText.bodySmall,
                color = Soft,
                maxLines = 4,
                overflow = TextOverflow.Ellipsis,
            )
            Row(Modifier.padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                PrimaryButton("О фильме", onOpen, trailingIcon = Icons.Filled.ArrowForward)
                SecondaryButton(
                    if (isFavorite) "В избранном" else "В избранное",
                    onToggleFavorite,
                    active = isFavorite,
                    icon = if (isFavorite) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                )
            }
        }
    }
}

private fun pickFeatured(movies: List<Movie>): Movie? {
    val withFrame = movies.filter {
        !it.frame.isNullOrBlank() && it.descriptionText.isNotBlank() && (it.rating ?: 0.0) > 0
    }
    val pool = withFrame.ifEmpty {
        movies.filter { it.descriptionText.isNotBlank() && (it.rating ?: 0.0) > 0 }
    }
    return pool.maxByOrNull { it.popularity ?: 0.0 }
}
