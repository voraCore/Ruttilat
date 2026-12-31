package com.ruttilat.studio.design

import android.animation.ValueAnimator
import android.os.Build
import android.provider.Settings
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.delay

/** Motion explains where a surface came from. Everything collapses to instant state changes when reduced. */
val LocalReducedMotion = staticCompositionLocalOf { false }

object RuttilatMotion {
    val Emphasized = CubicBezierEasing(.2f, 0f, 0f, 1f)
    val Accelerate = CubicBezierEasing(.3f, 0f, .8f, .15f)
    const val QUICK = 140
    const val STANDARD = 260
    const val EXPRESSIVE = 440
    fun <T> gentle() = spring<T>(dampingRatio = .86f, stiffness = Spring.StiffnessMediumLow)
    fun <T> snappy() = spring<T>(dampingRatio = .74f, stiffness = Spring.StiffnessMedium)
}

@Composable
internal fun systemReducesMotion(): Boolean {
    val context = LocalContext.current
    return remember(context) {
        if (Build.VERSION.SDK_INT >= 26) !ValueAnimator.areAnimatorsEnabled()
        else Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    }
}

/** Sibling destinations replace one another without implying depth. */
fun fadeThrough(reduced: Boolean): ContentTransform =
    if (reduced) EnterTransition.None togetherWith ExitTransition.None
    else (fadeIn(tween(RuttilatMotion.STANDARD, 90, RuttilatMotion.Emphasized)) +
        scaleIn(tween(RuttilatMotion.STANDARD, 90, RuttilatMotion.Emphasized), initialScale = .965f)) togetherWith
        fadeOut(tween(90))

/** Entering a level moves from the reading direction's end; leaving reverses it. */
fun <S> AnimatedContentTransitionScope<S>.depthTransition(deeper: Boolean, reduced: Boolean): ContentTransform {
    if (reduced) return (EnterTransition.None togetherWith ExitTransition.None).using(null)
    // The interface is right to left, so deeper content arrives from the left edge.
    val direction = if (deeper) -1 else 1
    val duration = RuttilatMotion.STANDARD + 60
    return ((slideInHorizontally(tween(duration, easing = RuttilatMotion.Emphasized)) { direction * it / 5 } +
        fadeIn(tween(duration - 60, 40))) togetherWith
        (slideOutHorizontally(tween(duration, easing = RuttilatMotion.Emphasized)) { -direction * it / 8 } +
            fadeOut(tween(RuttilatMotion.QUICK)))).using(SizeTransform(clip = false))
}

fun riseIn(reduced: Boolean): EnterTransition = if (reduced) EnterTransition.None else
    slideInVertically(tween(RuttilatMotion.EXPRESSIVE, easing = RuttilatMotion.Emphasized)) { it / 6 } + fadeIn(tween(RuttilatMotion.STANDARD))

fun sinkOut(reduced: Boolean): ExitTransition = if (reduced) ExitTransition.None else
    slideOutVertically(tween(RuttilatMotion.STANDARD, easing = RuttilatMotion.Accelerate)) { it / 6 } + fadeOut(tween(RuttilatMotion.QUICK))


/** Touch feedback that never delays the action itself. */
@Composable
fun Modifier.pressScale(source: InteractionSource, pressed: Float = .97f): Modifier {
    val reduced = LocalReducedMotion.current
    val down by source.collectIsPressedAsState()
    val scale by animateFloatAsState(if (down && !reduced) pressed else 1f, RuttilatMotion.snappy(), label = "press")
    return graphicsLayer { scaleX = scale; scaleY = scale }
}

/** First appearance only: rows settle in order, then recomposition and scrolling leave them alone. */
@Composable
fun Modifier.arrive(index: Int, key: Any? = Unit): Modifier {
    if (LocalReducedMotion.current) return this
    var settled by rememberSaveable(key) { mutableStateOf(false) }
    if (settled) return this
    val progress = remember(key) { Animatable(0f) }
    LaunchedEffect(key) {
        delay(index.coerceIn(0, 8) * 42L)
        progress.animateTo(1f, tween(RuttilatMotion.EXPRESSIVE, easing = RuttilatMotion.Emphasized))
        settled = true
    }
    return graphicsLayer {
        alpha = progress.value
        translationY = (1f - progress.value) * 26f * density
    }
}

/** Scopes for a picture that travels between two screens. They are absent wherever nothing travels. */
@OptIn(ExperimentalSharedTransitionApi::class)
val LocalSharedStage = staticCompositionLocalOf<SharedTransitionScope?> { null }
val LocalSharedShown = staticCompositionLocalOf<AnimatedVisibilityScope?> { null }

/** The same [key] on the leaving and the arriving screen makes one piece of the two. */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun Modifier.sharedPiece(key: String?): Modifier {
    val stage = LocalSharedStage.current
    val shown = LocalSharedShown.current
    if (key == null || stage == null || shown == null || LocalReducedMotion.current) return this
    return with(stage) { this@sharedPiece.sharedElement(rememberSharedContentState(key), shown, boundsTransform = { _, _ -> tween(RuttilatMotion.EXPRESSIVE, easing = RuttilatMotion.Emphasized) }) }
}
