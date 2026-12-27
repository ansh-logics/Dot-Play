package com.anshbhatt.dotmusic.android.ui.pod

import android.os.Build
import android.os.SystemClock
import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.anshbhatt.dotmusic.android.ui.SpaceGrotesk
import com.anshbhatt.dotmusic.android.ui.skins.WheelMath
import com.anshbhatt.dotmusic.android.ui.skins.WheelZone
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class PodWheelActions(
    val onStep: (rows: Int) -> Boolean,       // +down/clockwise, -up/anticlockwise (already multiplied by acceleration); returns true if highlight moved
    val onCenter: () -> Unit,
    val onCenterHold: () -> Unit,
    val onMenu: () -> Unit,
    val onMenuHold: () -> Unit,
    val onPrev: () -> Unit,
    val onNext: () -> Unit,
    val onSeekHold: (direction: Int) -> Unit,  // called when ◀◀/▶▶ is held (-1/+1); called again every 250 ms while still held
    val onPlayPause: () -> Unit,
)

@Composable
fun PodClickWheel(
    body: PodBody,
    diameter: Dp,
    actions: PodWheelActions,
    momentum: Boolean = false,
    dial: Boolean = false,
    onDialHover: (String?) -> Unit = {},
    onDialType: (String) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val currentActions by rememberUpdatedState(actions)
    val currentOnDialHover by rememberUpdatedState(onDialHover)
    val currentOnDialType by rememberUpdatedState(onDialType)
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val textMeasurer = rememberTextMeasurer()

    var pressedZone by remember { mutableStateOf<WheelZone?>(null) }
    var fingerPos by remember { mutableStateOf(Offset.Zero) }
    var fingerOnRing by remember { mutableStateOf(false) }
    var hoveredLetter by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(dial) {
        if (!dial && hoveredLetter != null) {
            hoveredLetter = null
            currentOnDialHover(null)
        }
    }

    val ringRotation = remember { mutableFloatStateOf(0f) }
    val detentProgress = remember { mutableFloatStateOf(0f) }
    val fingerAngle = remember { mutableFloatStateOf(0f) }
    val indicatorAlpha = remember { Animatable(0f) }
    val tickFlashAlpha = remember { Animatable(0f) }
    var momentumJob by remember { mutableStateOf<Job?>(null) }
    var indicatorFadeJob by remember { mutableStateOf<Job?>(null) }
    var flashJob by remember { mutableStateOf<Job?>(null) }
    var lastBumpTime by remember { mutableLongStateOf(0L) }

    val holdProgress = remember { mutableFloatStateOf(0f) }
    var holdZone by remember { mutableStateOf<WheelZone?>(null) }
    val holdFlashAlpha = remember { Animatable(0f) }
    var holdFlashZone by remember { mutableStateOf<WheelZone?>(null) }
    var holdRingJob by remember { mutableStateOf<Job?>(null) }
    var holdFlashJob by remember { mutableStateOf<Job?>(null) }

    fun startHoldRing(zone: WheelZone) {
        holdRingJob?.cancel()
        holdFlashJob?.cancel()
        holdFlashZone = null
        holdZone = zone
        holdProgress.floatValue = 0f
        holdRingJob = scope.launch {
            holdFlashAlpha.snapTo(0f)
            val startNs = withFrameNanos { it }
            val holdDurationNs = 450_000_000f
            val showDelayNs = 120_000_000L
            while (isActive) {
                val nowNs = withFrameNanos { it }
                val elapsedNs = nowNs - startNs
                if (elapsedNs >= showDelayNs) {
                    holdProgress.floatValue = (elapsedNs / holdDurationNs).coerceIn(0f, 1f)
                }
                if (elapsedNs >= 450_000_000L) break
            }
        }
    }

    fun resetHoldRing() {
        holdRingJob?.cancel()
        holdRingJob = null
        holdProgress.floatValue = 0f
        holdZone = null
    }

    fun triggerHoldFlash(zone: WheelZone) {
        resetHoldRing()
        holdFlashJob?.cancel()
        holdFlashZone = zone
        holdFlashJob = scope.launch {
            holdFlashAlpha.snapTo(1f)
            delay(100L)
            holdFlashAlpha.animateTo(0f, tween(150))
            holdFlashZone = null
        }
    }

    fun emitStep(rows: Int): Boolean {
        val moved = currentActions.onStep(rows)
        if (moved) {
            PodClicker.tick(view)
            flashJob?.cancel()
            flashJob = scope.launch {
                tickFlashAlpha.snapTo(0.8f)
                tickFlashAlpha.animateTo(0f, tween(120))
            }
        } else {
            val now = SystemClock.uptimeMillis()
            if (now - lastBumpTime >= 300L) {
                lastBumpTime = now
                val feedback = if (Build.VERSION.SDK_INT >= 30) {
                    HapticFeedbackConstants.REJECT
                } else {
                    HapticFeedbackConstants.LONG_PRESS
                }
                view.performHapticFeedback(feedback)
            }
        }
        return moved
    }

    val topPress by animateFloatAsState(if (pressedZone == WheelZone.TOP) 1f else 0f, tween(90), label = "topPress")
    val leftPress by animateFloatAsState(if (pressedZone == WheelZone.LEFT) 1f else 0f, tween(90), label = "leftPress")
    val rightPress by animateFloatAsState(if (pressedZone == WheelZone.RIGHT) 1f else 0f, tween(90), label = "rightPress")
    val bottomPress by animateFloatAsState(if (pressedZone == WheelZone.BOTTOM) 1f else 0f, tween(90), label = "bottomPress")
    val centerPress by animateFloatAsState(if (pressedZone == WheelZone.CENTER) 1f else 0f, tween(70), label = "centerPress")
    val glowAlpha by animateFloatAsState(if (fingerOnRing) 1f else 0f, tween(150), label = "glowAlpha")

    val isBlack = body == PodBody.BLACK
    val normalLabelColor = if (isBlack) Color(0xFF8A8A90) else Color(0xFF9A9A9E)
    val activeLabelColor = if (isBlack) Color(0xFF5AA3F2) else Color(0xFF1F6FD0)

    val menuLayout = remember(textMeasurer) {
        textMeasurer.measure(
            text = "MENU",
            style = TextStyle(
                fontFamily = SpaceGrotesk,
                fontWeight = FontWeight.Bold,
                fontSize = 13.sp,
                letterSpacing = 0.06.em,
            ),
        )
    }

    val dialMenuLayout = remember(textMeasurer) {
        textMeasurer.measure(
            text = "MENU",
            style = TextStyle(
                fontFamily = SpaceGrotesk,
                fontWeight = FontWeight.Bold,
                fontSize = 9.sp,
                letterSpacing = 0.06.em,
            ),
        )
    }

    val dialLetterLayouts = remember(textMeasurer) {
        PodDial.LETTERS.associateWith { ch ->
            textMeasurer.measure(
                text = ch,
                style = TextStyle(
                    fontFamily = SpaceGrotesk,
                    fontWeight = FontWeight.Medium,
                    fontSize = 11.sp,
                ),
            )
        }
    }

    val prevPath = remember(density) { with(density) { buildPrevPath(1.dp.toPx()) } }
    val nextPath = remember(density) { with(density) { buildNextPath(1.dp.toPx()) } }
    val playPausePath = remember(density) { with(density) { buildPlayPausePath(1.dp.toPx()) } }

    Box(
        modifier = modifier
            .size(diameter)
            .semantics {
                contentDescription = "Click wheel"
                customActions = listOf(
                    CustomAccessibilityAction("Menu") { currentActions.onMenu(); true },
                    CustomAccessibilityAction("Previous") { currentActions.onPrev(); true },
                    CustomAccessibilityAction("Next") { currentActions.onNext(); true },
                    CustomAccessibilityAction("Play/Pause") { currentActions.onPlayPause(); true },
                    CustomAccessibilityAction("Select") { currentActions.onCenter(); true },
                )
            }
            .drawBehind {
                // Recessed lip just outside the wheel
                val lipStroke = 1.5.dp.toPx()
                val expand = lipStroke * 0.65f
                val lipSize = Size(size.width + expand * 2f, size.height + expand * 2f)
                val lipTopLeft = Offset(-expand, -expand)
                drawArc(
                    color = Color.Black.copy(alpha = if (isBlack) 0.50f else 0.10f),
                    startAngle = 180f,
                    sweepAngle = 180f,
                    useCenter = false,
                    topLeft = lipTopLeft,
                    size = lipSize,
                    style = Stroke(width = lipStroke),
                )
                drawArc(
                    color = Color.White.copy(alpha = if (isBlack) 0.08f else 0.80f),
                    startAngle = 0f,
                    sweepAngle = 180f,
                    useCenter = false,
                    topLeft = lipTopLeft,
                    size = lipSize,
                    style = Stroke(width = lipStroke),
                )
            }
            .pointerInput(momentum, dial) {
                val minMovePx = 10.dp.toPx()
                val rowPx = 22.dp.toPx()
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    momentumJob?.cancel()
                    momentumJob = null
                    val radius = size.width / 2f
                    val dx = down.position.x - radius
                    val dy = down.position.y - radius
                    val initialZone = WheelMath.zone(dx, dy, radius)
                    if (initialZone == WheelZone.OUTSIDE) return@awaitEachGesture

                    down.consume()

                    if (dial) {
                        val isCenter = initialZone == WheelZone.CENTER
                        val startAngle = WheelMath.angle(dx, dy)
                        val isMenuStart = !isCenter && abs(WheelMath.delta(270f, startAngle)) <= 16f

                        pressedZone = when {
                            isCenter -> WheelZone.CENTER
                            isMenuStart -> WheelZone.TOP
                            else -> null
                        }
                        fingerPos = down.position
                        fingerOnRing = !isCenter

                        var holdFired = false
                        val holdJob = if (isCenter || isMenuStart) {
                            val zone = if (isCenter) WheelZone.CENTER else WheelZone.TOP
                            startHoldRing(zone)
                            scope.launch {
                                delay(450L)
                                holdFired = true
                                triggerHoldFlash(zone)
                                if (isCenter) {
                                    currentActions.onCenterHold()
                                } else {
                                    currentActions.onMenuHold()
                                }
                                PodClicker.press(view)
                            }
                        } else {
                            null
                        }

                        if (!isCenter && !isMenuStart) {
                            val initialLetter = PodDial.letterAt(startAngle)
                            hoveredLetter = initialLetter
                            currentOnDialHover(initialLetter)
                            PodClicker.tick(view)
                        }

                        var cancelledOut = false
                        try {
                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == down.id }
                                    ?: event.changes.firstOrNull()
                                if (change == null || !change.pressed) {
                                    holdJob?.cancel()
                                    resetHoldRing()
                                    if (!holdFired && !cancelledOut) {
                                        when {
                                            isCenter -> {
                                                currentActions.onCenter()
                                                PodClicker.press(view)
                                            }
                                            isMenuStart -> {
                                                currentActions.onMenu()
                                                PodClicker.press(view)
                                            }
                                            else -> {
                                                val typed = hoveredLetter
                                                if (typed != null) {
                                                    currentOnDialType(typed)
                                                    PodClicker.press(view)
                                                }
                                            }
                                        }
                                    }
                                    if (!isCenter && !isMenuStart) {
                                        hoveredLetter = null
                                        currentOnDialHover(null)
                                    }
                                    break
                                }

                                val pos = change.position
                                val cdx = pos.x - radius
                                val cdy = pos.y - radius
                                val curZone = WheelMath.zone(cdx, cdy, radius)

                                when {
                                    isCenter -> {
                                        if (!holdFired && !cancelledOut && curZone != WheelZone.CENTER) {
                                            holdJob?.cancel()
                                            resetHoldRing()
                                            cancelledOut = true
                                            pressedZone = null
                                        }
                                    }
                                    isMenuStart -> {
                                        fingerPos = pos
                                        val curAngle = WheelMath.angle(cdx, cdy)
                                        if (!holdFired && !cancelledOut && (
                                                curZone == WheelZone.OUTSIDE ||
                                                    curZone == WheelZone.CENTER ||
                                                    abs(WheelMath.delta(270f, curAngle)) > 20f
                                                )
                                        ) {
                                            holdJob?.cancel()
                                            resetHoldRing()
                                            cancelledOut = true
                                            pressedZone = null
                                            fingerOnRing = false
                                        }
                                    }
                                    else -> {
                                        if (curZone == WheelZone.OUTSIDE) {
                                            cancelledOut = true
                                            fingerOnRing = false
                                            hoveredLetter = null
                                            currentOnDialHover(null)
                                        } else if (!cancelledOut) {
                                            if (curZone == WheelZone.CENTER) {
                                                fingerOnRing = false
                                                hoveredLetter = null
                                                currentOnDialHover(null)
                                            } else {
                                                fingerPos = pos
                                                fingerOnRing = true
                                                val curAngle = WheelMath.angle(cdx, cdy)
                                                val newLetter = PodDial.letterAt(curAngle)
                                                if (newLetter != hoveredLetter) {
                                                    hoveredLetter = newLetter
                                                    currentOnDialHover(newLetter)
                                                    PodClicker.tick(view)
                                                }
                                            }
                                        }
                                    }
                                }

                                if (change.positionChanged()) {
                                    change.consume()
                                }
                            }
                        } finally {
                            holdJob?.cancel()
                            resetHoldRing()
                            pressedZone = null
                            fingerOnRing = false
                            if (!isCenter && !isMenuStart) {
                                hoveredLetter = null
                                currentOnDialHover(null)
                            }
                        }
                        return@awaitEachGesture
                    }
                    pressedZone = initialZone
                    fingerPos = down.position
                    fingerOnRing = initialZone != WheelZone.CENTER

                    if (initialZone == WheelZone.CENTER || initialZone == WheelZone.TOP) {
                        startHoldRing(initialZone)
                    }

                    var holdFired = false
                    val holdJob = scope.launch {
                        delay(450L)
                        when (initialZone) {
                            WheelZone.CENTER -> {
                                holdFired = true
                                triggerHoldFlash(WheelZone.CENTER)
                                currentActions.onCenterHold()
                                PodClicker.press(view)
                            }
                            WheelZone.TOP -> {
                                holdFired = true
                                triggerHoldFlash(WheelZone.TOP)
                                currentActions.onMenuHold()
                                PodClicker.press(view)
                            }
                            WheelZone.LEFT -> {
                                holdFired = true
                                while (isActive) {
                                    currentActions.onSeekHold(-1)
                                    delay(250L)
                                }
                            }
                            WheelZone.RIGHT -> {
                                holdFired = true
                                while (isActive) {
                                    currentActions.onSeekHold(1)
                                    delay(250L)
                                }
                            }
                            WheelZone.BOTTOM, WheelZone.OUTSIDE -> Unit
                        }
                    }

                    var mode = WheelGesture.Mode.UNDECIDED
                    var cancelledOut = false
                    var lastAngle = WheelMath.angle(dx, dy)
                    var lastPos = down.position
                    var lastTime = down.uptimeMillis
                    var accDeg = 0f
                    var accPx = 0f
                    var smoothedSpeedDeg = 0f
                    var lastDir = 1

                    try {
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id }
                                ?: event.changes.firstOrNull()
                            if (change == null || !change.pressed) {
                                holdJob.cancel()
                                resetHoldRing()
                                if (mode == WheelGesture.Mode.UNDECIDED && !holdFired && !cancelledOut) {
                                    when (initialZone) {
                                        WheelZone.CENTER -> {
                                            currentActions.onCenter()
                                            PodClicker.press(view)
                                        }
                                        WheelZone.TOP -> {
                                            currentActions.onMenu()
                                            PodClicker.press(view)
                                        }
                                        WheelZone.LEFT -> {
                                            currentActions.onPrev()
                                            PodClicker.press(view)
                                        }
                                        WheelZone.RIGHT -> {
                                            currentActions.onNext()
                                            PodClicker.press(view)
                                        }
                                        WheelZone.BOTTOM -> {
                                            currentActions.onPlayPause()
                                            PodClicker.press(view)
                                        }
                                        WheelZone.OUTSIDE -> Unit
                                    }
                                } else if (mode != WheelGesture.Mode.UNDECIDED) {
                                    indicatorFadeJob?.cancel()
                                    indicatorFadeJob = scope.launch {
                                        indicatorAlpha.animateTo(0f, tween(200))
                                    }
                                    if (momentum && smoothedSpeedDeg > 500f) {
                                        val dir = lastDir
                                        var speed = smoothedSpeedDeg
                                        var momAcc = 0f
                                        momentumJob?.cancel()
                                        momentumJob = scope.launch {
                                            var lastFrameNs = withFrameNanos { it }
                                            while (isActive && speed >= 120f) {
                                                val frameNs = withFrameNanos { it }
                                                val dtSec = ((frameNs - lastFrameNs) / 1_000_000_000f).coerceIn(0f, 0.05f)
                                                lastFrameNs = frameNs
                                                val stepDeg = dir * speed * dtSec
                                                momAcc += stepDeg
                                                ringRotation.floatValue += stepDeg
                                                var hitEnd = false
                                                while (abs(momAcc) >= WheelAccel.DETENT_DEG) {
                                                    val sign = if (momAcc > 0f) 1 else -1
                                                    val moved = emitStep(sign)
                                                    momAcc -= sign * WheelAccel.DETENT_DEG
                                                    if (!moved) {
                                                        hitEnd = true
                                                        break
                                                    }
                                                }
                                                if (hitEnd) break
                                                speed = WheelGesture.decay(speed, dtSec)
                                            }
                                        }
                                    }
                                }
                                break
                            }

                            val pos = change.position
                            val cdx = pos.x - radius
                            val cdy = pos.y - radius
                            val curZone = WheelMath.zone(cdx, cdy, radius)

                            if (initialZone == WheelZone.CENTER) {
                                if (!holdFired && !cancelledOut && curZone != WheelZone.CENTER) {
                                    holdJob.cancel()
                                    resetHoldRing()
                                    cancelledOut = true
                                    pressedZone = null
                                }
                            } else {
                                fingerPos = pos
                                val curAngle = WheelMath.angle(cdx, cdy)
                                val delta = WheelMath.delta(lastAngle, curAngle)
                                val dyMove = pos.y - lastPos.y
                                val dtMs = (change.uptimeMillis - lastTime).coerceAtLeast(1L)
                                val dtSec = dtMs / 1000f
                                lastAngle = curAngle
                                lastPos = pos
                                lastTime = change.uptimeMillis

                                if (mode == WheelGesture.Mode.UNDECIDED && !holdFired && !cancelledOut) {
                                    val vx = pos.x - down.position.x
                                    val vy = pos.y - down.position.y
                                    val decided = WheelGesture.decide(vx, vy, dx, dy, radius, minMovePx)
                                    if (decided != WheelGesture.Mode.UNDECIDED) {
                                        mode = decided
                                        holdJob.cancel()
                                        resetHoldRing()
                                        pressedZone = null
                                        indicatorFadeJob?.cancel()
                                        scope.launch { indicatorAlpha.snapTo(1f) }
                                    } else if (curZone == WheelZone.OUTSIDE) {
                                        holdJob.cancel()
                                        resetHoldRing()
                                        cancelledOut = true
                                        pressedZone = null
                                        fingerOnRing = false
                                    }
                                }

                                if (mode == WheelGesture.Mode.ROTARY) {
                                    val instSpeed = abs(delta) / dtSec
                                    smoothedSpeedDeg = if (smoothedSpeedDeg == 0f) instSpeed else 0.7f * smoothedSpeedDeg + 0.3f * instSpeed
                                    if (delta != 0f) lastDir = if (delta > 0f) 1 else -1

                                    accDeg += delta
                                    ringRotation.floatValue += delta
                                    while (abs(accDeg) >= WheelAccel.DETENT_DEG) {
                                        val sign = if (accDeg > 0f) 1 else -1
                                        val rows = WheelAccel.rowsPerDetent(smoothedSpeedDeg)
                                        emitStep(sign * rows)
                                        accDeg -= sign * WheelAccel.DETENT_DEG
                                    }
                                    detentProgress.floatValue = (abs(accDeg) / WheelAccel.DETENT_DEG).coerceIn(0f, 1f)
                                    fingerAngle.floatValue = curAngle
                                } else if (mode == WheelGesture.Mode.LINEAR) {
                                    val safeRadius = radius.coerceAtLeast(1f)
                                    val instSpeed = abs(dyMove / dtSec) / safeRadius * 57.3f
                                    smoothedSpeedDeg = if (smoothedSpeedDeg == 0f) instSpeed else 0.7f * smoothedSpeedDeg + 0.3f * instSpeed
                                    if (dyMove != 0f) lastDir = if (dyMove > 0f) 1 else -1

                                    ringRotation.floatValue += (dyMove / safeRadius) * 57.3f
                                    val (rows, leftover) = WheelGesture.linearRows(accPx, dyMove, rowPx)
                                    accPx = leftover
                                    if (rows != 0) {
                                        val sign = if (rows > 0) 1 else -1
                                        repeat(abs(rows)) {
                                            emitStep(sign)
                                        }
                                    }
                                    detentProgress.floatValue = (abs(accPx) / rowPx).coerceIn(0f, 1f)
                                    fingerAngle.floatValue = curAngle
                                }
                            }

                            if (change.positionChanged()) {
                                change.consume()
                            }
                        }
                    } finally {
                        holdJob.cancel()
                        resetHoldRing()
                        pressedZone = null
                        fingerOnRing = false
                        if (indicatorAlpha.value > 0f && indicatorFadeJob?.isActive != true) {
                            indicatorFadeJob = scope.launch {
                                indicatorAlpha.animateTo(0f, tween(200))
                            }
                        }
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .clip(CircleShape),
        ) {
            val radius = size.width / 2f
            val center = Offset(radius, radius)

            // Disc radial gradient centred at (50%, 35%)
            val discStops = if (isBlack) {
                arrayOf(
                    0f to Color(0xFF2E2E31),
                    0.60f to Color(0xFF1C1C1E),
                    1f to Color(0xFF121213),
                )
            } else {
                arrayOf(
                    0f to Color(0xFFFFFFFF),
                    0.55f to Color(0xFFF1F1EF),
                    1f to Color(0xFFDEDEDB),
                )
            }
            drawCircle(
                brush = Brush.radialGradient(
                    colorStops = discStops,
                    center = Offset(size.width * 0.5f, size.height * 0.35f),
                    radius = radius * 1.15f,
                ),
            )

            // Outer edge stroke
            val edgeStroke = 1.5.dp.toPx()
            drawCircle(
                color = Color.Black.copy(alpha = if (isBlack) 0.6f else 0.06f),
                radius = radius - edgeStroke / 2f,
                style = Stroke(width = edgeStroke),
            )

            // Soft 90-degree sector darkening behind pressed ring zone
            val sectorBaseColor = if (isBlack) Color.White else Color.Black
            val sectorMaxAlpha = if (isBlack) 0.05f else 0.06f
            fun drawSector(startAngle: Float, amount: Float) {
                if (amount <= 0.01f) return
                drawArc(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            sectorBaseColor.copy(alpha = sectorMaxAlpha * amount),
                            Color.Transparent,
                        ),
                        center = center,
                        radius = radius,
                    ),
                    startAngle = startAngle,
                    sweepAngle = 90f,
                    useCenter = true,
                )
            }
            drawSector(-135f, topPress)
            drawSector(-45f, rightPress)
            drawSector(45f, bottomPress)
            drawSector(135f, leftPress)

            // Thumb glow while finger is down on the ring
            if (glowAlpha > 0.01f) {
                val glowRadius = 24.dp.toPx()
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            Color(0xFF468CFF).copy(alpha = 0.30f * glowAlpha),
                            Color.Transparent,
                        ),
                        center = fingerPos,
                        radius = glowRadius,
                    ),
                    radius = glowRadius,
                    center = fingerPos,
                )
            }

            // Ring marks: 20 small dots evenly around the ring at 0.93 * R, rotated by ringRotation
            val markRadius = radius * 0.93f
            val dotRadius = 1.6.dp.toPx()
            val dotColor = if (isBlack) Color.White.copy(alpha = 0.07f) else Color.Black.copy(alpha = 0.08f)
            val rot = ringRotation.floatValue
            for (i in 0 until 20) {
                val deg = i * 18f + rot
                val rad = Math.toRadians(deg.toDouble())
                drawCircle(
                    color = dotColor,
                    radius = dotRadius,
                    center = Offset(
                        center.x + markRadius * cos(rad).toFloat(),
                        center.y + markRadius * sin(rad).toFloat(),
                    ),
                )
            }

            // Detent indicator arc at 0.80 * R centred on fingerAngle
            val indAlpha = indicatorAlpha.value
            val flashAlpha = tickFlashAlpha.value
            if (indAlpha > 0.01f || flashAlpha > 0.01f) {
                val arcR = radius * 0.80f
                val arcTopLeft = Offset(center.x - arcR, center.y - arcR)
                val arcSize = Size(arcR * 2f, arcR * 2f)
                val arcStroke = Stroke(width = 4.dp.toPx(), cap = StrokeCap.Round)
                val baseColor = if (isBlack) Color(0xFF5AA3F2) else Color(0xFF468CFF)
                val baseAlpha = if (isBlack) 0.60f else 0.55f
                val fAngle = fingerAngle.floatValue

                if (indAlpha > 0.01f) {
                    val sweep = 34f * detentProgress.floatValue
                    if (sweep > 0.1f) {
                        drawArc(
                            color = baseColor.copy(alpha = baseAlpha * indAlpha),
                            startAngle = fAngle - sweep / 2f,
                            sweepAngle = sweep,
                            useCenter = false,
                            topLeft = arcTopLeft,
                            size = arcSize,
                            style = arcStroke,
                        )
                    }
                }
                if (flashAlpha > 0.01f) {
                    drawArc(
                        color = baseColor.copy(alpha = flashAlpha),
                        startAngle = fAngle - 17f,
                        sweepAngle = 34f,
                        useCenter = false,
                        topLeft = arcTopLeft,
                        size = arcSize,
                        style = arcStroke,
                    )
                }
            }

            // Hold-progress ring for CENTRE and MENU
            val hZone = holdZone
            val hProgress = holdProgress.floatValue
            val fZone = holdFlashZone
            val fAlpha = holdFlashAlpha.value
            val drawHoldZone = when {
                fZone != null && fAlpha > 0.01f -> fZone
                hZone != null && hProgress > 0f -> hZone
                else -> null
            }
            if (drawHoldZone != null) {
                val (ringProgress, ringAlpha) = if (fZone != null && fAlpha > 0.01f) {
                    1f to fAlpha
                } else {
                    hProgress to 1f
                }
                val holdStroke = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round)
                val holdColor = activeLabelColor.copy(alpha = ringAlpha)
                when (drawHoldZone) {
                    WheelZone.CENTER -> {
                        val arcR = radius * 0.38f + 5.dp.toPx()
                        drawArc(
                            color = holdColor,
                            startAngle = -90f,
                            sweepAngle = 360f * ringProgress,
                            useCenter = false,
                            topLeft = Offset(center.x - arcR, center.y - arcR),
                            size = Size(arcR * 2f, arcR * 2f),
                            style = holdStroke,
                        )
                    }
                    WheelZone.TOP -> {
                        val arcR = radius * 0.86f
                        val sweep = 70f * ringProgress
                        drawArc(
                            color = holdColor,
                            startAngle = 270f - sweep / 2f,
                            sweepAngle = sweep,
                            useCenter = false,
                            topLeft = Offset(center.x - arcR, center.y - arcR),
                            size = Size(arcR * 2f, arcR * 2f),
                            style = holdStroke,
                        )
                    }
                    else -> Unit
                }
            }

            // Labels at 82% of radius
            val labelR = radius * 0.82f

            if (dial) {
                val menuR = radius * 0.92f
                val topScale = 1f - 0.08f * topPress
                val topColor = lerp(normalLabelColor, activeLabelColor, topPress)
                val topPivot = Offset(center.x, center.y - menuR)
                scale(topScale, topScale, pivot = topPivot) {
                    drawText(
                        textLayoutResult = dialMenuLayout,
                        color = topColor,
                        topLeft = Offset(
                            topPivot.x - dialMenuLayout.size.width / 2f,
                            topPivot.y - dialMenuLayout.size.height / 2f,
                        ),
                    )
                }

                val activeLetter = hoveredLetter
                for (ch in PodDial.LETTERS) {
                    val layout = dialLetterLayouts[ch] ?: continue
                    val rad = Math.toRadians(PodDial.angleOf(ch).toDouble())
                    val pos = Offset(
                        center.x + labelR * cos(rad).toFloat(),
                        center.y + labelR * sin(rad).toFloat(),
                    )
                    val isHovered = ch == activeLetter
                    if (isHovered) {
                        drawCircle(
                            color = activeLabelColor.copy(alpha = 0.18f),
                            radius = 13.dp.toPx(),
                            center = pos,
                        )
                        scale(1.35f, 1.35f, pivot = pos) {
                            drawText(
                                textLayoutResult = layout,
                                color = activeLabelColor,
                                topLeft = Offset(
                                    pos.x - layout.size.width / 2f,
                                    pos.y - layout.size.height / 2f,
                                ),
                            )
                        }
                    } else {
                        drawText(
                            textLayoutResult = layout,
                            color = normalLabelColor,
                            topLeft = Offset(
                                pos.x - layout.size.width / 2f,
                                pos.y - layout.size.height / 2f,
                            ),
                        )
                    }
                }
            } else {
                val topScale = 1f - 0.08f * topPress
                val topColor = lerp(normalLabelColor, activeLabelColor, topPress)
                val topPivot = Offset(center.x, center.y - labelR)
                scale(topScale, topScale, pivot = topPivot) {
                    drawText(
                        textLayoutResult = menuLayout,
                        color = topColor,
                        topLeft = Offset(
                            topPivot.x - menuLayout.size.width / 2f,
                            topPivot.y - menuLayout.size.height / 2f,
                        ),
                    )
                }

                val leftScale = 1f - 0.08f * leftPress
                val leftColor = lerp(normalLabelColor, activeLabelColor, leftPress)
                translate(center.x - labelR, center.y) {
                    scale(leftScale, leftScale, pivot = Offset.Zero) {
                        drawPath(prevPath, color = leftColor)
                    }
                }

                val rightScale = 1f - 0.08f * rightPress
                val rightColor = lerp(normalLabelColor, activeLabelColor, rightPress)
                translate(center.x + labelR, center.y) {
                    scale(rightScale, rightScale, pivot = Offset.Zero) {
                        drawPath(nextPath, color = rightColor)
                    }
                }

                val bottomScale = 1f - 0.08f * bottomPress
                val bottomColor = lerp(normalLabelColor, activeLabelColor, bottomPress)
                translate(center.x, center.y + labelR) {
                    scale(bottomScale, bottomScale, pivot = Offset.Zero) {
                        drawPath(playPausePath, color = bottomColor)
                    }
                }
            }
        }

        // Centre button (0.38 * wheel diameter)
        Box(
            modifier = Modifier
                .size(diameter * 0.38f)
                .graphicsLayer {
                    val s = 1f - 0.05f * centerPress
                    scaleX = s
                    scaleY = s
                }
                .drawBehind {
                    val r = size.width / 2f
                    val centerStops = if (isBlack) {
                        arrayOf(
                            0f to Color(0xFF29292C),
                            0.70f to Color(0xFF18181A),
                            1f to Color(0xFF101011),
                        )
                    } else {
                        arrayOf(
                            0f to Color(0xFFFDFDFC),
                            0.70f to Color(0xFFE9E9E6),
                            1f to Color(0xFFDCDCD8),
                        )
                    }
                    drawCircle(
                        brush = Brush.radialGradient(
                            colorStops = centerStops,
                            center = Offset(size.width * 0.5f, size.height * 0.30f),
                            radius = size.width * 0.7f,
                        ),
                    )

                    // Concave inner shadow (doubles when pressed)
                    val baseShadow = if (isBlack) 0.60f else 0.12f
                    val shadowAlpha = (baseShadow * (1f + centerPress)).coerceAtMost(1f)
                    drawCircle(
                        brush = Brush.verticalGradient(
                            0f to Color.Black.copy(alpha = shadowAlpha),
                            0.55f to Color.Transparent,
                        ),
                    )

                    val edgeStroke = 1.5.dp.toPx()
                    drawCircle(
                        color = if (isBlack) Color(0xFF000000) else Color.Black.copy(alpha = 0.08f),
                        radius = r - edgeStroke / 2f,
                        style = Stroke(width = edgeStroke),
                    )
                },
        )
    }
}

private fun buildPrevPath(dp: Float): Path = Path().apply {
    val h = 4.5f * dp
    // Vertical bar at left
    addRect(androidx.compose.ui.geometry.Rect(-8f * dp, -h, -6f * dp, h))
    // Left-pointing triangle 1
    moveTo(-6f * dp, 0f)
    lineTo(1f * dp, -h)
    lineTo(1f * dp, h)
    close()
    // Left-pointing triangle 2
    moveTo(1f * dp, 0f)
    lineTo(8f * dp, -h)
    lineTo(8f * dp, h)
    close()
}

private fun buildNextPath(dp: Float): Path = Path().apply {
    val h = 4.5f * dp
    // Right-pointing triangle 1
    moveTo(-8f * dp, -h)
    lineTo(-1f * dp, 0f)
    lineTo(-8f * dp, h)
    close()
    // Right-pointing triangle 2
    moveTo(-1f * dp, -h)
    lineTo(6f * dp, 0f)
    lineTo(-1f * dp, h)
    close()
    // Vertical bar at right
    addRect(androidx.compose.ui.geometry.Rect(6f * dp, -h, 8f * dp, h))
}

private fun buildPlayPausePath(dp: Float): Path = Path().apply {
    val h = 4.5f * dp
    // Right-pointing triangle
    moveTo(-7.5f * dp, -h)
    lineTo(0.5f * dp, 0f)
    lineTo(-7.5f * dp, h)
    close()
    // Two pause bars
    addRect(androidx.compose.ui.geometry.Rect(2.5f * dp, -h, 4.5f * dp, h))
    addRect(androidx.compose.ui.geometry.Rect(6f * dp, -h, 8f * dp, h))
}
