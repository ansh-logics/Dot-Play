package com.anshbhatt.dotmusic.android.ui

import android.content.Context
import android.graphics.Color as AndroidColor
import android.graphics.drawable.BitmapDrawable
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun rememberCoverColor(url: String?, fallback: Color): Color {
    val context = LocalContext.current
    var target by remember { mutableStateOf(fallback) }

    LaunchedEffect(url) {
        target = url?.let { loadCoverColor(context, it) } ?: fallback
    }

    return animateColorAsState(target, tween(600), label = "cover").value
}

private suspend fun loadCoverColor(context: Context, url: String): Color? {
    return try {
        val request = ImageRequest.Builder(context)
            .data(url)
            .size(48)
            .allowHardware(false)
            .build()
        val result = context.imageLoader.execute(request)
        val bmp = ((result as? SuccessResult)?.drawable as? BitmapDrawable)?.bitmap ?: return null

        withContext(Dispatchers.Default) {
            var rSum = 0f
            var gSum = 0f
            var bSum = 0f
            var weightSum = 0f

            for (y in 0 until bmp.height) {
                for (x in 0 until bmp.width) {
                    val px = bmp.getPixel(x, y)
                    val r = AndroidColor.red(px)
                    val g = AndroidColor.green(px)
                    val b = AndroidColor.blue(px)
                    val maxChannel = maxOf(r, g, b)
                    val minChannel = minOf(r, g, b)
                    if (maxChannel < 30 || minChannel > 225) continue

                    val weight = (maxChannel - minChannel) / 255f + 0.05f
                    rSum += r * weight
                    gSum += g * weight
                    bSum += b * weight
                    weightSum += weight
                }
            }

            if (weightSum <= 0f) return@withContext null

            val avgR = (rSum / weightSum).toInt().coerceIn(0, 255)
            val avgG = (gSum / weightSum).toInt().coerceIn(0, 255)
            val avgB = (bSum / weightSum).toInt().coerceIn(0, 255)

            val hsv = FloatArray(3)
            AndroidColor.RGBToHSV(avgR, avgG, avgB, hsv)
            hsv[1] = hsv[1].coerceAtMost(0.75f)
            hsv[2] = hsv[2].coerceAtMost(0.55f)
            Color(AndroidColor.HSVToColor(hsv))
        }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }
}
