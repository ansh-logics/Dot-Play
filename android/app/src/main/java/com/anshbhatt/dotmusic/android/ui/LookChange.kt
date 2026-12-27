package com.anshbhatt.dotmusic.android.ui

import android.animation.ValueAnimator
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import android.view.Window
import androidx.activity.ComponentActivity
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume
import kotlin.math.hypot
import kotlin.math.max

/**
 * Changing the look spreads out from the finger. The old screen stays on top as a picture while
 * the app is drawn anew under it, then a circle opens in that picture from where was tapped. So
 * the change is one movement, and the heavy moment of building a whole new look isn't seen.
 */
@Stable
class LookChange internal constructor(private val scope: CoroutineScope, private val window: Window?) {
    /** The screen as it was. Null while nothing changes. */
    internal var before by mutableStateOf<ImageBitmap?>(null)
        private set
    internal val open = Animatable(0f)
    internal var finger = Offset.Unspecified

    /** Runs [change], which gives the app another look, behind the picture of the old one. */
    fun to(change: () -> Unit) {
        // Already opening: the newest look simply shows in the same circle.
        if (before != null || !ValueAnimator.areAnimatorsEnabled()) return change()
        scope.launch {
            val picture = withTimeoutOrNull(COPY_MS) { window?.copy() }
            if (picture == null || before != null) {
                change()
                return@launch
            }
            try {
                open.snapTo(0f)
                before = picture
                repeat(2) { withFrameNanos {} }
                change()
                repeat(2) { withFrameNanos {} }
                open.animateTo(1f, tween(OPEN_MS, easing = Opening))
            } finally {
                before = null
            }
        }
    }

    private suspend fun Window.copy(): ImageBitmap? = suspendCancellableCoroutine { done ->
        val sent = runCatching {
            val view = decorView
            val picture = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            PixelCopy.request(this, picture, { result ->
                picture.prepareToDraw()
                if (done.isActive) done.resume(if (result == PixelCopy.SUCCESS) picture.asImageBitmap() else null)
            }, Handler(Looper.getMainLooper()))
        }
        if (sent.isFailure && done.isActive) done.resume(null)
    }

    private companion object {
        const val COPY_MS = 250L
        const val OPEN_MS = 620
        val Opening = CubicBezierEasing(0.4f, 0f, 0.15f, 1f)
    }
}

/** How a control that changes the look runs its change: `LocalLookChange.current { SkinPref.set(it) }`. */
val LocalLookChange = staticCompositionLocalOf<(change: () -> Unit) -> Unit> { { it() } }

/** Holds the whole app, and the picture of its old look while the new one opens. */
@Composable
fun LookChangeHost(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val look = remember(context) { LookChange(scope, context.activity()?.window) }
    CompositionLocalProvider(LocalLookChange provides look::to) {
        Box(
            Modifier.fillMaxSize().pointerInput(look) {
                awaitPointerEventScope {
                    while (true) awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull()?.let { look.finger = it.position }
                }
            },
        ) {
            content()
            look.before?.let { OldLook(it, look) }
        }
    }
}

@Composable
private fun OldLook(picture: ImageBitmap, look: LookChange) {
    val hole = remember { Path() }
    val edge = Dot.Text
    Canvas(Modifier.fillMaxSize()) {
        val from = look.finger.takeIf { it.x.isFinite() && it.y.isFinite() } ?: center
        val radius = reach(from, size) * look.open.value
        if (radius <= 0f) {
            drawImage(picture)
            return@Canvas
        }
        hole.rewind()
        hole.addOval(Rect(from, radius))
        clipPath(hole, ClipOp.Difference) { drawImage(picture) }
        // A line of light where the two looks meet, gone before it reaches the far corner.
        drawCircle(edge, radius, from, alpha = 0.35f * (1f - look.open.value), style = Stroke(1.5.dp.toPx()))
    }
}

/** How far it is from [from] to the farthest corner of [size]. */
internal fun reach(from: Offset, size: Size): Float =
    hypot(max(from.x, size.width - from.x), max(from.y, size.height - from.y))

private fun Context.activity(): ComponentActivity? {
    var c: Context? = this
    while (c is ContextWrapper) {
        if (c is ComponentActivity) return c
        c = c.baseContext
    }
    return null
}
