package ru.fvkhweb.movies.ui.components

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import ru.fvkhweb.movies.ui.theme.Blue
import ru.fvkhweb.movies.ui.theme.Panel
import kotlin.math.abs
import kotlin.math.exp

/**
 * Гироскоп для «живого» постера: угловая скорость поворота телефона
 * интегрируется в наклон карточки, который затем плавно затухает к нулю.
 * Возвращает пару (вокруг оси X — вперёд/назад, вокруг оси Y — влево/вправо) —
 * те же оси, что и у поворота самой карточки.
 */
@Composable
private fun rememberGyroTilt(enabled: Boolean): Pair<Float, Float> {
    val context = LocalContext.current
    var tilt by remember { mutableStateOf(0f to 0f) }

    DisposableEffect(context, enabled) {
        val manager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        val sensor = if (enabled) manager?.getDefaultSensor(Sensor.TYPE_GYROSCOPE) else null
        if (manager == null || sensor == null) {
            tilt = 0f to 0f
            return@DisposableEffect onDispose { }
        }
        val listener = object : SensorEventListener {
            private var lastTs = 0L
            override fun onSensorChanged(event: SensorEvent) {
                // Время считаем по метке датчика: частота событий у разных
                // устройств разная, а затухание должно от неё не зависеть.
                val dt = if (lastTs == 0L) {
                    0.016f
                } else {
                    ((event.timestamp - lastTs) / 1_000_000_000f).coerceIn(0.001f, 0.08f)
                }
                lastTs = event.timestamp
                val rx = event.values.getOrNull(0) ?: 0f
                val ry = event.values.getOrNull(1) ?: 0f
                val decay = exp(-dt / 0.30f).toFloat()
                val cur = tilt
                var nx = (cur.first * decay + rx * dt * 1.2f).coerceIn(-1f, 1f)
                var ny = (cur.second * decay + ry * dt * 1.2f).coerceIn(-1f, 1f)
                if (abs(nx) < 0.003f) nx = 0f
                if (abs(ny) < 0.003f) ny = 0f
                if (nx != cur.first || ny != cur.second) tilt = nx to ny
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }
        manager.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_GAME)
        onDispose {
            manager.unregisterListener(listener)
            tilt = 0f to 0f
        }
    }
    return tilt
}

/**
 * Большой постер фильма, который можно повернуть: он наклоняется вслед за
 * гироскопом и перетаскиванием пальцем, а по поверхности скользит блик.
 * После отпускания постер мягко возвращается в исходное положение.
 */
@Composable
fun RotatingPoster(
    urls: List<String>,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    fallbackUrls: List<String> = emptyList(),
) {
    val reducedMotion = rememberReducedMotion()
    val gyro = rememberGyroTilt(enabled = !reducedMotion)
    var dragging by remember { mutableStateOf(false) }
    // Наклон от перетаскивания в тех же единицах, что и наклон от гироскопа.
    var dragBack by remember { mutableFloatStateOf(0f) } // вверх/вниз
    var dragSide by remember { mutableFloatStateOf(0f) } // влево/вправо
    val releaseSpring = remember {
        spring<Float>(dampingRatio = 0.82f, stiffness = Spring.StiffnessMediumLow)
    }

    // Отпустили — мягко возвращаем постер в исходное положение.
    // Повторное касание отменяет возврат: эффект перезапускается на dragging = true.
    LaunchedEffect(dragging, reducedMotion) {
        if (!dragging && !reducedMotion && (dragBack != 0f || dragSide != 0f)) {
            coroutineScope {
                launch {
                    animate(dragBack, 0f, animationSpec = releaseSpring) { value, _ ->
                        dragBack = value
                    }
                }
                launch {
                    animate(dragSide, 0f, animationSpec = releaseSpring) { value, _ ->
                        dragSide = value
                    }
                }
            }
        }
    }

    val lift by animateFloatAsState(
        targetValue = if (dragging && !reducedMotion) 1.035f else 1f,
        animationSpec = spring(dampingRatio = 0.78f, stiffness = Spring.StiffnessMediumLow),
        label = "poster-lift",
    )

    // Вокруг Y (влево/вправо): гироскоп по Y + горизонтальный свайп.
    // Вокруг X (вверх/вниз): гироскоп по X + вертикальный свайп.
    val rotSide = if (reducedMotion) 0f else (gyro.second + dragSide).coerceIn(-1f, 1f)
    val rotBack = if (reducedMotion) 0f else (gyro.first + dragBack).coerceIn(-1f, 1f)
    val shape = RoundedCornerShape(16.dp)

    Box(
        modifier
            .graphicsLayer {
                rotationY = rotSide * 22f
                rotationX = -rotBack * 16f
                cameraDistance = 14f * density
                scaleX = lift
                scaleY = lift
                transformOrigin = TransformOrigin(0.5f, 0.5f)
            }
            .shadow(
                elevation = 18.dp,
                shape = shape,
                clip = false,
                ambientColor = Blue.copy(alpha = 0.45f),
                spotColor = Color.Black.copy(alpha = 0.65f),
            )
            .clip(shape)
            .background(Panel)
            .border(1.dp, Color.White.copy(alpha = 0.18f), shape)
            .then(
                if (reducedMotion) {
                    Modifier
                } else {
                    Modifier.pointerInput(Unit) {
                        detectDragGestures(
                            onDragStart = { dragging = true },
                            onDragEnd = { dragging = false },
                            onDragCancel = { dragging = false },
                            onDrag = { change, drag ->
                                change.consume()
                                val widthPx = size.width.coerceAtLeast(1).toFloat()
                                val heightPx = size.height.coerceAtLeast(1).toFloat()
                                dragSide = (dragSide + drag.x / (widthPx * 0.85f))
                                    .coerceIn(-0.72f, 0.72f)
                                dragBack = (dragBack + drag.y / (heightPx * 0.95f))
                                    .coerceIn(-0.5f, 0.5f)
                            },
                        )
                    }
                },
            ),
    ) {
        RemoteImage(
            urls = urls.ifEmpty { fallbackUrls },
            contentDescription = contentDescription,
            modifier = Modifier.fillMaxSize(),
            contentScale = ContentScale.Crop,
        )
        Canvas(Modifier.fillMaxSize()) {
            // Лёгкий статичный блик из верхнего левого угла.
            drawRect(
                brush = Brush.linearGradient(
                    colors = listOf(
                        Color.White.copy(alpha = 0.06f),
                        Color.Transparent,
                        Color.Transparent,
                    ),
                    start = Offset.Zero,
                    end = Offset(size.width * 0.95f, size.height * 0.8f),
                ),
            )
            // Неброский диагональный блик, гуляющий по поверхности при наклоне.
            val horizontal = (rotSide * 0.5f + 0.5f).coerceIn(0f, 1f)
            val vertical = (rotBack * 0.5f + 0.5f).coerceIn(0f, 1f)
            val position = horizontal * 0.65f + vertical * 0.35f
            val bandCenter = size.width * (0.10f + 0.80f * position)
            val bandWidth = size.width * 0.34f
            rotate(degrees = -20f) {
                drawRect(
                    brush = Brush.linearGradient(
                        colors = listOf(
                            Color.Transparent,
                            Color.White.copy(alpha = 0.14f),
                            Color.White.copy(alpha = 0.03f),
                            Color.Transparent,
                        ),
                        start = Offset(bandCenter - bandWidth, 0f),
                        end = Offset(bandCenter + bandWidth, 0f),
                    ),
                    topLeft = Offset(bandCenter - bandWidth, -size.height * 0.25f),
                    size = Size(bandWidth * 2f, size.height * 1.5f),
                )
            }
            // Нижняя тень для объёма.
            drawRect(
                brush = Brush.verticalGradient(
                    colors = listOf(Color.Transparent, Color.Black.copy(alpha = 0.16f)),
                    startY = size.height * 0.64f,
                    endY = size.height,
                ),
            )
        }
    }
}
