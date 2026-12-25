package ru.fvkhweb.movies.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ru.fvkhweb.movies.data.model.Movie
import ru.fvkhweb.movies.ui.MainViewModel
import ru.fvkhweb.movies.ui.components.CircleButton
import ru.fvkhweb.movies.ui.components.CompactPoster
import ru.fvkhweb.movies.ui.components.EmptyState
import ru.fvkhweb.movies.ui.components.MovieCard
import ru.fvkhweb.movies.ui.components.compactColumns
import ru.fvkhweb.movies.ui.components.gridColumns
import ru.fvkhweb.movies.ui.components.staggerReveal
import ru.fvkhweb.movies.ui.filmsWord
import ru.fvkhweb.movies.ui.theme.AppText
import ru.fvkhweb.movies.ui.theme.Bg
import ru.fvkhweb.movies.ui.theme.Blue2
import ru.fvkhweb.movies.ui.theme.Muted
import ru.fvkhweb.movies.ui.theme.White

/** Страница режиссёра: все его фильмы из каталога. Стрелка назад закреплена. */
@Composable
fun DirectorScreen(
    viewModel: MainViewModel,
    directorName: String,
    onBack: () -> Unit,
    onOpenMovie: (Long) -> Unit,
) {
    val state by viewModel.catalog.collectAsState()
    val favorites by viewModel.favorites.collectAsState()
    val compact by viewModel.compactGrid.collectAsState()

    val movies: List<Movie> = remember(state.movies, directorName) {
        // В карточке фильма режиссёры могут быть строкой через запятую:
        // «Джо Руссо, Энтони Руссо». Сравниваем каждое имя по отдельности,
        // иначе страница режиссёра не находит ни одного фильма.
        val names = directorName
            .split(',')
            .map { it.trim().lowercase() }
            .filter { it.isNotEmpty() }
            .toSet()
        state.movies
            .filter { movie ->
                names.isNotEmpty() && movie.director
                    ?.split(',')
                    ?.any { it.trim().lowercase() in names } == true
            }
            .sortedWith(
                compareByDescending<Movie> { it.year?.toIntOrNull() ?: 0 }
                    .thenByDescending { it.rating ?: 0.0 },
            )
    }

    Box(Modifier.fillMaxSize().background(Bg)) {
        LazyVerticalGrid(
            columns = GridCells.Fixed(if (compact) compactColumns() else gridColumns()),
            modifier = Modifier.fillMaxSize().statusBarsPadding(),
            contentPadding = PaddingValues(
                start = if (compact) 10.dp else 16.dp,
                end = if (compact) 10.dp else 16.dp,
                top = 76.dp,
                bottom = 28.dp,
            ),
            horizontalArrangement = Arrangement.spacedBy(if (compact) 6.dp else 12.dp),
            verticalArrangement = Arrangement.spacedBy(if (compact) 6.dp else 20.dp),
        ) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .staggerReveal(index = 0, duration = 380),
                ) {
                    Text(
                        "РЕЖИССЁР",
                        style = AppText.meta.copy(letterSpacing = 1.4.sp),
                        color = Blue2,
                        modifier = Modifier.padding(top = 18.dp),
                    )
                    Text(
                        directorName,
                        style = AppText.h1.copy(fontSize = 21.sp),
                        color = White,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                    Text(
                        "${movies.size} ${filmsWord(movies.size)} В КАТАЛОГЕ",
                        style = AppText.meta,
                        color = Muted,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                }
            }

            if (movies.isEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    EmptyState("Фильмов этого режиссёра пока нет в каталоге.")
                }
            }

            itemsIndexed(movies, key = { _, movie -> movie.id }) { index, movie ->
                if (compact) {
                    CompactPoster(
                        movie = movie,
                        onClick = { onOpenMovie(movie.id) },
                        modifier = Modifier.staggerReveal(index = index % 12, offsetY = 10f),
                    )
                } else {
                    MovieCard(
                        movie = movie,
                        genreName = state.genreName(movie.genres.firstOrNull() ?: 0),
                        isFavorite = movie.id in favorites,
                        onClick = { onOpenMovie(movie.id) },
                        onToggleFavorite = { viewModel.toggleFavorite(movie.id) },
                        revealIndex = index % 10,
                    )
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
