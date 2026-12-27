package com.anshbhatt.dotmusic.android.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.util.LruCache
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import coil.imageLoader
import coil.request.CachePolicy
import coil.request.ImageRequest
import coil.request.SuccessResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.exp
import kotlin.math.log2
import kotlin.math.pow

/**
 * The cover itself as a background: softly blurred, a little richer in colour, and with its
 * brightness capped so white text on it always reads. Worked out once per cover on a tiny copy
 * and then drawn stretched, so on screen it costs the same as one small picture.
 *
 * Bright parts are toned down before the blur, so a white moon doesn't wash its purple sky out
 * to grey; parts without colour take on a little of the cover's own; and yellows lean towards
 * orange as they darken, because dark yellow is just brown.
 */
object CoverWashMath {
    /** The copy the blur works on; large enough that stretching it shows no steps. */
    const val SIZE = 96
    private const val BLUR = 13
    private const val PASSES = 3
    private const val SATURATION = 1.32f

    /** Brightest allowed (relative luminance): small text still reads well on a pane of glass over it. */
    const val MAX_LUMINANCE = 0.088f

    /** Darkest allowed, so a black cover still has some depth to it. */
    private const val MIN_LUMINANCE = 0.010f

    private val linear = FloatArray(256) { i ->
        val c = i / 255f
        if (c <= 0.04045f) c / 12.92f else ((c + 0.055f) / 1.055f).pow(2.4f)
    }

    private fun lum(r: Float, g: Float, b: Float) = 0.2126f * r + 0.7152f * g + 0.0722f * b

    fun luminance(argb: Int): Float =
        lum(linear[(argb ushr 16) and 0xFF], linear[(argb ushr 8) and 0xFF], linear[argb and 0xFF])

    private fun toByte(linearValue: Float): Int {
        val c = linearValue.coerceIn(0f, 1f)
        val s = if (c <= 0.0031308f) c * 12.92f else 1.055f * c.pow(1f / 2.4f) - 0.055f
        return (s * 255f + 0.5f).toInt().coerceIn(0, 255)
    }

    /** [px] is a [w] x [h] picture; the result has the same size. */
    fun wash(px: IntArray, w: Int, h: Int): IntArray {
        val n = w * h
        val r = FloatArray(n)
        val g = FloatArray(n)
        val b = FloatArray(n)
        // The cover's own colour: every pixel counts as much as it has colour in it.
        var tr = 0f
        var tg = 0f
        var tb = 0f
        var colour = 0f
        for (i in 0 until n) {
            val p = px[i]
            val lr = linear[(p ushr 16) and 0xFF]
            val lg = linear[(p ushr 8) and 0xFF]
            val lb = linear[p and 0xFF]
            r[i] = lr
            g[i] = lg
            b[i] = lb
            val s = saturation(lr, lg, lb) * lum(lr, lg, lb).coerceAtMost(0.2f) * 5f
            tr += lr * s
            tg += lg * s
            tb += lb * s
            colour += s
        }
        val ty = lum(tr, tg, tb)
        // 0 for a grey cover, 1 for one with plenty of colour.
        val tint = if (ty <= 0f) 0f else (colour / n / 0.12f).coerceIn(0f, 1f)
        for (i in 0 until n) {
            val y = lum(r[i], g[i], b[i])
            val toned = MAX_LUMINANCE * (1f - exp(-1.5f * y / MAX_LUMINANCE))
            val k = if (y > 1e-5f) toned / y else 1f
            var lr = r[i] * k
            var lg = g[i] * k
            var lb = b[i] * k
            val plain = ((0.5f - saturation(lr, lg, lb)) / 0.5f).coerceIn(0f, 1f) * 0.85f * tint
            if (plain > 0f) {
                val m = toned / ty
                lr += (tr * m - lr) * plain
                lg += (tg * m - lg) * plain
                lb += (tb * m - lb) * plain
            }
            r[i] = lr
            g[i] = lg
            b[i] = lb
        }
        val tmp = FloatArray(n)
        for (c in arrayOf(r, g, b)) repeat(PASSES) {
            blurRows(c, tmp, w, h, BLUR)
            blurColumns(tmp, c, w, h, BLUR)
        }
        val out = IntArray(n)
        for (i in 0 until n) {
            var y = lum(r[i], g[i], b[i])
            var lr = (y + (r[i] - y) * SATURATION).coerceAtLeast(0f)
            var lg = (y + (g[i] - y) * SATURATION).coerceAtLeast(0f)
            var lb = (y + (b[i] - y) * SATURATION).coerceAtLeast(0f)
            // Warm colours: less green, so rust instead of brown.
            val most = maxOf(lr, lg)
            val warm = if (most <= 1e-5f || lr <= 1e-5f) 0f else ((minOf(lr, lg) - lb) / (0.25f * most)).coerceIn(0f, 1f)
            if (warm > 0f) {
                val greenToRed = rust(lg / lr)
                val nr = if (greenToRed < 1f) most else most / greenToRed
                val ng = if (greenToRed < 1f) most * greenToRed else most
                lr += (nr - lr) * warm
                lg += (ng - lg) * warm
                lb += (minOf(lb, nr, ng) - lb) * warm
            }
            val now = lum(lr, lg, lb)
            if (now > 1e-5f) {
                val k = y.coerceAtMost(MAX_LUMINANCE) / now
                lr *= k
                lg *= k
                lb *= k
            }
            y = lum(lr, lg, lb)
            if (y < MIN_LUMINANCE) {
                val lift = MIN_LUMINANCE - y
                lr += lift
                lg += lift
                lb += lift
            }
            out[i] = (0xFF shl 24) or (toByte(lr) shl 16) or (toByte(lg) shl 8) or toByte(lb)
        }
        return out
    }

    /**
     * How much green goes with red once [ratio] of it has darkened: orange loses most of it, real
     * green keeps all. In between it goes over gradually; a jump there would draw a line wherever
     * a cover goes from green to orange.
     */
    internal fun rust(ratio: Float): Float = when {
        ratio <= 0.14f || ratio >= 2f -> ratio
        ratio <= 0.5f -> 0.14f + (ratio - 0.14f) * 0.26f
        else -> {
            // From half to double, in steps of doubling: a curve that leaves and arrives in line.
            val t = (log2(ratio) + 1f) / 2f
            val t2 = t * t
            val t3 = t2 * t
            val from = log2(0.14f + 0.36f * 0.26f)
            val slope = 0.26f * 0.5f / (0.14f + 0.36f * 0.26f)
            2f.pow((2 * t3 - 3 * t2 + 1) * from + (t3 - 2 * t2 + t) * 2f * slope + (3 * t2 - 2 * t3) * 1f + (t3 - t2) * 2f)
        }
    }

    private fun saturation(r: Float, g: Float, b: Float): Float {
        val hi = maxOf(r, g, b)
        return if (hi <= 1e-5f) 0f else (hi - minOf(r, g, b)) / hi
    }

    private fun blurRows(src: FloatArray, dst: FloatArray, w: Int, h: Int, radius: Int) {
        val window = radius * 2 + 1
        for (y in 0 until h) {
            val row = y * w
            var sum = 0f
            for (k in -radius..radius) sum += src[row + k.coerceIn(0, w - 1)]
            for (x in 0 until w) {
                dst[row + x] = sum / window
                sum += src[row + (x + radius + 1).coerceAtMost(w - 1)] - src[row + (x - radius).coerceAtLeast(0)]
            }
        }
    }

    private fun blurColumns(src: FloatArray, dst: FloatArray, w: Int, h: Int, radius: Int) {
        val window = radius * 2 + 1
        for (x in 0 until w) {
            var sum = 0f
            for (k in -radius..radius) sum += src[k.coerceIn(0, h - 1) * w + x]
            for (y in 0 until h) {
                dst[y * w + x] = sum / window
                sum += src[(y + radius + 1).coerceAtMost(h - 1) * w + x] - src[(y - radius).coerceAtLeast(0) * w + x]
            }
        }
    }
}

private val washes = LruCache<String, ImageBitmap>(8)

private suspend fun loadWash(context: Context, url: String): ImageBitmap? {
    washes.get(url)?.let { return it }
    return try {
        val request = ImageRequest.Builder(context).data(url).size(CoverWashMath.SIZE).allowHardware(false)
            // The app keeps pictures by address alone: this tiny copy must not take the big one's place.
            .memoryCachePolicy(CachePolicy.DISABLED)
            .build()
        val bitmap = ((context.imageLoader.execute(request) as? SuccessResult)?.drawable as? BitmapDrawable)?.bitmap ?: return null
        withContext(Dispatchers.Default) {
            val n = CoverWashMath.SIZE
            val small = Bitmap.createScaledBitmap(bitmap, n, n, true)
            val px = IntArray(n * n)
            small.getPixels(px, 0, n, 0, 0, n, n)
            Bitmap.createBitmap(CoverWashMath.wash(px, n, n), n, n, Bitmap.Config.ARGB_8888).asImageBitmap()
        }.also { washes.put(url, it) }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }
}

/** Works the background out ahead of time, so it is there the moment the player opens. */
suspend fun prepareCoverWash(context: Context, imageUrl: String?) {
    thumb(imageUrl, 160)?.let { loadWash(context, it) }
}

/** Fills its space with the blurred cover; when the song changes the next one fades in over it. */
@Composable
fun CoverWash(imageUrl: String?, modifier: Modifier = Modifier, dim: Float = 0f) {
    val context = LocalContext.current
    val url = thumb(imageUrl, 160)
    var shown by remember { mutableStateOf(url?.let { washes.get(it) }) }
    var before by remember { mutableStateOf<ImageBitmap?>(null) }
    val fade = remember { Animatable(1f) }
    LaunchedEffect(url) {
        val next = url?.let { loadWash(context, it) } ?: return@LaunchedEffect
        if (next === shown) return@LaunchedEffect
        before = shown
        shown = next
        fade.snapTo(0f)
        fade.animateTo(1f, tween(700))
        before = null
    }
    Canvas(modifier) {
        drawRect(FallbackWash)
        val t = fade.value
        if (t < 1f) before?.let { fill(it, 1f) }
        shown?.let { fill(it, t) }
        if (dim > 0f) drawRect(Color.Black, alpha = dim)
    }
}

private val FallbackWash = Color(0xFF151216)

private fun DrawScope.fill(image: ImageBitmap, alpha: Float) {
    if (alpha <= 0f) return
    drawImage(
        image = image,
        srcOffset = IntOffset.Zero,
        srcSize = IntSize(image.width, image.height),
        dstOffset = IntOffset.Zero,
        dstSize = IntSize(size.width.toInt() + 1, size.height.toInt() + 1),
        alpha = alpha,
        filterQuality = FilterQuality.High,
    )
}
