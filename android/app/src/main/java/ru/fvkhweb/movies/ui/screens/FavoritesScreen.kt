package ru.fvkhweb.movies.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import ru.fvkhweb.movies.data.model.Movie
import ru.fvkhweb.movies.ui.MainViewModel
import ru.fvkhweb.movies.ui.SyncStatus
import ru.fvkhweb.movies.ui.components.Chip
import ru.fvkhweb.movies.ui.components.EmptyState
import ru.fvkhweb.movies.ui.components.MovieCard
import ru.fvkhweb.movies.ui.components.PrimaryButton
import ru.fvkhweb.movies.ui.components.SecondaryButton
import ru.fvkhweb.movies.ui.components.SyncStatus as CatalogSyncStatus
import ru.fvkhweb.movies.ui.components.gridColumns
import ru.fvkhweb.movies.ui.components.staggerReveal
import ru.fvkhweb.movies.ui.filmsWord
import ru.fvkhweb.movies.ui.formatSyncCode
import ru.fvkhweb.movies.ui.normalizeSyncCode
import ru.fvkhweb.movies.ui.theme.AppText
import ru.fvkhweb.movies.ui.theme.Bad
import ru.fvkhweb.movies.ui.theme.Bg
import ru.fvkhweb.movies.ui.theme.Blue
import ru.fvkhweb.movies.ui.theme.Blue2
import ru.fvkhweb.movies.ui.theme.Good
import ru.fvkhweb.movies.ui.theme.Line
import ru.fvkhweb.movies.ui.theme.Muted
import ru.fvkhweb.movies.ui.theme.Panel
import ru.fvkhweb.movies.ui.theme.Panel2
import ru.fvkhweb.movies.ui.theme.White

@Composable
fun FavoritesScreen(
    viewModel: MainViewModel,
    onOpenMovie: (Long) -> Unit,
    onOpenSettings: () -> Unit,
) {
    val state by viewModel.catalog.collectAsState()
    val favoriteOrder by viewModel.favoriteOrder.collectAsState()
    val watched by viewModel.watched.collectAsState()
    val syncCode by viewModel.syncCode.collectAsState()
    val syncStatus by viewModel.syncStatus.collectAsState()

    var dialogOpen by remember { mutableStateOf(false) }
    var watchedTab by rememberSaveable { mutableStateOf(false) }
    var sort by rememberSaveable { mutableStateOf(FavoriteSort.NEW) }
    var sortOpen by remember { mutableStateOf(false) }

    // Открыли список — подтянули изменения с другого устройства.
    LaunchedEffect(Unit) { viewModel.syncNow() }

    // Порядок задаёт хранилище: последний добавленный фильм идёт первым.
    val want = remember(favoriteOrder, watched, state.moviesById) {
        favoriteOrder.filter { it !in watched }.mapNotNull { state.moviesById[it] }
    }
    val seen = remember(favoriteOrder, watched, state.moviesById) {
        favoriteOrder.filter { it in watched }.mapNotNull { state.moviesById[it] }
    }
    val base = if (watchedTab) seen else want
    val movies = remember(base, sort) { sort.apply(base) }

    LazyVerticalGrid(
        columns = GridCells.Fixed(gridColumns()),
        modifier = Modifier.fillMaxSize().background(Bg).statusBarsPadding(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 28.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .staggerReveal(index = 0, duration = 360),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "ТВОЙ СПИСОК",
                        style = AppText.h2,
                        color = White,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(onClick = onOpenSettings, modifier = Modifier.size(40.dp)) {
                        Icon(
                            Icons.Filled.Settings,
                            contentDescription = "Настройки",
                            tint = Muted,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
                Text(
                    "BOOKMARKS / ${movies.size} ${filmsWord(movies.size)}",
                    style = AppText.meta,
                    color = Muted,
                    modifier = Modifier.padding(top = 4.dp),
                )
                Row(
                    Modifier.fillMaxWidth().padding(top = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Chip(
                        text = "ИЗБРАННОЕ ${want.size}",
                        selected = !watchedTab,
                        onClick = { watchedTab = false },
                    )
                    Chip(
                        text = "ПРОСМОТРЕНО ${seen.size}",
                        selected = watchedTab,
                        onClick = { watchedTab = true },
                    )
                }
                Box(Modifier.padding(top = 10.dp)) {
                    SecondaryButton(
                        text = sort.label,
                        onClick = { sortOpen = true },
                        trailingIcon = Icons.Filled.KeyboardArrowDown,
                    )
                    DropdownMenu(
                        expanded = sortOpen,
                        onDismissRequest = { sortOpen = false },
                    ) {
                        FavoriteSort.entries.forEach { option ->
                            DropdownMenuItem(
                                text = { Text(option.label, style = AppText.bodySmall, color = White) },
                                onClick = {
                                    sort = option
                                    sortOpen = false
                                },
                            )
                        }
                    }
                }
                CatalogSyncStatus(
                    refreshing = state.refreshing,
                    offline = state.offline,
                    modifier = Modifier.padding(top = 12.dp),
                )
                SyncBar(
                    status = syncStatus,
                    code = syncCode,
                    modifier = Modifier.padding(top = 12.dp),
                    onClick = { dialogOpen = true },
                )
            }
        }

        if (movies.isEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                EmptyState(
                    if (watchedTab) {
                        "Здесь появятся фильмы из избранного, отмеченные просмотренными."
                    } else {
                        "Нажми на сердечко у фильма, чтобы сохранить его здесь."
                    },
                )
            }
        }

        itemsIndexed(movies, key = { _, movie -> movie.id }) { index, movie: Movie ->
            MovieCard(
                movie = movie,
                genreName = state.genreName(movie.genres.firstOrNull() ?: 0),
                isFavorite = true,
                onClick = { onOpenMovie(movie.id) },
                onToggleFavorite = { viewModel.toggleFavorite(movie.id) },
                revealIndex = index % 10,
                isWatched = movie.id in watched,
                onToggleWatched = { viewModel.toggleWatched(movie.id) },
            )
        }
    }

    if (dialogOpen) {
        SyncDialog(
            status = syncStatus,
            code = syncCode,
            onConnect = { viewModel.connectSync(it) },
            onCreate = { viewModel.createSyncCode() },
            onDisconnect = { viewModel.disconnectSync() },
            onSyncNow = { viewModel.syncNow() },
            onDismiss = { dialogOpen = false },
        )
    }
}

/** Строка «Синхронизация» под заголовком списка. Тап открывает настройки пары. */
@Composable
private fun SyncBar(
    status: SyncStatus,
    code: String?,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(9.dp)
    val dot = when (status) {
        SyncStatus.OFF -> Muted
        SyncStatus.IDLE, SyncStatus.OK -> Good
        SyncStatus.SYNCING -> Blue2
        SyncStatus.ERROR -> Bad
    }
    val title = when (status) {
        SyncStatus.OFF -> "СИНХРОНИЗАЦИЯ НЕ ПОДКЛЮЧЕНА"
        SyncStatus.IDLE -> "ПОДКЛЮЧЕНО"
        SyncStatus.SYNCING -> "СИНХРОНИЗИРУЕМ…"
        SyncStatus.OK -> "СИНХРОНИЗИРОВАНО"
        SyncStatus.ERROR -> "НЕТ СВЯЗИ — ПОВТОРИМ ПОЗЖЕ"
    }

    Row(
        modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Panel2)
            .border(1.dp, Line, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(7.dp).clip(CircleShape).background(dot))
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = AppText.meta, color = if (status == SyncStatus.ERROR) Bad else Softish)
            if (code != null) {
                Text(
                    formatSyncCode(code),
                    style = AppText.bodyBold,
                    color = White,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
        }
        Text(
            if (code == null) "ПОДКЛЮЧИТЬ" else "НАСТРОЙКИ",
            style = AppText.eyebrow,
            color = Blue2,
        )
    }
}

private val Softish = Color(0xFFC6CCD5)

@Composable
private fun SyncDialog(
    status: SyncStatus,
    code: String?,
    onConnect: (String) -> Boolean,
    onCreate: () -> String,
    onDisconnect: () -> Unit,
    onSyncNow: () -> Unit,
    onDismiss: () -> Unit,
) {
    val shape = RoundedCornerShape(18.dp)
    var input by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    // Код, только что созданный на этом телефоне: показываем его крупно, чтобы продиктовать на ПК.
    var created by remember { mutableStateOf<String?>(null) }
    val shown = code ?: created

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .widthIn(max = 420.dp)
                .padding(horizontal = 18.dp)
                .clip(shape)
                .background(Panel)
                .border(1.dp, Line, shape)
                .padding(20.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("СИНХРОНИЗАЦИЯ", style = AppText.eyebrow, color = Blue2)
                Spacer(Modifier.weight(1f))
                Text(
                    "ЗАКРЫТЬ",
                    style = AppText.eyebrow,
                    color = Muted,
                    modifier = Modifier.clickable(onClick = onDismiss).padding(4.dp),
                )
            }

            if (shown == null) {
                Text(
                    "Избранное будет общим для сайта и телефона. Введи код пары, который показан на сайте, — или создай новый и введи его там.",
                    style = AppText.bodySmall,
                    color = Muted,
                    modifier = Modifier.padding(top = 14.dp),
                )

                CodeField(
                    value = input,
                    onValueChange = {
                        input = normalizeSyncCode(it).take(10)
                        error = ""
                    },
                    modifier = Modifier.padding(top = 14.dp),
                )

                if (error.isNotEmpty()) {
                    Text(
                        error,
                        style = AppText.bodySmall,
                        color = Bad,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }

                Row(
                    Modifier.fillMaxWidth().padding(top = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    PrimaryButton(
                        text = "Подключить",
                        onClick = {
                            if (onConnect(input)) onDismiss() else error = "Код — 10 символов, например K7F2-9QLM"
                        },
                    )
                    SecondaryButton(
                        text = "Создать код",
                        onClick = { created = onCreate() },
                    )
                }
            } else {
                Text(
                    "КОД ПАРЫ",
                    style = AppText.eyebrow,
                    color = Muted,
                    modifier = Modifier.padding(top = 18.dp),
                )
                Text(
                    formatSyncCode(shown),
                    style = AppText.h1.copy(letterSpacing = 3.sp),
                    color = White,
                    modifier = Modifier.padding(top = 6.dp),
                )
                Text(
                    statusText(status),
                    style = AppText.bodySmall,
                    color = statusColor(status),
                    modifier = Modifier.padding(top = 8.dp),
                )
                Text(
                    "Введи этот код на сайте или на втором телефоне — список появится на всех устройствах. Сохрани код: без него пару не восстановить.",
                    style = AppText.bodySmall,
                    color = Muted,
                    modifier = Modifier.padding(top = 10.dp),
                )

                Row(
                    Modifier.fillMaxWidth().padding(top = 18.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    PrimaryButton(text = "Синхронизировать", onClick = onSyncNow)
                    Spacer(Modifier.weight(1f))
                    Text(
                        "Отключить",
                        style = AppText.eyebrow,
                        color = Muted,
                        modifier = Modifier
                            .clickable {
                                created = null
                                onDisconnect()
                                onDismiss()
                            }
                            .padding(vertical = 8.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun CodeField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(9.dp)
    BasicTextField(
        value = if (value.length > 5) "${value.take(5)}-${value.drop(5)}" else value,
        onValueChange = onValueChange,
        singleLine = true,
        textStyle = AppText.bodyBold.copy(color = White, fontSize = 17.sp, letterSpacing = 3.sp),
        cursorBrush = SolidColor(Blue2),
        keyboardOptions = KeyboardOptions(
            capitalization = KeyboardCapitalization.Characters,
            keyboardType = KeyboardType.Ascii,
        ),
        modifier = modifier.fillMaxWidth(),
        decorationBox = { inner ->
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .clip(shape)
                    .background(Color(0xFF10141B))
                    .border(1.dp, if (value.isEmpty()) Line else Blue2.copy(alpha = 0.8f), shape)
                    .padding(horizontal = 14.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                if (value.isEmpty()) {
                    Text(
                        "K7F2-9QLM",
                        style = AppText.bodyBold.copy(fontSize = 17.sp, letterSpacing = 3.sp),
                        color = Color(0xFF667080),
                        textAlign = TextAlign.Start,
                    )
                }
                inner()
            }
        },
    )
}

private fun statusText(status: SyncStatus): String = when (status) {
    SyncStatus.OFF -> "Синхронизация выключена"
    SyncStatus.IDLE -> "Готово к обмену"
    SyncStatus.SYNCING -> "Синхронизируем…"
    SyncStatus.OK -> "Синхронизировано"
    SyncStatus.ERROR -> "Не удалось связаться — попробуй ещё раз"
}

private fun statusColor(status: SyncStatus): Color = when (status) {
    SyncStatus.ERROR -> Bad
    SyncStatus.OK, SyncStatus.IDLE -> Good
    else -> Muted
}

/** Сортировка списка избранного. «Новые/Старые» — по дате добавления в избранное. */
private enum class FavoriteSort(val label: String) {
    NEW("Новые"),
    OLD("Старые"),
    YEAR("По году"),
    RATING("По рейтингу");

    fun apply(items: List<Movie>): List<Movie> = when (this) {
        NEW -> items
        OLD -> items.reversed()
        YEAR -> items.sortedByDescending { it.year?.toIntOrNull() ?: 0 }
        RATING -> items.sortedByDescending { it.rating ?: 0.0 }
    }
}
