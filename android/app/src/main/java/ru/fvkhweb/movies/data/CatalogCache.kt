package ru.fvkhweb.movies.data

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import ru.fvkhweb.movies.data.model.Award
import ru.fvkhweb.movies.data.model.BoxOffice
import ru.fvkhweb.movies.data.model.CastMember
import ru.fvkhweb.movies.data.model.Genre
import ru.fvkhweb.movies.data.model.Movie
import ru.fvkhweb.movies.data.model.MovieCollection
import ru.fvkhweb.movies.data.model.MovieLists
import ru.fvkhweb.movies.data.model.MovieSeries

/** База каталога без тяжёлых cast/people — ровно то, что нужно для старта. */
data class CatalogBase(
    val movies: List<Movie>,
    val genres: List<Genre>,
    val lists: MovieLists,
    val collections: List<MovieCollection>,
)

/**
 * Бинарный снимок базы каталога. JSON-файлы в filesDir/catalog остаются
 * источником правды (их читают и при отсутствии кэша), а кэш просто избавляет
 * холодный старт от разбора 21 МБ JSON: он привязан к сигнатуре
 * (размер + время изменения) всех четырёх файлов и при их обновлении
 * пересоздаётся. Если файл кэша битый или устаревший — тихо читаем JSON.
 */
class CatalogCache(private val dir: File) {
    private val file = File(dir, CACHE_NAME)
    private val tmp = File(dir, "$CACHE_NAME.tmp")

    fun signature(): String = buildString {
        for (name in SOURCE_FILES) {
            val source = File(dir, name)
            append(name).append(':').append(source.length()).append(':')
                .append(source.lastModified()).append(';')
        }
    }

    suspend fun read(): CatalogBase? {
        val expected = signature()
        return withContext(Dispatchers.IO) {
            runCatching {
                if (!file.exists()) return@runCatching null
                DataInputStream(BufferedInputStream(file.inputStream(), BUFFER_SIZE)).use { input ->
                    if (input.readInt() != MAGIC || input.readInt() != VERSION) {
                        return@runCatching null
                    }
                    if (input.readText() != expected) return@runCatching null
                    val movies = input.readMovies()
                    if (movies.isEmpty()) return@runCatching null
                    CatalogBase(
                        movies = movies,
                        genres = input.readGenres(),
                        lists = input.readLists(),
                        collections = input.readCollections(),
                    )
                }
            }.getOrNull()
        }
    }

    suspend fun write(signature: String, base: CatalogBase) {
        withContext(Dispatchers.IO) {
            runCatching {
                DataOutputStream(BufferedOutputStream(tmp.outputStream(), BUFFER_SIZE)).use { out ->
                    out.writeInt(MAGIC)
                    out.writeInt(VERSION)
                    out.writeText(signature)
                    out.writeMovies(base.movies)
                    out.writeGenres(base.genres)
                    out.writeLists(base.lists)
                    out.writeCollections(base.collections)
                }
                if (!tmp.renameTo(file)) {
                    tmp.copyTo(file, overwrite = true)
                    tmp.delete()
                }
            }.onFailure { tmp.delete() }
        }
    }

    private companion object {
        const val CACHE_NAME = "base.bin"
        const val MAGIC = 0x43415431 // CAT1
        /** Менять при изменении состава полей моделей или формата кэша. */
        const val VERSION = 1
        const val BUFFER_SIZE = 64 * 1024
        val SOURCE_FILES = listOf("movies.json", "genres.json", "lists.json", "collections.json")
    }
}

// --- Потоковые примитивы -------------------------------------------------

private fun DataOutputStream.writeText(value: String) {
    val bytes = value.toByteArray(Charsets.UTF_8)
    writeInt(bytes.size)
    write(bytes)
}

private fun DataOutputStream.writeOptText(value: String?) {
    if (value == null) {
        writeBoolean(false)
    } else {
        writeBoolean(true)
        writeText(value)
    }
}

private fun DataInputStream.readText(): String {
    val size = readInt()
    require(size >= 0) { "Отрицательная длина строки в кэше" }
    val bytes = ByteArray(size)
    readFully(bytes)
    return String(bytes, Charsets.UTF_8)
}

private fun DataInputStream.readOptText(): String? =
    if (readBoolean()) readText() else null

private fun DataOutputStream.writeOptInt(value: Int?) {
    if (value == null) {
        writeBoolean(false)
    } else {
        writeBoolean(true)
        writeInt(value)
    }
}

private fun DataInputStream.readOptInt(): Int? =
    if (readBoolean()) readInt() else null

private fun DataOutputStream.writeOptLong(value: Long?) {
    if (value == null) {
        writeBoolean(false)
    } else {
        writeBoolean(true)
        writeLong(value)
    }
}

private fun DataInputStream.readOptLong(): Long? =
    if (readBoolean()) readLong() else null

private fun DataOutputStream.writeOptDouble(value: Double?) {
    if (value == null) {
        writeBoolean(false)
    } else {
        writeBoolean(true)
        writeDouble(value)
    }
}

private fun DataInputStream.readOptDouble(): Double? =
    if (readBoolean()) readDouble() else null

private fun DataOutputStream.writeInts(values: List<Int>) {
    writeInt(values.size)
    for (value in values) writeInt(value)
}

private fun DataInputStream.readInts(): List<Int> {
    val count = readInt()
    require(count >= 0) { "Отрицательная длина списка в кэше" }
    val result = ArrayList<Int>(count)
    repeat(count) { result.add(readInt()) }
    return result
}

private fun DataOutputStream.writeLongs(values: List<Long>) {
    writeInt(values.size)
    for (value in values) writeLong(value)
}

private fun DataInputStream.readLongs(): List<Long> {
    val count = readInt()
    require(count >= 0) { "Отрицательная длина списка в кэше" }
    val result = ArrayList<Long>(count)
    repeat(count) { result.add(readLong()) }
    return result
}

private fun DataOutputStream.writeTexts(values: List<String>) {
    writeInt(values.size)
    for (value in values) writeText(value)
}

private fun DataInputStream.readTexts(): List<String> {
    val count = readInt()
    require(count >= 0) { "Отрицательная длина списка в кэше" }
    val result = ArrayList<String>(count)
    repeat(count) { result.add(readText()) }
    return result
}

// --- Movie ----------------------------------------------------------------

private fun DataOutputStream.writeMovie(movie: Movie) {
    writeLong(movie.id)
    writeText(movie.title)
    writeOptText(movie.originalTitle)
    writeOptText(movie.year)
    writeOptText(movie.releaseDate)
    writeOptText(movie.director)
    writeOptDouble(movie.rating)
    writeOptInt(movie.voteCount)
    writeOptDouble(movie.popularity)
    writeOptInt(movie.runtime)
    writeInts(movie.genres)
    writeTexts(movie.countries)
    writeOptText(movie.backdrop)
    writeOptText(movie.description)
    writeOptText(movie.descriptionEn)
    writeLongs(movie.similar)
    val series = movie.series
    if (series == null) {
        writeBoolean(false)
    } else {
        writeBoolean(true)
        writeInt(series.id)
        writeText(series.name)
    }
    writeOptText(movie.trailer)
    writeOptDouble(movie.kpRating)
    writeOptText(movie.frame)
    writeOptText(movie.poster)
    writeOptText(movie.posterFallback)
    writeTexts(movie.facts)
    val boxOffice = movie.boxOffice
    if (boxOffice == null) {
        writeBoolean(false)
    } else {
        writeBoolean(true)
        writeOptLong(boxOffice.budget)
        writeOptText(boxOffice.budgetCurrency)
        writeOptLong(boxOffice.world)
        writeOptText(boxOffice.worldCurrency)
        writeOptLong(boxOffice.usa)
        writeOptText(boxOffice.usaCurrency)
        writeOptLong(boxOffice.russia)
        writeOptText(boxOffice.russiaCurrency)
    }
    writeInt(movie.awards.size)
    for (award in movie.awards) {
        writeText(award.name)
        writeBoolean(award.win)
        writeOptInt(award.year)
        writeOptText(award.nomination)
    }
    writeInt(movie.cast.size)
    for (member in movie.cast) {
        writeOptLong(member.id)
        writeText(member.name)
        writeOptText(member.character)
        writeOptText(member.photo)
    }
    writeOptText(movie.source)
}

private fun DataInputStream.readMovie(): Movie {
    val id = readLong()
    val title = readText()
    val originalTitle = readOptText()
    val year = readOptText()
    val releaseDate = readOptText()
    val director = readOptText()
    val rating = readOptDouble()
    val voteCount = readOptInt()
    val popularity = readOptDouble()
    val runtime = readOptInt()
    val genres = readInts()
    val countries = readTexts()
    val backdrop = readOptText()
    val description = readOptText()
    val descriptionEn = readOptText()
    val similar = readLongs()
    val series = if (readBoolean()) {
        MovieSeries(id = readInt(), name = readText())
    } else {
        null
    }
    val trailer = readOptText()
    val kpRating = readOptDouble()
    val frame = readOptText()
    val poster = readOptText()
    val posterFallback = readOptText()
    val facts = readTexts()
    val boxOffice = if (readBoolean()) {
        BoxOffice(
            budget = readOptLong(),
            budgetCurrency = readOptText(),
            world = readOptLong(),
            worldCurrency = readOptText(),
            usa = readOptLong(),
            usaCurrency = readOptText(),
            russia = readOptLong(),
            russiaCurrency = readOptText(),
        )
    } else {
        null
    }
    val awardsCount = readInt()
    require(awardsCount >= 0) { "Отрицательная длина списка наград в кэше" }
    val awards = ArrayList<Award>(awardsCount)
    repeat(awardsCount) {
        awards.add(
            Award(
                name = readText(),
                win = readBoolean(),
                year = readOptInt(),
                nomination = readOptText(),
            ),
        )
    }
    val castCount = readInt()
    require(castCount >= 0) { "Отрицательная длина списка актёров в кэше" }
    val cast = ArrayList<CastMember>(castCount)
    repeat(castCount) {
        cast.add(
            CastMember(
                id = readOptLong(),
                name = readText(),
                character = readOptText(),
                photo = readOptText(),
            ),
        )
    }
    val source = readOptText()
    return Movie(
        id = id,
        title = title,
        originalTitle = originalTitle,
        year = year,
        releaseDate = releaseDate,
        director = director,
        rating = rating,
        voteCount = voteCount,
        popularity = popularity,
        runtime = runtime,
        genres = genres,
        countries = countries,
        backdrop = backdrop,
        description = description,
        descriptionEn = descriptionEn,
        similar = similar,
        series = series,
        trailer = trailer,
        kpRating = kpRating,
        frame = frame,
        poster = poster,
        posterFallback = posterFallback,
        facts = facts,
        boxOffice = boxOffice,
        awards = awards,
        cast = cast,
        source = source,
    )
}

private fun DataOutputStream.writeMovies(movies: List<Movie>) {
    writeInt(movies.size)
    for (movie in movies) writeMovie(movie)
}

private fun DataInputStream.readMovies(): List<Movie> {
    val count = readInt()
    require(count >= 0) { "Отрицательная длина каталога в кэше" }
    val result = ArrayList<Movie>(count)
    repeat(count) { result.add(readMovie()) }
    return result
}

// --- Genres / lists / collections ----------------------------------------

private fun DataOutputStream.writeGenres(genres: List<Genre>) {
    writeInt(genres.size)
    for (genre in genres) {
        writeInt(genre.id)
        writeText(genre.name)
    }
}

private fun DataInputStream.readGenres(): List<Genre> {
    val count = readInt()
    require(count >= 0) { "Отрицательная длина списка жанров в кэше" }
    val result = ArrayList<Genre>(count)
    repeat(count) { result.add(Genre(id = readInt(), name = readText())) }
    return result
}

private fun DataOutputStream.writeLists(lists: MovieLists) {
    writeLongs(lists.popular)
    writeLongs(lists.topRated)
    writeInt(lists.byGenre.size)
    for ((name, ids) in lists.byGenre) {
        writeText(name)
        writeLongs(ids)
    }
    writeLongs(lists.nowPlaying)
    writeLongs(lists.upcoming)
}

private fun DataInputStream.readLists(): MovieLists {
    val popular = readLongs()
    val topRated = readLongs()
    val byGenreCount = readInt()
    require(byGenreCount >= 0) { "Отрицательная длина списка жанровых подборок в кэше" }
    val byGenre = HashMap<String, List<Long>>(byGenreCount)
    repeat(byGenreCount) { byGenre[readText()] = readLongs() }
    val nowPlaying = readLongs()
    val upcoming = readLongs()
    return MovieLists(
        popular = popular,
        topRated = topRated,
        byGenre = byGenre,
        nowPlaying = nowPlaying,
        upcoming = upcoming,
    )
}

private fun DataOutputStream.writeCollections(collections: List<MovieCollection>) {
    writeInt(collections.size)
    for (collection in collections) {
        writeText(collection.id)
        writeText(collection.title)
        writeOptText(collection.source)
        writeInt(collection.total)
        writeLongs(collection.items)
    }
}

private fun DataInputStream.readCollections(): List<MovieCollection> {
    val count = readInt()
    require(count >= 0) { "Отрицательная длина списка подборок в кэше" }
    val result = ArrayList<MovieCollection>(count)
    repeat(count) {
        result.add(
            MovieCollection(
                id = readText(),
                title = readText(),
                source = readOptText(),
                total = readInt(),
                items = readLongs(),
            ),
        )
    }
    return result
}
