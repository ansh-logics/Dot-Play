package com.anshbhatt.dotmusic.android.ui.player

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.anshbhatt.dotmusic.android.ui.BaseColors
import com.anshbhatt.dotmusic.android.ui.CoverWash
import com.anshbhatt.dotmusic.android.ui.Dot
import com.anshbhatt.dotmusic.android.ui.LocalSkin
import com.anshbhatt.dotmusic.android.ui.PlainColors
import com.anshbhatt.dotmusic.android.ui.Skin

/** Rounding of a cover that is a card, and of a card that holds one. */
val CoverCorner = 36.dp

/** True inside the design picker: the player is a picture there and must not touch anything outside itself. */
val LocalPlayerPreview = staticCompositionLocalOf { false }

/** How long one design takes to fade into the next. */
internal const val STYLE_FADE_MS = 280

/** The player in the chosen design. It draws everything but its background and handles the system bars itself. */
@Composable
fun DotPlayer(ui: PlayerUi, actions: PlayerActions, style: PlayerStyle, landscape: Boolean, modifier: Modifier = Modifier) {
    val look = rememberPlayerLook(ui.song.thumbnail, style)
    CompositionLocalProvider(LocalPlayerLook provides look) {
        // Changing the design cross-fades from one to the other.
        Crossfade(targetState = style, animationSpec = tween(STYLE_FADE_MS), label = "playerStyle", modifier = modifier) { s ->
            when (s) {
                PlayerStyle.CARDS -> CardsPlayer(ui, actions, landscape)
                PlayerStyle.SCURVE -> SCurvePlayer(ui, actions, landscape)
                PlayerStyle.ORBIT -> OrbitPlayer(ui, actions, landscape)
                PlayerStyle.WAVE -> WavePlayer(ui, actions, landscape)
                PlayerStyle.STACK -> StackPlayer(ui, actions, landscape)
                PlayerStyle.LOOP -> LoopPlayer(ui, actions, landscape)
                PlayerStyle.HORIZON -> HorizonPlayer(ui, actions, landscape)
                PlayerStyle.DOTS -> DotsPlayer(ui, actions, landscape)
                PlayerStyle.DRIFT -> DriftPlayer(ui, actions, landscape)
            }
        }
    }
}

/** What the player's cards lie on: the page in Signature, the blurred cover in Glass, black in Plain. */
@Composable
fun PlayerBackground(imageUrl: String?, modifier: Modifier = Modifier) {
    when (LocalSkin.current) {
        // Light: the chalk page. Dark: black, so the grey cards stand out.
        Skin.SIGNATURE -> Box(modifier.fillMaxSize().background(if (Dot.isLight) Dot.Black else BaseColors.Base))
        Skin.GLASS -> Box(modifier.fillMaxSize()) {
            CoverWash(imageUrl, Modifier.fillMaxSize())
            Canvas(Modifier.fillMaxSize()) {
                drawRect(Brush.verticalGradient(0f to Color.Black.copy(alpha = 0.10f), 0.55f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.22f)))
            }
        }
        else -> Box(modifier.fillMaxSize().background(PlainColors.Page))
    }
}
