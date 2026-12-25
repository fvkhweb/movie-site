package ru.fvkhweb.movies.data

import java.time.LocalDate
import java.util.Random
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.pow
import ru.fvkhweb.movies.data.model.Movie

/**
 * «Для вас»: умная лента рекомендаций.
 *
 * Профиль вкуса собирается из всего, что человек уже сделал в приложении:
 * выбранных жанров и десятилетий, избранного, «просмотрено», собственных
 * подборок, понравившихся чужих подборок и журнала действий [UserSignal] —
 * открытий карточек, трейлеров, «поделиться», свайпов вправо/влево,
 * «Не интересно», пролистываний и добавлений в коллекции.
 *
 * Каждое действие имеет вес и время. Вес затухает с возрастом события
 * (половина за 14 дней): свежие интересы важнее того, что было месяц назад,
 * поэтому лента следует за текущими предпочтениями. Вес одного фильма
 * ограничен сверху, чтобы десяток открытий одной карточки не перевесил
 * осознанный выбор.
 *
 * По профилю каждый фильм получает оценку: совпадение жанров, режиссёров,
 * актёров, стран, десятилетия и похожих фильмов. Негативные сигналы
 * работают зеркально: и сам фильм, и его похожие опускаются внизу.
 * Уже добавленное в избранное, просмотренное, пропущенное и скрытое
 * исключается; недавно показанные карточки получают штраф. При сборке
 * колоды разводятся подряд идущие жанры, режиссёры, серии, актёры,
 * страны и мультфильмы/документалки. Небольшая случайная добавка
 * (зависит от дня и соли обновления) перемешивает близкие по оценке фильмы,
 * поэтому лента не «застывает».
 */
object ForYouEngine {

    /** За сколько дней вес действия падает вдвое. */
    private const val HALF_LIFE_DAYS = 14.0
    private const val DAY_MS = 86_400_000.0

    /** Не больше стольких единиц суммарного сигнала от одного фильма. */
    private const val MAX_MOVIE_SIGNAL = 5.0

    /** Жанры, которые нельзя смешивать с игровым кино без явного запроса. */
    private const val ANIMATION_GENRE = 16
    private const val DOCUMENTARY_GENRE = 99

    /** Действия старше 60 дней в профиль не попадают. */
    private const val MAX_SIGNAL_AGE_MS = 60.0 * DAY_MS
    private const val MIN_DECAY = 0.06

    /** Сколько дней помним показ карточки при расчёте штрафа. */
    private const val SHOWN_DAYS = 30L

    fun build(
        state: CatalogState,
        taste: Taste,
        favorites: Set<Long>,
        watched: Set<Long>,
        feed: List<FeedCollection>,
        likedIds: Set<String>,
        collections: List<UserCollection>,
        skipped: Set<Long> = emptySet(),
        disliked: Set<Long> = emptySet(),
        shown: Map<Long, Long> = emptyMap(),
        today: Long = LocalDate.now().toEpochDay(),
        salt: Int = 0,
        limit: Int = 80,
        signals: List<UserSignal> = emptyList(),
        now: Long = System.currentTimeMillis(),
    ): List<Movie> {
        val byId = state.moviesById

        // Семена профиля с разным весом: избранное важнее подборок,
        // просмотренное — тоже сильный положительный сигнал.
        val seedWeights = LinkedHashMap<Long, Double>()
        fun addSeed(movieId: Long, weight: Double) {
            seedWeights[movieId] = maxOf(seedWeights[movieId] ?: 0.0, weight)
        }
        favorites.forEach { addSeed(it, 2.4) }
        watched.forEach { addSeed(it, 2.0) }
        collections.forEach { collection -> collection.movieIds.forEach { addSeed(it, 1.3) } }
        feed.filter { it.id in likedIds }.forEach { collection ->
            collection.movieIds.forEach { addSeed(it, 1.2) }
        }
        val seeds = seedWeights.entries.mapNotNull { (id, weight) ->
            byId[id]?.let { it to weight }
        }

        val genreWeight = HashMap<Int, Double>()
        val directorWeight = HashMap<String, Double>()
        val countryWeight = HashMap<String, Double>()
        val actorWeight = HashMap<String, Double>()
        val decadeWeight = HashMap<Int, Double>()
        val similarWeight = HashMap<Long, Double>()

        // Много выбранных жанров не должно размывать профиль: общая масса
        // ограничена, но каждый жанр остаётся заметным.
        if (taste.genres.isNotEmpty()) {
            val tasteGenreWeight = min(3.0, 12.0 / taste.genres.size)
            taste.genres.forEach { genre ->
                genreWeight[genre] = (genreWeight[genre] ?: 0.0) + tasteGenreWeight
            }
        }
        seeds.forEach { (movie, weight) ->
            addMovieFeatures(
                movie = movie,
                weight = weight,
                state = state,
                genreWeight = genreWeight,
                directorWeight = directorWeight,
                countryWeight = countryWeight,
                actorWeight = actorWeight,
                decadeWeight = decadeWeight,
            )
            movie.similar.forEach { id ->
                similarWeight[id] = (similarWeight[id] ?: 0.0) + weight * 0.9
            }
        }

        // Журнал действий: свежие важнее старых, сумма сигналов одного
        // фильма ограничена, общий масштаб мягко нормируется.
        val freshSignals = signals.filter {
            it.at > 0 && now - it.at <= MAX_SIGNAL_AGE_MS
        }
        val perMovieSignal = HashMap<Long, Double>()
        freshSignals.forEach { signal ->
            val ageDays = ((now - signal.at).coerceAtLeast(0L)) / DAY_MS
            val decay = 0.5.pow(ageDays / HALF_LIFE_DAYS).coerceAtLeast(MIN_DECAY)
            val value = signal.kind.weight * decay
            perMovieSignal[signal.movieId] = (perMovieSignal[signal.movieId] ?: 0.0) + value
        }
        val totalWeight = perMovieSignal.values.sumOf { abs(it) }
        val scale = (1.0 / (1.0 + totalWeight * 0.04)).coerceAtLeast(0.35)
        perMovieSignal.forEach { (movieId, rawWeight) ->
            val movie = byId[movieId] ?: return@forEach
            val weight = rawWeight.coerceIn(-MAX_MOVIE_SIGNAL, MAX_MOVIE_SIGNAL) * scale
            if (weight == 0.0) return@forEach
            addMovieFeatures(
                movie = movie,
                weight = weight,
                state = state,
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
            } else {
                // Не понравившийся — мягко опускает и похожие на него.
                val push = weight * 0.45
                movie.similar.forEach { id ->
                    similarWeight[id] = (similarWeight[id] ?: 0.0) + push
                }
            }
        }

        // Активный пропуск — мягкий минус: жанры и режиссёры теряют немного веса.
        if (skipped.isNotEmpty()) {
            skipped.mapNotNull { byId[it] }.forEach { movie ->
                movie.genres.forEach { genre ->
                    genreWeight[genre] = (genreWeight[genre] ?: 0.0) - 0.6
                }
                movie.directorParts.forEach { name ->
                    directorWeight[name] = (directorWeight[name] ?: 0.0) - 0.5
                }
            }
        }

        // «Не интересно» — осознанный отказ: заметно опускаем жанры,
        // режиссёров, страны и похожие фильмы.
        if (disliked.isNotEmpty()) {
            disliked.mapNotNull { byId[it] }.forEach { movie ->
                movie.genres.forEach { genre ->
                    genreWeight[genre] = (genreWeight[genre] ?: 0.0) - 1.6
                }
                movie.directorParts.forEach { name ->
                    directorWeight[name] = (directorWeight[name] ?: 0.0) - 1.3
                }
                movie.countries.forEach { country ->
                    countryWeight[country] = (countryWeight[country] ?: 0.0) - 0.4
                }
                movie.similar.forEach { id ->
                    similarWeight[id] = (similarWeight[id] ?: 0.0) - 0.8
                }
            }
        }

        val hasSignalProfile = perMovieSignal.values.any { it > 0.0 }
        val hasProfile = taste.hasAny || seeds.isNotEmpty() || hasSignalProfile

        // Насколько профиль склонен к мультфильмам и документалкам.
        // Если явного интереса нет, не смешиваем их с игровым кино без нужды.
        val positiveGenreMass = genreWeight.values.sumOf { maxOf(it, 0.0) }
        val animationBias = biasOf(
            genreWeight[ANIMATION_GENRE] ?: 0.0,
            positiveGenreMass,
        )
        val documentaryBias = biasOf(
            genreWeight[DOCUMENTARY_GENRE] ?: 0.0,
            positiveGenreMass,
        )

        val random = Random(salt.toLong() * 7919L + today)
        val candidates = ArrayList<Pair<Movie, Double>>()
        state.movies.forEach { movie ->
            if (movie.source == "kp") return@forEach
            if (movie.id in favorites || movie.id in watched) return@forEach
            if (movie.id in skipped || movie.id in disliked) return@forEach
            if (movie.title.isBlank()) return@forEach
            if (Movie.isFarUpcoming(movie.releaseDate)) return@forEach

            var score = movie.weightedRating * 1.45
            if (hasProfile) {
                score += movie.genres.sumOf { genreWeight[it] ?: 0.0 }
                score += movie.directorParts.sumOf { (directorWeight[it] ?: 0.0) } * 1.6
                score += movie.countries.sumOf { countryWeight[it] ?: 0.0 }
                score += castNames(state, movie).sumOf { (actorWeight[it] ?: 0.0) } * 0.9
                score += (similarWeight[movie.id] ?: 0.0)
                score += (decadeWeight[decadeOf(movie)] ?: 0.0) * 0.8
                score += (movie.popularity ?: 0.0).coerceAtMost(200.0) * 0.015
                if (taste.decades.isNotEmpty()) {
                    val year = movie.year?.toIntOrNull()
                    val inDecade = year != null && taste.decades.any { d ->
                        if (d == 0) year < 1990 else year in d..(d + 9)
                    }
                    score += if (inDecade) 1.6 else -1.8
                }
                // Тип кино: мультфильм/документалка не должны лезть в
                // ленту, где человеку явно нравится игровое кино.
                val animated = ANIMATION_GENRE in movie.genres
                val documentary = DOCUMENTARY_GENRE in movie.genres
                if (animated) {
                    score += animationBias.coerceIn(-2.0, 1.8) * 1.4
                } else if (animationBias > 0.5) {
                    score -= ((animationBias - 0.5) * 0.6).coerceAtMost(1.4)
                }
                if (documentary) {
                    score += documentaryBias.coerceIn(-2.0, 1.5) * 1.4
                } else if (documentaryBias > 0.4) {
                    score -= ((documentaryBias - 0.4) * 0.5).coerceAtMost(1.2)
                }
            } else {
                // Совсем нет истории: сильная популярная классика, но в разном порядке.
                score = movie.weightedRating * 1.55 +
                    (movie.popularity ?: 0.0).coerceAtMost(200.0) * 0.045
            }
            // Слабые фильмы не поднимаем наверх только за жанр.
            if ((movie.rating ?: 0.0) > 0.0 && movie.weightedRating < 5.6) score -= 1.8

            // Недавно показанное не ставим снова наверх каждый день.
            val lastShown = shown[movie.id]
            if (lastShown != null) {
                val days = today - lastShown
                if (days in 0 until SHOWN_DAYS) {
                    val penalty = if (days <= 1) {
                        2.8
                    } else {
                        2.0 * (1.0 - days.toDouble() / SHOWN_DAYS)
                    }
                    score -= penalty
                }
            }
            score += random.nextDouble() * (if (hasProfile) 0.55 else 0.8)
            candidates.add(movie to score)
        }
        candidates.sortByDescending { it.second }

        // Разнообразие: не ставим подряд фильмы одного жанра, режиссёра,
        // серии или с постоянными актёрами и не отдаём колоду одному жанру.
        val pool = candidates.take((limit * 8).coerceAtMost(720)).toMutableList()
        val deck = ArrayList<Movie>(limit)
        val genreUse = HashMap<Int, Int>()
        val directorUse = HashMap<String, Int>()
        val seriesUse = HashMap<Int, Int>()
        while (deck.size < limit && pool.isNotEmpty()) {
            val recent4 = deck.takeLast(4)
            val recentGenres = recent4.flatMap { it.genres }.toSet()
            val recentDirectors = recent4.flatMap { it.directorParts }.toSet()
            val recentSeries = deck.takeLast(12).mapNotNull { it.series?.id }.toSet()
            val recentCast = recent4.flatMap { castNames(state, it) }.toSet()
            val lastWasAnimated = deck.lastOrNull()?.let { ANIMATION_GENRE in it.genres }
            val lastWasDocumentary = deck.lastOrNull()?.let { DOCUMENTARY_GENRE in it.genres }

            var bestIndex = 0
            var bestScore = Double.NEGATIVE_INFINITY
            val window = min(pool.size, 120)
            for (i in 0 until window) {
                val (movie, base) = pool[i]
                var adjusted = base
                if (movie.genres.any { it in recentGenres }) adjusted -= 1.3
                if (movie.directorParts.any { it in recentDirectors }) adjusted -= 2.0
                val seriesId = movie.series?.id
                if (seriesId != null && seriesId in recentSeries) adjusted -= 3.2

                val movieCast = castNames(state, movie)
                if (movieCast.any { it in recentCast }) adjusted -= 1.1

                val animated = ANIMATION_GENRE in movie.genres
                val documentary = DOCUMENTARY_GENRE in movie.genres
                if (lastWasAnimated != null && animated != lastWasAnimated) adjusted -= 0.7
                if (lastWasDocumentary != null && documentary != lastWasDocumentary) adjusted -= 0.6
                if (animated && animationBias < 0.0) adjusted -= 1.0
                if (documentary && documentaryBias < 0.0) adjusted -= 0.8

                // Насыщение по жанрам, режиссёрам и сериям на всю колоду.
                val genrePenalty = movie.genres
                    .maxOfOrNull { genreUse[it] ?: 0 } ?: 0
                if (genrePenalty >= 3) {
                    adjusted -= min(2.2, (genrePenalty - 2) * 0.22)
                }
                val directorPenalty = movie.directorParts
                    .maxOfOrNull { directorUse[it] ?: 0 } ?: 0
                if (directorPenalty >= 1) {
                    adjusted -= min(2.4, directorPenalty * 0.85)
                }
                if (seriesId != null) {
                    val used = seriesUse[seriesId] ?: 0
                    if (used >= 1) adjusted -= min(3.0, used * 1.6)
                }

                if (adjusted > bestScore) {
                    bestScore = adjusted
                    bestIndex = i
                }
            }
            val chosen = pool.removeAt(bestIndex).first
            deck.add(chosen)
            chosen.genres.forEach { genre ->
                genreUse[genre] = (genreUse[genre] ?: 0) + 1
            }
            chosen.directorParts.forEach { name ->
                directorUse[name] = (directorUse[name] ?: 0) + 1
            }
            chosen.series?.id?.let { seriesUse[it] = (seriesUse[it] ?: 0) + 1 }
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
        signals.any {
            it.kind.weight > 0 && it.at > 0 && now - it.at <= MAX_SIGNAL_AGE_MS
        }

    /** Доля жанра в положительной массе профиля, приведённая к понятной шкале. */
    private fun biasOf(genreWeight: Double, totalPositive: Double): Double {
        if (totalPositive <= 0.0) return 0.0
        return (genreWeight / totalPositive) * 10.0
    }

    private fun addMovieFeatures(
        movie: Movie,
        weight: Double,
        state: CatalogState,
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
        castNames(state, movie).forEach { name ->
            actorWeight[name] = (actorWeight[name] ?: 0.0) + weight * 0.5
        }
        val decade = decadeOf(movie)
        if (decade >= 0) {
            decadeWeight[decade] = (decadeWeight[decade] ?: 0.0) + weight
        }
    }

    private fun castNames(state: CatalogState, movie: Movie): List<String> {
        val fromState = state.castOf(movie.id).take(3).map { it.name.trim().lowercase() }
        val source = if (fromState.isNotEmpty()) {
            fromState
        } else {
            movie.cast.take(3).map { it.name.trim().lowercase() }
        }
        return source.filter { it.isNotEmpty() }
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
}
