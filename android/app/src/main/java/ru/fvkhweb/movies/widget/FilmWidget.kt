package ru.fvkhweb.movies.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.view.View
import android.widget.RemoteViews
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequest
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.io.File
import java.time.LocalDate
import java.util.concurrent.TimeUnit
import kotlin.random.Random
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import ru.fvkhweb.movies.MainActivity
import ru.fvkhweb.movies.MoviesApplication
import ru.fvkhweb.movies.R
import ru.fvkhweb.movies.data.Media
import ru.fvkhweb.movies.data.model.Movie

/** Виджет «Фильм дня»: постер, название и метаданные, обновление раз в сутки. */
class FilmWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        WidgetFilmUpdater.schedule(context)
        WidgetFilmUpdater.updateNow(context)
    }
}

object WidgetFilmUpdater {
    private const val WORK = "widget-film-daily"
    private const val NOW = "widget-film-now"
    private const val PREFS = "widget_film"
    private const val KEY_ID = "id"
    private const val KEY_TITLE = "title"
    private const val KEY_META = "meta"
    private const val KEY_POSTER = "poster"

    private val client by lazy { OkHttpClient() }

    /** Раз в сутки пересобираем «фильм дня» в фоне. */
    fun schedule(context: Context) {
        val request = PeriodicWorkRequestBuilder<FilmWidgetWorker>(1, TimeUnit.DAYS)
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build(),
            )
            .build()
        WorkManager.getInstance(context)
            .enqueueUniquePeriodicWork(WORK, ExistingPeriodicWorkPolicy.UPDATE, request)
    }

    /** Немедленный пересчёт: при открытии приложения и обновлении виджета. */
    fun updateNow(context: Context) {
        val request: OneTimeWorkRequest = OneTimeWorkRequestBuilder<FilmWidgetWorker>()
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build(),
            )
            .build()
        WorkManager.getInstance(context)
            .enqueueUniqueWork(NOW, ExistingWorkPolicy.REPLACE, request)
    }

    /** Скачивает постер и перерисовывает виджет. */
    suspend fun update(context: Context, movie: Movie) {
        val poster = withContext(Dispatchers.IO) { downloadPoster(context, movie) }
        val meta = listOfNotNull(
            movie.year?.takeIf { it.isNotBlank() },
            movie.displayRating?.let { "★ " + String.format(java.util.Locale.US, "%.1f", it) },
        ).joinToString(" · ")
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putLong(KEY_ID, movie.id)
            .putString(KEY_TITLE, movie.title)
            .putString(KEY_META, meta)
            .putString(KEY_POSTER, poster?.absolutePath.orEmpty())
            .apply()
        render(context)
    }

    /** Перерисовывает виджет из сохранённого фильма. */
    fun refresh(context: Context) = render(context)

    private fun downloadPoster(context: Context, movie: Movie): File? {
        val url = Media.posterUrls(movie).firstOrNull() ?: return null
        val dir = File(context.cacheDir, "widget").apply { mkdirs() }
        val file = File(dir, "film.jpg")
        return runCatching {
            val request = Request.Builder().url(url).build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return null
                response.body?.byteStream()?.use { input ->
                    file.outputStream().use { output -> input.copyTo(output) }
                }
            }
            if (file.length() > 0) file else null
        }.getOrNull()
    }

    private fun decodePoster(file: File): Bitmap? = runCatching {
        if (!file.exists()) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        if (bounds.outWidth <= 0) return null
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= 240) sample *= 2
        val decoded = BitmapFactory.decodeFile(
            file.absolutePath,
            BitmapFactory.Options().apply { inSampleSize = sample },
        ) ?: return null
        val width = 240
        val height = (width.toFloat() * decoded.height / decoded.width).toInt().coerceAtLeast(1)
        Bitmap.createScaledBitmap(decoded, width, height, true)
    }.getOrNull()

    private fun render(context: Context) {
        val manager = AppWidgetManager.getInstance(context) ?: return
        val ids = manager.getAppWidgetIds(ComponentName(context, FilmWidget::class.java))
        if (ids.isEmpty()) return

        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val movieId = prefs.getLong(KEY_ID, 0L)
        if (movieId <= 0L) return
        val title = prefs.getString(KEY_TITLE, "").orEmpty()
        val meta = prefs.getString(KEY_META, "").orEmpty()
        val posterPath = prefs.getString(KEY_POSTER, "").orEmpty()

        val views = RemoteViews(context.packageName, R.layout.widget_film_v2).apply {
            setTextViewText(R.id.widget_title, title.ifBlank { "Что посмотреть?" })
            setTextViewText(R.id.widget_meta, meta.ifBlank { "Открой приложение" })

            val bitmap = posterPath.takeIf { it.isNotBlank() }?.let { decodePoster(File(it)) }
            if (bitmap != null) {
                setImageViewBitmap(R.id.widget_poster, bitmap)
                setViewVisibility(R.id.widget_poster, View.VISIBLE)
            } else {
                setViewVisibility(R.id.widget_poster, View.GONE)
            }

            val intent = Intent(context, MainActivity::class.java).apply {
                putExtra("movieId", movieId)
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val pending = PendingIntent.getActivity(
                context,
                movieId.toInt(),
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            setOnClickPendingIntent(R.id.widget_root, pending)
        }
        manager.updateAppWidget(ids, views)
    }
}

class FilmWidgetWorker(appContext: Context, params: WorkerParameters) :
    CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext as? MoviesApplication ?: return Result.success()
        val state = withTimeoutOrNull(15_000) { app.container.repository.state.first { it.hasData } }
            ?: return Result.success()
        val pool = state.movies
            .filter { it.source != "kp" && it.displayRating != null }
            .sortedByDescending { it.weightedRating }
            .take(300)
        if (pool.isEmpty()) return Result.success()
        val seed = LocalDate.now().toEpochDay()
        val movie = pool[Random(seed).nextInt(pool.size)]
        WidgetFilmUpdater.update(applicationContext, movie)
        return Result.success()
    }
}
