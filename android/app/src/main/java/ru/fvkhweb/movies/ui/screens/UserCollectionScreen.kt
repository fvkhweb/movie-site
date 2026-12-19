package ru.fvkhweb.movies.ui.screens

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import ru.fvkhweb.movies.data.Media
import ru.fvkhweb.movies.data.ReminderSettings
import ru.fvkhweb.movies.data.ReminderSettingsStore
import ru.fvkhweb.movies.data.model.Movie
import ru.fvkhweb.movies.notifications.Reminders
import ru.fvkhweb.movies.ui.MainViewModel
import ru.fvkhweb.movies.ui.components.AppDropdownMenu
import ru.fvkhweb.movies.ui.components.AppMenuItem
import ru.fvkhweb.movies.ui.components.CircleButton
import ru.fvkhweb.movies.ui.components.EmptyState
import ru.fvkhweb.movies.ui.components.PosterCollage
import ru.fvkhweb.movies.ui.components.PrimaryButton
import ru.fvkhweb.movies.ui.components.fullBleed
import ru.fvkhweb.movies.ui.components.RemoteImage
import ru.fvkhweb.movies.ui.components.SecondaryButton
import ru.fvkhweb.movies.ui.components.SegmentedTabs
import ru.fvkhweb.movies.ui.components.clickScale
import ru.fvkhweb.movies.ui.components.CompactPoster
import ru.fvkhweb.movies.ui.components.compactColumns
import ru.fvkhweb.movies.ui.components.gridColumns
import ru.fvkhweb.movies.ui.filmsWord
import ru.fvkhweb.movies.ui.theme.AppText
import ru.fvkhweb.movies.ui.theme.Bad
import ru.fvkhweb.movies.ui.theme.Bg
import ru.fvkhweb.movies.ui.theme.Blue2
import ru.fvkhweb.movies.ui.theme.Line
import ru.fvkhweb.movies.ui.theme.Muted
import ru.fvkhweb.movies.ui.theme.Panel
import ru.fvkhweb.movies.ui.theme.White

/** Одна личная подборка: добавление, порядок, описание, переименование и удаление. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UserCollectionScreen(
    viewModel: MainViewModel,
    collectionId: String,
    onBack: () -> Unit,
    onOpenMovie: (Long) -> Unit,
) {
    val state by viewModel.catalog.collectAsState()
    val mine by viewModel.userCollections.collectAsState()
    val compact by viewModel.compactGrid.collectAsState()
    val collection = remember(mine, collectionId) { mine.firstOrNull { it.id == collectionId } }

    var editOpen by remember { mutableStateOf(false) }
    var deleteOpen by remember { mutableStateOf(false) }
    var addOpen by remember { mutableStateOf(false) }
    var editMode by remember { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }
    var requirementsOpen by remember { mutableStateOf(false) }

    val context = LocalContext.current
    val syncCode by viewModel.syncCode.collectAsState()
    val yandexLinked by viewModel.yandexLinked.collectAsState()
    val remindersStore = remember { ReminderSettingsStore(context) }
    val reminderSettings by remindersStore.settings.collectAsState(initial = ReminderSettings())
    val notificationsOn = reminderSettings.enabled && Reminders.canPost(context)
    val hasAccount = syncCode != null || yandexLinked

    val movies: List<Movie> = remember(collection, state.moviesById) {
        collection?.movieIds?.distinct()?.mapNotNull { state.moviesById[it] }.orEmpty()
    }

    val share: () -> Unit = {
        if (collection != null) {
            val text = buildString {
                append("Подборка «").append(collection.title).append("» — ")
                append(collection.movieIds.size).append(" ")
                append(filmsWord(collection.movieIds.size).lowercase()).append("\n")
                if (collection.description.isNotBlank()) {
                    append(collection.description).append("\n\n")
                }
                movies.take(12).forEach { append("• ").append(it.title).append('\n') }
                append("\n").append(Media.SITE)
            }
            val send = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, text)
            }
            runCatching { context.startActivity(Intent.createChooser(send, "Поделиться")) }
        }
    }

    Box(Modifier.fillMaxSize().background(Bg)) {
        if (collection == null) {
            Column(Modifier.fillMaxSize().statusBarsPadding().padding(top = 80.dp)) {
                EmptyState("Подборка не найдена.")
            }
        } else if (editMode) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 76.dp, bottom = 28.dp),
            ) {
                item {
                    CollectionHeader(
                        title = collection.title,
                        description = collection.description,
                        count = movies.size,
                        published = collection.published,
                        onEdit = { editOpen = true },
                        onAdd = { addOpen = true },
                    )
                    Text(
                        "Режим редактирования: стрелки меняют порядок, крестик убирает фильм.",
                        style = AppText.bodySmall,
                        color = Muted,
                        modifier = Modifier.padding(top = 12.dp, bottom = 4.dp),
                    )
                }
                itemsIndexed(movies, key = { _, movie -> movie.id }) { index, movie ->
                    EditRow(
                        movie = movie,
                        canUp = index > 0,
                        canDown = index < movies.lastIndex,
                        onUp = { viewModel.moveInCollection(collectionId, movie.id, -1) },
                        onDown = { viewModel.moveInCollection(collectionId, movie.id, 1) },
                        onRemove = { viewModel.removeFromCollection(collectionId, movie.id) },
                        onOpen = { onOpenMovie(movie.id) },
                    )
                }
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Fixed(if (compact) compactColumns() else gridColumns()),
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = if (compact) 10.dp else 16.dp,
                    end = if (compact) 10.dp else 16.dp,
                    top = 0.dp,
                    bottom = 28.dp,
                ),
                horizontalArrangement = Arrangement.spacedBy(if (compact) 6.dp else 12.dp),
                verticalArrangement = Arrangement.spacedBy(if (compact) 6.dp else 20.dp),
            ) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    PosterCollage(
                        modifier = Modifier.fullBleed(if (compact) 10.dp else 16.dp),
                        posters = movies,
                        shape = RoundedCornerShape(bottomStart = 18.dp, bottomEnd = 18.dp),
                    )
                }
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Column(Modifier.padding(top = 16.dp)) {
                        CollectionHeader(
                            title = collection.title,
                            description = collection.description,
                            count = movies.size,
                            published = collection.published,
                            onEdit = { editOpen = true },
                            onAdd = { addOpen = true },
                        )
                        if (movies.isEmpty()) {
                            Text(
                                "Нажми «Добавить фильмы», чтобы собрать подборку.",
                                style = AppText.bodySmall,
                                color = Muted,
                                modifier = Modifier.padding(top = 16.dp),
                            )
                        }
                    }
                }
                items(movies, key = { it.id }) { movie ->
                    if (compact) {
                        CompactPoster(
                            movie = movie,
                            onClick = { onOpenMovie(movie.id) },
                        )
                    } else {
                        MovieTile(movie = movie, onOpen = { onOpenMovie(movie.id) })
                    }
                }
            }
        }

        // Верхняя панель поверх прокрутки: назад и меню всегда на экране.
        Row(
            Modifier.fillMaxWidth().statusBarsPadding().padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CircleButton(Icons.AutoMirrored.Filled.ArrowBack, "Назад", onBack)
            Spacer(Modifier.weight(1f))
            Box {
                CircleButton(Icons.Filled.MoreVert, "Ещё", onClick = { menuOpen = true })
                AppDropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    AppMenuItem("Поделиться", icon = Icons.Filled.Share) {
                        menuOpen = false
                        share()
                    }
                    AppMenuItem("Добавить фильмы", icon = Icons.Filled.Add) {
                        menuOpen = false
                        addOpen = true
                    }
                    AppMenuItem(
                        if (collection?.published == true) "Снять с публикации" else "Опубликовать для всех",
                        icon = Icons.Filled.Share,
                    ) {
                        menuOpen = false
                        when {
                            collection?.published == true -> viewModel.unpublishCollection(collectionId)
                            !hasAccount || !notificationsOn -> requirementsOpen = true
                            else -> viewModel.publishCollection(collectionId)
                        }
                    }
                    AppMenuItem(if (editMode) "Готово" else "Изменить подборку", icon = Icons.Filled.Edit) {
                        menuOpen = false
                        editMode = !editMode
                    }
                    AppMenuItem("Удалить подборку", color = Bad, icon = Icons.Filled.Close) {
                        menuOpen = false
                        deleteOpen = true
                    }
                }
            }
        }
    }

    if (editOpen && collection != null) {
        CollectionEditDialog(
            initialTitle = collection.title,
            initialDescription = collection.description,
            onSave = { title, description ->
                viewModel.updateCollection(collectionId, title, description)
                editOpen = false
            },
            onDismiss = { editOpen = false },
        )
    }

    if (deleteOpen && collection != null) {
        ConfirmDialog(
            title = "Удалить подборку?",
            text = "«${collection.title}» исчезнет, фильмы останутся в каталоге и избранном.",
            confirmText = "Удалить",
            onConfirm = {
                viewModel.deleteCollection(collectionId)
                deleteOpen = false
                onBack()
            },
            onDismiss = { deleteOpen = false },
        )
    }

    if (addOpen && collection != null) {
        AddMoviesSheet(
            viewModel = viewModel,
            collectionId = collectionId,
            existing = collection.movieIds.toSet(),
            onDismiss = { addOpen = false },
        )
    }

    if (requirementsOpen) {
        RequirementsDialog(
            hasAccount = hasAccount,
            notificationsOn = notificationsOn,
            onCreateCode = {
                viewModel.createSyncCode()
                requirementsOpen = false
            },
            onDismiss = { requirementsOpen = false },
        )
    }
}

/** Публикация доступна только зарегистрированным и с включёнными уведомлениями. */
@Composable
private fun RequirementsDialog(
    hasAccount: Boolean,
    notificationsOn: Boolean,
    onCreateCode: () -> Unit,
    onDismiss: () -> Unit,
) {
    val shape = RoundedCornerShape(16.dp)
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .clip(shape)
                .background(Panel)
                .border(1.dp, Line, shape)
                .padding(18.dp),
        ) {
            Text("ЧТОБЫ ОПУБЛИКОВАТЬ", style = AppText.eyebrow, color = Blue2)
            Text(
                "Подборки видят другие люди, поэтому нужен аккаунт и включённые уведомления.",
                style = AppText.bodySmall,
                color = Muted,
                modifier = Modifier.padding(top = 8.dp),
            )
            RequirementRow("Аккаунт: код или Яндекс", hasAccount)
            RequirementRow("Уведомления включены", notificationsOn)
            Row(
                Modifier.fillMaxWidth().padding(top = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (!hasAccount) {
                    PrimaryButton("Создать код", onCreateCode)
                }
                SecondaryButton("Понятно", onDismiss)
            }
            if (!notificationsOn) {
                Text(
                    "Включи уведомления в Настройки → Уведомления.",
                    style = AppText.bodySmall,
                    color = Muted,
                    modifier = Modifier.padding(top = 10.dp),
                )
            }
        }
    }
}

@Composable
private fun RequirementRow(text: String, done: Boolean) {
    Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            if (done) "✓" else "•",
            style = AppText.body,
            color = if (done) Blue2 else Color(0xFFFF9D9D),
        )
        Text(
            text,
            style = AppText.bodySmall,
            color = if (done) White else Muted,
            modifier = Modifier.padding(start = 8.dp),
        )
    }
}

@Composable
private fun CollectionHeader(
    title: String,
    description: String,
    count: Int,
    published: Boolean,
    onEdit: () -> Unit,
    onAdd: () -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            title,
            style = AppText.h1.copy(fontSize = 21.sp),
            color = White,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
        )
        IconButton(onClick = onEdit, modifier = Modifier.size(34.dp)) {
            Icon(
                Icons.Filled.Edit,
                contentDescription = "Изменить название и описание",
                tint = Muted,
                modifier = Modifier.size(16.dp),
            )
        }
    }
    Text(
        "$count ${filmsWord(count).lowercase()}",
        style = AppText.meta,
        color = Muted,
        modifier = Modifier.padding(top = 4.dp),
    )
    if (published) {
        Text(
            "ОПУБЛИКОВАНА",
            style = AppText.meta.copy(fontSize = 9.sp, letterSpacing = 1.sp),
            color = Blue2,
            modifier = Modifier.padding(top = 6.dp),
        )
    }
    if (description.isNotBlank()) {
        Text(
            description,
            style = AppText.bodySmall,
            color = Color(0xFFC6CCD5),
            modifier = Modifier.padding(top = 8.dp),
        )
    }
    Row(Modifier.fillMaxWidth().padding(top = 14.dp)) {
        SecondaryButton("Добавить фильмы", onAdd, icon = Icons.Filled.Add)
    }
}

@Composable
private fun MovieTile(movie: Movie, onOpen: () -> Unit) {
    Column(Modifier.clickScale(scaleDown = 0.97f, onClick = onOpen)) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(2f / 3f)
                .clip(RoundedCornerShape(9.dp))
                .background(Panel)
                .border(1.dp, Color.White.copy(alpha = 0.05f), RoundedCornerShape(9.dp)),
        ) {
            RemoteImage(
                urls = Media.posterUrls(movie),
                contentDescription = movie.title,
                modifier = Modifier.fillMaxSize(),
            )
        }
        Text(
            movie.title.ifBlank { "Без названия" },
            style = AppText.cardTitle,
            color = White,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 7.dp),
        )
        movie.year?.takeIf { it.isNotBlank() }?.let {
            Text(it, style = AppText.meta, color = Muted, modifier = Modifier.padding(top = 2.dp))
        }
    }
}

@Composable
private fun EditRow(
    movie: Movie,
    canUp: Boolean,
    canDown: Boolean,
    onUp: () -> Unit,
    onDown: () -> Unit,
    onRemove: () -> Unit,
    onOpen: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(Panel)
            .clickable(onClick = onOpen)
            .padding(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .width(42.dp)
                .aspectRatio(2f / 3f)
                .clip(RoundedCornerShape(6.dp))
                .background(Color(0xFF10141B)),
        ) {
            RemoteImage(
                urls = Media.posterUrls(movie),
                contentDescription = movie.title,
                modifier = Modifier.fillMaxSize(),
            )
        }
        Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
            Text(
                movie.title.ifBlank { "Без названия" },
                style = AppText.bodySmall,
                color = White,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            movie.year?.takeIf { it.isNotBlank() }?.let {
                Text(it, style = AppText.meta, color = Muted, modifier = Modifier.padding(top = 2.dp))
            }
        }
        IconButton(onClick = onUp, enabled = canUp, modifier = Modifier.size(34.dp)) {
            Icon(
                Icons.Filled.KeyboardArrowUp,
                contentDescription = "Выше",
                tint = if (canUp) White else Muted.copy(alpha = 0.35f),
                modifier = Modifier.size(20.dp),
            )
        }
        IconButton(onClick = onDown, enabled = canDown, modifier = Modifier.size(34.dp)) {
            Icon(
                Icons.Filled.KeyboardArrowDown,
                contentDescription = "Ниже",
                tint = if (canDown) White else Muted.copy(alpha = 0.35f),
                modifier = Modifier.size(20.dp),
            )
        }
        IconButton(onClick = onRemove, modifier = Modifier.size(34.dp)) {
            Icon(
                Icons.Filled.Close,
                contentDescription = "Убрать из подборки",
                tint = Color(0xFFFF9D9D),
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AddMoviesSheet(
    viewModel: MainViewModel,
    collectionId: String,
    existing: Set<Long>,
    onDismiss: () -> Unit,
) {
    val state by viewModel.catalog.collectAsState()
    val favoriteOrder by viewModel.favoriteOrder.collectAsState()
    val watched by viewModel.watched.collectAsState()

    var query by remember { mutableStateOf("") }
    var source by remember { mutableStateOf(0) }

    val favorites = remember(favoriteOrder, state.moviesById) {
        favoriteOrder.mapNotNull { state.moviesById[it] }
    }
    val pool = if (source == 0) favorites else state.movies
    val results = remember(query, pool) {
        if (query.isBlank()) {
            pool.take(50)
        } else {
            pool.asSequence()
                .filter {
                    it.title.contains(query.trim(), ignoreCase = true) ||
                        it.originalTitle?.contains(query.trim(), ignoreCase = true) == true
                }
                .take(50)
                .toList()
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = Panel,
    ) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding()) {
            Text(
                "ДОБАВИТЬ ФИЛЬМЫ",
                style = AppText.h2.copy(fontSize = 15.sp),
                color = White,
                modifier = Modifier.padding(horizontal = 20.dp),
            )

            Box(Modifier.fillMaxWidth().padding(top = 8.dp), contentAlignment = Alignment.CenterStart) {
                SegmentedTabs(
                    options = listOf("ИЗБРАННОЕ", "ВСЕ ФИЛЬМЫ"),
                    selectedIndex = source,
                    onSelect = { source = it },
                    modifier = Modifier.padding(start = 16.dp),
                )
            }

            BasicTextField(
                value = query,
                onValueChange = { query = it },
                singleLine = true,
                textStyle = AppText.body.copy(color = White),
                cursorBrush = SolidColor(Blue2),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(top = 12.dp)
                    .height(44.dp)
                    .clip(RoundedCornerShape(9.dp))
                    .background(Color(0xFF10141B))
                    .border(1.dp, Line, RoundedCornerShape(9.dp))
                    .padding(horizontal = 12.dp),
                decorationBox = { inner ->
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.CenterStart) {
                        if (query.isEmpty()) {
                            Text("Название фильма…", style = AppText.body, color = Color(0xFF667080))
                        }
                        inner()
                    }
                },
            )

            if (results.isEmpty()) {
                Text(
                    if (source == 0) "В избранном пока пусто." else "Ничего не найдено.",
                    style = AppText.bodySmall,
                    color = Muted,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 18.dp),
                )
            }

            LazyColumn(
                modifier = Modifier.fillMaxWidth().heightIn(max = 400.dp).padding(top = 8.dp),
                contentPadding = PaddingValues(bottom = 18.dp),
            ) {
                items(results, key = { it.id }) { movie ->
                    val added = movie.id in existing
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable(enabled = !added) {
                                viewModel.addToCollection(collectionId, movie.id)
                            }
                            .padding(horizontal = 20.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            Modifier
                                .width(36.dp)
                                .aspectRatio(2f / 3f)
                                .clip(RoundedCornerShape(5.dp))
                                .background(Color(0xFF10141B)),
                        ) {
                            RemoteImage(
                                urls = Media.posterUrls(movie),
                                contentDescription = movie.title,
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                        Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                            Text(
                                movie.title.ifBlank { "Без названия" },
                                style = AppText.bodySmall,
                                color = White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            val meta = buildList {
                                movie.year?.takeIf { it.isNotBlank() }?.let(::add)
                                if (source == 0) {
                                    add(if (movie.id in watched) "просмотрено" else "в избранном")
                                }
                            }.joinToString(" · ")
                            if (meta.isNotBlank()) {
                                Text(meta, style = AppText.meta, color = Muted)
                            }
                        }
                        Icon(
                            if (added) Icons.Filled.Check else Icons.Filled.Add,
                            contentDescription = if (added) "Уже добавлен" else "Добавить",
                            tint = if (added) Blue2 else Muted,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CollectionEditDialog(
    initialTitle: String,
    initialDescription: String,
    onSave: (String, String) -> Unit,
    onDismiss: () -> Unit,
) {
    val shape = RoundedCornerShape(16.dp)
    var title by remember { mutableStateOf(initialTitle) }
    var description by remember { mutableStateOf(initialDescription) }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .clip(shape)
                .background(Panel)
                .border(1.dp, Line, shape)
                .padding(18.dp),
        ) {
            Text("ПОДБОРКА", style = AppText.eyebrow, color = Blue2)

            Text("Название", style = AppText.meta, color = Muted, modifier = Modifier.padding(top = 14.dp, bottom = 6.dp))
            BasicTextField(
                value = title,
                onValueChange = { if (it.length <= 60) title = it },
                singleLine = true,
                textStyle = AppText.body.copy(color = White),
                cursorBrush = SolidColor(Blue2),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(44.dp)
                    .clip(RoundedCornerShape(9.dp))
                    .background(Color(0xFF10141B))
                    .border(1.dp, Line, RoundedCornerShape(9.dp))
                    .padding(horizontal = 12.dp),
                decorationBox = { inner ->
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.CenterStart) {
                        if (title.isEmpty()) {
                            Text("Например, «Вечер с друзьями»", style = AppText.body, color = Color(0xFF667080))
                        }
                        inner()
                    }
                },
            )

            Text("Описание", style = AppText.meta, color = Muted, modifier = Modifier.padding(top = 12.dp, bottom = 6.dp))
            BasicTextField(
                value = description,
                onValueChange = { if (it.length <= 300) description = it },
                textStyle = AppText.bodySmall.copy(color = White),
                cursorBrush = SolidColor(Blue2),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(112.dp)
                    .clip(RoundedCornerShape(9.dp))
                    .background(Color(0xFF10141B))
                    .border(1.dp, Line, RoundedCornerShape(9.dp))
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                decorationBox = { inner ->
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopStart) {
                        if (description.isEmpty()) {
                            Text("О чём подборка, для кого, зачем", style = AppText.bodySmall, color = Color(0xFF667080))
                        }
                        inner()
                    }
                },
            )

            Row(
                Modifier.fillMaxWidth().padding(top = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                SecondaryButton("Сохранить", {
                    if (title.isNotBlank()) onSave(title.trim(), description.trim())
                }, active = true)
                SecondaryButton("Отмена", onDismiss)
            }
        }
    }
}

@Composable
private fun ConfirmDialog(
    title: String,
    text: String,
    confirmText: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val shape = RoundedCornerShape(16.dp)
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .clip(shape)
                .background(Panel)
                .border(1.dp, Line, shape)
                .padding(18.dp),
        ) {
            Text(title, style = AppText.h2.copy(fontSize = 16.sp), color = White)
            Text(
                text,
                style = AppText.bodySmall,
                color = Muted,
                modifier = Modifier.padding(top = 8.dp),
            )
            Row(
                Modifier.fillMaxWidth().padding(top = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(9.dp))
                        .background(Bad.copy(alpha = 0.18f))
                        .border(1.dp, Bad.copy(alpha = 0.6f), RoundedCornerShape(9.dp))
                        .clickable(onClick = onConfirm)
                        .padding(vertical = 12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(confirmText, style = AppText.button, color = Color(0xFFFFB4B4))
                }
                SecondaryButton("Отмена", onDismiss, Modifier.weight(1f))
            }
        }
    }
}
