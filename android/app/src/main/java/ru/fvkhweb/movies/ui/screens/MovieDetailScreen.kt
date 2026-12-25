package ru.fvkhweb.movies.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ru.fvkhweb.movies.analytics.Analytics
import ru.fvkhweb.movies.data.Media
import ru.fvkhweb.movies.data.model.CastMember
import ru.fvkhweb.movies.data.model.Movie
import ru.fvkhweb.movies.ui.MainViewModel
import ru.fvkhweb.movies.ui.components.AppDropdownMenu
import ru.fvkhweb.movies.ui.components.AppMenuItem
import ru.fvkhweb.movies.ui.components.CircleButton
import ru.fvkhweb.movies.ui.components.EmptyState
import ru.fvkhweb.movies.ui.components.clickScale
import ru.fvkhweb.movies.ui.components.LoadingState
import ru.fvkhweb.movies.ui.components.PrimaryButton
import ru.fvkhweb.movies.ui.components.RailCard
import ru.fvkhweb.movies.ui.components.RemoteImage
import ru.fvkhweb.movies.ui.components.RotatingPoster
import ru.fvkhweb.movies.ui.components.SecondaryButton
import ru.fvkhweb.movies.ui.components.SectionHead
import ru.fvkhweb.movies.ui.components.staggerReveal
import ru.fvkhweb.movies.ui.countryLabel
import ru.fvkhweb.movies.ui.filmsWord
import ru.fvkhweb.movies.ui.formatDateRu
import ru.fvkhweb.movies.ui.isUnreleased
import ru.fvkhweb.movies.ui.moneyLabel
import ru.fvkhweb.movies.ui.runtimeLabel
import ru.fvkhweb.movies.ui.theme.AppText
import ru.fvkhweb.movies.ui.theme.Bad
import ru.fvkhweb.movies.ui.theme.BadLine
import ru.fvkhweb.movies.ui.theme.Bg
import ru.fvkhweb.movies.ui.theme.Blue2
import ru.fvkhweb.movies.ui.theme.Good
import ru.fvkhweb.movies.ui.theme.GoodLine
import ru.fvkhweb.movies.ui.theme.Line
import ru.fvkhweb.movies.ui.theme.Mid
import ru.fvkhweb.movies.ui.theme.MidLine
import ru.fvkhweb.movies.ui.theme.Muted
import ru.fvkhweb.movies.ui.theme.Panel
import ru.fvkhweb.movies.ui.theme.Soft
import ru.fvkhweb.movies.ui.theme.White
import java.util.Locale

/** «Мстители (Коллекция)» → «Мстители»: в заголовке серии хвост лишний. */
private val COLLECTION_SUFFIX = Regex(
    "\\s*(\\(|\\[)?\\s*(коллекция|collection)\\s*(\\)|\\])?\\s*$",
    RegexOption.IGNORE_CASE,
)

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun MovieDetailScreen(
    viewModel: MainViewModel,
    movieId: Long,
    onBack: () -> Unit,
    onOpenMovie: (Long) -> Unit,
    onOpenPerson: (String) -> Unit,
    onOpenDirector: (String) -> Unit,
) {
    val state by viewModel.catalog.collectAsState()
    val favorites by viewModel.favorites.collectAsState()
    val watched by viewModel.watched.collectAsState()
    val movie = state.moviesById[movieId]
    val context = LocalContext.current

    if (movie == null) {
        if (state.loading) {
            LoadingState()
        } else {
            Column(Modifier.fillMaxSize().statusBarsPadding().padding(12.dp)) {
                CircleButton(Icons.AutoMirrored.Filled.ArrowBack, "Назад", onBack)
                EmptyState("Фильм не найден в каталоге.")
            }
        }
        return
    }

    val isFavorite = movie.id in favorites
    val isWatched = movie.id in watched
    val cast = state.castOf(movie.id).ifEmpty { movie.cast }.distinctBy { it.name }
    val similar = remember(movie.similar, state.moviesById) {
        movie.similar.mapNotNull { state.moviesById[it] }.distinctBy { it.id }.take(10)
    }
    val series = remember(movie.series?.id, state.moviesById) {
        val seriesId = movie.series?.id ?: return@remember emptyList<Movie>()
        state.moviesById.values
            .filter { it.series?.id == seriesId }
            .sortedWith(compareBy({ it.releaseKey.ifBlank { "9999-99-99" } }, { it.id }))
    }

    var collectionsOpen by remember { mutableStateOf(false) }
    var infoOpen by remember { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }
    val hasInfo = movie.boxOffice?.hasData == true || movie.awards.isNotEmpty()

    LaunchedEffect(movie.id) {
        Analytics.movieOpen(movie)
        viewModel.recordMovieView(movie.id)
        viewModel.ensureCast()
    }

    val share: () -> Unit = {
        Analytics.share(movie.id)
        viewModel.recordShare(movie.id)
        val text = buildString {
            append(movie.title)
            movie.year?.takeIf { it.isNotBlank() }?.let { append(" ($it)") }
            append("\n").append(Media.SITE).append("/film/").append(movie.id).append("/")
        }
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
        }
        runCatching { context.startActivity(Intent.createChooser(send, "Поделиться")) }
        Unit
    }

    Box(Modifier.fillMaxSize()) {
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(Bg)
            .navigationBarsPadding()
            .drawWithContent {
                drawContent()
                // Затемняем верхнюю кромку под строкой статуса: текст не должен
                // читаться вплотную к часам и батарее.
                val scrim = 72.dp.toPx()
                drawRect(
                    brush = Brush.verticalGradient(
                        0f to Bg.copy(alpha = 0.97f),
                        0.55f to Bg.copy(alpha = 0.65f),
                        1f to Color.Transparent,
                        startY = 0f,
                        endY = scrim,
                    ),
                    size = Size(size.width, scrim),
                )
            },
        contentPadding = PaddingValues(bottom = 30.dp),
    ) {
        item {
            // Кадр 16:9 целиком, без обрезки сверху: высота шапки идёт от ширины.
            Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f)) {
                RemoteImage(
                    urls = Media.heroUrls(movie),
                    contentDescription = movie.title,
                    modifier = Modifier.fillMaxSize(),
                    skipVertical = true,
                )
                // Размытая копия кадра: проявляется к низу и растворяется в фоне.
                RemoteImage(
                    urls = Media.heroUrls(movie),
                    contentDescription = null,
                    skipVertical = true,
                    modifier = Modifier
                        .matchParentSize()
                        .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                        .blur(24.dp, edgeTreatment = BlurredEdgeTreatment.Unbounded)
                        .drawWithContent {
                            drawContent()
                            drawRect(
                                brush = Brush.verticalGradient(
                                    0.45f to Color.Transparent,
                                    0.85f to Color.Black.copy(alpha = 0.75f),
                                    1f to Color.Black,
                                ),
                                blendMode = BlendMode.DstIn,
                            )
                        },
                )
                Box(
                    Modifier
                        .matchParentSize()
                        .background(
                            Brush.verticalGradient(
                                0f to Bg.copy(alpha = 0.15f),
                                0.5f to Bg.copy(alpha = 0.25f),
                                0.8f to Bg.copy(alpha = 0.7f),
                                1f to Bg,
                            ),
                        ),
                )
            }
        }

        item {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .staggerReveal(
                        index = 1,
                        duration = 480,
                        offsetY = 18f,
                        key = "detail-${movie.id}-head",
                    ),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // Компактный постер: справа остаётся место для названия
                // и режиссёра любой длины.
                RotatingPoster(
                    urls = Media.posterUrls(movie),
                    fallbackUrls = Media.heroUrls(movie),
                    contentDescription = movie.title,
                    modifier = Modifier
                        .width(120.dp)
                        .aspectRatio(2f / 3f),
                )

                Column(Modifier.weight(1f)) {
                    if (isUnreleased(movie.releaseDate)) {
                        Text(
                            "ПРЕМЬЕРА " + formatDateRu(movie.releaseDate).uppercase(),
                            style = AppText.eyebrow.copy(fontSize = 9.sp),
                            color = Blue2,
                        )
                    }
                    // Заголовок не рвём внутри слов: если самое длинное слово
                    // не помещается в колонку, слегка уменьшаем кегль.
                    val titleText = movie.title.ifBlank { "Без названия" }
                    BoxWithConstraints(
                        Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp),
                    ) {
                        val measurer = rememberTextMeasurer()
                        val baseStyle = AppText.h1
                        val availableWidthPx = constraints.maxWidth
                        val fittedSize = remember(titleText, availableWidthPx) {
                            val longestWord = titleText
                                .split(Regex("\\s+"))
                                .maxByOrNull { it.length }
                                .orEmpty()
                            var size = 20f
                            while (size > 12f) {
                                val measured = measurer.measure(
                                    text = AnnotatedString(longestWord),
                                    style = baseStyle.copy(
                                        fontSize = size.sp,
                                        lineHeight = (size * 1.2f).sp,
                                        lineBreak = LineBreak.Simple,
                                    ),
                                    maxLines = 1,
                                    softWrap = false,
                                )
                                if (measured.size.width <= availableWidthPx) break
                                size -= 0.5f
                            }
                            size.sp
                        }
                        Text(
                            titleText,
                            style = baseStyle.copy(
                                fontSize = fittedSize,
                                lineHeight = (fittedSize.value * 1.2f).sp,
                                lineBreak = LineBreak.Simple,
                            ),
                            color = White,
                            maxLines = 4,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    movie.year?.takeIf { it.isNotBlank() }?.let {
                        Text(it, style = AppText.monoMedium, color = Muted, modifier = Modifier.padding(top = 4.dp))
                    }
                    movie.originalTitle?.takeIf { it.isNotBlank() }?.let {
                        Text(
                            it,
                            style = AppText.bodySmall.copy(lineBreak = LineBreak.Paragraph),
                            color = Muted,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                    }
                    movie.director?.takeIf { it.isNotBlank() }?.let { director ->
                        Row(
                            Modifier
                                .padding(top = 6.dp)
                                .clickable { onOpenDirector(director) },
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text("Режиссёр:", style = AppText.bodySmall, color = Muted)
                            Text(
                                director,
                                style = AppText.bodySmall.copy(lineBreak = LineBreak.Paragraph),
                                color = Blue2,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                    if (hasInfo) {
                        Box(Modifier.padding(top = 8.dp)) {
                            InfoTrigger(onClick = { infoOpen = true })
                        }
                    }
                }
            }
        }

        item {
            FlowRow(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(7.dp),
                verticalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                movie.displayRating?.let {
                    RatingPill(null, "★ " + String.format(Locale.US, "%.1f", it), tone = it)
                }
                movie.kpRating?.takeIf { it > 0 }?.let {
                    RatingPill("КП", "★ " + String.format(Locale.US, "%.1f", it), tone = it)
                }
                movie.runtime?.takeIf { it > 0 }?.let {
                    RatingPill("Время", runtimeLabel(it), tone = null)
                }
            }
        }

        item {
            FlowRow(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(7.dp),
                verticalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                movie.genres.mapNotNull { state.genresById[it]?.name }.forEach { genre ->
                    InfoChip(genre.replaceFirstChar { it.uppercase() })
                }
                movie.countries.forEach { country -> InfoChip(countryLabel(country), subtle = true) }
            }
        }

        item {
            FlowRow(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                SecondaryButton(
                    if (isFavorite) "В избранном" else "В избранное",
                    onClick = { viewModel.toggleFavorite(movie.id) },
                    active = isFavorite,
                    icon = if (isFavorite) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                )
                movie.trailer?.takeIf { it.isNotBlank() }?.let { trailer ->
                    PrimaryButton("Трейлер", icon = Icons.Filled.PlayArrow, onClick = {
                        Analytics.trailer(movie.id)
                        viewModel.recordTrailerOpen(movie.id)
                        val intent = Intent(
                            Intent.ACTION_VIEW,
                            Uri.parse("https://www.youtube.com/watch?v=$trailer"),
                        )
                        runCatching { context.startActivity(intent) }
                    })
                }
            }
        }

        item {
            Text(
                movie.descriptionText.ifBlank { "Описание отсутствует." },
                style = AppText.body,
                color = Soft,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
        }

        if (cast.isNotEmpty()) {
            item {
                SectionHead(
                    "В ГЛАВНЫХ РОЛЯХ",
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
            }
            item {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(cast, key = { it.name }) { member ->
                        CastCard(member) { onOpenPerson(member.name) }
                    }
                }
            }
        }

        if (movie.facts.isNotEmpty()) {
            item {
                Column(Modifier.padding(horizontal = 16.dp)) {
                    SectionHead("ИНТЕРЕСНЫЕ ФАКТЫ")
                    movie.facts.take(6).forEach { fact ->
                        Row(Modifier.padding(bottom = 8.dp)) {
                            Text("— ", style = AppText.bodySmall, color = Blue2)
                            Text(fact, style = AppText.bodySmall, color = Soft)
                        }
                    }
                }
            }
        }

        if (series.size > 1) {
            val seriesName = movie.series?.name
                ?.replace(COLLECTION_SUFFIX, "")
                ?.trim()
                ?.takeIf { it.isNotBlank() }
                ?.uppercase(Locale.getDefault()) ?: "ФИЛЬМЫ"
            item {
                SectionHead(
                    "СЕРИЯ «$seriesName»",
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
            }
            item {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(9.dp),
                ) {
                    itemsIndexed(series, key = { _, part -> part.id }) { index, part ->
                        SeriesCard(
                            movie = part,
                            number = index + 1,
                            current = part.id == movie.id,
                            onClick = {
                                Analytics.seriesOpen(part.id, movie.series?.id ?: 0)
                                onOpenMovie(part.id)
                            },
                        )
                    }
                }
            }
        }

        if (similar.isNotEmpty()) {
            item {
                SectionHead(
                    "ПОХОЖЕЕ",
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
            }
            item {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(9.dp),
                ) {
                    itemsIndexed(similar, key = { _, item -> item.id }) { index, item ->
                        RailCard(
                            movie = item,
                            onClick = {
                                Analytics.similarOpen(item.id, movie.id)
                                viewModel.recordSimilarOpen(item.id)
                                onOpenMovie(item.id)
                            },
                        )
                    }
                }
            }
        }
    }

        // Кнопки поверх прокрутки: назад и меню действий всегда на экране.
        Row(
            Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            CircleButton(Icons.AutoMirrored.Filled.ArrowBack, "Назад", onBack)
            Box {
                CircleButton(Icons.Filled.MoreVert, "Ещё", onClick = { menuOpen = true })
                AppDropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    AppMenuItem("Поделиться", icon = Icons.Filled.Share) {
                        menuOpen = false
                        share()
                    }
                    AppMenuItem("В подборку", icon = Icons.Filled.Add) {
                        menuOpen = false
                        collectionsOpen = true
                    }
                    if (isFavorite) {
                        AppMenuItem(
                            if (isWatched) "Вернуть в избранное" else "Отметить просмотренным",
                            icon = Icons.Filled.Check,
                        ) {
                            menuOpen = false
                            viewModel.toggleWatched(movie.id)
                        }
                    }
                }
            }
        }
    }

    if (collectionsOpen) {
        AddToCollectionSheet(
            viewModel = viewModel,
            movieId = movie.id,
            onDismiss = { collectionsOpen = false },
        )
    }

    if (infoOpen) {
        MovieInfoSheet(
            movie = movie,
            onDismiss = { infoOpen = false },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MovieInfoSheet(
    movie: Movie,
    onDismiss: () -> Unit,
) {
    val box = movie.boxOffice
    val awards = movie.awards
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = Panel,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
        ) {
            Text("ИНФОРМАЦИЯ О ФИЛЬМЕ", style = AppText.h2.copy(fontSize = 15.sp), color = White)
            Text(
                movie.title + (movie.year?.takeIf { it.isNotBlank() }?.let { " ($it)" } ?: ""),
                style = AppText.bodySmall,
                color = Muted,
                modifier = Modifier.padding(top = 6.dp),
            )

            val rows = listOfNotNull(
                box?.budget?.let { "Бюджет" to moneyLabel(it, box.budgetCurrency) },
                box?.world?.let { "Сборы в мире" to moneyLabel(it, box.worldCurrency) },
                box?.usa?.let { "Сборы в США" to moneyLabel(it, box.usaCurrency) },
                box?.russia?.let { "Сборы в России" to moneyLabel(it, box.russiaCurrency) },
            ).filter { it.second.isNotBlank() }
            if (rows.isNotEmpty()) {
                Text(
                    "БЮДЖЕТ И СБОРЫ",
                    style = AppText.meta,
                    color = Muted,
                    modifier = Modifier.padding(top = 20.dp, bottom = 8.dp),
                )
                rows.forEach { (label, value) ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(vertical = 7.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(label, style = AppText.bodySmall, color = Muted)
                        Text(value, style = AppText.body, color = White)
                    }
                }
            }

            if (awards.isNotEmpty()) {
                val wins = awards.count { it.win }
                Text(
                    "НАГРАДЫ И НОМИНАЦИИ",
                    style = AppText.meta,
                    color = Muted,
                    modifier = Modifier.padding(top = 20.dp, bottom = 4.dp),
                )
                Text(
                    listOfNotNull(
                        wins.takeIf { it > 0 }?.let { "Побед: $it" },
                        (awards.size - wins).takeIf { it > 0 }?.let { "Номинаций: $it" },
                    ).joinToString(" · "),
                    style = AppText.meta,
                    color = Muted,
                    modifier = Modifier.padding(bottom = 8.dp),
                )
                awards.forEach { award ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(vertical = 6.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        Text(
                            if (award.win) "★" else "☆",
                            style = AppText.body,
                            color = if (award.win) Color(0xFFFFD166) else Muted,
                            modifier = Modifier.width(24.dp),
                        )
                        Column(Modifier.weight(1f)) {
                            Text(award.name, style = AppText.bodySmall, color = White)
                            val sub = listOfNotNull(
                                award.nomination?.takeIf { it.isNotBlank() },
                                award.year?.let { "($it)" },
                            ).joinToString(" ")
                            if (sub.isNotBlank()) {
                                Text(sub, style = AppText.meta, color = Muted)
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AddToCollectionSheet(
    viewModel: MainViewModel,
    movieId: Long,
    onDismiss: () -> Unit,
) {
    val mine by viewModel.userCollections.collectAsState()
    var name by remember { mutableStateOf("") }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = Panel,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 20.dp),
        ) {
            Text("В ПОДБОРКУ", style = AppText.h2.copy(fontSize = 15.sp), color = White)
            Text(
                "Отметь подборки, куда добавить фильм.",
                style = AppText.bodySmall,
                color = Muted,
                modifier = Modifier.padding(top = 6.dp),
            )

            Row(
                Modifier.fillMaxWidth().padding(top = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BasicTextField(
                    value = name,
                    onValueChange = { if (it.length <= 60) name = it },
                    singleLine = true,
                    textStyle = AppText.body.copy(color = White),
                    cursorBrush = SolidColor(Blue2),
                    modifier = Modifier
                        .weight(1f)
                        .height(44.dp)
                        .clip(RoundedCornerShape(9.dp))
                        .background(Color(0xFF10141B))
                        .border(1.dp, Line, RoundedCornerShape(9.dp))
                        .padding(horizontal = 12.dp),
                    decorationBox = { inner ->
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.CenterStart) {
                            if (name.isEmpty()) {
                                Text("Новая подборка…", style = AppText.body, color = Color(0xFF667080))
                            }
                            inner()
                        }
                    },
                )
                Spacer(Modifier.width(8.dp))
                PrimaryButton(
                    "Создать",
                    onClick = {
                        if (name.isNotBlank()) {
                            viewModel.createCollection(name, movieId)
                            name = ""
                        }
                    },
                )
            }

            if (mine.isEmpty()) {
                Text(
                    "Пока нет подборок — создай первую выше.",
                    style = AppText.bodySmall,
                    color = Muted,
                    modifier = Modifier.padding(top = 16.dp),
                )
            }

            Column(Modifier.fillMaxWidth().padding(top = 10.dp)) {
                mine.forEach { collection ->
                    val has = movieId in collection.movieIds
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(9.dp))
                            .clickable {
                                if (has) {
                                    viewModel.removeFromCollection(collection.id, movieId)
                                } else {
                                    viewModel.addToCollection(collection.id, movieId)
                                }
                            }
                            .padding(vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                collection.title,
                                style = AppText.body,
                                color = White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                "${collection.movieIds.size} ${filmsWord(collection.movieIds.size).lowercase()}",
                                style = AppText.meta,
                                color = Muted,
                            )
                        }
                        Icon(
                            if (has) Icons.Filled.Check else Icons.Filled.Add,
                            contentDescription = if (has) "Добавлено" else "Добавить",
                            tint = if (has) Blue2 else Muted,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SeriesCard(
    movie: Movie,
    number: Int,
    current: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier
            .width(112.dp)
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick),
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(2f / 3f)
                .clip(RoundedCornerShape(8.dp))
                .background(Panel)
                .border(
                    width = if (current) 2.dp else 1.dp,
                    color = if (current) Blue2 else Line,
                    shape = RoundedCornerShape(8.dp),
                ),
        ) {
            RemoteImage(
                urls = Media.posterUrls(movie),
                contentDescription = movie.title,
                modifier = Modifier.fillMaxSize(),
            )
            Box(
                Modifier
                    .align(Alignment.TopStart)
                    .padding(6.dp)
                    .clip(RoundedCornerShape(100.dp))
                    .background(Bg.copy(alpha = 0.82f))
                    .border(1.dp, Line.copy(alpha = 0.7f), RoundedCornerShape(100.dp))
                    .padding(horizontal = 7.dp, vertical = 2.dp),
            ) {
                Text(
                    number.toString(),
                    style = AppText.meta.copy(fontSize = 9.sp),
                    color = Blue2,
                )
            }
        }
        // Фиксированная высота подписей: карточки не «прыгают» при прокрутке.
        Column(Modifier.height(58.dp).padding(top = 6.dp)) {
            Text(
                movie.title.ifBlank { "Без названия" },
                style = AppText.chip.copy(fontSize = 10.5.sp, lineHeight = 14.sp),
                color = if (current) White else Color(0xFFC6CCD5),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            movie.year?.takeIf { it.isNotBlank() }?.let {
                Text(
                    it,
                    style = AppText.meta.copy(fontSize = 9.sp, lineHeight = 12.sp),
                    color = Muted,
                    modifier = Modifier.padding(top = 1.dp),
                )
            }
        }
    }
}

@Composable
private fun CastCard(member: CastMember, onClick: () -> Unit) {
    // Фиксированная высота карточки: имена и роли разной длины не дёргают блок ниже.
    // Роль даём в две строки — длинные персонажи раньше обрезались.
    Column(
        Modifier
            .width(112.dp)
            .height(184.dp)
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier
                .size(86.dp)
                .clip(CircleShape)
                .background(Panel)
                .border(1.dp, Line, CircleShape),
        ) {
            RemoteImage(
                urls = Media.personPhoto(member.photo),
                contentDescription = member.name,
                modifier = Modifier.fillMaxSize().clip(CircleShape),
            )
        }
        Text(
            member.name,
            style = AppText.chip.copy(fontSize = 11.sp, lineHeight = 14.sp),
            color = White,
            maxLines = 2,
            minLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 7.dp, start = 2.dp, end = 2.dp),
        )
        member.character?.takeIf { it.isNotBlank() }?.let {
            Text(
                it,
                style = AppText.meta.copy(fontSize = 9.sp, lineHeight = 12.sp),
                color = Muted,
                maxLines = 2,
                minLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 2.dp, start = 2.dp, end = 2.dp),
            )
        }
    }
}

/** Маленькая круглая кнопка «i» рядом с жанрами — как на сайте. */
@Composable
private fun InfoTrigger(onClick: () -> Unit) {
    Box(
        Modifier
            .size(26.dp)
            .clip(CircleShape)
            .border(1.dp, Color(0xFF2F3948), CircleShape)
            .clickScale(scaleDown = 0.88f, onClick = onClick)
            .semantics { contentDescription = "Информация о фильме" },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            "i",
            style = AppText.h2.copy(fontSize = 13.sp, lineHeight = 13.sp),
            color = Color(0xFF8E99AB),
        )
    }
}

@Composable
private fun InfoChip(text: String, subtle: Boolean = false) {
    Box(
        Modifier
            .clip(RoundedCornerShape(100.dp))
            .background(if (subtle) Color.Transparent else Panel)
            .border(1.dp, if (subtle) Line.copy(alpha = 0.7f) else Line, RoundedCornerShape(100.dp))
            .padding(horizontal = 11.dp, vertical = 6.dp),
    ) {
        Text(
            text,
            style = AppText.chip,
            color = if (subtle) Muted else Color(0xFFC6CCD5),
        )
    }
}

@Composable
private fun RatingPill(label: String?, value: String, tone: Double?) {
    val (content, stroke) = when {
        tone == null -> Muted to Line
        tone >= 7.5 -> Good to GoodLine
        tone >= 6.0 -> Mid to MidLine
        else -> Bad to BadLine
    }
    Row(
        Modifier
            .clip(RoundedCornerShape(8.dp))
            .border(1.dp, stroke, RoundedCornerShape(8.dp))
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        label?.let { Text(it, style = AppText.meta.copy(fontSize = 8.sp), color = Muted) }
        Text(value, style = AppText.monoMedium, color = content)
    }
}
