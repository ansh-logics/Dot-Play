package com.anshbhatt.dotmusic.android.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.asImageBitmap
import java.util.Random

@Composable
fun ArtworkBackdrop(imageUrl: String?, modifier: Modifier = Modifier) {
    val skin = LocalSkin.current
    if (skin == Skin.SIGNATURE) {
        // Signature: the dark base; pages sit on a sheet above it (SheetScaffold in Screens).
        Box(modifier.fillMaxSize().background(BaseColors.Base))
        return
    }
    if (skin == Skin.PLAIN || skin == Skin.POD) {
        Box(modifier.fillMaxSize().background(if (skin == Skin.POD) PodColors.Page else PlainColors.Page))
        return
    }
    if (skin == Skin.CASSETTE) {
        Spacer(
            modifier
                .fillMaxSize()
                .drawBehind {
                    drawRect(CassetteColors.Page)
                    if (size.width > 0f && size.height > 0f) {
                        drawRect(
                            brush = Brush.radialGradient(
                                colors = listOf(CassetteColors.Accent.copy(alpha = 0.10f), Color.Transparent),
                                center = Offset(size.width * 0.5f, size.height * 0.2f),
                                radius = 0.9f * size.width,
                            ),
                        )
                    }
                },
        )
        return
    }
    // Glass: the cover itself, softly blurred. Pages are a touch darker than the player, so the
    // covers on them stand out.
    Box(modifier.fillMaxSize()) {
        CoverWash(imageUrl, Modifier.fillMaxSize(), dim = 0.20f)
        Spacer(
            Modifier
                .fillMaxSize()
                .drawBehind { drawRect(Brush.verticalGradient(0f to Color.Black.copy(alpha = 0.12f), 0.3f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.30f))) },
        )
    }
}

@Composable
fun DotGrain(modifier: Modifier = Modifier) {
    if (LocalReduceEffects.current || LocalSkin.current == Skin.PLAIN || LocalSkin.current == Skin.POD) return
    val grain = remember { makeGrain(128) }
    // Signature: a quieter grain over everything, a touch stronger on the light themes.
    val strength = if (LocalSkin.current == Skin.SIGNATURE) (if (Dot.isLight) 0.42f else 0.34f) else 0.55f
    Canvas(modifier) {
        drawRect(
            brush = ShaderBrush(ImageShader(grain, TileMode.Repeated, TileMode.Repeated)),
            alpha = strength,
        )
    }
}

private fun makeGrain(size: Int): ImageBitmap {
    val rng = Random(7)
    val pixels = IntArray(size * size)
    for (i in pixels.indices) {
        val alpha = rng.nextInt(41)
        val grey = rng.nextInt(256)
        pixels[i] = (alpha shl 24) or (grey shl 16) or (grey shl 8) or grey
    }
    val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    bitmap.setPixels(pixels, 0, size, 0, 0, size, size)
    return bitmap.asImageBitmap()
}
