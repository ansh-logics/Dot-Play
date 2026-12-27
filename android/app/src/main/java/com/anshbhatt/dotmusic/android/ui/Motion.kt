package com.anshbhatt.dotmusic.android.ui

import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith

/** One motion language for the whole app: things arrive decelerating, leave accelerating, and never just pop. */
object Motion {
    val EnterEase = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f)   // emphasized decelerate
    val ExitEase = CubicBezierEasing(0.3f, 0f, 0.8f, 0.15f)    // emphasized accelerate
    val StandardEase = CubicBezierEasing(0.2f, 0f, 0f, 1f)
    const val FAST = 150
    const val MEDIUM = 250
    const val SLOW = 380

    /** A page pushed on top (playlist, artist, settings): slides in from the right, the old page drifts left and fades. */
    fun push(): ContentTransform =
        (slideInHorizontally(tween(SLOW, easing = EnterEase)) { it / 3 } + fadeIn(tween(MEDIUM, easing = StandardEase))) togetherWith
            (slideOutHorizontally(tween(SLOW, easing = EnterEase)) { -it / 10 } + fadeOut(tween(FAST)))

    /** Going back: the reverse of [push]. */
    fun pop(): ContentTransform =
        (slideInHorizontally(tween(SLOW, easing = EnterEase)) { -it / 10 } + fadeIn(tween(MEDIUM))) togetherWith
            (slideOutHorizontally(tween(MEDIUM, easing = ExitEase)) { it / 3 } + fadeOut(tween(MEDIUM, easing = ExitEase)))

    /** Switching tabs: fade through with a small rise, no sideways travel. */
    fun tab(): ContentTransform =
        (fadeIn(tween(MEDIUM, delayMillis = 60, easing = StandardEase)) + scaleIn(tween(MEDIUM, delayMillis = 60, easing = EnterEase), initialScale = 0.98f) +
            slideInVertically(tween(MEDIUM, delayMillis = 60, easing = EnterEase)) { it / 40 }) togetherWith
            fadeOut(tween(90))

    /** Full-screen player: rises from the bottom (where the mini player is) and falls back down. */
    val playerEnter: EnterTransition = slideInVertically(tween(SLOW, easing = EnterEase)) { it } + fadeIn(tween(FAST))
    val playerExit: ExitTransition = slideOutVertically(tween(MEDIUM, easing = ExitEase)) { it } + fadeOut(tween(MEDIUM, delayMillis = 100))

    /** Swapping two views in place (cover <-> lyrics): new one rises a little while fading in. */
    fun swapUp(): ContentTransform =
        (fadeIn(tween(MEDIUM, delayMillis = 40, easing = StandardEase)) + slideInVertically(tween(SLOW, easing = EnterEase)) { it / 12 }) togetherWith
            (fadeOut(tween(FAST)) + slideOutVertically(tween(FAST, easing = ExitEase)) { -it / 24 })
}
