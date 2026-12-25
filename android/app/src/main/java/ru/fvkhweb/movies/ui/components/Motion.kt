package ru.fvkhweb.movies.ui.components

import android.provider.Settings
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import java.util.Collections

/** Общие параметры движения: короткие, мягкие, без резких скачков. */
object Motion {
    const val FadeIn = 160
    const val FadeOut = 90
    const val Reveal = 230
    const val Step = 16

    val SoftSpring = spring<Float>(
        dampingRatio = 0.78f,
        stiffness = Spring.StiffnessMediumLow,
    )

    val BouncySpring = spring<Float>(
        dampingRatio = 0.5f,
        stiffness = Spring.StiffnessMedium,
    )
}

/** Системная настройка «убрать анимации». */
@Composable
fun rememberReducedMotion(): Boolean {
    val context = LocalContext.current
    return remember(context) {
        runCatching {
            Settings.Global.getFloat(
                context.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1f,
            ) == 0f
        }.getOrDefault(false)
    }
}

/**
 * Нажатие с пружинным уменьшением. Заменяет обычный clickable.
 */
@Composable
fun Modifier.clickScale(
    scaleDown: Float = 0.96f,
    onClick: () -> Unit,
): Modifier {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) scaleDown else 1f,
        animationSpec = spring(dampingRatio = 0.55f, stiffness = Spring.StiffnessMedium),
        label = "press-scale",
    )
    return this
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
        .clickable(
            interactionSource = interaction,
            indication = LocalIndication.current,
            onClick = onClick,
        )
}

/** Что уже показывали анимацией: повторно элементы не «всплывают». */
private val revealedKeys: MutableSet<String> = Collections.synchronizedSet(HashSet())

private fun wasRevealed(key: String): Boolean = synchronized(revealedKeys) {
    revealedKeys.contains(key)
}

private fun markRevealed(key: String) {
    synchronized(revealedKeys) {
        revealedKeys.add(key)
    }
}

/**
 * Появление элемента ленты: мягкий подъём, лёгкое увеличение и задержка
 * по индексу — даёт каскад. С ключом элемент проявляется один раз: возврат
 * к уже просмотренному месту и переиспользование ячеек не мигают.
 */
@Composable
fun Modifier.staggerReveal(
    index: Int = 0,
    duration: Int = 340,
    offsetY: Float = 16f,
    key: String? = null,
    scaleFrom: Float = 0.965f,
): Modifier {
    val alreadyShown = remember(key) { key != null && wasRevealed(key) }
    var visible by remember(key) { mutableStateOf(alreadyShown) }
    LaunchedEffect(key) {
        if (!alreadyShown) {
            if (key != null) markRevealed(key)
            visible = true
        }
    }
    val progress by animateFloatAsState(
        targetValue = if (visible) 1f else 0f,
        animationSpec = tween(
            durationMillis = duration,
            delayMillis = index.coerceIn(0, 8) * 36,
            easing = FastOutSlowInEasing,
        ),
        label = "stagger-reveal",
    )
    return this.graphicsLayer {
        alpha = progress
        translationY = (1f - progress) * offsetY.dp.toPx()
        val s = scaleFrom + (1f - scaleFrom) * progress
        scaleX = s
        scaleY = s
    }
}
