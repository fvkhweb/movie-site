package ru.fvkhweb.movies.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ru.fvkhweb.movies.data.FeedCollection
import ru.fvkhweb.movies.ui.MainViewModel
import ru.fvkhweb.movies.ui.collectionWord
import ru.fvkhweb.movies.ui.components.CircleButton
import ru.fvkhweb.movies.ui.components.EmptyState
import ru.fvkhweb.movies.ui.components.PosterCollage
import ru.fvkhweb.movies.ui.components.fullBleed
import ru.fvkhweb.movies.ui.components.RemoteImage
import ru.fvkhweb.movies.ui.components.SecondaryButton
import ru.fvkhweb.movies.ui.components.clickScale
import ru.fvkhweb.movies.ui.components.staggerReveal
import ru.fvkhweb.movies.ui.filmsWord
import ru.fvkhweb.movies.ui.theme.AppText
import ru.fvkhweb.movies.ui.theme.Bg
import ru.fvkhweb.movies.ui.theme.Blue2
import ru.fvkhweb.movies.ui.theme.Muted
import ru.fvkhweb.movies.ui.theme.Panel
import ru.fvkhweb.movies.ui.theme.White
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import ru.fvkhweb.movies.data.Media

/** Страница автора: все его опубликованные подборки и подписка. */
@Composable
fun AuthorScreen(
    viewModel: MainViewModel,
    authorName: String,
    onBack: () -> Unit,
    onOpenPublished: (String) -> Unit,
) {
    val feed by viewModel.feed.collectAsState()
    val state by viewModel.catalog.collectAsState()
    val followed by viewModel.followedAuthors.collectAsState()
    val likedIds by viewModel.likedIds.collectAsState()

    LaunchedEffect(Unit) { viewModel.refreshFeedIfStale() }

    val collections: List<FeedCollection> = remember(feed, authorName) {
        feed.filter { it.authorName.equals(authorName, ignoreCase = true) }
            .distinctBy { it.id }
    }
    val authorPosters = remember(collections, state.moviesById) {
        collections.flatMap { it.movieIds }
            .distinct()
            .mapNotNull { state.moviesById[it] }
    }
    val isFollowed = authorName in followed

    Box(Modifier.fillMaxSize().background(Bg)) {
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 0.dp, bottom = 28.dp),
        ) {
            item {
                PosterCollage(
                    modifier = Modifier.fullBleed(),
                    posters = authorPosters,
                    shape = RoundedCornerShape(bottomStart = 18.dp, bottomEnd = 18.dp),
                )
            }

            item {
                Column(
                    Modifier
                        .padding(top = 14.dp)
                        .staggerReveal(index = 0, duration = 320),
                ) {
                    Text("АВТОР", style = AppText.meta.copy(letterSpacing = 1.4.sp), color = Blue2)
                    Text(
                        authorName,
                        style = AppText.h1.copy(fontSize = 22.sp),
                        color = White,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                    Text(
                        "${collections.size} ${collectionWord(collections.size).lowercase()} · " +
                            "${collections.sumOf { it.movieIds.size }} фильмов",
                        style = AppText.meta,
                        color = Muted,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                    Row(Modifier.padding(top = 14.dp)) {
                        SecondaryButton(
                            text = if (isFollowed) "Вы следите" else "Следить",
                            onClick = { viewModel.toggleFollowAuthor(authorName) },
                            active = isFollowed,
                        )
                    }
                }
            }

            if (collections.isEmpty()) {
                item { EmptyState("У автора пока нет опубликованных подборок.") }
            }

            items(collections, key = { it.id }) { item ->
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(top = 22.dp)
                        .clickScale(scaleDown = 0.99f) { onOpenPublished(item.id) },
                ) {
                    Text(
                        item.title.uppercase(),
                        style = AppText.section,
                        color = White,
                        maxLines = 2,
                    )
                    Text(
                        "${item.movieIds.size} ${filmsWord(item.movieIds.size).lowercase()}",
                        style = AppText.meta,
                        color = Muted,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                    if (item.description.isNotBlank()) {
                        Text(
                            item.description,
                            style = AppText.bodySmall,
                            color = Muted,
                            maxLines = 2,
                            modifier = Modifier.padding(top = 6.dp),
                        )
                    }
                    Row(
                        Modifier.padding(top = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            if (item.id in likedIds) {
                                Icons.Filled.Favorite
                            } else {
                                Icons.Filled.FavoriteBorder
                            },
                            contentDescription = null,
                            tint = Blue2,
                            modifier = Modifier.size(15.dp),
                        )
                        Spacer(Modifier.width(5.dp))
                        Text("${item.likes}", style = AppText.meta, color = Muted)
                        Text(
                            " · ${item.views} просмотров",
                            style = AppText.meta,
                            color = Muted,
                        )
                    }
                    val posters = item.movieIds.distinct().mapNotNull { state.moviesById[it] }.take(6)
                    if (posters.isNotEmpty()) {
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.padding(top = 10.dp),
                        ) {
                            itemsIndexed(posters, key = { _, movie -> movie.id }) { _, movie ->
                                Box(
                                    Modifier
                                        .width(84.dp)
                                        .height(126.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(Panel),
                                ) {
                                    RemoteImage(
                                        urls = Media.posterUrls(movie),
                                        contentDescription = movie.title,
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        CircleButton(
            Icons.AutoMirrored.Filled.ArrowBack,
            "Назад",
            onBack,
            modifier = Modifier.align(Alignment.TopStart).statusBarsPadding().padding(12.dp),
        )
    }
}
