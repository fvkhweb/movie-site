package ru.fvkhweb.movies.data

import java.time.LocalDate
import java.util.Random
import kotlin.math.abs
import kotlin.math.pow
import ru.fvkhweb.movies.data.model.Movie

/**
 * «Для вас»: умная лента рекомендаций.
 *
 * Профиль вкуса собирается из всего, что человек уже сделал в приложении:
 * выбранных жанров и десятилетий, избранного, «просмотрено», собственных
 * подборок, понравившихся чужих подборок и журнала действий [UserSignal] —
 * открытий карточек, трейлеров, «поделиться», свайпов вправо/влево,
 * добавлений в коллекции.
 *
 * Каждое действие имеет вес и время. Вес затухает с возрастом события
 * (половина за 14 дней): свежие интересы важнее того, что было месяц назад,
 * поэтому лента следует за текущими предпочтениями. Сумма сигналов
 * нормируется, чтобы длинный журнал не «разгонял» оценки.
 *
 * По профилю каждый фильм получает оценку: совпадение жанров, режиссёров,
 * актёров, стран, десятилетия и похожих фильмов. Уже добавленное в избранное,
 * просмотренное и пропущенное исключается; соседние карточки не повторяют
 * жанр и режиссёра. Небольшая случайная добавка (зависит от дня и соли
 * обновления) перемешивает близкие по оценке фильмы, поэтому лента не
 * «застывает».
 */
object ForYouEngine {

    /** За сколько дней вес действия падает вдвое. */
    private const val HALF_LIFE_DAYS = 14.0
    private const val DAY_MS = 86_400_000.0

    fun build(
        state: CatalogState,
        taste: Taste,
        favorites: Set<Long>,
        watched: Set<Long>,
        feed: List<FeedCollection>,
        likedIds: Set<String>,
        collections: List<UserCollection>,
        skipped: Set<Long> = emptySet(),
        salt: Int = 0,
        limit: Int = 80,
        signals: List<UserSignal> = emptyList(),
        now: Long = System.currentTimeMillis(),
    ): List<Movie> {
        val byId = state.moviesById
        val seedIds = LinkedHashSet<Long>()
        seedIds.addAll(favorites)
        seedIds.addAll(watched)
        collections.forEach { seedIds.addAll(it.movieIds) }
        feed.filter { it.id in likedIds }.forEach { seedIds.addAll(it.movieIds) }
        val seeds = seedIds.mapNotNull { byId[it] }

        val genreWeight = HashMap<Int, Double>()
        val directorWeight = HashMap<String, Double>()
        val countryWeight = HashMap<String, Double>()
        val actorWeight = HashMap<String, Double>()
        val decadeWeight = HashMap<Int, Double>()
        val similarWeight = HashMap<Long, Double>()

        taste.genres.forEach { genre -> genreWeight[genre] = (genreWeight[genre] ?: 0.0) + 3.0 }
        seeds.forEach { movie ->
            val weight = if (movie.id in favorites) 2.2 else 1.2
            addMovieFeatures(
                movie = movie,
                weight = weight,
                genreWeight = genreWeight,
                directorWeight = directorWeight,
                countryWeight = countryWeight,
                actorWeight = actorWeight,
                decadeWeight = decadeWeight,
            )
            movie.similar.forEach { id ->
                similarWeight[id] = (similarWeight[id] ?: 0.0) + 1.5
            }
        }

        // Журнал действий: свежие важнее старых, суммарный вес нормируется.
        val freshSignals = signals.filter { now - it.at <= MAX_SIGNAL_AGE_MS }
        val decayed = freshSignals.map { signal ->
            val ageDays = ((now - signal.at).coerceAtLeast(0L)) / DAY_MS
            val decay = 0.5.pow(ageDays / HALF_LIFE_DAYS).coerceAtLeast(MIN_DECAY)
            signal to signal.kind.weight * decay
        }
        val totalWeight = decayed.sumOf { abs(it.second) }
        val scale = 1.0 / (1.0 + totalWeight * 0.12)
        decayed.forEach { (signal, rawWeight) ->
            val movie = byId[signal.movieId] ?: return@forEach
            val weight = rawWeight * scale
            addMovieFeatures(
                movie = movie,
                weight = weight,
                genreWeight = genreWeight,
                directorWeight = directorWeight,
                countryWeight = countryWeight,
                actorWeight = actorWeight,
                decadeWeight = decadeWeight,
            )
            if (weight > 0.0) {
                // Понравившийся фильм тянет за собой похожие.
                val pull = weight * 0.8
                movie.similar.forEach { id ->
                    similarWeight[id] = (similarWeight[id] ?: 0.0) + pull
                }
            }
        }

        // Пропуск — мягкий минус: жанры и режиссёры пропущенных фильмов
        // немного теряют в весе, а сами фильмы в ленту не возвращаются.
        if (skipped.isNotEmpty()) {
            val skippedMovies = skipped.mapNotNull { byId[it] }
            skippedMovies.forEach { movie ->
                movie.genres.forEach { genre ->
                    genreWeight[genre] = (genreWeight[genre] ?: 0.0) - 0.9
                }
                movie.directorParts.forEach { name ->
                    directorWeight[name] = (directorWeight[name] ?: 0.0) - 0.7
                }
            }
        }

        val hasSignalProfile = decayed.any { it.second > 0.0 }
        val hasProfile = taste.hasAny || seeds.isNotEmpty() || hasSignalProfile
        val random = Random(salt.toLong() * 7919L + LocalDate.now().toEpochDay())

        val candidates = ArrayList<Pair<Movie, Double>>()
        state.movies.forEach { movie ->
            if (movie.source == "kp") return@forEach
            if (movie.id in favorites || movie.id in watched) return@forEach
            if (movie.id in skipped) return@forEach
            if (movie.title.isBlank()) return@forEach
            if (Movie.isFarUpcoming(movie.releaseDate)) return@forEach

            var score = movie.weightedRating * 1.4
            if (hasProfile) {
                score += movie.genres.sumOf { genreWeight[it] ?: 0.0 }
                score += movie.directorParts.sumOf { (directorWeight[it] ?: 0.0) } * 1.6
                score += movie.countries.sumOf { countryWeight[it] ?: 0.0 }
                score += castNames(state, movie).sumOf { (actorWeight[it] ?: 0.0) } * 0.9
                score += (similarWeight[movie.id] ?: 0.0)
                score += (decadeWeight[decadeOf(movie)] ?: 0.0) * 0.8
                score += (movie.popularity ?: 0.0).coerceAtMost(150.0) * 0.02
                if (taste.decades.isNotEmpty()) {
                    val year = movie.year?.toIntOrNull()
                    val inDecade = year != null && taste.decades.any { d ->
                        if (d == 0) year < 1990 else year in d..(d + 9)
                    }
                    score += if (inDecade) 1.5 else -2.0
                }
            } else {
                // Совсем нет истории: сильная популярная классика, но в разном порядке.
                score = movie.weightedRating * 1.5 +
                    (movie.popularity ?: 0.0).coerceAtMost(150.0) * 0.05
            }
            // Слабые фильмы не поднимаем наверх только за жанр.
            if ((movie.rating ?: 0.0) > 0.0 && movie.weightedRating < 5.6) score -= 1.6
            score += random.nextDouble() * 0.8
            candidates.add(movie to score)
        }
        candidates.sortByDescending { it.second }

        // Разнообразие: не ставим подряд фильмы одного жанра и режиссёра.
        val pool = candidates.take((limit * 6).coerceAtMost(480)).toMutableList()
        val deck = ArrayList<Movie>(limit)
        while (deck.size < limit && pool.isNotEmpty()) {
            val recent = deck.takeLast(4)
            val recentGenres = recent.flatMap { it.genres }.toSet()
            val recentDirectors = recent.flatMap { it.directorParts }.toSet()
            var bestIndex = 0
            var bestScore = Double.NEGATIVE_INFINITY
            val window = minOf(pool.size, 70)
            for (i in 0 until window) {
                val (movie, base) = pool[i]
                var adjusted = base
                if (movie.genres.any { it in recentGenres }) adjusted -= 1.4
                if (movie.directorParts.any { it in recentDirectors }) adjusted -= 2.2
                if (adjusted > bestScore) {
                    bestScore = adjusted
                    bestIndex = i
                }
            }
            deck.add(pool.removeAt(bestIndex).first)
        }
        return deck
    }

    /** Насколько профиль уже накоплен: нужен, чтобы выбрать текст уведомления. */
    fun hasProfile(
        taste: Taste,
        favorites: Set<Long>,
        watched: Set<Long>,
        signals: List<UserSignal>,
        now: Long = System.currentTimeMillis(),
    ): Boolean = taste.hasAny || favorites.isNotEmpty() || watched.isNotEmpty() ||
        signals.any { it.kind.weight > 0 && it.at > 0 && now - it.at <= MAX_SIGNAL_AGE_MS }

    private fun addMovieFeatures(
        movie: Movie,
        weight: Double,
        genreWeight: HashMap<Int, Double>,
        directorWeight: HashMap<String, Double>,
        countryWeight: HashMap<String, Double>,
        actorWeight: HashMap<String, Double>,
        decadeWeight: HashMap<Int, Double>,
    ) {
        movie.genres.forEach { genre ->
            genreWeight[genre] = (genreWeight[genre] ?: 0.0) + weight
        }
        movie.directorParts.forEach { name ->
            directorWeight[name] = (directorWeight[name] ?: 0.0) + weight * 1.1
        }
        movie.countries.forEach { country ->
            countryWeight[country] = (countryWeight[country] ?: 0.0) + weight * 0.4
        }
        movie.cast.take(3).forEach { member ->
            val name = member.name.trim().lowercase()
            if (name.isNotEmpty()) {
                actorWeight[name] = (actorWeight[name] ?: 0.0) + weight * 0.5
            }
        }
        val decade = decadeOf(movie)
        if (decade >= 0) {
            decadeWeight[decade] = (decadeWeight[decade] ?: 0.0) + weight
        }
    }

    private fun castNames(state: CatalogState, movie: Movie): List<String> {
        val fromState = state.castOf(movie.id).take(3).map { it.name.trim().lowercase() }
        if (fromState.isNotEmpty()) return fromState
        return movie.cast.take(3).map { it.name.trim().lowercase() }.filter { it.isNotEmpty() }
    }

    private fun decadeOf(movie: Movie): Int {
        val year = movie.year?.toIntOrNull() ?: return -1
        return if (year < 1990) 0 else (year / 10) * 10
    }

    private val Movie.directorParts: List<String>
        get() = director
            ?.split(',')
            ?.map { it.trim().lowercase() }
            ?.filter { it.isNotEmpty() }
            .orEmpty()

    /** Действия старше 60 дней в профиль не попадают. */
    private const val MAX_SIGNAL_AGE_MS = 60.0 * DAY_MS
    private const val MIN_DECAY = 0.06
}
