package ru.fvkhweb.movies.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import ru.fvkhweb.movies.ui.components.Chip
import ru.fvkhweb.movies.ui.components.PrimaryButton
import ru.fvkhweb.movies.ui.theme.AppText
import ru.fvkhweb.movies.ui.theme.Bg
import ru.fvkhweb.movies.ui.theme.Blue2
import ru.fvkhweb.movies.ui.theme.Muted
import ru.fvkhweb.movies.ui.theme.White

/** Десятилетия: 0 — всё, что снято до 1990-го. */
val TASTE_DECADES = listOf(
    2020 to "2020-е",
    2010 to "2010-е",
    2000 to "2000-е",
    1990 to "1990-е",
    0 to "Старое",
)

fun decadeLabel(value: Int): String =
    TASTE_DECADES.firstOrNull { it.first == value }?.second ?: ""

/**
 * Первый запуск после входа: жанры и эпохи. Нужны, чтобы в разделе
 * «Для вас» были персональные рекомендации, а не общий список для всех.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TasteHost(viewModel: MainViewModel) {
    val pending by viewModel.tastePending.collectAsState()
    val onboarding by viewModel.onboardingPending.collectAsState()
    if (!pending || onboarding) return

    val state by viewModel.catalog.collectAsState()
    val saved by viewModel.taste.collectAsState()
    var genres by remember(saved.done) { mutableStateOf(saved.genres) }
    var years by remember(saved.done) { mutableStateOf(saved.decades) }

    Box(
        Modifier
            .fillMaxSize()
            .background(Bg)
            .statusBarsPadding(),
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(top = 28.dp, bottom = 24.dp),
        ) {
            Text("ЧТО ТЕБЕ НРАВИТСЯ", style = AppText.brand, color = White)
            Text(
                "Выбери жанры — в разделе «Для вас» появятся фильмы, которые тебе подойдут. " +
                    "Можно пропустить и настроить позже.",
                style = AppText.bodySmall,
                color = Muted,
                modifier = Modifier.padding(top = 14.dp),
            )

            Text(
                "ЖАНРЫ",
                style = AppText.eyebrow,
                color = Blue2,
                modifier = Modifier.padding(top = 26.dp, bottom = 10.dp),
            )
            if (state.genres.isEmpty()) {
                Text("Загружаем жанры…", style = AppText.bodySmall, color = Muted)
            } else {
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    state.genres.forEach { genre ->
                        Chip(
                            text = genre.name.replaceFirstChar { it.uppercase() },
                            selected = genre.id in genres,
                            onClick = {
                                genres = if (genre.id in genres) genres - genre.id else genres + genre.id
                            },
                        )
                    }
                }
            }

            Text(
                "КОГДА СНЯТО",
                style = AppText.eyebrow,
                color = Blue2,
                modifier = Modifier.padding(top = 26.dp, bottom = 10.dp),
            )
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                TASTE_DECADES.forEach { (value, label) ->
                    Chip(
                        text = label,
                        selected = value in years,
                        onClick = {
                            years = if (value in years) years - value else years + value
                        },
                    )
                }
            }

            Spacer(Modifier.height(28.dp))
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PrimaryButton(
                    "Готово",
                    onClick = { viewModel.saveTaste(genres, years) },
                )
                Text(
                    "Пропустить",
                    style = AppText.meta,
                    color = Muted,
                    modifier = Modifier
                        .clickable { viewModel.skipTaste() }
                        .padding(horizontal = 8.dp, vertical = 10.dp),
                )
            }
        }
    }
}
