package ru.fvkhweb.movies.ui.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.launch
import ru.fvkhweb.movies.data.CatalogState
import ru.fvkhweb.movies.data.FeedCollection
import ru.fvkhweb.movies.data.Media
import ru.fvkhweb.movies.data.model.Movie
import ru.fvkhweb.movies.ui.MainViewModel
import ru.fvkhweb.movies.ui.components.ErrorState
import ru.fvkhweb.movies.ui.components.LoadingState
import ru.fvkhweb.movies.ui.components.RemoteImage
import ru.fvkhweb.movies.ui.components.SegmentedTabs
import ru.fvkhweb.movies.ui.components.SyncStatus
import ru.fvkhweb.movies.ui.components.clickScale
import ru.fvkhweb.movies.ui.runtimeLabel
import ru.fvkhweb.movies.ui.theme.AppText
import ru.fvkhweb.movies.ui.theme.Bg
import ru.fvkhweb.movies.ui.theme.Blue2
import ru.fvkhweb.movies.ui.theme.Good
import ru.fvkhweb.movies.ui.theme.Line
import ru.fvkhweb.movies.ui.theme.Muted
import ru.fvkhweb.movies.ui.theme.Panel
import ru.fvkhweb.movies.ui.theme.White

private const val TAB_FOR_YOU = 0
private const val TAB_SUBSCRIPTIONS = 1
private val SKIP_COLOR = Color(0xFFFF5C6C)
private val LIKE_COLOR = Color(0xFF43C97F)

/** Высота верхнего «островка» с вкладками: карточки начинаются ниже него. */
private val HEADER_SPACE = 58.dp

/** Портретная карточка: пропорции постера 2:3, без обрезки. */
private const val CARD_ASPECT = 2f / 3f

/** Боковые поля колоды: карточка уже экрана, чтобы не выглядела во весь экран. */
private val CARD_INSET = 24.dp

/** Наклон карточек в стопке (градусы) и поворот верхней при свайпе. */
private const val STACK_TILT = 2.4f
private const val STACK_TILT_BACK = 3.6f
private const val SWIPE_ROTATION = 0.05f

/**
 * Раздел «Для вас»: колода карточек как в приложениях знакомств.
 *
 * Сверху — переключатель «Для вас» / «Подписки». В центре — стопка карточек:
 * верхняя активна, следующая лежит под ней чуть меньше (scale 0.95). Карточку
 * можно смахнуть влево («Не интересно») или вправо (буду смотреть —
 * в избранное). Кнопки снизу делают то же самое, «Вернуть» откатывает
 * последнее действие. Тап по карточке открывает страницу фильма.
 */
@Composable
fun ForYouScreen(
    viewModel: MainViewModel,
    onOpenMovie: (Long) -> Unit,
    onOpenPublished: (String) -> Unit,
) {
    val state by viewModel.catalog.collectAsState()
    val favorites by viewModel.favorites.collectAsState()
    val feed by viewModel.feed.collectAsState()
    val followedAuthors by viewModel.followedAuthors.collectAsState()
    val feedLoading by viewModel.feedLoading.collectAsState()

    // Выбранная вкладка переживает переход в подборку и возврат назад.
    var tab by rememberSaveable { mutableStateOf(TAB_FOR_YOU) }

    if (!state.hasData) {
        when {
            state.error != null -> ErrorState(state.error!!, viewModel::refresh)
            else -> LoadingState()
        }
        return
    }

    Box(Modifier.fillMaxSize().background(Bg)) {
        when (tab) {
            TAB_FOR_YOU -> ForYouDeck(
                viewModel = viewModel,
                state = state,
                favorites = favorites,
                onOpenMovie = onOpenMovie,
            )
            else -> SubscriptionsFeed(
                state = state,
                feed = feed,
                feedLoading = feedLoading,
                followedAuthors = followedAuthors,
                onOpenMovie = onOpenMovie,
                onOpenPublished = onOpenPublished,
                onRefresh = viewModel::refreshFeed,
            )
        }

        SegmentedTabs(
            options = listOf("ДЛЯ ВАС", "ПОДПИСКИ"),
            selectedIndex = tab,
            onSelect = { index ->
                if (index == TAB_SUBSCRIPTIONS) viewModel.refreshFeedIfStale()
                tab = index
            },
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(top = 10.dp),
        )
    }
}

@Composable
private fun ForYouDeck(
    viewModel: MainViewModel,
    state: CatalogState,
    favorites: Set<Long>,
    onOpenMovie: (Long) -> Unit,
) {
    val savedFeed by viewModel.forYouFeed.collectAsState()
    val scope = rememberCoroutineScope()

    // Лента живёт в DataStore: возврат из карточки фильма или с другой вкладки
    // показывает ту же карточку. Пересобирается только при смене вкусов/дня.
    LaunchedEffect(Unit) { viewModel.ensureForYouFeed() }

    val deck = savedFeed.deck
    val cursor = savedFeed.cursor
    val history = savedFeed.history
    val currentId = deck.getOrNull(cursor)

    if (deck.isEmpty()) {
        Box(
            Modifier.fillMaxSize().statusBarsPadding().padding(top = 64.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text("Подбираем фильмы под твои вкусы…", style = AppText.bodySmall, color = Muted)
        }
        return
    }

    // Колода закончилась — предлагаем обновить подборку или вернуть карточку.
    if (currentId == null) {
        Column(
            Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .padding(top = 64.dp)
                .padding(horizontal = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Text("Карточки закончились", style = AppText.h2, color = White)
            Text(
                "Ты посмотрел всё, что мы подобрали. Можно обновить подборку или вернуть последнюю карточку.",
                style = AppText.bodySmall,
                color = Muted,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = 8.dp),
            )
            Row(Modifier.padding(top = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                DeckActionButton(
                    icon = Icons.Filled.Refresh,
                    label = "Вернуть",
                    tint = White,
                    enabled = history.isNotEmpty(),
                    onClick = { viewModel.undoForYou() },
                )
                DeckActionButton(
                    icon = Icons.Filled.Refresh,
                    label = "Обновить",
                    tint = Blue2,
                    onClick = { viewModel.refreshForYou() },
                )
            }
        }
        return
    }

    // Показ карточки запоминаем, чтобы она не возвращалась наверх завтра.
    LaunchedEffect(currentId) {
        currentId?.let { viewModel.markForYouShown(it) }
    }

    BoxWithConstraints(Modifier.fillMaxSize().background(Bg)) {
        val density = LocalDensity.current
        val screenWidthPx = with(density) { maxWidth.toPx() }
        val screenHeightPx = with(density) { maxHeight.toPx() }
        val threshold = screenWidthPx * 0.28f
        val flyDistance = screenWidthPx * 1.6f
        val verticalThreshold = screenHeightPx * 0.16f
        val verticalLimit = screenHeightPx * 0.35f

        // Смещение верхней карточки (X — свайп в сторону, Y — листание вниз).
        // Показ новой карточки идёт через offsetX/Y, поэтому в реальном времени
        // не нужно перезапускать pointerInput на каждую смену currentId.
        var offsetX by remember { mutableFloatStateOf(0f) }
        var offsetY by remember { mutableFloatStateOf(0f) }
        var busy by remember { mutableStateOf(false) }
        // Карточка, возвращённая кнопкой «Вернуть», влетает в центр с той стороны,
        // куда её до этого смахнули.
        var undoFromX by remember { mutableFloatStateOf(0f) }

        LaunchedEffect(currentId) {
            val from = undoFromX
            if (from != 0f) {
                undoFromX = 0f
                offsetX = from
                animate(
                    initialValue = from,
                    targetValue = 0f,
                    animationSpec = spring(
                        dampingRatio = 0.68f,
                        stiffness = Spring.StiffnessMediumLow,
                    ),
                ) { value, _ -> offsetX = value }
            }
        }

        fun undo() {
            if (busy) return
            val last = history.lastOrNull() ?: return
            undoFromX = if (last.liked) screenWidthPx * 0.55f else -screenWidthPx * 0.55f
            viewModel.undoForYou()
        }

        // Пружина возврата и улёт — через Animatable, чтобы новая карточка
        // появлялась сразу после анимации, без «прыжка» старого offset на 0.
        val springBack = spring<Float>(
            dampingRatio = 0.62f,
            stiffness = Spring.StiffnessMediumLow,
        )

        /** Доиграть улёт карточки в сторону и применить решение. */
        fun launchSwipe(liked: Boolean) {
            val id = currentId
            if (busy) return
            busy = true
            val direction = if (liked) 1f else -1f
            scope.launch {
                val anim = Animatable(offsetX)
                anim.animateTo(
                    targetValue = direction * (flyDistance + abs(offsetX) + screenWidthPx),
                    animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing),
                ) { offsetX = value }
                // Решение применяем до сброса смещения: новая карточка встаёт
                // ровно в центр (0, 0), без мгновенного скачка из-за края.
                viewModel.swipeForYou(id, liked)
                offsetX = 0f
                offsetY = 0f
                busy = false
            }
        }

        /** «Не интересно»: убираем карточку влево и надолго скрываем её и похожие. */
        fun launchDislike() {
            val id = currentId
            if (busy) return
            busy = true
            scope.launch {
                val anim = Animatable(offsetX)
                anim.animateTo(
                    targetValue = -(flyDistance + abs(offsetX) + screenWidthPx),
                    animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing),
                ) { offsetX = value }
                viewModel.dislikeForYou(id)
                offsetX = 0f
                offsetY = 0f
                busy = false
            }
        }

        /** Пролистать вниз без решения: карточка уходит вверх, следующая поднимается снизу. */
        fun advance() {
            if (busy) return
            busy = true
            scope.launch {
                val anim = Animatable(offsetY)
                anim.animateTo(
                    targetValue = -screenHeightPx,
                    animationSpec = tween(durationMillis = 190, easing = FastOutSlowInEasing),
                ) { offsetY = value }
                viewModel.advanceForYou()
                offsetX = 0f
                offsetY = 0f
                busy = false
            }
        }

        val flingPx = with(density) { 700.dp.toPx() }

        /** Отпустили карточку по вертикали: вверх — листаем, вниз — возвращаем. */
        fun releaseVertical(velocityY: Float) {
            if (busy) return
            val y = offsetY
            val fling = velocityY < -flingPx && y < -verticalThreshold * 0.35f
            if (y < -verticalThreshold || fling) {
                advance()
            } else {
                scope.launch {
                    val anim = Animatable(y)
                    anim.animateTo(0f, springBack) { offsetY = value }
                }
            }
        }

        fun releaseHorizontal(velocityX: Float) {
            if (busy) return
            val x = offsetX
            val flingRight = velocityX > flingPx && x > threshold * 0.3f
            val flingLeft = velocityX < -flingPx && x < -threshold * 0.3f
            if (x > threshold || flingRight) {
                launchSwipe(liked = true)
            } else if (x < -threshold || flingLeft) {
                launchDislike()
            } else {
                scope.launch {
                    val anim = Animatable(x)
                    anim.animateTo(0f, springBack) { offsetX = value }
                }
            }
        }

        // Детектор жестов живёт долго (пока карточка наверху), поэтому
        // обработчики отпускания всегда берём свежие, с актуальным currentId.
        val onReleaseHorizontal by rememberUpdatedState(newValue = { vx: Float ->
            releaseHorizontal(vx)
        })
        val onReleaseVertical by rememberUpdatedState(newValue = { vy: Float ->
            releaseVertical(vy)
        })

        val likeProgress = (offsetX / threshold).coerceIn(0f, 1f)
        val skipProgress = (-offsetX / threshold).coerceIn(0f, 1f)
        val verticalProgress = (-offsetY / verticalThreshold).coerceIn(0f, 1f)

        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            // Место под фиксированные вкладки: карточка не заходит за верхний островок.
            Spacer(Modifier.height(HEADER_SPACE))

            SyncStatus(
                refreshing = state.refreshing,
                offline = state.offline,
                modifier = Modifier.padding(horizontal = 16.dp),
            )

            // Центральная зона: стопка карточек во всю ширину экрана.
            // Не обрезаем по границам: при свайпе угол карточки может заходить
            // под капсулу вкладок — так и задумано.
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center,
            ) {
                // Колода: верхняя карточка и до двух под ней. У каждой постоянный
                // key по id фильма — когда верхняя улетает, следующая становится
                // верхней тем же самым элементом: картинка не перезагружается,
                // задние карточки не исчезают и не мигают.
                val sideProgress = (abs(offsetX) / threshold).coerceIn(0f, 1f)
                val topProgress = maxOf(sideProgress, verticalProgress)
                val peekPx = with(density) { 10.dp.toPx() }

                val stack = buildList {
                    for (pos in 0..2) {
                        val id = deck.getOrNull(cursor + pos) ?: break
                        if (state.moviesById[id] != null) add(id to pos)
                    }
                }
                for ((id, pos) in stack.asReversed()) {
                    val cardMovie = state.moviesById[id] ?: continue
                    key("card-$id") {
                        val isTop = pos == 0
                        // Глубина: верхняя впереди, задние меньше, темнее и с наклоном
                        // вокруг нижней точки, как колода в руке.
                        val depthScale by animateFloatAsState(
                            targetValue = when (pos) { 0 -> 1f; 1 -> 0.95f; else -> 0.9f },
                            animationSpec = spring(
                                dampingRatio = 0.75f,
                                stiffness = Spring.StiffnessMediumLow,
                            ),
                            label = "card-depth-scale-$id",
                        )
                        val depthTilt by animateFloatAsState(
                            targetValue = when (pos) { 0 -> 0f; 1 -> -STACK_TILT; else -> STACK_TILT_BACK },
                            animationSpec = spring(
                                dampingRatio = 0.75f,
                                stiffness = Spring.StiffnessMediumLow,
                            ),
                            label = "card-depth-tilt-$id",
                        )
                        val depthAlpha by animateFloatAsState(
                            targetValue = when (pos) { 0 -> 1f; 1 -> 0.86f; else -> 0.6f },
                            animationSpec = spring(
                                dampingRatio = 0.75f,
                                stiffness = Spring.StiffnessMediumLow,
                            ),
                            label = "card-depth-alpha-$id",
                        )
                        // Раскрытие: пока верхнюю тянут, задние выравниваются к её позе.
                        // Став верхней, карточка уже в ней — без прыжка и без мигания.
                        val reveal by animateFloatAsState(
                            targetValue = if (isTop) 1f else topProgress,
                            animationSpec = spring(
                                dampingRatio = 0.75f,
                                stiffness = Spring.StiffnessMediumLow,
                            ),
                            label = "card-reveal-$id",
                        )
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = CARD_INSET)
                                .aspectRatio(CARD_ASPECT)
                                .offset {
                                    if (isTop) {
                                        IntOffset(offsetX.roundToInt(), offsetY.roundToInt())
                                    } else {
                                        IntOffset.Zero
                                    }
                                }
                                .graphicsLayer {
                                    // Качание вокруг нижней точки: при сдвиге вправо
                                    // верх уходит вправо (по часовой), влево — наоборот.
                                    transformOrigin = TransformOrigin(0.5f, 1f)
                                    scaleX = depthScale + (1f - depthScale) * reveal
                                    scaleY = scaleX
                                    rotationZ = depthTilt * (1f - reveal) +
                                        if (isTop) {
                                            (offsetX * SWIPE_ROTATION).coerceIn(-20f, 20f)
                                        } else {
                                            0f
                                        }
                                    translationY = peekPx * pos * (1f - reveal)
                                    alpha = depthAlpha + (1f - depthAlpha) * reveal
                                }
                                .then(
                                    if (isTop) {
                                        Modifier.pointerInput(Unit) {
                                            // Один детектор на всё: горизонтальный свайп (решение)
                                            // и вертикальный (листание). Направление выбираем по
                                            // доминирующей оси после первых пикселей движения,
                                            // скорость считаем VelocityTracker'ом — быстрый флик
                                            // долетает, даже если не протащил половину экрана.
                                            var mode = 0 // 0 — ещё не выбрано, 1 — по X, 2 — по Y
                                            var lastX = 0f
                                            var lastY = 0f
                                            awaitEachGesture {
                                                val down = awaitFirstDown(requireUnconsumed = false)
                                                lastX = down.position.x
                                                lastY = down.position.y
                                                mode = 0
                                                var totalX = 0f
                                                var totalY = 0f
                                                val tracker = VelocityTracker()
                                                tracker.addPosition(down.uptimeMillis, down.position)
                                                while (true) {
                                                    val event = awaitPointerEvent()
                                                    val change = event.changes.firstOrNull { it.id == down.id }
                                                        ?: break
                                                    if (!change.pressed) break
                                                    tracker.addPosition(change.uptimeMillis, change.position)
                                                    val dx = change.position.x - lastX
                                                    val dy = change.position.y - lastY
                                                    lastX = change.position.x
                                                    lastY = change.position.y
                                                    if (busy) {
                                                        change.consume()
                                                        continue
                                                    }
                                                    totalX += dx
                                                    totalY += dy
                                                    if (mode == 0) {
                                                        val absX = abs(totalX)
                                                        val absY = abs(totalY)
                                                        if (absX > 10f || absY > 10f) {
                                                            mode = if (absX >= absY) 1 else 2
                                                        }
                                                    }
                                                    when (mode) {
                                                        1 -> {
                                                            change.consume()
                                                            offsetX += dx
                                                            // Вертикаль слегка подыгрывает, чтобы
                                                            // движение было живым, но не мешало.
                                                            offsetY = (offsetY + dy * 0.15f)
                                                                .coerceIn(-verticalLimit, verticalLimit)
                                                        }
                                                        2 -> {
                                                            change.consume()
                                                            offsetY = (offsetY + dy)
                                                                .coerceIn(-verticalLimit, verticalLimit)
                                                        }
                                                        else -> Unit
                                                    }
                                                }
                                                val velocity = tracker.calculateVelocity()
                                                if (mode == 1) {
                                                    onReleaseHorizontal(velocity.x)
                                                } else if (mode == 2) {
                                                    onReleaseVertical(velocity.y)
                                                }
                                            }
                                        }
                                    } else {
                                        Modifier
                                    },
                                )
                                .clickable(enabled = isTop && !busy) { onOpenMovie(id) },
                        ) {
                            MovieCard(
                                movie = cardMovie,
                                state = state,
                                likeProgress = if (isTop) likeProgress else 0f,
                                skipProgress = if (isTop) skipProgress else 0f,
                                isFavorite = id in favorites,
                            )
                        }
                    }
                }
            }

            // Нижняя панель действий под карточкой. Кнопки подсвечиваются
            // по мере свайпа: влево — «Не интересно», вправо — «Буду смотреть».
            Row(
                Modifier
                    .fillMaxWidth()
                    .height(88.dp)
                    .padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                DeckActionButton(
                    icon = Icons.Filled.Close,
                    label = "Не интересно",
                    tint = SKIP_COLOR,
                    enabled = !busy,
                    highlight = skipProgress,
                    onClick = { launchDislike() },
                )
                DeckActionButton(
                    icon = Icons.Filled.Refresh,
                    label = "Вернуть",
                    tint = White,
                    enabled = history.isNotEmpty() && !busy,
                    onClick = { undo() },
                )
                DeckActionButton(
                    icon = Icons.Filled.Favorite,
                    label = "Буду смотреть",
                    tint = LIKE_COLOR,
                    enabled = !busy,
                    highlight = likeProgress,
                    onClick = { launchSwipe(liked = true) },
                )
            }
        }
    }
}

@Composable
private fun DeckActionButton(
    icon: ImageVector,
    label: String,
    tint: Color,
    enabled: Boolean = true,
    highlight: Float = 0f,
    onClick: () -> Unit,
) {
    val h = if (enabled) highlight.coerceIn(0f, 1f) else 0f
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clip(RoundedCornerShape(14.dp))
            .clickScale(scaleDown = 0.9f) { if (enabled) onClick() }
            .padding(horizontal = 6.dp, vertical = 4.dp),
    ) {
        Box(
            Modifier
                .size(44.dp)
                .graphicsLayer {
                    val s = 1f + 0.16f * h
                    scaleX = s
                    scaleY = s
                }
                .clip(CircleShape)
                .background(Color(0xFF10141B))
                .background(tint.copy(alpha = 0.24f * h))
                .border(
                    (1f + h).dp,
                    if (enabled) tint.copy(alpha = 0.45f + 0.55f * h) else Line,
                    CircleShape,
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                icon,
                contentDescription = label,
                tint = if (enabled) {
                    lerp(tint.copy(alpha = 0.85f + 0.15f * h), Color.White, h * 0.3f)
                } else {
                    tint.copy(alpha = 0.35f)
                },
                modifier = Modifier.size(20.dp),
            )
        }
        Text(
            label,
            style = AppText.meta.copy(fontSize = 9.sp),
            color = if (enabled) lerp(Muted, tint, h) else Muted.copy(alpha = 0.5f),
            modifier = Modifier.padding(top = 3.dp),
        )
    }
}

/**
 * Карточка фильма: постер на всю площадь с закруглёнными углами,
 * тёмный градиент в нижней части, поверх — жанры, название, год, рейтинг
 * и начало описания с многоточием.
 * При свайпе проявляются штампы «БУДУ СМОТРЕТЬ» (зелёный) и «НЕ ИНТЕРЕСНО» (красный).
 */
@Composable
private fun MovieCard(
    movie: Movie,
    state: CatalogState,
    likeProgress: Float = 0f,
    skipProgress: Float = 0f,
    isFavorite: Boolean = false,
) {
    // Карточка во всю ширину экрана: скруглённые углы и минимальная обводка.
    val shape = RoundedCornerShape(20.dp)
    Box(
        Modifier
            .fillMaxSize()
            .clip(shape)
            .background(Panel)
            .border(1.dp, Line, shape),
    ) {
        RemoteImage(
            urls = Media.posterUrls(movie).ifEmpty { Media.heroUrls(movie) },
            contentDescription = movie.title,
            modifier = Modifier.fillMaxSize(),
        )
        // Тёмный линейный градиент в нижней части — текст читается на любом постере.
        Box(
            Modifier
                .matchParentSize()
                .background(
                    Brush.verticalGradient(
                        0f to Color.Transparent,
                        0.42f to Color.Transparent,
                        0.58f to Color.Black.copy(alpha = 0.45f),
                        0.76f to Color.Black.copy(alpha = 0.84f),
                        1f to Color.Black.copy(alpha = 0.97f),
                    ),
                ),
        )

        // Оверлеи-штампы свайпа.
        if (likeProgress > 0f) {
            Stamp(
                text = "БУДУ СМОТРЕТЬ",
                color = LIKE_COLOR,
                alpha = likeProgress,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(start = 14.dp, top = 18.dp)
                    .graphicsLayer { rotationZ = -12f },
            )
        }
        if (skipProgress > 0f) {
            Stamp(
                text = "НЕ ИНТЕРЕСНО",
                color = SKIP_COLOR,
                alpha = skipProgress,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(end = 14.dp, top = 18.dp)
                    .graphicsLayer { rotationZ = 12f },
            )
        }

        Column(
            Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .padding(horizontal = 18.dp)
                .padding(bottom = 18.dp),
        ) {
            val genres = movie.genres
                .mapNotNull { state.genresById[it]?.name }
                .map { it.replaceFirstChar { c -> c.uppercase() } }
            if (genres.isNotEmpty()) {
                Row(
                    Modifier.padding(bottom = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    genres.take(3).forEach { genre ->
                        Box(
                            Modifier
                                .clip(RoundedCornerShape(100.dp))
                                .background(Color.White.copy(alpha = 0.12f))
                                .border(
                                    1.dp,
                                    Color.White.copy(alpha = 0.16f),
                                    RoundedCornerShape(100.dp),
                                )
                                .padding(horizontal = 9.dp, vertical = 4.dp),
                        ) {
                            Text(
                                genre,
                                style = AppText.chip.copy(fontSize = 10.5.sp),
                                color = White,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
            Text(
                movie.title.ifBlank { "Без названия" },
                style = AppText.h1.copy(fontSize = 20.sp, lineHeight = 24.sp),
                color = White,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Row(
                Modifier.padding(top = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                movie.year?.takeIf { it.isNotBlank() }?.let {
                    Text(it, style = AppText.monoMedium, color = Color(0xFFD7DCE5))
                }
                movie.runtime?.takeIf { it > 0 }?.let {
                    Text(
                        runtimeLabel(it).uppercase(),
                        style = AppText.monoMedium,
                        color = Color(0xFFD7DCE5),
                    )
                }
                movie.displayRating?.let {
                    Text(
                        "★ " + String.format(Locale.US, "%.1f", it),
                        style = AppText.monoMedium.copy(fontWeight = FontWeight.W600),
                        color = Good,
                    )
                }
                if (isFavorite) {
                    Text("В избранном", style = AppText.monoMedium, color = Good)
                }
            }
            val description = movie.descriptionText.trim()
            if (description.isNotEmpty()) {
                Text(
                    description,
                    style = AppText.bodySmall,
                    color = Color(0xFFC3CAD4),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
        }
    }
}

@Composable
private fun Stamp(
    text: String,
    color: Color,
    alpha: Float,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier
            .graphicsLayer { this.alpha = alpha }
            .clip(RoundedCornerShape(8.dp))
            .border(2.dp, color, RoundedCornerShape(8.dp))
            .background(color.copy(alpha = 0.14f))
            .padding(horizontal = 10.dp, vertical = 5.dp),
    ) {
        Text(
            text,
            style = AppText.monoWide.copy(fontSize = 11.sp, letterSpacing = 1.2.sp),
            color = color,
        )
    }
}

/** Вкладка «Подписки»: новые подборки авторов, за которыми следит человек. */
@Composable
private fun SubscriptionsFeed(
    state: CatalogState,
    feed: List<FeedCollection>,
    feedLoading: Boolean,
    followedAuthors: Set<String>,
    onOpenMovie: (Long) -> Unit,
    onOpenPublished: (String) -> Unit,
    onRefresh: () -> Unit,
) {
    val followed = remember(feed, followedAuthors) {
        feed.filter { it.authorName in followedAuthors }
    }
    LaunchedEffect(followedAuthors) {
        if (followedAuthors.isNotEmpty()) onRefresh()
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(Bg)
            .statusBarsPadding()
            .padding(top = 58.dp),
    ) {
        if (followed.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(
                    Modifier.padding(horizontal = 28.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Icon(
                        Icons.Filled.Favorite,
                        contentDescription = null,
                        tint = Muted,
                        modifier = Modifier.size(34.dp),
                    )
                    Text(
                        if (followedAuthors.isEmpty()) {
                            "Ты пока ни на кого не подписан"
                        } else if (feedLoading) {
                            "Загружаем подборки…"
                        } else {
                            "У подписанных авторов пока нет подборок"
                        },
                        style = AppText.h2.copy(fontSize = 15.sp),
                        color = White,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(top = 12.dp),
                    )
                    Text(
                        "Открой подборку автора в разделе «Подборки» и подпишись — его новые подборки появятся здесь.",
                        style = AppText.bodySmall,
                        color = Muted,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                items(followed, key = { it.id }) { item ->
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(18.dp))
                            .background(Panel)
                            .border(1.dp, Line, RoundedCornerShape(18.dp))
                            .clickScale(scaleDown = 0.98f) { onOpenPublished(item.id) }
                            .padding(14.dp),
                    ) {
                        Text(item.authorName, style = AppText.meta, color = Blue2)
                        Text(
                            item.title,
                            style = AppText.h2.copy(fontSize = 15.sp),
                            color = White,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                        if (item.description.isNotBlank()) {
                            Text(
                                item.description,
                                style = AppText.bodySmall,
                                color = Muted,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(top = 6.dp),
                            )
                        }
                        Row(
                            Modifier.padding(top = 12.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            item.movieIds.take(6).forEach { id ->
                                val movie = state.moviesById[id] ?: return@forEach
                                Box(
                                    Modifier
                                        .width(78.dp)
                                        .height(116.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(Color(0xFF10141B))
                                        .clickScale(scaleDown = 0.95f) { onOpenMovie(id) },
                                ) {
                                    RemoteImage(
                                        urls = Media.posterUrls(movie),
                                        contentDescription = movie.title,
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
