package ru.fvkhweb.movies.ui.screens

import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ru.fvkhweb.movies.data.Media
import ru.fvkhweb.movies.data.model.Movie
import ru.fvkhweb.movies.ui.MainViewModel
import ru.fvkhweb.movies.ui.components.CircleButton
import ru.fvkhweb.movies.ui.components.EmptyState
import ru.fvkhweb.movies.ui.components.PosterCollage
import ru.fvkhweb.movies.ui.components.fullBleed
import ru.fvkhweb.movies.ui.components.RemoteImage
import ru.fvkhweb.movies.ui.components.clickScale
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

/** Опубликованная подборка целиком: автор, описание, счётчики и все фильмы. */
@Composable
fun PublishedCollectionScreen(
    viewModel: MainViewModel,
    collectionId: String,
    onBack: () -> Unit,
    onOpenMovie: (Long) -> Unit,
    onOpenAuthor: (String) -> Unit,
) {
    val state by viewModel.catalog.collectAsState()
    val feed by viewModel.feed.collectAsState()
    val likedIds by viewModel.likedIds.collectAsState()
    val compact by viewModel.compactGrid.collectAsState()
    val item = remember(feed, collectionId) { feed.firstOrNull { it.id == collectionId } }

    LaunchedEffect(collectionId) {
        if (feed.isEmpty()) viewModel.refreshFeed()
    }
    LaunchedEffect(item?.id) {
        item?.let { viewModel.markViewed(it) }
    }

    val movies: List<Movie> = remember(item, state.moviesById) {
        item?.movieIds?.distinct()?.mapNotNull { state.moviesById[it] }.orEmpty()
    }

    Box(Modifier.fillMaxSize().background(Bg)) {
        LazyVerticalGrid(
            columns = GridCells.Fixed(if (compact) compactColumns() else gridColumns()),
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = if (compact) 10.dp else 16.dp,
                end = if (compact) 10.dp else 16.dp,
                top = 0.dp,
                bottom = 28.dp,
            ),
            horizontalArrangement = Arrangement.spacedBy(if (compact) 6.dp else 12.dp),
            verticalArrangement = Arrangement.spacedBy(if (compact) 6.dp else 20.dp),
        ) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                PosterCollage(
                    modifier = Modifier.fullBleed(if (compact) 10.dp else 16.dp),
                    posters = movies,
                    shape = RoundedCornerShape(bottomStart = 18.dp, bottomEnd = 18.dp),
                )
            }

            item(span = { GridItemSpan(maxLineSpan) }) {
                Column(Modifier.padding(top = 16.dp)) {
                    Text(
                        item?.title.orEmpty().ifBlank { "Подборка" },
                        style = AppText.h1.copy(fontSize = 21.sp),
                        color = White,
                    )
                    Text(
                        "Автор: ${item?.authorName.orEmpty().ifBlank { "неизвестно" }}",
                        style = AppText.meta.copy(
                            textDecoration = if (!item?.authorName.isNullOrBlank()) {
                                TextDecoration.Underline
                            } else {
                                null
                            },
                        ),
                        color = Blue2,
                        modifier = Modifier
                            .padding(top = 6.dp)
                            .clickable {
                                item?.authorName?.takeIf { it.isNotBlank() }?.let(onOpenAuthor)
                            },
                    )
                    if (!item?.description.isNullOrBlank()) {
                        Text(
                            item?.description.orEmpty(),
                            style = AppText.bodySmall,
                            color = Muted,
                            modifier = Modifier.padding(top = 10.dp),
                        )
                    }
                    Row(
                        Modifier.padding(top = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val liked = item != null && item.id in likedIds
                        Row(
                            Modifier
                                .clip(RoundedCornerShape(100.dp))
                                .clickable { item?.let { viewModel.toggleLike(it) } }
                                .padding(end = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                if (liked) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                                contentDescription = "Нравится",
                                tint = if (liked) Blue2 else Muted,
                                modifier = Modifier.size(17.dp),
                            )
                            Spacer(Modifier.width(5.dp))
                            Text(
                                "${item?.likes ?: 0}",
                                style = AppText.meta,
                                color = if (liked) Blue2 else Muted,
                            )
                        }
                        Text(
                            "· ${item?.views ?: 0} просмотров",
                            style = AppText.meta,
                            color = Muted,
                        )
                    }
                    if (movies.isEmpty()) {
                        Text(
                            "Фильмы этой подборки обновятся вместе с каталогом.",
                            style = AppText.bodySmall,
                            color = Muted,
                            modifier = Modifier.padding(top = 18.dp),
                        )
                    }
                }
            }

            items(movies, key = { it.id }) { movie ->
                if (compact) {
                    CompactPoster(
                        movie = movie,
                        onClick = { onOpenMovie(movie.id) },
                        modifier = Modifier.staggerReveal(index = 0, offsetY = 8f),
                    )
                    return@items
                }
                Column(Modifier.clickScale(scaleDown = 0.97f) { onOpenMovie(movie.id) }) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .aspectRatio(2f / 3f)
                            .clip(RoundedCornerShape(9.dp))
                            .background(Panel),
                    ) {
                        RemoteImage(
                            urls = Media.posterUrls(movie),
                            contentDescription = movie.title,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                    Text(
                        movie.title.ifBlank { "Без названия" },
                        style = AppText.cardTitle,
                        color = White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 7.dp),
                    )
                    movie.year?.takeIf { it.isNotBlank() }?.let {
                        Text(it, style = AppText.meta, color = Muted)
                    }
                }
            }
        }

        CircleButton(
            Icons.AutoMirrored.Filled.ArrowBack,
            "Назад",
            onBack,
            modifier = Modifier.statusBarsPadding().padding(12.dp),
        )
    }
}
