package ru.fvkhweb.movies

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import ru.fvkhweb.movies.analytics.Analytics
import ru.fvkhweb.movies.data.ReminderSettingsStore
import ru.fvkhweb.movies.notifications.Reminders
import ru.fvkhweb.movies.ui.MainViewModel
import ru.fvkhweb.movies.ui.OnboardingHost
import ru.fvkhweb.movies.ui.TasteHost
import ru.fvkhweb.movies.ui.UpdateHost
import ru.fvkhweb.movies.ui.navigation.MoviesApp
import ru.fvkhweb.movies.ui.theme.Bg
import ru.fvkhweb.movies.ui.theme.MovieSiteTheme

class MainActivity : ComponentActivity() {

    /** id фильма из уведомления. Событие, поэтому повторный тап тоже открывает карточку. */
    private val movieEvents = MutableSharedFlow<Long>(replay = 1, extraBufferCapacity = 1)

    /** Тап по напоминанию о подборках: открыть вкладку «Подборки». */
    private val openCollectionsEvents = MutableSharedFlow<Unit>(replay = 1, extraBufferCapacity = 1)

    /**
     * Напоминания включены по умолчанию — один раз спрашиваем разрешение при запуске.
     * Отказ выключает тумблер, чтобы он не показывал включённое без права на показ.
     */
    private val notificationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (!granted) {
                lifecycleScope.launch {
                    val store = ReminderSettingsStore(this@MainActivity)
                    val next = store.settings.first().copy(enabled = false)
                    store.update(next)
                    Reminders.schedule(this@MainActivity, next)
                }
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)

        val container = (application as MoviesApplication).container
        markOpened(container)
        intent?.movieIdOrNull()?.let { movieEvents.tryEmit(it) }
        intent?.linkedMovieIdOrNull()?.let { movieEvents.tryEmit(it) }
        intent?.takeIf { it.opensCollections() }?.let {
            openCollectionsEvents.tryEmit(Unit)
            it.removeExtra("openCollections")
        }
        intent?.let { trackOpen(it) }
        askNotificationsOnce()

        setContent {
            MovieSiteTheme {
                val viewModel: MainViewModel = viewModel(
                    factory = MainViewModel.factory(container),
                )
                Surface(Modifier.fillMaxSize(), color = Bg) {
                    Box(Modifier.fillMaxSize()) {
                        MoviesApp(viewModel, container, movieEvents, openCollectionsEvents)
                        UpdateHost(container, Modifier.fillMaxSize())
                        OnboardingHost(viewModel)
                        TasteHost(viewModel)
                    }
                }
            }
        }
    }

    /** Ссылка вида whattowatch://film/123 — из сайта «Открыть в приложении». */
    private fun Intent.linkedMovieIdOrNull(): Long? {
        if (action != Intent.ACTION_VIEW) return null
        if (scheme != "whattowatch" || data?.host != "film") return null
        return data?.lastPathSegment?.toLongOrNull()
    }


    private fun askNotificationsOnce() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        lifecycleScope.launch {
            val store = ReminderSettingsStore(this@MainActivity)
            if (store.wasAsked() || !store.settings.first().enabled) return@launch
            store.markAsked()
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        markOpened((application as MoviesApplication).container)
        intent.movieIdOrNull()?.let { movieEvents.tryEmit(it) }
        intent.linkedMovieIdOrNull()?.let { movieEvents.tryEmit(it) }
        if (intent.opensCollections()) {
            openCollectionsEvents.tryEmit(Unit)
            intent.removeExtra("openCollections")
        }
        trackOpen(intent)
    }

    /** Запоминаем, что приложение сегодня открывали: уведомления после этого молчат. */
    private fun markOpened(container: AppContainer) {
        lifecycleScope.launch(Dispatchers.IO) { container.signals.markAppOpened() }
    }

    private fun trackOpen(intent: Intent) {
        val movieId = intent.movieIdOrNull()
        val kind = intent.getStringExtra("notif")
        when {
            kind != null -> Analytics.notificationOpen(kind, movieId)
            movieId != null -> Analytics.appOpen("notification")
            intent.opensCollections() -> Analytics.appOpen("notification")
            intent.action == Intent.ACTION_VIEW -> Analytics.appOpen("link")
            else -> Analytics.appOpen("launcher")
        }
    }

    private fun Intent.movieIdOrNull(): Long? =
        getLongExtra("movieId", 0L).takeIf { it > 0L }

    private fun Intent.opensCollections(): Boolean =
        getBooleanExtra("openCollections", false)
}
