package ru.fvkhweb.movies.analytics

import android.app.Application
import io.appmetrica.analytics.AppMetrica
import io.appmetrica.analytics.AppMetricaConfig
import ru.fvkhweb.movies.BuildConfig
import ru.fvkhweb.movies.data.model.Movie

object Analytics {

    @Volatile
    private var enabled = false

    fun activate(application: Application, apiKey: String) {
        if (apiKey.isBlank()) return
        runCatching {
            val builder = AppMetricaConfig.newConfigBuilder(apiKey)
                .withAdvIdentifiersTracking(false)
            if (BuildConfig.DEBUG) builder.withLogs()
            AppMetrica.activate(application, builder.build())
            AppMetrica.enableActivityAutoTracking(application)
        }.onSuccess {
            enabled = true
        }
    }

    fun screen(name: String?) {
        if (name.isNullOrBlank()) return
        event("screen_view", mapOf("screen" to name))
    }

    fun movieOpen(movie: Movie) {
        event(
            "movie_open",
            mapOf(
                "movie_id" to movie.id,
                "title" to movie.title.take(100),
                "year" to (movie.year ?: ""),
                "rating" to (movie.rating ?: 0.0),
            ),
        )
    }

    fun favorite(movieId: Long, added: Boolean) {
        event(
            "favorite_toggle",
            mapOf(
                "movie_id" to movieId,
                "added" to if (added) "1" else "0",
            ),
        )
    }

    fun trailer(movieId: Long) {
        event("trailer_open", mapOf("movie_id" to movieId))
    }

    fun similarOpen(movieId: Long, fromMovieId: Long) {
        event(
            "similar_open",
            mapOf(
                "movie_id" to movieId,
                "from_movie_id" to fromMovieId,
            ),
        )
    }

    fun seriesOpen(movieId: Long, seriesId: Int) {
        event(
            "series_open",
            mapOf(
                "movie_id" to movieId,
                "series_id" to seriesId,
            ),
        )
    }

    fun randomMovie(movieId: Long?) {
        if (movieId == null) return
        event("random_movie", mapOf("movie_id" to movieId))
    }

    fun filterApply(activeFilters: Int, sort: String, countryFilters: Int) {
        event(
            "filter_apply",
            mapOf(
                "active_filters" to activeFilters,
                "sort" to sort,
                "country_filters" to countryFilters,
            ),
        )
    }

    fun share(movieId: Long) {
        event("share_movie", mapOf("movie_id" to movieId))
    }

    /** Запуск приложения: иконка, уведомление, виджет или ссылка. */
    fun appOpen(source: String) {
        event("app_open", mapOf("source" to source))
    }

    /** Тап по уведомлению: какой канал открыли. */
    fun notificationOpen(kind: String, movieId: Long?) {
        event(
            "notification_open",
            mapOf("kind" to kind, "movie_id" to (movieId ?: 0L)),
        )
    }

    /** Уведомление отправлено: видно, какие из них реально доходят. */
    fun notificationSent(kind: String, movieId: Long) {
        event("notification_sent", mapOf("kind" to kind, "movie_id" to movieId))
    }

    /** События ленты «Для вас»: решение, пролистывание, отмена. */
    fun forYou(action: String, movieId: Long, position: Int) {
        event(
            "for_you_$action",
            mapOf(
                "movie_id" to movieId,
                "position" to position,
            ),
        )
    }

    /** Нажатие «Обновить» в ленте «Для вас». */
    fun forYouRefresh() {
        event("for_you_refresh", emptyMap())
    }

    private fun event(name: String, params: Map<String, Any>) {
        if (!enabled) return
        AppMetrica.reportEvent(name, params)
    }
}
