package ru.fvkhweb.movies.notifications

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.NetworkType
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.io.File
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.concurrent.TimeUnit
import kotlin.random.Random
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import ru.fvkhweb.movies.MainActivity
import ru.fvkhweb.movies.R
import ru.fvkhweb.movies.analytics.Analytics
import ru.fvkhweb.movies.data.AuthorApi
import ru.fvkhweb.movies.data.CatalogApi
import ru.fvkhweb.movies.data.CatalogState
import ru.fvkhweb.movies.data.FavoritesStore
import ru.fvkhweb.movies.data.FollowStore
import ru.fvkhweb.movies.data.ForYouEngine
import ru.fvkhweb.movies.data.ForYouStore
import ru.fvkhweb.movies.data.Media
import ru.fvkhweb.movies.data.ReminderSettings
import ru.fvkhweb.movies.data.ReminderSettingsStore
import ru.fvkhweb.movies.data.TasteStore
import ru.fvkhweb.movies.data.UserCollectionsStore
import ru.fvkhweb.movies.data.UserSignalsStore
import ru.fvkhweb.movies.data.model.Genre
import ru.fvkhweb.movies.data.model.Movie

private const val CHANNEL_ID = "favorites-reminder"
private const val CHANNEL_COLLECTIONS = "collections-feed"
private const val CHANNEL_EVENING = "evening-pick"
private const val CHANNEL_PREMIERE = "premiere"
private const val WORK_COLLECTIONS = "collections-feed"
private const val WORK_NAME = "favorites-reminder"
private const val WORK_EVENING = "evening-pick"
private const val WORK_PREMIERE = "premiere"
private const val DAY_MS = 24L * 60 * 60 * 1000
private const val COLLECTIONS_NOTIFICATION_ID = 9001
private const val EVENING_NOTIFICATION_ID = 9003
private const val PREMIERE_NOTIFICATION_ID = 9004

/** Напоминания из избранного — раз в три дня вечером по времени телефона. */
private const val PERIOD_DAYS = 3L
private const val MIN_AGE_DAYS = 1L
private const val VARIANTS = 3
/** Не отправляем одно и то же уведомление чаще раза в ~20 часов. */
private const val MIN_GAP_MS = 20L * 60 * 60 * 1000

/**
 * Локальные уведомления — только по делу:
 * - «Из избранного»: раз в три дня лучший непросмотренный фильм;
 * - «Вечерний выбор»: раз в день вечером один конкретный фильм под вкусы
 *   (только если человек сегодня ещё не заходил в приложение);
 * - «Премьера»: в день выхода фильма;
 * - «Новые подборки»: когда авторы публикуют что-то новое.
 * Уведомления молчат, если приложение уже открывали сегодня.
 */
object Reminders {

    fun ensureChannel(context: Context) {
        ensureChannel(context, CHANNEL_ID, "Напоминания о фильмах", "Напомним о фильме, который ждёт вас в избранном")
    }

    fun ensureCollectionsChannel(context: Context) {
        ensureChannel(context, CHANNEL_COLLECTIONS, "Новые подборки", "Сообщаем, когда авторы публикуют новые подборки")
    }

    fun ensureEveningChannel(context: Context) {
        ensureChannel(context, CHANNEL_EVENING, "Вечерний выбор", "Раз в день подсказываем один фильм под ваши вкусы")
    }

    fun ensurePremiereChannel(context: Context) {
        ensureChannel(context, CHANNEL_PREMIERE, "Премьеры", "Напомним в день выхода фильма")
    }

    private fun ensureChannel(context: Context, id: String, name: String, description: String) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(id) != null) return
        manager.createNotificationChannel(
            NotificationChannel(id, name, NotificationManager.IMPORTANCE_DEFAULT).apply {
                this.description = description
            },
        )
    }

    fun canPost(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return false
        }
        return NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

    private suspend fun openedToday(context: Context): Boolean =
        UserSignalsStore(context).openedToday()

    // --- Из избранного ---

    /** Ставит проверку раз в три дня на ближайший час из настроек по времени телефона. */
    fun schedule(context: Context, settings: ReminderSettings) {
        val work = WorkManager.getInstance(context)
        if (!settings.enabled) {
            work.cancelUniqueWork(WORK_NAME)
            return
        }
        val now = LocalDateTime.now()
        var next = now.withHour(settings.hour).withMinute(0).withSecond(0).withNano(0)
        if (!next.isAfter(now)) next = next.plusDays(1)
        val delayMinutes = Duration.between(now, next).toMinutes().coerceAtLeast(0)
        val request = PeriodicWorkRequestBuilder<ReminderWorker>(PERIOD_DAYS, TimeUnit.DAYS)
            .setInitialDelay(delayMinutes, TimeUnit.MINUTES)
            .build()
        work.enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.UPDATE, request)
    }

    internal suspend fun deliver(context: Context, settings: ReminderSettings): Boolean {
        if (!settings.enabled || !canPost(context)) return false
        if (openedToday(context)) return false
        val store = ReminderSettingsStore(context)
        val now = System.currentTimeMillis()
        val last = store.lastSentAt()
        if (last > 0L && now - last < PERIOD_DAYS * DAY_MS) return false
        val candidates = candidates(context, MIN_AGE_DAYS * DAY_MS)
        if (candidates.isEmpty()) return false
        val state = loadCatalog(context)
        // Лучший фильм из избранного (по взвешенному рейтингу) — не случайный.
        val (id, age) = if (state != null) {
            candidates.maxByOrNull { (movieId, _) -> state.moviesById[movieId]?.weightedRating ?: 0.0 }
                ?: return false
        } else {
            candidates.random(Random(now))
        }
        val title = state?.moviesById?.get(id)?.title?.takeIf { it.isNotBlank() }
            ?: titleOf(context, id)
            ?: return false
        val variant = store.nextVariant()
        post(context, id, title, (age / DAY_MS).toInt(), variant)
        store.markSent(now)
        Analytics.notificationSent("favorites", id)
        return true
    }

    /** Непросмотренные избранные, которые лежат в списке минимум minAgeMs. */
    private suspend fun candidates(context: Context, minAgeMs: Long): List<Pair<Long, Long>> {
        val map = FavoritesStore(context).readMap()
        val now = System.currentTimeMillis()
        val out = ArrayList<Pair<Long, Long>>()
        val keys = map.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            if (key.startsWith("w:")) continue
            val item = map.optJSONArray(key) ?: continue
            if (item.optInt(1) != 1) continue
            val id = key.toLongOrNull() ?: continue
            if (map.optJSONArray("w:$key")?.optInt(1) == 1) continue
            val added = item.optLong(0, 0L)
            if (added <= 0L) continue
            val age = now - added
            if (age < minAgeMs) continue
            out += id to age
        }
        return out
    }

    private suspend fun titleOf(context: Context, id: Long): String? {
        val state = loadCatalog(context) ?: return null
        return state.moviesById[id]?.title?.takeIf { it.isNotBlank() }
    }

    private fun texts(variant: Int, title: String, days: Int): Pair<String, String> {
        val inList = if (days >= 2) " уже $days дня в избранном" else " ждёт вас в избранном"
        return when (variant % VARIANTS) {
            0 -> "Пора посмотреть" to
                "«$title»$inList — самое время включить."
            1 -> "Ещё не посмотрели?" to
                "«$title» всё ещё в избранном. Может, сегодня вечером?"
            else -> "Вечер кино?" to
                "«$title» в избранном — отличный вариант на вечер."
        }
    }

    private fun post(context: Context, id: Long, title: String, days: Int, variant: Int) {
        val (head, body) = texts(variant, title, days)
        val pending = pending(context, id, id.toInt()) {
            putExtra("movieId", id)
            putExtra("notif", "favorites")
        }
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_reminder)
            .setContentTitle(head)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setAutoCancel(true)
            .setContentIntent(pending)
            .build()
        NotificationManagerCompat.from(context).notify(id.toInt(), notification)
    }

    // --- Вечерний выбор ---

    /** Раз в день в заданный час: один конкретный фильм под вкусы. */
    fun scheduleEveningPick(context: Context, enabled: Boolean, hour: Int = 19) {
        val work = WorkManager.getInstance(context)
        if (!enabled) {
            work.cancelUniqueWork(WORK_EVENING)
            return
        }
        val now = LocalDateTime.now()
        var next = now.withHour(hour.coerceIn(0, 23)).withMinute(0).withSecond(0).withNano(0)
        if (!next.isAfter(now)) next = next.plusDays(1)
        val delayMinutes = Duration.between(now, next).toMinutes().coerceAtLeast(0)
        val request = PeriodicWorkRequestBuilder<EveningPickWorker>(1, TimeUnit.DAYS)
            .setInitialDelay(delayMinutes, TimeUnit.MINUTES)
            .build()
        work.enqueueUniquePeriodicWork(WORK_EVENING, ExistingPeriodicWorkPolicy.UPDATE, request)
    }

    internal suspend fun deliverEvening(context: Context): Boolean {
        val store = ReminderSettingsStore(context)
        val settings = store.settings.first()
        if (!settings.enabled || !settings.eveningPick) return false
        if (!canPost(context)) return false
        if (openedToday(context)) return false
        val now = System.currentTimeMillis()
        if (now - store.lastEveningAt() < MIN_GAP_MS) return false

        val state = loadCatalog(context) ?: return false
        val taste = TasteStore(context).taste.first()
        val favoritesStore = FavoritesStore(context)
        val favorites = favoritesStore.ids.first()
        val watched = favoritesStore.watched.first()
        val forYouStore = ForYouStore(context)
        val skipped = forYouStore.readSkipped()
        val disliked = forYouStore.readDisliked()
        val signals = UserSignalsStore(context).read()
        val collections = runCatching { UserCollectionsStore(context).items.first() }
            .getOrDefault(emptyList())
        val hasProfile = ForYouEngine.hasProfile(taste, favorites, watched, signals)

        val picked = withContext(Dispatchers.Default) {
            ForYouEngine.build(
                state = state,
                taste = taste,
                favorites = favorites,
                watched = watched,
                feed = emptyList(),
                likedIds = emptySet(),
                collections = collections,
                skipped = skipped,
                disliked = disliked,
                salt = (System.currentTimeMillis() / DAY_MS).toInt(),
                limit = 8,
                signals = signals,
                now = now,
            )
        }
        val lastId = store.lastEveningMovieId()
        val movie = picked.firstOrNull { it.id != lastId } ?: return false

        store.markEveningSent(now)
        store.setLastEveningMovieId(movie.id)
        postEvening(context, movie, state, hasProfile)
        Analytics.notificationSent("evening", movie.id)
        return true
    }

    private fun postEvening(context: Context, movie: Movie, state: CatalogState, hasProfile: Boolean) {
        ensureEveningChannel(context)
        val year = movie.year?.takeIf { it.isNotBlank() }
        val rating = movie.displayRating ?: movie.kpRating?.takeIf { it > 0.0 }
        val genres = movie.genres.mapNotNull { state.genreName(it) }.filter { it.isNotBlank() }.take(2)
        val body = buildString {
            append("«${movie.title}»")
            if (year != null) append(" ($year)")
            if (rating != null) append(" — ${"%.1f".format(rating)}★")
            if (genres.isNotEmpty()) append(", ").append(genres.joinToString(", "))
            append(if (hasProfile) ". Подобрано под ваши вкусы." else ".")
        }
        val pending = pending(context, movie.id, EVENING_NOTIFICATION_ID) {
            putExtra("movieId", movie.id)
            putExtra("notif", "evening")
        }
        val notification = NotificationCompat.Builder(context, CHANNEL_EVENING)
            .setSmallIcon(R.drawable.ic_stat_reminder)
            .setContentTitle("Фильм на вечер")
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setAutoCancel(true)
            .setContentIntent(pending)
            .build()
        NotificationManagerCompat.from(context).notify(EVENING_NOTIFICATION_ID, notification)
    }

    // --- Премьеры ---

    /** Каждый день утром проверяем, не выходит ли сегодня что-то стоящее. */
    fun schedulePremiere(context: Context, enabled: Boolean) {
        val work = WorkManager.getInstance(context)
        if (!enabled) {
            work.cancelUniqueWork(WORK_PREMIERE)
            return
        }
        val now = LocalDateTime.now()
        var next = now.withHour(10).withMinute(0).withSecond(0).withNano(0)
        if (!next.isAfter(now)) next = next.plusDays(1)
        val delayMinutes = Duration.between(now, next).toMinutes().coerceAtLeast(0)
        val request = PeriodicWorkRequestBuilder<PremiereWorker>(1, TimeUnit.DAYS)
            .setInitialDelay(delayMinutes, TimeUnit.MINUTES)
            .build()
        work.enqueueUniquePeriodicWork(WORK_PREMIERE, ExistingPeriodicWorkPolicy.UPDATE, request)
    }

    internal suspend fun deliverPremiere(context: Context): Boolean {
        val store = ReminderSettingsStore(context)
        val settings = store.settings.first()
        if (!settings.enabled || !settings.premieres) return false
        if (!canPost(context)) return false
        if (openedToday(context)) return false
        val now = System.currentTimeMillis()
        if (now - store.lastPremiereAt() < MIN_GAP_MS) return false

        val state = loadCatalog(context) ?: return false
        val favoritesStore = FavoritesStore(context)
        val favorites = favoritesStore.ids.first()
        val watched = favoritesStore.watched.first()
        val seen = store.seenPremieres()
        val today = LocalDate.now().toString()
        val candidates = state.movies.filter { movie ->
            movie.source != "kp" &&
                movie.title.isNotBlank() &&
                movie.releaseDate?.take(10) == today &&
                movie.id !in favorites &&
                movie.id !in watched &&
                movie.id !in seen
        }.sortedWith(
            compareByDescending<Movie> { it.weightedRating }
                .thenByDescending { it.popularity ?: 0.0 },
        )
        val movie = candidates.firstOrNull() ?: return false
        store.markPremiereSent(now)
        store.markSeenPremiere(movie.id)
        postPremiere(context, movie)
        Analytics.notificationSent("premiere", movie.id)
        return true
    }

    private fun postPremiere(context: Context, movie: Movie) {
        ensurePremiereChannel(context)
        val rating = movie.displayRating ?: movie.kpRating?.takeIf { it > 0.0 }
        val body = buildString {
            append("«${movie.title}» выходит сегодня в кино.")
            if (rating != null) append(" Рейтинг ${"%.1f".format(rating)}★.")
        }
        val pending = pending(context, movie.id, PREMIERE_NOTIFICATION_ID) {
            putExtra("movieId", movie.id)
            putExtra("notif", "premiere")
        }
        val notification = NotificationCompat.Builder(context, CHANNEL_PREMIERE)
            .setSmallIcon(R.drawable.ic_stat_reminder)
            .setContentTitle("Сегодня премьера")
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setAutoCancel(true)
            .setContentIntent(pending)
            .build()
        NotificationManagerCompat.from(context).notify(PREMIERE_NOTIFICATION_ID, notification)
    }

    // --- Новые подборки авторов ---

    /** Раз в сутки проверяем ленту подборок: появилось новое — пишем. */
    fun scheduleCollections(context: Context, enabled: Boolean) {
        val work = WorkManager.getInstance(context)
        if (!enabled) {
            work.cancelUniqueWork(WORK_COLLECTIONS)
            return
        }
        val request = PeriodicWorkRequestBuilder<CollectionsWorker>(1, TimeUnit.DAYS)
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build(),
            )
            .setInitialDelay(40, TimeUnit.MINUTES)
            .build()
        work.enqueueUniquePeriodicWork(WORK_COLLECTIONS, ExistingPeriodicWorkPolicy.UPDATE, request)
    }

    internal suspend fun deliverCollections(context: Context): Boolean {
        if (!canPost(context)) return false
        val store = ReminderSettingsStore(context)
        if (!store.settings.first().collections) return false
        val feed = runCatching { AuthorApi(OkHttpClient()).feed() }.getOrNull()
        if (feed.isNullOrEmpty()) return false
        val seen = store.seenCollections()
        val fresh = if (seen.isEmpty()) emptyList() else feed.filter { it.id !in seen }
        store.markSeenCollections(feed.map { it.id }.toSet())
        // Подборки авторов, за которыми человек следит, показываем первыми.
        val followed = FollowStore(context).followed.first()
        val preferred = fresh.filter { it.authorName in followed }
        val first = preferred.firstOrNull() ?: fresh.firstOrNull() ?: return false
        val body = when {
            first.authorName in followed ->
                "Новая подборка от ${first.authorName}: «${first.title}»."
            fresh.size == 1 ->
                "«${first.title}» от ${first.authorName.ifBlank { "автора" }} — зайди посмотреть."
            else ->
                "«${first.title}» и ещё ${fresh.size - 1} — новые подборки авторов."
        }
        postCollections(context, body)
        return true
    }

    private fun postCollections(context: Context, body: String) {
        ensureCollectionsChannel(context)
        val pending = pending(context, 0L, COLLECTIONS_NOTIFICATION_ID) {
            putExtra("openCollections", true)
            putExtra("notif", "collections")
        }
        val notification = NotificationCompat.Builder(context, CHANNEL_COLLECTIONS)
            .setSmallIcon(R.drawable.ic_stat_reminder)
            .setContentTitle("Новые подборки")
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setAutoCancel(true)
            .setContentIntent(pending)
            .build()
        NotificationManagerCompat.from(context).notify(COLLECTIONS_NOTIFICATION_ID, notification)
    }

    /** Старое общее напоминание «загляните в подборки» отключено. */
    fun cancelDigest(context: Context) {
        WorkManager.getInstance(context).cancelUniqueWork("collections-digest")
    }

    // --- Общее ---

    private fun pending(
        context: Context,
        movieId: Long,
        requestCode: Int,
        extras: Intent.() -> Unit,
    ): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            extras()
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        return PendingIntent.getActivity(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private suspend fun loadCatalog(context: Context): CatalogState? = withContext(Dispatchers.IO) {
        val dir = File(context.filesDir, "catalog")
        val moviesFile = File(dir, "movies.json")
        if (!moviesFile.exists()) return@withContext null
        val json = CatalogApi(OkHttpClient(), Media.BASE).json
        val movies = runCatching { json.decodeFromString<List<Movie>>(moviesFile.readText()) }
            .getOrNull()
            ?.takeIf { it.isNotEmpty() }
            ?: return@withContext null
        val genres = runCatching {
            json.decodeFromString<List<Genre>>(File(dir, "genres.json").readText())
        }.getOrDefault(emptyList())
        CatalogState(
            loading = false,
            movies = movies,
            moviesById = movies.associateBy { it.id },
            genres = genres,
            genresById = genres.associateBy { it.id },
        )
    }
}

class ReminderWorker(appContext: Context, params: WorkerParameters) :
    CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        val settings = ReminderSettingsStore(applicationContext).settings.first()
        Reminders.deliver(applicationContext, settings)
        return Result.success()
    }
}

class EveningPickWorker(appContext: Context, params: WorkerParameters) :
    CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        Reminders.deliverEvening(applicationContext)
        return Result.success()
    }
}

class PremiereWorker(appContext: Context, params: WorkerParameters) :
    CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        Reminders.deliverPremiere(applicationContext)
        return Result.success()
    }
}

/** Проверка ленты подборок раз в сутки. */
class CollectionsWorker(appContext: Context, params: WorkerParameters) :
    CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        Reminders.deliverCollections(applicationContext)
        return Result.success()
    }
}
