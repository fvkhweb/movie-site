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
import java.time.LocalDateTime
import java.util.concurrent.TimeUnit
import kotlin.random.Random
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import ru.fvkhweb.movies.MainActivity
import ru.fvkhweb.movies.R
import ru.fvkhweb.movies.data.AuthorApi
import ru.fvkhweb.movies.data.CatalogApi
import ru.fvkhweb.movies.data.FavoritesStore
import ru.fvkhweb.movies.data.FollowStore
import ru.fvkhweb.movies.data.Media
import ru.fvkhweb.movies.data.ReminderSettings
import ru.fvkhweb.movies.data.ReminderSettingsStore
import ru.fvkhweb.movies.data.model.Movie

private const val CHANNEL_ID = "favorites-reminder"
private const val CHANNEL_COLLECTIONS = "collections-feed"
private const val CHANNEL_DIGEST = "collections-digest"
private const val WORK_COLLECTIONS = "collections-feed"
private const val WORK_DIGEST = "collections-digest"
private const val WORK_NAME = "favorites-reminder"
private const val DAY_MS = 24L * 60 * 60 * 1000
private const val COLLECTIONS_NOTIFICATION_ID = 9001
private const val DIGEST_NOTIFICATION_ID = 9002

/** Напоминание заглянуть в подборки: раз в два дня вечером. */
private const val DIGEST_PERIOD_DAYS = 2L
private const val DIGEST_HOUR = 19
/** Не чаще раза в ~двое суток, даже если WorkManager запустит задачу повторно. */
private const val DIGEST_MIN_GAP_MS = 44L * 60 * 60 * 1000

/** Напоминания — раз в три дня, днём по времени телефона. */
private const val PERIOD_DAYS = 3L
private const val REMINDER_HOUR = 15
private const val MIN_AGE_DAYS = 1L
private const val VARIANTS = 3

/**
 * Локальные напоминания: раз в три дня берём случайный непросмотренный фильм
 * из избранного и напоминаем про него. Текст чередуется из трёх вариантов.
 */
object Reminders {

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                "Напоминания о фильмах",
                NotificationManager.IMPORTANCE_DEFAULT,
            ).apply {
                description = "Напоминаем о фильмах, которые лежат в избранном"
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

    /** Ставит проверку раз в три дня на ближайшие 15:00 по времени телефона. */
    fun schedule(context: Context, settings: ReminderSettings) {
        val work = WorkManager.getInstance(context)
        if (!settings.enabled) {
            work.cancelUniqueWork(WORK_NAME)
            return
        }
        val now = LocalDateTime.now()
        var next = now.withHour(REMINDER_HOUR).withMinute(0).withSecond(0).withNano(0)
        if (!next.isAfter(now)) next = next.plusDays(1)
        val delayMinutes = Duration.between(now, next).toMinutes().coerceAtLeast(0)
        val request = PeriodicWorkRequestBuilder<ReminderWorker>(PERIOD_DAYS, TimeUnit.DAYS)
            .setInitialDelay(delayMinutes, TimeUnit.MINUTES)
            .build()
        work.enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.UPDATE, request)
    }

    internal suspend fun deliver(context: Context, settings: ReminderSettings): Boolean {
        if (!settings.enabled || !canPost(context)) return false
        val store = ReminderSettingsStore(context)
        val now = System.currentTimeMillis()
        val last = store.lastSentAt()
        if (last > 0L && now - last < PERIOD_DAYS * DAY_MS) return false
        val candidates = candidates(context, MIN_AGE_DAYS * DAY_MS)
        if (candidates.isEmpty()) return false
        val (id, age) = candidates.random(Random(now))
        val title = titleOf(context, id) ?: return false
        val variant = store.nextVariant()
        post(context, id, title, (age / DAY_MS).toInt(), variant)
        store.markSent(now)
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

    private suspend fun titleOf(context: Context, id: Long): String? = withContext(Dispatchers.IO) {
        val file = File(File(context.filesDir, "catalog"), "movies.json")
        if (!file.exists()) return@withContext null
        runCatching {
            val movies = CatalogApi(OkHttpClient(), Media.BASE)
                .json
                .decodeFromString<List<Movie>>(file.readText())
            movies.firstOrNull { it.id == id }?.title?.takeIf { it.isNotBlank() }
        }.getOrNull()
    }

    private fun texts(variant: Int, title: String): Pair<String, String> = when (variant % VARIANTS) {
        0 -> "Пора посмотреть" to
            "«$title» ждёт вас в избранном — самое время включить."
        1 -> "Ещё не посмотрели?" to
            "«$title» всё ещё в избранном. Может, сегодня вечером?"
        else -> "Вечер кино?" to
            "«$title» в избранном — отличный вариант на вечер."
    }

    private fun post(context: Context, id: Long, title: String, days: Int, variant: Int) {
        val (head, body) = texts(variant, title)
        val intent = Intent(context, MainActivity::class.java).apply {
            putExtra("movieId", id)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pending = PendingIntent.getActivity(
            context,
            id.toInt(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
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
    // --- Новые подборки авторов ---

    fun ensureCollectionsChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(CHANNEL_COLLECTIONS) != null) return
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_COLLECTIONS,
                "Новые подборки",
                NotificationManager.IMPORTANCE_DEFAULT,
            ).apply {
                description = "Сообщаем, когда авторы публикуют новые подборки"
            },
        )
    }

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
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pending = PendingIntent.getActivity(
            context,
            COLLECTIONS_NOTIFICATION_ID,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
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

    // --- Напоминание заглянуть в подборки раз в два дня ---

    fun ensureDigestChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(CHANNEL_DIGEST) != null) return
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_DIGEST,
                "Напоминание о подборках",
                NotificationManager.IMPORTANCE_DEFAULT,
            ).apply {
                description = "Раз в два дня напоминаем заглянуть в подборки за идеей на вечер"
            },
        )
    }

    /** Ставит напоминание раз в два дня на ближайшие 19:00 по времени телефона. */
    fun scheduleDigest(context: Context, enabled: Boolean) {
        val work = WorkManager.getInstance(context)
        if (!enabled) {
            work.cancelUniqueWork(WORK_DIGEST)
            return
        }
        val now = LocalDateTime.now()
        var next = now.withHour(DIGEST_HOUR).withMinute(0).withSecond(0).withNano(0)
        if (!next.isAfter(now)) next = next.plusDays(1)
        val delayMinutes = Duration.between(now, next).toMinutes().coerceAtLeast(0)
        val request = PeriodicWorkRequestBuilder<CollectionsDigestWorker>(
            DIGEST_PERIOD_DAYS,
            TimeUnit.DAYS,
        )
            .setInitialDelay(delayMinutes, TimeUnit.MINUTES)
            .build()
        work.enqueueUniquePeriodicWork(WORK_DIGEST, ExistingPeriodicWorkPolicy.UPDATE, request)
    }

    internal suspend fun deliverDigest(context: Context): Boolean {
        if (!canPost(context)) return false
        val store = ReminderSettingsStore(context)
        if (!store.settings.first().collections) return false
        val now = System.currentTimeMillis()
        val last = store.lastDigestSentAt()
        if (last > 0L && now - last < DIGEST_MIN_GAP_MS) return false
        val variant = store.nextDigestVariant()
        postDigest(context, variant)
        store.markDigestSent(now)
        return true
    }

    private fun digestTexts(variant: Int): Pair<String, String> = when (variant % VARIANTS) {
        0 -> "Загляните в подборки" to "Может, найдёте что посмотреть вечером."
        1 -> "Есть планы на вечер?" to
            "Загляните в подборки — вдруг там уже есть ваш фильм на вечер."
        else -> "Вечер кино?" to
            "Загляните в подборки — там может быть идея, что посмотреть сегодня."
    }

    private fun postDigest(context: Context, variant: Int) {
        ensureDigestChannel(context)
        val (head, body) = digestTexts(variant)
        val intent = Intent(context, MainActivity::class.java).apply {
            putExtra("openCollections", true)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pending = PendingIntent.getActivity(
            context,
            DIGEST_NOTIFICATION_ID,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_DIGEST)
            .setSmallIcon(R.drawable.ic_stat_reminder)
            .setContentTitle(head)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setAutoCancel(true)
            .setContentIntent(pending)
            .build()
        NotificationManagerCompat.from(context).notify(DIGEST_NOTIFICATION_ID, notification)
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

/** Проверка ленты подборок раз в сутки. */
class CollectionsWorker(appContext: Context, params: WorkerParameters) :
    CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        Reminders.deliverCollections(applicationContext)
        return Result.success()
    }
}

/** Напоминание раз в два дня заглянуть в подборки. */
class CollectionsDigestWorker(appContext: Context, params: WorkerParameters) :
    CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        Reminders.deliverDigest(applicationContext)
        return Result.success()
    }
}