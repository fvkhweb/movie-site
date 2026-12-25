package ru.fvkhweb.movies.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import java.util.Locale
import ru.fvkhweb.movies.data.Media
import ru.fvkhweb.movies.data.model.Movie
import ru.fvkhweb.movies.ui.formatDateRu
import ru.fvkhweb.movies.ui.theme.AppText
import ru.fvkhweb.movies.ui.theme.Bg
import ru.fvkhweb.movies.ui.theme.Bad
import ru.fvkhweb.movies.ui.theme.Blue
import ru.fvkhweb.movies.ui.theme.Blue2
import ru.fvkhweb.movies.ui.theme.Line
import ru.fvkhweb.movies.ui.theme.Muted
import ru.fvkhweb.movies.ui.theme.Panel
import ru.fvkhweb.movies.ui.theme.Panel2
import ru.fvkhweb.movies.ui.theme.White

/**
 * skipVertical — для широких контейнеров (шапка-кадр): вертикальную картинку
 * (например, вертикальный «кадр» из Кинопоиска) пропускаем и берём следующий
 * адрес, иначе Crop вырезает из неё только середину.
 */
@Composable
fun RemoteImage(
    urls: List<String>,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop,
    alignment: Alignment = Alignment.Center,
    skipVertical: Boolean = false,
) {
    var index by remember(urls) { mutableIntStateOf(0) }
    Box(modifier.background(Panel2)) {
        if (urls.isNotEmpty()) {
            AsyncImage(
                model = ImageRequest.Builder(LocalContext.current)
                    .data(urls[index.coerceIn(0, urls.lastIndex)])
                    .crossfade(160)
                    .build(),
                contentDescription = contentDescription,
                contentScale = contentScale,
                alignment = alignment,
                modifier = Modifier.fillMaxSize(),
                onSuccess = { state ->
                    val drawable = state.result.drawable
                    if (skipVertical &&
                        drawable.intrinsicHeight > drawable.intrinsicWidth &&
                        index < urls.lastIndex
                    ) {
                        index += 1
                    }
                },
                onError = {
                    if (index < urls.lastIndex) index += 1
                },
            )
        }
    }
}

/**
 * Шапка-мозаика из постеров: все постеры без зазоров, скруглённые углы,
 * затемнение сверху и мягкий переход в фон страницы снизу.
 */
@Composable
fun PosterCollage(
    posters: List<Movie>,
    modifier: Modifier = Modifier,
    height: Dp = 190.dp,
    shape: Shape = RoundedCornerShape(18.dp),
) {
    val items = posters.distinctBy { it.id }
    val rows = when {
        items.size <= 4 -> 1
        items.size <= 12 -> 2
        else -> 3
    }
    val perRow = if (rows == 0) 0 else (items.size + rows - 1) / rows

    Box(
        modifier
            .fillMaxWidth()
            .height(height)
            .clip(shape),
    ) {
        if (items.isEmpty()) {
            Box(Modifier.fillMaxSize().background(Panel))
        } else {
            Column(Modifier.fillMaxSize()) {
                items.chunked(perRow.coerceAtLeast(1)).take(rows).forEach { row ->
                    Row(Modifier.weight(1f).fillMaxWidth()) {
                        row.forEach { movie ->
                            RemoteImage(
                                urls = Media.posterUrls(movie),
                                contentDescription = null,
                                modifier = Modifier.weight(1f).fillMaxHeight(),
                            )
                        }
                    }
                }
            }
        }
        Box(
            Modifier
                .matchParentSize()
                .background(
                    Brush.verticalGradient(
                        0f to Bg.copy(alpha = 0.72f),
                        0.22f to Bg.copy(alpha = 0.18f),
                        0.55f to Color.Transparent,
                        1f to Bg,
                    ),
                ),
        )
        Box(
            Modifier
                .matchParentSize()
                .background(
                    Brush.horizontalGradient(
                        0f to Bg.copy(alpha = 0.45f),
                        0.12f to Color.Transparent,
                        0.88f to Color.Transparent,
                        1f to Bg.copy(alpha = 0.45f),
                    ),
                ),
        )
    }
}

/** Выводит элемент за горизонтальные отступы списка: шапка во всю ширину экрана. */
fun Modifier.fullBleed(horizontal: Dp = 16.dp): Modifier = this.layout { measurable, constraints ->
    val extra = horizontal.roundToPx()
    val width = constraints.maxWidth + extra * 2
    val placeable = measurable.measure(
        constraints.copy(minWidth = width, maxWidth = width),
    )
    layout(constraints.maxWidth, placeable.height) {
        placeable.place(-extra, 0)
    }
}

/** Число колонок как на сайте: телефон — 2, планшет — 4, широкий экран — 5. */
@Composable
fun gridColumns(): Int {
    val width = LocalConfiguration.current.screenWidthDp
    return when {
        width < 600 -> 2
        width < 900 -> 4
        else -> 5
    }
}

/** Плотная сетка «только постеры»: телефон — 3, планшет — 5, широкий экран — 6. */
@Composable
fun compactColumns(): Int {
    val width = LocalConfiguration.current.screenWidthDp
    return when {
        width < 600 -> 3
        width < 900 -> 5
        else -> 6
    }
}

/** Постер без подписи и плашек — для компактного вида каталога. */
@Composable
fun CompactPoster(
    movie: Movie,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier
            .fillMaxWidth()
            .aspectRatio(2f / 3f)
            .clip(RoundedCornerShape(6.dp))
            .background(Panel)
            .clickScale(scaleDown = 0.93f, onClick = onClick),
    ) {
        RemoteImage(
            urls = Media.posterUrls(movie),
            contentDescription = movie.title,
            modifier = Modifier.fillMaxSize(),
        )
    }
}

@Composable
fun SectionHead(
    title: String,
    meta: String = "",
    modifier: Modifier = Modifier,
    metaStyle: TextStyle = AppText.meta,
    onClick: (() -> Unit)? = null,
    trailingIcon: ImageVector? = null,
    revealKey: String? = null,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .staggerReveal(index = 0, duration = 260, offsetY = 12f, key = revealKey)
            .padding(top = 26.dp, bottom = 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Bottom,
    ) {
        Text(
            title,
            style = AppText.section,
            color = White,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
        )
        if (meta.isNotBlank() || trailingIcon != null) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(start = 10.dp),
            ) {
                if (meta.isNotBlank()) {
                    Text(meta, style = metaStyle, color = Muted, maxLines = 1)
                }
                if (trailingIcon != null) {
                    Spacer(Modifier.width(5.dp))
                    Icon(trailingIcon, contentDescription = null, tint = Muted, modifier = Modifier.size(13.dp))
                }
            }
        }
    }
}

/** Заметная плашка о том, что каталог сейчас обновляется или открыт из кэша. */
@Composable
fun SyncStatus(
    refreshing: Boolean,
    offline: Boolean,
    modifier: Modifier = Modifier,
) {
    AnimatedVisibility(
        visible = refreshing || offline,
        enter = fadeIn(animationSpec = tween(160)) + expandVertically(animationSpec = tween(180)),
        exit = fadeOut(animationSpec = tween(120)) + shrinkVertically(animationSpec = tween(140)),
        modifier = modifier,
    ) {
        val shape = RoundedCornerShape(8.dp)
        val accent = if (offline) Bad else Blue2
        Row(
            Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(accent.copy(alpha = 0.09f))
                .border(1.dp, accent.copy(alpha = 0.3f), shape)
                .padding(horizontal = 10.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (refreshing) {
                CircularProgressIndicator(
                    color = Blue2,
                    strokeWidth = 1.5.dp,
                    modifier = Modifier.size(12.dp),
                )
            } else {
                Box(
                    Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(Muted),
                )
            }
            Spacer(Modifier.width(8.dp))
            Text(
                text = if (offline) "ОФЛАЙН · ДАННЫЕ ИЗ КЭША" else "ОБНОВЛЕНИЕ КАТАЛОГА…",
                style = AppText.tag.copy(fontSize = 9.5.sp),
                color = accent,
            )
            Spacer(Modifier.weight(1f))
            if (refreshing) {
                Text(
                    "ПОДОЖДИТЕ",
                    style = AppText.meta.copy(fontSize = 8.sp),
                    color = Muted,
                )
            }
        }
    }
}

@Composable
fun RatingBadge(value: Double, modifier: Modifier = Modifier) {
    Box(
        modifier
            .clip(RoundedCornerShape(4.dp))
            .background(Color(0xCC090B0F))
            .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(4.dp))
            .padding(horizontal = 5.dp, vertical = 3.dp),
    ) {
        Text(
            "★ " + String.format(Locale.US, "%.1f", value),
            style = AppText.mono.copy(fontSize = 9.5.sp),
            color = Color(0xFFDCE5FF),
        )
    }
}

@Composable
fun HeartButton(
    isFavorite: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Int = 28,
) {
    val pop = remember { Animatable(1f) }
    LaunchedEffect(isFavorite) {
        pop.animateTo(1.32f, spring(dampingRatio = 0.38f, stiffness = Spring.StiffnessMedium))
        pop.animateTo(1f, spring(dampingRatio = 0.55f, stiffness = Spring.StiffnessMedium))
    }
    val background by animateColorAsState(
        targetValue = if (isFavorite) Blue.copy(alpha = 0.24f) else Color(0xB8090B0F),
        animationSpec = tween(220),
        label = "heart-bg",
    )
    val borderColor by animateColorAsState(
        targetValue = if (isFavorite) Blue.copy(alpha = 0.6f) else Color.White.copy(alpha = 0.12f),
        animationSpec = tween(220),
        label = "heart-border",
    )
    Box(
        modifier
            .size(size.dp)
            .graphicsLayer {
                scaleX = pop.value
                scaleY = pop.value
            }
            .clip(CircleShape)
            .background(background)
            .border(1.dp, borderColor, CircleShape)
            .clickScale(scaleDown = 0.86f, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = if (isFavorite) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
            contentDescription = if (isFavorite) "В избранном" else "В избранное",
            tint = if (isFavorite) Blue2 else White,
            modifier = Modifier.size((size * 0.52f).dp),
        )
    }
}

/** Отметка «просмотрено» — подмножество избранного, как на сайте. */
@Composable
fun WatchedButton(
    watched: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Int = 24,
) {
    val background by animateColorAsState(
        targetValue = if (watched) Blue.copy(alpha = 0.3f) else Color(0xB8090B0F),
        animationSpec = tween(220),
        label = "watched-bg",
    )
    val borderColor by animateColorAsState(
        targetValue = if (watched) Blue.copy(alpha = 0.65f) else Color.White.copy(alpha = 0.12f),
        animationSpec = tween(220),
        label = "watched-border",
    )
    Box(
        modifier
            .size(size.dp)
            .clip(CircleShape)
            .background(background)
            .border(1.dp, borderColor, CircleShape)
            .clickScale(scaleDown = 0.86f, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = Icons.Filled.Check,
            contentDescription = if (watched) "Просмотрено" else "Отметить просмотренным",
            tint = if (watched) Blue2 else White,
            modifier = Modifier.size((size * 0.6f).dp),
        )
    }
}

/** Плашка «Скоро в кино» на постере. */
@Composable
fun SoonBadge(modifier: Modifier = Modifier) {    Box(
        modifier
            .fillMaxWidth()
            .background(
                Brush.verticalGradient(
                    0f to Color.Transparent,
                    1f to Color(0xF5090B0F),
                ),
            )
            .padding(top = 12.dp)
            .padding(horizontal = 8.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.fillMaxWidth().height(1.dp).background(Color(0x997FA0FF)))
            Text(
                "СКОРО В КИНО",
                style = AppText.posterSoon,
                color = Color(0xFFE3EBFF),
                maxLines = 1,
                modifier = Modifier.padding(top = 7.dp),
            )
        }
    }
}

@Composable
fun MovieCard(
    movie: Movie,
    genreName: String,
    isFavorite: Boolean,
    onClick: () -> Unit,
    onToggleFavorite: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    revealIndex: Int = 0,
    isWatched: Boolean? = null,
    onToggleWatched: (() -> Unit)? = null,
) {
    val soon = Movie.isSoonRelease(movie.releaseDate)
    Column(
        modifier = modifier
            .staggerReveal(index = revealIndex, key = "movie-${movie.id}")
            .clickScale(scaleDown = 0.97f, onClick = onClick),
    ) {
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
            Box(
                Modifier
                    .matchParentSize()
                    .background(
                        Brush.verticalGradient(
                            0.5f to Color.Transparent,
                            1f to Color.Black.copy(alpha = 0.35f),
                        ),
                    ),
            )
            movie.displayRating?.let {
                RatingBadge(it, Modifier.align(Alignment.TopStart).padding(6.dp))
            }
            HeartButton(
                isFavorite = isFavorite,
                onClick = onToggleFavorite,
                modifier = Modifier.align(Alignment.TopEnd).padding(6.dp),
                size = 27,
            )
            if (isWatched != null && onToggleWatched != null) {
                WatchedButton(
                    watched = isWatched,
                    onClick = onToggleWatched,
                    modifier = Modifier.align(Alignment.TopEnd).padding(top = 39.dp, end = 7.dp),
                )
            }
            if (soon && subtitle == null) {
                SoonBadge(Modifier.align(Alignment.BottomCenter))
            }
        }
        Text(
            text = movie.title.ifBlank { "Без названия" },
            style = AppText.cardTitle,
            color = White,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 7.dp),
        )
        val sub = subtitle ?: if (soon && !movie.releaseDate.isNullOrBlank()) {
            "В КИНО " + formatDateRu(movie.releaseDate).uppercase()
        } else {
            listOfNotNull(
                movie.year?.takeIf { it.isNotBlank() },
                genreName.uppercase().takeIf { it.isNotBlank() },
            ).joinToString("\u00A0·\u00A0")
        }
        if (sub.isNotBlank()) {
            Text(
                text = sub,
                style = AppText.meta,
                color = Muted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 3.dp),
            )
        }
    }
}

@Composable
fun RailCard(
    movie: Movie,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    revealIndex: Int = 0,
) {
    Column(
        modifier = modifier
            .width(140.dp)
            .staggerReveal(index = revealIndex, key = "rail-${movie.id}")
            .clickScale(scaleDown = 0.96f, onClick = onClick),
    ) {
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
            Box(
                Modifier
                    .matchParentSize()
                    .background(
                        Brush.verticalGradient(
                            0.5f to Color.Transparent,
                            1f to Color.Black.copy(alpha = 0.35f),
                        ),
                    ),
            )
            if (Movie.isSoonRelease(movie.releaseDate) && subtitle == null) {
                SoonBadge(Modifier.align(Alignment.BottomCenter))
            }
        }
        Text(
            text = movie.title.ifBlank { "Без названия" },
            style = AppText.cardTitle,
            color = White,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 7.dp),
        )
        val sub = subtitle ?: when {
            movie.displayRating != null -> "★ " + String.format(Locale.US, "%.1f", movie.displayRating)
            else -> movie.year.orEmpty()
        }
        if (sub.isNotBlank()) {
            Text(
                text = sub,
                style = AppText.meta,
                color = Muted,
                maxLines = 1,
                modifier = Modifier.padding(top = 3.dp),
            )
        }
    }
}

/** Кнопка «наверх»: появляется, когда список прокручен далеко вниз. */
@Composable
fun ScrollToTop(
    visible: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(animationSpec = tween(160)),
        exit = fadeOut(animationSpec = tween(120)),
        modifier = modifier,
    ) {
        Box(
            Modifier
                .size(42.dp)
                .clip(CircleShape)
                .background(Color(0xEE090B0F))
                .border(1.dp, Line, CircleShape)
                .clickable(onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.Filled.KeyboardArrowUp,
                contentDescription = "Наверх",
                tint = White,
                modifier = Modifier.size(22.dp),
            )
        }
    }
}

/** Не даёт пагинатору утащить страницу, когда горизонтальная лента уже докручена. */
fun Modifier.blockPagerSwipe(): Modifier = nestedScroll(object : NestedScrollConnection {
    override fun onPostScroll(
        consumed: Offset,
        available: Offset,
        source: NestedScrollSource,
    ): Offset = if (available.x != 0f) available else Offset.Zero
})

/** Капсула-переключатель: выделение плавно едет к выбранному разделу. */
@Composable
fun SegmentedTabs(
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val bounds = remember { mutableStateMapOf<Int, Rect>() }
    val target = bounds[selectedIndex]

    val pillLeft by animateDpAsState(
        targetValue = target?.let { with(density) { it.left.toDp() } } ?: 0.dp,
        animationSpec = spring(dampingRatio = 0.85f, stiffness = Spring.StiffnessMediumLow),
        label = "segment-left",
    )
    val pillWidth by animateDpAsState(
        targetValue = target?.let { with(density) { it.width.toDp() } } ?: 0.dp,
        animationSpec = spring(dampingRatio = 0.85f, stiffness = Spring.StiffnessMediumLow),
        label = "segment-width",
    )
    val pillHeight by animateDpAsState(
        targetValue = target?.let { with(density) { it.height.toDp() } } ?: 0.dp,
        animationSpec = spring(dampingRatio = 0.85f, stiffness = Spring.StiffnessMediumLow),
        label = "segment-height",
    )

    Box(
        modifier
            .clip(RoundedCornerShape(100.dp))
            .background(Panel)
            .border(1.dp, Line, RoundedCornerShape(100.dp))
            .padding(3.dp),
    ) {
        Box(
            Modifier
                .offset(x = pillLeft)
                .width(pillWidth)
                .height(pillHeight)
                .clip(RoundedCornerShape(100.dp))
                .background(Blue.copy(alpha = 0.55f)),
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            options.forEachIndexed { index, label ->
                val active = index == selectedIndex
                val textColor by animateColorAsState(
                    targetValue = if (active) Color(0xFFDBE6FF) else Color(0xFF8B95A6),
                    animationSpec = tween(180),
                    label = "segment-text",
                )
                Box(
                    Modifier
                        .onGloballyPositioned { coordinates ->
                            val position = coordinates.positionInParent()
                            bounds[index] = Rect(
                                left = position.x,
                                top = position.y,
                                right = position.x + coordinates.size.width,
                                bottom = position.y + coordinates.size.height,
                            )
                        }
                        .clip(RoundedCornerShape(100.dp))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                        ) { onSelect(index) }
                        .padding(horizontal = 18.dp, vertical = 9.dp),
                ) {
                    Text(
                        label,
                        style = AppText.meta.copy(fontSize = 10.sp, letterSpacing = 0.6.sp),
                        color = textColor,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

/** Выпадающее меню в оформлении приложения: тёмная панель, скругление, тонкая рамка. */
@Composable
fun AppDropdownMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismissRequest,
        containerColor = Panel,
        shape = RoundedCornerShape(12.dp),
        tonalElevation = 0.dp,
        shadowElevation = 16.dp,
        border = BorderStroke(1.dp, Line),
        content = content,
    )
}

@Composable
fun AppMenuItem(
    text: String,
    color: Color = White,
    icon: ImageVector? = null,
    onClick: () -> Unit,
) {
    DropdownMenuItem(
        text = { Text(text, style = AppText.bodySmall, color = color) },
        onClick = onClick,
        leadingIcon = icon?.let { vector ->
            {
                Icon(
                    vector,
                    contentDescription = null,
                    tint = color,
                    modifier = Modifier.size(17.dp),
                )
            }
        },
    )
}

@Composable
fun Chip(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    trailingIcon: ImageVector? = null,
) {
    val shape = RoundedCornerShape(100.dp)
    val background by animateColorAsState(
        targetValue = if (selected) Blue.copy(alpha = 0.18f) else Color.Transparent,
        animationSpec = tween(180),
        label = "chip-bg",
    )
    val stroke by animateColorAsState(
        targetValue = if (selected) Blue else Line,
        animationSpec = tween(180),
        label = "chip-stroke",
    )
    val contentColor by animateColorAsState(
        targetValue = if (selected) Color(0xFFDBE6FF) else Color(0xFF9CA6B5),
        animationSpec = tween(180),
        label = "chip-text",
    )
    val scale by animateFloatAsState(
        targetValue = if (selected) 1.04f else 1f,
        animationSpec = spring(dampingRatio = 0.55f, stiffness = Spring.StiffnessMedium),
        label = "chip-scale",
    )
    Box(
        modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(shape)
            .background(background)
            .border(1.dp, stroke, shape)
            .clickScale(scaleDown = 0.93f, onClick = onClick)
            .padding(horizontal = 13.dp, vertical = 8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text,
                style = AppText.chip,
                color = contentColor,
            )
            if (trailingIcon != null) {
                Spacer(Modifier.width(6.dp))
                Icon(
                    trailingIcon,
                    contentDescription = null,
                    tint = contentColor,
                    modifier = Modifier.size(12.dp),
                )
            }
        }
    }
}

@Composable
fun PrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    suffix: String? = null,
    icon: ImageVector? = null,
    trailingIcon: ImageVector? = null,
) {
    Row(
        modifier
            .height(40.dp)
            .clip(RoundedCornerShape(9.dp))
            .background(Blue)
            .clickScale(scaleDown = 0.95f, onClick = onClick)
            .padding(horizontal = 14.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(7.dp))
        }
        Text(
            text,
            style = AppText.button,
            color = Color.White,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
        )
        if (suffix != null) {
            Spacer(Modifier.width(6.dp))
            Text(suffix, style = AppText.button, color = Color.White, maxLines = 1)
        }
        if (trailingIcon != null) {
            Spacer(Modifier.width(7.dp))
            Icon(trailingIcon, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
        }
    }
}

@Composable
fun SecondaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    active: Boolean = false,
    icon: ImageVector? = null,
    trailingIcon: ImageVector? = null,
) {
    val background by animateColorAsState(
        targetValue = if (active) Blue.copy(alpha = 0.16f) else Color.Transparent,
        animationSpec = tween(180),
        label = "secondary-bg",
    )
    val stroke by animateColorAsState(
        targetValue = if (active) Blue else Line,
        animationSpec = tween(180),
        label = "secondary-stroke",
    )
    val contentColor by animateColorAsState(
        targetValue = if (active) Color(0xFFDBE6FF) else Color(0xFFC6CCD5),
        animationSpec = tween(180),
        label = "secondary-text",
    )
    Row(
        modifier
            .height(40.dp)
            .clip(RoundedCornerShape(9.dp))
            .background(background)
            .border(1.dp, stroke, RoundedCornerShape(9.dp))
            .clickScale(scaleDown = 0.95f, onClick = onClick)
            .padding(horizontal = 12.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = contentColor, modifier = Modifier.size(17.dp))
            Spacer(Modifier.width(7.dp))
        }
        Text(
            text,
            style = AppText.button,
            color = contentColor,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
        )
        if (trailingIcon != null) {
            Spacer(Modifier.width(6.dp))
            Icon(trailingIcon, contentDescription = null, tint = contentColor, modifier = Modifier.size(17.dp))
        }
    }
}

@Composable
fun CircleButton(
    icon: ImageVector,
    contentDescription: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Int = 38,
) {
    Box(
        modifier
            .size(size.dp)
            .clip(CircleShape)
            .background(Color(0xCC090B0F))
            .border(1.dp, Line, CircleShape)
            .clickScale(scaleDown = 0.9f, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            icon,
            contentDescription = contentDescription,
            tint = White,
            modifier = Modifier.size((size * 0.5f).dp),
        )
    }
}

@Composable
fun EmptyState(text: String, modifier: Modifier = Modifier) {
    Box(
        modifier
            .fillMaxWidth()
            .padding(vertical = 40.dp, horizontal = 16.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = AppText.bodySmall, color = Muted)
    }
}

@Composable
fun LoadingState(text: String = "Обновление каталога…", modifier: Modifier = Modifier) {
    val pulse = rememberInfiniteTransition(label = "loading-pulse")
    val scale by pulse.animateFloat(
        initialValue = 0.92f,
        targetValue = 1.08f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 900),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "loading-scale",
    )
    val textAlpha by pulse.animateFloat(
        initialValue = 0.45f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 900),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "loading-text-alpha",
    )
    Column(
        modifier.fillMaxSize().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        CircularProgressIndicator(
            color = Blue,
            strokeWidth = 2.dp,
            modifier = Modifier
                .size(30.dp)
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                },
        )
        Spacer(Modifier.height(16.dp))
        Text(text, style = AppText.bodySmall, color = Muted.copy(alpha = textAlpha))
    }
}

@Composable
fun ErrorState(message: String, onRetry: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier.fillMaxSize().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(message, style = AppText.body, color = Color(0xFFC6CCD5))
        Spacer(Modifier.height(16.dp))
        PrimaryButton("Повторить", onRetry)
    }
}
