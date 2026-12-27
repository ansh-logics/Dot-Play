package com.anshbhatt.dotmusic.android.ui.player

import android.app.Activity
import android.content.Context
import android.graphics.drawable.BitmapDrawable
import android.util.LruCache
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import coil.imageLoader
import coil.request.CachePolicy
import coil.request.ImageRequest
import coil.request.SuccessResult
import com.anshbhatt.dotmusic.android.data.CoverPalette
import com.anshbhatt.dotmusic.android.data.CoverPaletteMath
import com.anshbhatt.dotmusic.android.data.Hsl
import com.anshbhatt.dotmusic.android.ui.Dot
import com.anshbhatt.dotmusic.android.ui.Flight
import com.anshbhatt.dotmusic.android.ui.thumb
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * One accent taken from the cover: the progress line, its knob and the play button take it, the
 * rest of the player keeps its plain colours. Same rule as the desktop (artAccent.ts): the
 * cover's strongest hue at a lightness that stands out on a dark card, or on glass.
 */
data class ArtAccent(val onDark: Hsl, val onGlass: Hsl)

/** The accent for a cover's palette; null for a grey cover. */
fun artAccent(palette: CoverPalette): ArtAccent? {
    val pick = palette.colors.firstOrNull { it.s >= 0.25f } ?: palette.colors.firstOrNull() ?: return null
    if (pick.s < 0.15f) return null
    val s = pick.s.coerceIn(0.45f, 0.85f)
    return ArtAccent(onDark = Hsl(pick.h, s, 0.66f), onGlass = Hsl(pick.h, s, 0.80f))
}

/** Whether white figures are hard to read (under 3:1) on the top of a small picture, [width] pixels wide. */
fun lightTop(px: IntArray, width: Int): Boolean {
    val rows = (px.size / width / 14).coerceAtLeast(1)
    return px.take(rows * width).map { Color(it).luminance() }.average() > 0.3
}

/** What the player takes from a cover: its accent, if it has one, and whether its top is light. */
private class CoverTones(val accent: ArtAccent?, val lightTop: Boolean)

private val cache = LruCache<String, CoverTones>(64)

private suspend fun loadTones(context: Context, url: String): CoverTones? {
    cache.get(url)?.let { return it }
    return try {
        val request = ImageRequest.Builder(context).data(url).size(32).allowHardware(false)
            // The app keeps pictures by address alone: this tiny copy must not take the big one's place.
            .memoryCachePolicy(CachePolicy.DISABLED)
            .build()
        val bitmap = ((context.imageLoader.execute(request) as? SuccessResult)?.drawable as? BitmapDrawable)?.bitmap ?: return null
        val tones = withContext(Dispatchers.Default) {
            val px = IntArray(bitmap.width * bitmap.height)
            bitmap.getPixels(px, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
            CoverTones(CoverPaletteMath.fromPixels(px)?.let(::artAccent), lightTop(px, bitmap.width))
        }
        cache.put(url, tones)
        tones
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }
}

/** Keeps the last cover's until the next one's are ready. */
@Composable
private fun rememberTones(imageUrl: String?): CoverTones? {
    val context = LocalContext.current
    val url = thumb(imageUrl, 160)
    val tones by produceState(url?.let { cache.get(it) }, url) {
        value = url?.let { loadTones(context, it) }
    }
    return tones
}

/** The accent of the current cover. */
@Composable
fun rememberArtAccent(imageUrl: String?): ArtAccent? = rememberTones(imageUrl)?.accent

/** What the phone's clock lies on once the lyrics are up. */
internal enum class ClockGround { PAGE, COVER, DARK }

/**
 * For a design with its cover under the phone's clock: dark figures on a light cover, white ones on
 * a dark one. Until the player is all the way up they are as on every page; once the lyrics are,
 * [opened] says what is behind them then.
 */
@Composable
internal fun ClockOnCover(imageUrl: String?, opened: ClockGround = ClockGround.PAGE) {
    if (LocalPlayerPreview.current) return
    val tones = rememberTones(imageUrl)?.lightTop
    val pull = LocalLyricsPull.current
    val up by remember(pull) { derivedStateOf { pull != null && pull.value >= 0.5f } }
    val there by remember { derivedStateOf { !Flight.enabled || Flight.player.value > 0.97f } }
    val on = there && (!up || opened != ClockGround.PAGE)
    val light = if (up && opened == ClockGround.DARK) false else tones
    val view = LocalView.current
    DisposableEffect(view, light, on, Dot.isLight) {
        val bars = (view.context as? Activity)?.window?.let { WindowCompat.getInsetsController(it, view) }
        if (on && light != null) bars?.isAppearanceLightStatusBars = light
        onDispose { bars?.isAppearanceLightStatusBars = Dot.isLight }
    }
}
