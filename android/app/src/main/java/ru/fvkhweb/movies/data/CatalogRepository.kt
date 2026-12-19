package ru.fvkhweb.movies.data

import android.content.Context
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import ru.fvkhweb.movies.data.model.CastMember
import ru.fvkhweb.movies.data.model.CollectionsFile
import ru.fvkhweb.movies.data.model.Genre
import ru.fvkhweb.movies.data.model.Movie
import ru.fvkhweb.movies.data.model.MovieLists
import ru.fvkhweb.movies.data.model.Person
import ru.fvkhweb.movies.data.model.withUniqueIds

/**
 * Каталог: сначала мгновенно отдаём локальный снимок данных, затем тихо
 * обновляем его с GitHub Pages. Сеть недоступна — приложение работает на кэше.
 *
 * Тяжёлые файлы актёров и людей разбираются в фоне после отдачи первого экрана
 * (карточка фильма, поиск по людям уже готовы), а не на главном пути запуска.
 */
class CatalogRepository(
    context: Context,
    private val api: CatalogApi,
) {
    private companion object {
        /** Каталог в фоне обновляется утром и вечером; копия живёт полсуток. */
        const val STALE_AFTER_MS = 12L * 60 * 60 * 1000
    }
    private val dir = File(context.filesDir, "catalog").apply { mkdirs() }
    private val cache = CatalogCache(dir)
    private val mutex = Mutex()
    private val extrasMutex = Mutex()
    private var started = false

    private val _state = MutableStateFlow(CatalogState())
    val state: StateFlow<CatalogState> = _state.asStateFlow()

    suspend fun start() {
        if (started) return
        started = true

        var snapshot: CatalogState? = null
        val cached = cache.read()
        if (cached != null) {
            // Бинарный кэш читается за доли секунды — сразу показываем каталог.
            val movies = cached.movies.distinctBy { movie -> movie.id }
            val genres = cached.genres.distinctBy { genre -> genre.id }
            val lists = cached.lists.withUniqueIds()
            val moviesById = withContext(Dispatchers.Default) {
                movies.associateBy { movie -> movie.id }
            }
            val genresById = withContext(Dispatchers.Default) {
                genres.associateBy { genre -> genre.id }
            }
            snapshot = CatalogState(
                loading = false,
                movies = movies,
                moviesById = moviesById,
                genres = genres,
                genresById = genresById,
                lists = lists,
                collections = cached.collections.distinctBy { collection -> collection.id },
                updatedAt = File(dir, "movies.json").lastModified(),
            )
            _state.value = snapshot
        } else {
            val parsed = readBaseSnapshot()
            if (parsed != null) {
                snapshot = parsed.first
                // Сразу показываем локальную копию — без сети и без спиннера.
                _state.value = snapshot.copy(loading = false, refreshing = false)
                // Состояние уже отдано в UI; запись кэша идёт после его отрисовки.
                cache.write(parsed.second, snapshot.toBase())
            }
        }
        // Сеть дёргаем только если копии нет или она старше половины суток:
        // фоновое обновление и так делает каталог свежим дважды в день.
        // Снимок уже показан на экране, поэтому догрузка идёт следом и не
        // задерживает первый экран; тяжёлые cast/people не читались из снимка.
        val stale = snapshot == null ||
            System.currentTimeMillis() - snapshot.updatedAt > STALE_AFTER_MS
        if (stale) refresh()
    }

    suspend fun refresh(withExtras: Boolean = true) {
        val signatureBefore = cache.signature()
        val baseLoaded = mutex.withLock {
            _state.update { it.copy(refreshing = true) }

            try {
                val current = _state.value
                // decode выполняется до записи: битый ответ с кодом 200
                // не затрёт хороший локальный снимок.
                val movies = fetchDecoded(
                    "data/movies.json",
                    "movies.json",
                    fallback = current.movies.takeIf { it.isNotEmpty() },
                ) {
                    api.decode<List<Movie>>(it)
                }.distinctBy { movie -> movie.id }
                val genres = fetchDecoded(
                    "data/genres.json",
                    "genres.json",
                    fallback = current.genres.takeIf { it.isNotEmpty() },
                ) {
                    api.decode<List<Genre>>(it)
                }.distinctBy { genre -> genre.id }
                val lists = fetchDecoded("data/lists.json", "lists.json") {
                    api.decode<MovieLists>(it)
                }.withUniqueIds()
                val collectionsFile = fetchDecoded(
                    "data/collections.json",
                    "collections.json",
                    fallback = current.collections
                        .takeIf { it.isNotEmpty() }
                        ?.let { CollectionsFile(collections = it) },
                ) {
                    api.decode<CollectionsFile>(it)
                }

                if (movies.isEmpty()) error("Каталог пуст")
                val moviesById = withContext(Dispatchers.Default) {
                    movies.associateBy { movie -> movie.id }
                }
                val genresById = withContext(Dispatchers.Default) {
                    genres.associateBy { genre -> genre.id }
                }

                _state.update {
                    it.copy(
                        loading = false,
                        refreshing = false,
                        error = null,
                        movies = movies,
                        moviesById = moviesById,
                        genres = genres,
                        genresById = genresById,
                        lists = lists,
                        collections = collectionsFile.collections.distinctBy { collection -> collection.id },
                        updatedAt = System.currentTimeMillis(),
                        offline = false,
                    )
                }
                true
            } catch (e: Exception) {
                _state.update {
                    it.copy(
                        loading = false,
                        refreshing = false,
                        offline = true,
                        error = if (it.movies.isEmpty()) humanError(e) else null,
                    )
                }
                false
            }
        }

        // Тяжёлые файлы обновляем после снятия индикатора «Обновление каталога…».
        if (baseLoaded) {
            val signatureAfter = cache.signature()
            if (signatureAfter != signatureBefore) {
                cache.write(signatureAfter, _state.value.toBase())
            }
        }
        if (baseLoaded && withExtras) {
            extrasMutex.withLock { loadExtrasLocked() }
        }
    }

    private fun CatalogState.toBase() = CatalogBase(
        movies = movies,
        genres = genres,
        lists = lists,
        collections = collections,
    )

    /** Актёры нужны на карточке фильма; обычно уже прогреты фоном после запуска. */
    suspend fun ensureCast() {
        if (_state.value.cast.isNotEmpty() || _state.value.castLoading) return
        _state.update { it.copy(castLoading = true) }
        try {
            extrasMutex.withLock {
                if (_state.value.cast.isNotEmpty()) return@withLock
                val loaded = readLocalCast()
                    ?: fetchDecoded("data/cast.json", "cast.json") {
                        api.decode<Map<String, List<CastMember>>>(it)
                    }
                _state.update { it.copy(cast = loaded) }
            }
        } catch (_: Exception) {
            // Оставляем пустым: повторим при следующем открытии карточки.
        } finally {
            _state.update { it.copy(castLoading = false) }
        }
    }

    /** Люди (актёры и режиссёры) нужны для поиска и страниц персон. */
    suspend fun ensurePeople() {
        if (_state.value.people.isNotEmpty() || _state.value.peopleLoading) return
        _state.update { it.copy(peopleLoading = true) }
        try {
            extrasMutex.withLock {
                if (_state.value.people.isNotEmpty()) return@withLock
                val people = readLocalPeople()
                    ?: fetchDecoded("data/people.json", "people.json") {
                        api.decode<List<Person>>(it)
                    }
                val byName = withContext(Dispatchers.Default) {
                    people.associateBy { person -> person.name.lowercase() }
                }
                _state.update {
                    it.copy(
                        people = people,
                        peopleByName = byName,
                    )
                }
            }
        } catch (_: Exception) {
            // Оставляем пустым: повторим при следующем поиске/переходе.
        } finally {
            _state.update { it.copy(peopleLoading = false) }
        }
    }

    private suspend fun readLocalCast(): Map<String, List<CastMember>>? {
        val text = withContext(Dispatchers.IO) {
            File(dir, "cast.json").takeIf { it.exists() }?.readText()
        } ?: return null
        return withContext(Dispatchers.Default) {
            runCatching { api.decode<Map<String, List<CastMember>>>(text) }.getOrNull()
        }
    }

    private suspend fun readLocalPeople(): List<Person>? {
        val text = withContext(Dispatchers.IO) {
            File(dir, "people.json").takeIf { it.exists() }?.readText()
        } ?: return null
        return withContext(Dispatchers.Default) {
            runCatching { api.decode<List<Person>>(text) }.getOrNull()
        }
    }

    private suspend fun loadExtrasLocked() {
        // cast и people тяжёлые (18 МБ JSON): обновляем их только после базы.
        // collections.json уже пришёл вместе с базовым обновлением выше.
        runCatching {
            val current = _state.value
            val cast = fetchDecoded(
                "data/cast.json",
                "cast.json",
                fallback = current.cast.takeIf { it.isNotEmpty() },
            ) {
                api.decode<Map<String, List<CastMember>>>(it)
            }
            _state.update { it.copy(cast = cast) }
        }
        runCatching {
            val current = _state.value
            val people = fetchDecoded(
                "data/people.json",
                "people.json",
                fallback = current.people.takeIf { it.isNotEmpty() },
            ) {
                api.decode<List<Person>>(it)
            }
            val byName = withContext(Dispatchers.Default) {
                people.associateBy { person -> person.name.lowercase() }
            }
            _state.update { it.copy(people = people, peopleByName = byName) }
        }
    }

    /**
     * Условный запрос: при 304 берём уже загруженное значение (или декодируем
     * локальный снимок), при 200 — сначала декодируем в фоне и только потом
     * атомарно пишем файл.
     */
    private suspend fun <T> fetchDecoded(
        path: String,
        fileName: String,
        conditional: Boolean = true,
        fallback: T? = null,
        decode: (String) -> T,
    ): T {
        val meta = if (conditional) readMeta(fileName) else null
        val response = api.fetch(path, meta?.first, meta?.second)

        if (response.notModified) {
            if (fallback != null) return fallback
            val cached = withContext(Dispatchers.IO) {
                File(dir, fileName).takeIf { it.exists() }?.readText()
            }
            if (cached != null) {
                try {
                    return withContext(Dispatchers.Default) { decode(cached) }
                } catch (_: Exception) {
                    // Битый снимок: сбрасываем валидаторы и качаем заново
                }
            }
            if (!conditional) error("Сервер вернул 304 без локального снимка")
            deleteMeta(fileName)
            withContext(Dispatchers.IO) { File(dir, fileName).delete() }
            return fetchDecoded(path, fileName, conditional = false, fallback = null, decode = decode)
        }

        val text = response.text ?: error("Пустой ответ сервера")
        val value = withContext(Dispatchers.Default) { decode(text) }
        writeAtomic(fileName, text)
        writeMeta(fileName, response.etag, response.lastModified)
        return value
    }

    private suspend fun writeAtomic(fileName: String, text: String) = withContext(Dispatchers.IO) {
        val tmp = File(dir, "$fileName.tmp")
        tmp.writeText(text)
        val dst = File(dir, fileName)
        try {
            java.nio.file.Files.move(
                tmp.toPath(),
                dst.toPath(),
                java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                java.nio.file.StandardCopyOption.ATOMIC_MOVE,
            )
        } catch (_: Exception) {
            tmp.copyTo(dst, overwrite = true)
            tmp.delete()
        }
    }

    private suspend fun readMeta(fileName: String): Pair<String?, String?>? =
        withContext(Dispatchers.IO) {
            val file = File(dir, "$fileName.meta")
            if (!file.exists()) return@withContext null
            val lines = runCatching { file.readLines() }.getOrDefault(emptyList())
            val etag = lines.getOrNull(0)?.takeIf { it.isNotBlank() }
            val lastModified = lines.getOrNull(1)?.takeIf { it.isNotBlank() }
            if (etag == null && lastModified == null) null else etag to lastModified
        }

    private suspend fun writeMeta(fileName: String, etag: String?, lastModified: String?) =
        withContext(Dispatchers.IO) {
            val file = File(dir, "$fileName.meta")
            if (etag.isNullOrBlank() && lastModified.isNullOrBlank()) {
                file.delete()
            } else {
                file.writeText("${etag.orEmpty()}\n${lastModified.orEmpty()}")
            }
        }

    private suspend fun deleteMeta(fileName: String) = withContext(Dispatchers.IO) {
        File(dir, "$fileName.meta").delete()
    }

    /**
     * Быстрый снимок только с базой каталога (фильмы, жанры, подборки).
     * cast/people не читаем: это 18 МБ JSON и секунды разбора на главном пути запуска.
     */
    private suspend fun readBaseSnapshot(): Pair<CatalogState, String>? {
        val texts = withContext(Dispatchers.IO) {
            val moviesFile = File(dir, "movies.json")
            if (!moviesFile.exists()) return@withContext null
            val signature = cache.signature()
            SnapshotTexts(
                movies = moviesFile.readText(),
                genres = File(dir, "genres.json").takeIf { it.exists() }?.readText(),
                lists = File(dir, "lists.json").takeIf { it.exists() }?.readText(),
                collections = File(dir, "collections.json").takeIf { it.exists() }?.readText(),
                updatedAt = moviesFile.lastModified(),
                signature = signature,
            )
        } ?: return null

        return withContext(Dispatchers.Default) {
            runCatching {
                val movies = api.decode<List<Movie>>(texts.movies).distinctBy { movie -> movie.id }
                if (movies.isEmpty()) return@runCatching null
                val genres = texts.genres?.let { api.decode<List<Genre>>(it) }
                    .orEmpty()
                    .distinctBy { genre -> genre.id }
                val lists = (texts.lists?.let { api.decode<MovieLists>(it) } ?: MovieLists())
                    .withUniqueIds()
                val collections = texts.collections
                    ?.let { api.decode<CollectionsFile>(it).collections }
                    .orEmpty()
                    .distinctBy { collection -> collection.id }
                CatalogState(
                    loading = false,
                    movies = movies,
                    moviesById = movies.associateBy { movie -> movie.id },
                    genres = genres,
                    genresById = genres.associateBy { genre -> genre.id },
                    lists = lists,
                    collections = collections,
                    updatedAt = texts.updatedAt,
                ) to texts.signature
            }.getOrNull()
        }
    }

    private data class SnapshotTexts(
        val movies: String,
        val genres: String?,
        val lists: String?,
        val collections: String?,
        val updatedAt: Long,
        val signature: String,
    )

    private fun humanError(e: Exception): String {
        val raw = e.message.orEmpty()
        return when {
            raw.contains("Unable to resolve host", true) ||
                raw.contains("timed out", true) ||
                raw.contains("timeout", true) -> "Нет соединения с интернетом. Проверьте сеть и повторите."
            else -> "Не удалось загрузить каталог. Попробуйте ещё раз."
        }
    }
}
