package com.anshbhatt.dotmusic.android.ui.player

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.layer.CompositingStrategy
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp
import com.anshbhatt.dotmusic.android.data.CoverPaletteMath
import com.anshbhatt.dotmusic.android.data.Hsl
import com.anshbhatt.dotmusic.android.ui.Dot
import com.anshbhatt.dotmusic.android.ui.LocalSkin
import com.anshbhatt.dotmusic.android.ui.Palettes
import com.anshbhatt.dotmusic.android.ui.PlainColors
import com.anshbhatt.dotmusic.android.ui.Skin
import com.anshbhatt.dotmusic.android.ui.ThemeState
import com.anshbhatt.dotmusic.android.ui.glassCard
import com.anshbhatt.dotmusic.android.ui.glassEdge
import com.anshbhatt.dotmusic.android.ui.glassFilm
import com.anshbhatt.dotmusic.android.ui.glassRim
import kotlin.math.roundToInt

/** What the player's cards are made of. */
enum class CardKind { SOLID, GLASS, FLAT }

/**
 * The player's colours in the current look: solid dark cards in Signature (chalk text, also on
 * the light themes), glass over the blurred cover in Glass, flat panels in Plain.
 *
 * [accent] and [film] come from the cover and glide from song to song. Read them while drawing:
 * then a new song only redraws the player instead of putting it together again on every frame.
 */
@Stable
class PlayerLook(
    val kind: CardKind,
    /** The cards' own colour; Glass draws a film of light instead. */
    val fill: Color,
    /** Text and icons on the cards. */
    val ink: Color,
    /** Icons on [accent]. */
    val onAccent: Color,
    /** A heart, shuffle or repeat that is on. */
    val mark: Color,
    private val accentNow: State<Color>,
    private val filmNow: State<Color>,
    /** It lies on the cover itself, where quiet text needs more light. */
    private val picture: Boolean = false,
) {
    /** The progress line, its knob and the play button. */
    val accent: Color get() = accentNow.value

    /** The light in the glass: white with a little of the cover's colour, so it never looks grey. */
    val film: Color get() = filmNow.value

    val glass: Boolean get() = kind == CardKind.GLASS
    val ink2: Color get() = ink.copy(alpha = if (glass || picture) 0.87f else 0.66f)
    val ink3: Color get() = ink.copy(alpha = if (glass || picture) 0.5f else 0.4f)

    /** Whether the page's own second ink is right for quiet text. */
    val onPage: Boolean get() = kind == CardKind.SOLID && !picture

    /** The part of the progress line still to come. */
    val track: Color get() = ink.copy(alpha = if (picture) 0.36f else if (glass) 0.24f else 0.16f)

    /** A quiet round button. */
    val soft: Color get() = ink.copy(alpha = if (glass) 0.14f else 0.09f)

    /** One of the cards, where nothing lies on it. */
    val cardColor: Color get() = if (glass) film.copy(alpha = 0.13f) else fill

    /** This look in other colours; [turn] makes the new accent from each of the old one's. Remember the result. */
    fun with(fill: Color, ink: Color, onAccent: Color, mark: Color, turn: (Color) -> Color): PlayerLook =
        PlayerLook(kind, fill, ink, onAccent, mark, derivedStateOf { turn(accentNow.value) }, filmNow)

    /** This look for what lies on the cover itself: white on every theme. Remember the result. */
    fun onPicture(): PlayerLook = PlayerLook(kind, fill, Color.White, onAccent, mark, accentNow, filmNow, picture = true)
}

val LocalPlayerLook = staticCompositionLocalOf<PlayerLook> { error("No PlayerLook: wrap the player in DotPlayer") }

private fun Hsl.color() = Color(toArgb())

/**
 * The look for [style] with this cover. Cards keeps each skin's own accent (red in Signature,
 * white in Glass and Plain); the shaped players take theirs from the cover.
 */
@Composable
fun rememberPlayerLook(imageUrl: String?, style: PlayerStyle): PlayerLook {
    val skin = LocalSkin.current
    val art = rememberArtAccent(imageUrl)
    val shaped = style != PlayerStyle.CARDS
    val kind: CardKind
    val fill: Color
    val ink: Color
    val onAccent: Color
    val mark: Color
    var accent = Color.White
    var film = Color.White
    when (skin) {
        Skin.SIGNATURE -> {
            // Light themes: black cards with chalk text on the chalk page, so the accent is the dark one.
            kind = CardKind.SOLID
            fill = if (Dot.isLight) Dot.Text else Dot.Elevated
            ink = if (Dot.isLight) Dot.Black else Dot.Text
            onAccent = Color(0xFF121212)
            mark = if (Dot.isLight) Palettes.counterpart(ThemeState.palette).accent else Dot.Red
            accent = if (shaped) art?.onDark?.color() ?: ink else mark
        }
        Skin.GLASS -> {
            kind = CardKind.GLASS
            fill = Color.Transparent
            ink = Color.White
            onAccent = Color(0xFF101012)
            mark = GlassMark
            if (shaped) accent = art?.onGlass?.color() ?: Color.White
            film = art?.onGlass?.color()?.let { lerp(Color.White, it, 0.62f) } ?: Color.White
        }
        else -> {
            kind = CardKind.FLAT
            fill = PlainColors.Panel
            ink = Color.White
            onAccent = Color(0xFF101012)
            mark = GlassMark
            if (shaped) accent = art?.onDark?.color() ?: Color.White
        }
    }
    // Song to song the accent glides instead of jumping.
    val accentNow = animateColorAsState(accent, tween(500), label = "playerAccent")
    val filmNow = animateColorAsState(film, tween(500), label = "playerFilm")
    return remember(kind, fill, ink, onAccent, mark, accentNow, filmNow) { PlayerLook(kind, fill, ink, onAccent, mark, accentNow, filmNow) }
}

/** The player's colours for what lies on the page itself instead of on a card: on the light themes dark ink and a deep accent. */
@Composable
fun pageLook(): PlayerLook {
    val look = LocalPlayerLook.current
    if (look.kind != CardKind.SOLID || !Dot.isLight) return look
    val page = Dot.Black
    val ink = Dot.Text
    val mark = Dot.Red
    return remember(look, page, ink, mark) {
        look.with(fill = page, ink = ink, onAccent = page, mark = mark) { accentOnPage(it, page, ink) }
    }
}

/** The player's colours for a design whose page is the cover. */
@Composable
fun pictureLook(): PlayerLook {
    val look = LocalPlayerLook.current
    return remember(look) { look.onPicture() }
}

/** Quiet text on the page itself: in the solid looks the page has its own second ink. */
val PlayerLook.quietOnPage: Color @Composable get() = if (onPage) Dot.Text2 else ink2

/**
 * A cover's accent, made deep enough to stand out on a light [page]. A cover without a colour
 * has the page's light ink as its accent; that turns into the dark [ink].
 */
fun accentOnPage(accent: Color, page: Color, ink: Color): Color {
    val hsl = CoverPaletteMath.rgbToHsl((accent.red * 255f).roundToInt(), (accent.green * 255f).roundToInt(), (accent.blue * 255f).roundToInt())
    var l = 0.40f
    var deep = Color(Hsl(hsl.h, hsl.s, l).toArgb())
    while (l > 0.16f && (page.luminance() + 0.05f) / (deep.luminance() + 0.05f) < 3.6f) {
        l -= 0.02f
        deep = Color(Hsl(hsl.h, hsl.s, l).toArgb())
    }
    return lerp(deep, ink, ((hsl.l - 0.68f) / 0.06f).coerceIn(0f, 1f))
}

/** The brand red, light enough to read on glass of any colour. */
private val GlassMark = Color(0xFFFF5A5F)

/**
 * One of the player's cards. It cuts what lies on it to its [shape]. A curved cut is made again whenever something in
 * the card moves, so a card with room to spare at its corners ([roomy]) goes without and is only drawn in that shape.
 */
@Composable
fun Modifier.playerCard(shape: Shape, roomy: Boolean = false): Modifier {
    val look = LocalPlayerLook.current
    if (roomy) return when (look.kind) {
        CardKind.SOLID -> background(look.fill, shape)
        CardKind.FLAT -> background(look.fill, shape).border(1.dp, PlainColors.Hairline, shape)
        CardKind.GLASS -> drawWithCache {
            // A ready-made picture of the pane: it only changes with the song's colours.
            val pane = obtainGraphicsLayer().apply {
                compositingStrategy = CompositingStrategy.Offscreen
                record {
                    val outline = shape.createOutline(size, layoutDirection, this)
                    clipPath(Path().apply { addOutline(outline) }) {
                        drawRect(glassFilm(size.height, look.film))
                        glassEdge(outline, glassRim(size.height, look.film), 2.dp.toPx())
                    }
                }
            }
            onDrawBehind { drawLayer(pane) }
        }
    }
    return when (look.kind) {
        CardKind.SOLID -> clip(shape).background(look.fill)
        CardKind.FLAT -> clip(shape).background(look.fill).border(1.dp, PlainColors.Hairline, shape)
        CardKind.GLASS -> glassCard(shape) { look.film }
    }
}

/** On glass the cover gets a fine light edge, so a dark one doesn't melt into the background. */
@Composable
fun Modifier.coverEdge(shape: Shape): Modifier {
    if (!LocalPlayerLook.current.glass) return this
    return drawWithCache {
        val outline = shape.createOutline(size, layoutDirection, this)
        val edge = 1.dp.toPx()
        onDrawWithContent {
            drawContent()
            drawOutline(outline, Color.White, alpha = 0.14f, style = Stroke(edge))
        }
    }
}
