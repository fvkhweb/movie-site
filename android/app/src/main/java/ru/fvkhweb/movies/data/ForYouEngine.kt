package ru.fvkhweb.movies.data

import java.time.LocalDate
import java.util.Random
import ru.fvkhweb.movies.data.model.Movie

/**
 * «Для вас»: умная лента рекомендаций.
 *
 * Профиль вкуса собирается из всего, что человек уже сделал в приложении:
 * выбранных жанров и десятилетий, избранного, просмотренного, собственных
 * подборок и понравившихся чужих подборок. Чем больше действий — тем точнее
 * подборка. Каждый фильм получает оценку по совпадению жанров, режиссёров,
 * стран и похожих фильмов; уже добавленное в избранное и просмотренное
 * исключается; соседние карточки не повторяют жанр и режиссёра. Небольшая
 * случайная добавка (зависит от дня и соли обновления) перемешивает близкие
 * по оценке фильмы, поэтому лента не «застывает».
 */
object ForYouEngine {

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
        val similarWeight = HashMap<Long, Double>()
        taste.genres.forEach { genre -> genreWeight[genre] = (genreWeight[genre] ?: 0.0) + 3.0 }
        seeds.forEach { movie ->
            val weight = if (movie.id in favorites) 2.2 else 1.2
            movie.genres.forEach { genre ->
                genreWeight[genre] = (genreWeight[genre] ?: 0.0) + weight
            }
            movie.directorParts.forEach { name ->
                directorWeight[name] = (directorWeight[name] ?: 0.0) + weight
            }
            movie.countries.forEach { country ->
                countryWeight[country] = (countryWeight[country] ?: 0.0) + weight * 0.4
            }
            movie.similar.forEach { id ->
                similarWeight[id] = (similarWeight[id] ?: 0.0) + 1.5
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

        val hasProfile = taste.hasAny || seeds.isNotEmpty()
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
                score += movie.countries.sumOf { (countryWeight[it] ?: 0.0) }
                score += similarWeight[movie.id] ?: 0.0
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

    private val Movie.directorParts: List<String>
        get() = director
            ?.split(',')
            ?.map { it.trim().lowercase() }
            ?.filter { it.isNotEmpty() }
            .orEmpty()
}
