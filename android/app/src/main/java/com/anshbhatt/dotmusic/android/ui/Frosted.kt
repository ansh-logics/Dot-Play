package com.anshbhatt.dotmusic.android.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import dev.chrisbanes.haze.ExperimentalHazeApi
import dev.chrisbanes.haze.HazeInputScale
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeStyle
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.hazeChild

val LocalHazeState = staticCompositionLocalOf<HazeState?> { null }

/** Lets an overlay screen (Now Playing) offer its own blur source to sheets opened from the app root. */
class OverlayHazeHolder {
    var state by mutableStateOf<HazeState?>(null)
}

val LocalOverlayHaze = staticCompositionLocalOf<OverlayHazeHolder?> { null }

val FrostedStyle: HazeStyle = HazeStyle(
    backgroundColor = Color(0xFF0B0B0D),
    tint = HazeTint(Color(0xFF101013).copy(alpha = 0.46f)),
    blurRadius = 26.dp,
    noiseFactor = 0.06f,
    fallbackTint = HazeTint(Color(0xFF1B1B1F).copy(alpha = 0.94f)),
)

/** A real frosted panel over the blurred app content (use only on overlays drawn on top of the haze source). */
@OptIn(ExperimentalHazeApi::class)
@Composable
fun Modifier.frosted(state: HazeState?, shape: Shape): Modifier {
    val skin = LocalSkin.current
    if (skin.solid) {
        val panel = when (skin) {
            Skin.CASSETTE -> CassetteColors.Panel
            Skin.POD -> PodColors.Panel
            Skin.SIGNATURE -> Dot.Surface
            else -> PlainColors.Panel
        }
        val hairline = when (skin) {
            Skin.CASSETTE -> CassetteColors.Hairline
            Skin.POD -> PodColors.Hairline
            Skin.SIGNATURE -> Dot.BorderGlass
            else -> PlainColors.Hairline
        }
        return clip(shape).background(panel).border(1.dp, hairline, shape)
    }
    val reduce = LocalReduceEffects.current
    val base = clip(shape)
    val fill = if (!reduce && state != null) {
        base.hazeChild(state, FrostedStyle) {
            inputScale = HazeInputScale.Fixed(0.33f)
        }
    } else {
        base.background(Color(0xF01B1B1F))
    }
    return fill.glassPane(shape, 0.8f)
}

/** Progressive blur band: blur strength goes from `from` (top of the band) to `to` (bottom). Use on overlays above the haze source. */
@OptIn(ExperimentalHazeApi::class)
@Composable
fun Modifier.progressiveBlur(
    state: HazeState?,
    from: Float,
    to: Float,
    alpha: Float = 1f,
    tint: Color = Color.Black.copy(alpha = 0.22f),
): Modifier {
    val skin = LocalSkin.current
    val reduce = LocalReduceEffects.current
    return when {
        alpha <= 0.01f -> this
        skin.solid -> {
            val baseColor = when (skin) {
                Skin.CASSETTE -> CassetteColors.Page
                Skin.POD -> PodColors.Page
                else -> Dot.Black
            }
            background(
                Brush.verticalGradient(
                    // Follow from -> to (the top band fades downward, the bottom band upward), eased so no edge shows.
                    0f to baseColor.copy(alpha = 0.88f * from * alpha),
                    0.35f to baseColor.copy(alpha = 0.88f * (from + (to - from) * 0.25f) * alpha),
                    0.7f to baseColor.copy(alpha = 0.88f * (from + (to - from) * 0.65f) * alpha),
                    1f to baseColor.copy(alpha = 0.88f * to * alpha),
                )
            )
        }
        reduce || state == null -> background(
            Brush.verticalGradient(
                0f to tint.copy(alpha = tint.alpha * from * alpha),
                0.5f to tint.copy(alpha = tint.alpha * (from + (to - from) * 0.3f) * alpha),
                1f to tint.copy(alpha = tint.alpha * to * alpha),
            )
        )
        else -> hazeChild(
            state,
            HazeStyle(
                backgroundColor = Color.Black,
                tint = HazeTint(tint),
                blurRadius = 24.dp,
                noiseFactor = 0f,
                fallbackTint = HazeTint(tint),
            ),
        ) {
            inputScale = HazeInputScale.Fixed(0.33f)
            this.alpha = alpha
            mask = Brush.verticalGradient(
                0f to Color.Black.copy(alpha = from),
                0.5f to Color.Black.copy(alpha = from + (to - from) * 0.3f),
                1f to Color.Black.copy(alpha = to),
            )
        }
    }
}

/** The same look for elements inside the scrolling content (tint + edge; what's behind is already the blurred backdrop). */
@Composable
fun Modifier.glass(shape: Shape, strength: Float = 1f): Modifier {
    val skin = LocalSkin.current
    if (skin == Skin.SIGNATURE) {
        // Signature: a soft flat tint, no rim, no blur.
        return clip(shape).background(Dot.Elevated)
    }
    if (skin.solid) {
        val panel = when (skin) {
            Skin.CASSETTE -> CassetteColors.Panel
            Skin.POD -> PodColors.Panel
            Skin.SIGNATURE -> Dot.Surface
            else -> PlainColors.Panel
        }
        val hairline = when (skin) {
            Skin.CASSETTE -> CassetteColors.Hairline
            Skin.POD -> PodColors.Hairline
            Skin.SIGNATURE -> Dot.BorderGlass
            else -> PlainColors.Hairline
        }
        return clip(shape).background(panel).border(1.dp, hairline, shape)
    }
    // The cover behind is already blurred, so a film of light and a lit edge are all it takes.
    return glassPane(shape, 0.72f * strength)
}

/** Gentle press-down for tappable cards. */
@Composable
fun Modifier.pressScale(interactionSource: MutableInteractionSource): Modifier {
    val pressed by interactionSource.collectIsPressedAsState()
    val s by animateFloatAsState(
        targetValue = if (pressed) 0.96f else 1f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "press",
    )
    return graphicsLayer {
        scaleX = s
        scaleY = s
    }
}

class GlassMenuHost {
    var request by mutableStateOf<GlassMenuRequest?>(null)
}

data class GlassMenuRequest(
    val anchor: Rect,
    val content: @Composable ColumnScope.(close: () -> Unit) -> Unit,
)

val LocalGlassMenuHost = staticCompositionLocalOf<GlassMenuHost?> { null }

@Composable
fun GlassMenuLayer(host: GlassMenuHost, state: HazeState?) {
    val req = host.request
    var lastReq by remember { mutableStateOf<GlassMenuRequest?>(null) }
    if (req != null) lastReq = req

    var layerSize by remember { mutableStateOf(IntSize.Zero) }
    var menuSize by remember { mutableStateOf(IntSize.Zero) }

    if (req != null) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .onSizeChanged { layerSize = it }
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                ) { host.request = null },
        )
    }

    AnimatedVisibility(
        visible = req != null,
        enter = fadeIn(tween(160)) + scaleIn(initialScale = 0.92f, animationSpec = tween(180)),
        exit = fadeOut(tween(120)) + scaleOut(targetScale = 0.92f, animationSpec = tween(120)),
    ) {
        val active = lastReq ?: return@AnimatedVisibility
        val anchor = active.anchor
        val shape = RoundedCornerShape(20.dp)
        val x = if (layerSize.width > 0 && menuSize.width > 0) {
            val preferred = if (anchor.left + menuSize.width > layerSize.width) {
                anchor.right - menuSize.width
            } else {
                anchor.left
            }
            preferred.roundToInt().coerceIn(0, (layerSize.width - menuSize.width).coerceAtLeast(0))
        } else {
            anchor.left.roundToInt()
        }
        val y = if (layerSize.height > 0 && menuSize.height > 0) {
            val preferred = if (anchor.bottom + menuSize.height > layerSize.height) {
                anchor.top - menuSize.height
            } else {
                anchor.bottom
            }
            preferred.roundToInt().coerceIn(0, (layerSize.height - menuSize.height).coerceAtLeast(0))
        } else {
            anchor.bottom.roundToInt()
        }

        Column(
            modifier = Modifier
                .offset { IntOffset(x, y) }
                .onSizeChanged { menuSize = it }
                .widthIn(min = 200.dp, max = 280.dp)
                .width(IntrinsicSize.Max)
                .frosted(state, shape)
                .background(
                    Brush.verticalGradient(
                        listOf(Color.White.copy(alpha = 0.10f), Color.Transparent)
                    )
                )
                .pointerInput(Unit) { }
                .padding(vertical = 6.dp),
        ) {
            active.content(this) { host.request = null }
        }
    }
}

@Composable
fun GlassDropdownMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    offset: DpOffset = DpOffset(0.dp, 0.dp),
    content: @Composable ColumnScope.() -> Unit,
) {
    val host = LocalGlassMenuHost.current
    if (host != null && !LocalReduceEffects.current) {
        FrostedMenu(host, expanded, onDismissRequest, offset, content)
        return
    }
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismissRequest,
        modifier = modifier,
        offset = offset,
        shape = RoundedCornerShape(16.dp),
        containerColor = Color(0xFF1B1C1E),
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.08f)),
        tonalElevation = 0.dp,
        shadowElevation = 16.dp,
        content = content,
    )
}

/** Android 12+: the menu is drawn in the app's own layer so it can blur what is behind it. */
@Composable
private fun FrostedMenu(
    host: GlassMenuHost,
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    offset: DpOffset,
    content: @Composable ColumnScope.() -> Unit,
) {
    var anchor by remember { mutableStateOf(Rect.Zero) }
    val density = LocalDensity.current
    val currentOnDismiss by rememberUpdatedState(onDismissRequest)
    val currentContent by rememberUpdatedState(content)
    var activeRequest by remember { mutableStateOf<GlassMenuRequest?>(null) }

    Spacer(
        modifier = Modifier
            .size(0.dp)
            .onGloballyPositioned { coords ->
                anchor = coords.parentLayoutCoordinates?.boundsInRoot() ?: coords.boundsInRoot()
            },
    )

    LaunchedEffect(expanded) {
        if (expanded) {
            val shifted = with(density) { anchor.translate(offset.x.toPx(), offset.y.toPx()) }
            val req = GlassMenuRequest(shifted) { _ -> currentContent() }
            activeRequest = req
            host.request = req
        } else {
            if (activeRequest != null && host.request === activeRequest) host.request = null
            activeRequest = null
        }
    }

    LaunchedEffect(host.request) {
        if (expanded && activeRequest != null && host.request !== activeRequest) {
            activeRequest = null
            currentOnDismiss()
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            if (activeRequest != null && host.request === activeRequest) host.request = null
        }
    }
}
