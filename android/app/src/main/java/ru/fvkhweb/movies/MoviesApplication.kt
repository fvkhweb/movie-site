package ru.fvkhweb.movies

import android.app.Application
import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import coil.memory.MemoryCache
import java.io.File
import java.time.Duration
import java.time.LocalDateTime
import java.util.concurrent.TimeUnit
import okhttp3.Cache
import okhttp3.OkHttpClient
import ru.fvkhweb.movies.data.CatalogApi
import ru.fvkhweb.movies.data.CatalogRefreshWorker
import ru.fvkhweb.movies.data.CatalogRepository
import ru.fvkhweb.movies.data.AccountStore
import ru.fvkhweb.movies.data.AuthorApi
import ru.fvkhweb.movies.data.FavoritesStore
import ru.fvkhweb.movies.data.FeedCache
import ru.fvkhweb.movies.data.FollowStore
import ru.fvkhweb.movies.data.ForYouStore
import ru.fvkhweb.movies.analytics.Analytics
import ru.fvkhweb.movies.data.Media
import ru.fvkhweb.movies.data.ReminderSettingsStore
import ru.fvkhweb.movies.data.SyncApi
import ru.fvkhweb.movies.data.UserCollectionsStore
import ru.fvkhweb.movies.data.UserSignalsStore
import ru.fvkhweb.movies.data.TasteStore
import ru.fvkhweb.movies.data.ViewSettingsStore
import ru.fvkhweb.movies.data.update.AppUpdater
import ru.fvkhweb.movies.notifications.Reminders
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class AppContainer(context: Context) {
    private val client = OkHttpClient.Builder()
        .cache(Cache(File(context.cacheDir, "http"), 64L * 1024 * 1024))
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .callTimeout(180, TimeUnit.SECONDS)
        .build()

    val api = CatalogApi(client, Media.BASE)
    val repository = CatalogRepository(context, api)
    val favorites = FavoritesStore(context)
    val userCollections = UserCollectionsStore(context)
    val account = AccountStore(context)
    val author = AuthorApi(client)
    val reminders = ReminderSettingsStore(context)
    val viewSettings = ViewSettingsStore(context)
    val taste = TasteStore(context)
    val follows = FollowStore(context)
    val forYou = ForYouStore(context)
    val signals = UserSignalsStore(context)
    val sync = SyncApi(client)
    val feedCache = FeedCache(context)

    /** Скачивание APK — отдельный клиент без HTTP-кэша. В сборке RuStore его нет. */
    val updater: AppUpdater? = if (BuildConfig.AUTOUPDATE_ENABLED) {
        AppUpdater(
            context,
            OkHttpClient.Builder()
                .connectTimeout(20, TimeUnit.SECONDS)
                .readTimeout(60, TimeUnit.SECONDS)
                .callTimeout(10, TimeUnit.MINUTES)
                .build(),
        )
    } else {
        null
    }
}

class MoviesApplication : Application(), ImageLoaderFactory {

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        Analytics.activate(this, BuildConfig.APPMETRICA_API_KEY)
        container = AppContainer(this)
        Reminders.ensureChannel(this)
        Reminders.ensureCollectionsChannel(this)
        Reminders.ensureEveningChannel(this)
        Reminders.ensurePremiereChannel(this)
        // Планирование WorkManager и перерисовка виджета — в фоне: не задерживаем
        // холодный старт и первый кадр.
        CoroutineScope(SupervisorJob() + Dispatchers.Default).launch {
            ru.fvkhweb.movies.widget.WidgetFilmUpdater.schedule(this@MoviesApplication)
            ru.fvkhweb.movies.widget.WidgetFilmUpdater.updateNow(this@MoviesApplication)
            ru.fvkhweb.movies.widget.WidgetFilmUpdater.refresh(this@MoviesApplication)
            scheduleCatalogRefresh()
            val reminderSettings = container.reminders.settings.first()
            Reminders.schedule(this@MoviesApplication, reminderSettings)
            Reminders.scheduleEveningPick(
                this@MoviesApplication,
                reminderSettings.enabled && reminderSettings.eveningPick,
                reminderSettings.hour,
            )
            Reminders.schedulePremiere(
                this@MoviesApplication,
                reminderSettings.enabled && reminderSettings.premieres,
            )
            Reminders.scheduleCollections(this@MoviesApplication, reminderSettings.collections)
            // Старое «загляните в подборки» без конкретики больше не шлём.
            Reminders.cancelDigest(this@MoviesApplication)
        }
    }

    /**
     * Каталог обновляется в фоне дважды в день — утром и вечером.
     * При открытии приложение показывает локальную копию и в сеть не ходит,
     * поэтому загрузка больше не тормозит вход.
     */
    private fun scheduleCatalogRefresh() {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()
        val now = LocalDateTime.now()
        val next = listOf(
            now.withHour(8).withMinute(0).withSecond(0).withNano(0),
            now.withHour(20).withMinute(0).withSecond(0).withNano(0),
        ).map { if (it.isAfter(now)) it else it.plusDays(1) }.sorted().first()
        val delayMinutes = Duration.between(now, next).toMinutes().coerceAtLeast(0)

        val request = PeriodicWorkRequestBuilder<CatalogRefreshWorker>(12, TimeUnit.HOURS)
            .setInitialDelay(delayMinutes, TimeUnit.MINUTES)
            .setConstraints(constraints)
            .build()
        WorkManager.getInstance(this).enqueueUniquePeriodicWork(
            "catalog-refresh",
            ExistingPeriodicWorkPolicy.UPDATE,
            request,
        )
    }

    override fun newImageLoader(): ImageLoader = ImageLoader.Builder(this)
        .crossfade(180)
        .respectCacheHeaders(true)
        .memoryCache {
            MemoryCache.Builder(this)
                .maxSizePercent(0.25)
                .build()
        }
        .diskCache {
            DiskCache.Builder()
                .directory(cacheDir.resolve("images"))
                .maxSizeBytes(200L * 1024 * 1024)
                .build()
        }
        .build()
}
