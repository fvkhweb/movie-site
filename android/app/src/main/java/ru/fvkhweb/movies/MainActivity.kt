package ru.fvkhweb.movies

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import kotlinx.coroutines.flow.MutableSharedFlow
import ru.fvkhweb.movies.ui.UpdateHost
import ru.fvkhweb.movies.ui.navigation.MoviesApp
import ru.fvkhweb.movies.ui.theme.Bg
import ru.fvkhweb.movies.ui.theme.MovieSiteTheme

class MainActivity : ComponentActivity() {

    /** id фильма из уведомления. Событие, поэтому повторный тап тоже открывает карточку. */
    private val movieEvents = MutableSharedFlow<Long>(replay = 1, extraBufferCapacity = 1)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)

        val container = (application as MoviesApplication).container
        intent?.movieIdOrNull()?.let { movieEvents.tryEmit(it) }

        setContent {
            MovieSiteTheme {
                Surface(Modifier.fillMaxSize(), color = Bg) {
                    Box(Modifier.fillMaxSize()) {
                        MoviesApp(container, movieEvents)
                        UpdateHost(container, Modifier.fillMaxSize())
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        intent.movieIdOrNull()?.let { movieEvents.tryEmit(it) }
    }

    private fun Intent.movieIdOrNull(): Long? =
        getLongExtra("movieId", 0L).takeIf { it > 0L }
}
