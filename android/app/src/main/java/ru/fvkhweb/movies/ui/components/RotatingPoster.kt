package ru.fvkhweb.movies.ui.components

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import ru.fvkhweb.movies.ui.theme.Blue
import ru.fvkhweb.movies.ui.theme.Panel
import kotlin.math.abs

/**
 * Гироскоп для «живого» постера: импульсы угловой скорости подкручивают
 * наклон, который затем плавно затухает к нулю.
 */
@Composable
private fun rememberGyroTilt(enabled: Boolean): Pair<Float, Float> {
    val context = LocalContext.current
    var tilt by remember { mutableStateOf(0f to 0f) }

    DisposableEffect(context, enabled) {
        val manager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        val sensor = if (enabled) manager?.getDefaultSensor(Sensor.TYPE_GYROSCOPE) else null
        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                val rx = event.values.getOrNull(0) ?: 0f
                val ry = event.values.getOrNull(1) ?: 0f
                val cur = tilt
                tilt = (cur.first + rx * 0.05f).coerceIn(-1f, 1f) to
                    (cur.second + ry * 0.05f).coerceIn(-1f, 1f)
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }
        if (manager != null && sensor != null) {
            manager.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_GAME)
        }
        onDispose {
            if (manager != null && sensor != null) {
                manager.unregisterListener(listener)
            }
        }
    }

    LaunchedEffect(enabled) {
        if (!enabled) {
            tilt = 0f to 0f
            return@LaunchedEffect
        }
        while (true) {
            delay(16)
            val cur = tilt
            if (cur.first != 0f || cur.second != 0f) {
                val nx = cur.first * 0.90f
                val ny = cur.second * 0.90f
                tilt = (if (abs(nx) < 0.004f) 0f else nx) to
                    (if (abs(ny) < 0.004f) 0f else ny)
            }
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
    val scope = rememberCoroutineScope()
    val dragX = remember { Animatable(0f) }
    val dragY = remember { Animatable(0f) }
    var dragging by remember { mutableStateOf(false) }

    val lift by animateFloatAsState(
        targetValue = if (dragging && !reducedMotion) 1.045f else 1f,
        animationSpec = spring(dampingRatio = 0.55f, stiffness = Spring.StiffnessMediumLow),
        label = "poster-lift",
    )

    val tiltX = if (reducedMotion) 0f else (gyro.first + dragX.value).coerceIn(-1f, 1f)
    val tiltY = if (reducedMotion) 0f else (gyro.second + dragY.value).coerceIn(-1f, 1f)
    val shape = RoundedCornerShape(16.dp)

    Box(
        modifier
            .graphicsLayer {
                rotationY = tiltX * 24f
                rotationX = -tiltY * 18f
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
                            onDragEnd = {
                                dragging = false
                                scope.launch {
                                    dragX.animateTo(
                                        0f,
                                        spring(
                                            dampingRatio = 0.58f,
                                            stiffness = Spring.StiffnessMediumLow,
                                        ),
                                    )
                                }
                                scope.launch {
                                    dragY.animateTo(
                                        0f,
                                        spring(
                                            dampingRatio = 0.58f,
                                            stiffness = Spring.StiffnessMediumLow,
                                        ),
                                    )
                                }
                            },
                            onDragCancel = {
                                dragging = false
                                scope.launch { dragX.animateTo(0f, spring()) }
                                scope.launch { dragY.animateTo(0f, spring()) }
                            },
                            onDrag = { change, drag ->
                                change.consume()
                                val widthPx = size.width.coerceAtLeast(1).toFloat()
                                val heightPx = size.height.coerceAtLeast(1).toFloat()
                                scope.launch {
                                    dragX.snapTo(
                                        (dragX.value + drag.x / (widthPx * 0.85f))
                                            .coerceIn(-0.72f, 0.72f),
                                    )
                                }
                                scope.launch {
                                    dragY.snapTo(
                                        (dragY.value + drag.y / (heightPx * 0.95f))
                                            .coerceIn(-0.5f, 0.5f),
                                    )
                                }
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
            val horizontal = (tiltX * 0.5f + 0.5f).coerceIn(0f, 1f)
            val vertical = (tiltY * 0.5f + 0.5f).coerceIn(0f, 1f)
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
