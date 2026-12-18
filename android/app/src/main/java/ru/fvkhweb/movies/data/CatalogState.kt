package ru.fvkhweb.movies.data

import ru.fvkhweb.movies.data.model.CastMember
import ru.fvkhweb.movies.data.model.Genre
import ru.fvkhweb.movies.data.model.Movie
import ru.fvkhweb.movies.data.model.MovieCollection
import ru.fvkhweb.movies.data.model.MovieLists
import ru.fvkhweb.movies.data.model.Person

/**
 * Индексы (moviesById и т.п.) строятся один раз при загрузке данных и переносятся
 * через copy(): обновление флагов refreshing/offline не пересобирает карты на главном потоке.
 */
data class CatalogState(
    val loading: Boolean = true,
    val refreshing: Boolean = false,
    val offline: Boolean = false,
    val error: String? = null,
    val movies: List<Movie> = emptyList(),
    val moviesById: Map<Long, Movie> = emptyMap(),
    val genres: List<Genre> = emptyList(),
    val genresById: Map<Int, Genre> = emptyMap(),
    val lists: MovieLists = MovieLists(),
    val cast: Map<String, List<CastMember>> = emptyMap(),
    val castLoading: Boolean = false,
    val people: List<Person> = emptyList(),
    val peopleByName: Map<String, Person> = emptyMap(),
    val peopleLoading: Boolean = false,
    val collections: List<MovieCollection> = emptyList(),
    val updatedAt: Long = 0L,
) {
    fun genreName(id: Int): String =
        genresById[id]?.name?.replaceFirstChar { it.uppercase() } ?: ""

    fun castOf(movieId: Long): List<CastMember> = cast[movieId.toString()].orEmpty()

    fun personByName(name: String): Person? = peopleByName[name.lowercase()]

    val hasData: Boolean get() = movies.isNotEmpty()
}
