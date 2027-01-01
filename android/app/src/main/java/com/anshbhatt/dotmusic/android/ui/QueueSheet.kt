package com.anshbhatt.dotmusic.android.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import coil.compose.AsyncImage
import com.anshbhatt.dotmusic.android.data.Song
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * What plays next. Drag the lines at the end of a row to change the order, swipe a row away to
 * remove it, tap one to play it.
 *
 * Without [onMove] (a computer's queue) the order is only shown; without [onRemove] (a guest in a
 * room) nothing can be taken out; without [onUndo] removing is final.
 */
@Composable
fun QueueSheet(
    upNext: List<Song>,
    onPlay: (Song) -> Unit,
    onRemove: ((Int) -> Unit)?,
    onDismiss: () -> Unit,
    onMove: ((from: Int, to: Int) -> Unit)? = null,
    onUndo: (() -> Unit)? = null,
    onClear: (() -> Unit)? = null,
) {
    // What was just taken out, for as long as it can be put back.
    var gone by remember { mutableStateOf<Gone?>(null) }
    LaunchedEffect(gone) {
        if (gone != null) {
            delay(UNDO_MS)
            gone = null
        }
    }
    DotGlassSheet(onDismiss = onDismiss, maxHeightFraction = 0.78f) {
        val close = LocalCloseSheet.current
        QueueHeader(
            songs = upNext,
            onClear = onClear?.takeIf { upNext.isNotEmpty() }?.let { clear ->
                {
                    clear()
                    gone = Gone("Queue cleared")
                }
            },
        )
        Box(Modifier.weight(1f, fill = false).animateContentSize(spring(dampingRatio = 1f, stiffness = 500f))) {
            if (upNext.isEmpty()) {
                Text(
                    text = "Nothing queued",
                    style = DotText.Body.copy(color = Dot.Text2),
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(top = 36.dp, bottom = 72.dp),
                )
            } else {
                QueueList(
                    songs = upNext,
                    onPlay = {
                        onPlay(it)
                        close()
                    },
                    onMove = onMove,
                    onRemove = onRemove?.let { remove ->
                        { index ->
                            val title = upNext.getOrNull(index)?.title
                            remove(index)
                            if (title != null) gone = Gone("Removed $title")
                        }
                    },
                )
            }
            if (onUndo != null) {
                UndoBar(
                    gone = gone,
                    onUndo = {
                        gone = null
                        onUndo()
                    },
                    modifier = Modifier.align(Alignment.BottomCenter),
                )
            }
        }
    }
}

/** Not a data class: removing the same song twice counts as two. */
private class Gone(val text: String)

@Composable
private fun QueueHeader(songs: List<Song>, onClear: (() -> Unit)?) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text("Up next", style = DotText.CardTitle)
            if (songs.isNotEmpty()) Text(queueSummary(songs), style = DotText.Caption)
        }
        if (onClear != null) DotButton("Clear", onClear, kind = DotButtonKind.Ghost, small = true)
    }
}

/** "12 songs, 48 min". The time is left out when a song's length isn't known. */
internal fun queueSummary(songs: List<Song>): String {
    val count = if (songs.size == 1) "1 song" else "${songs.size} songs"
    if (songs.any { it.durationSec <= 0 }) return count
    val minutes = ((songs.sumOf { it.durationSec } + 30) / 60).coerceAtLeast(1)
    val time = when {
        minutes < 60 -> "$minutes min"
        minutes % 60 == 0L -> "${minutes / 60} h"
        else -> "${minutes / 60} h ${minutes % 60} min"
    }
    return "$count, $time"
}

/** A song in the list. A room's queue may hold the same song twice, so the id alone won't do as a key. */
internal data class QueueRow(val key: String, val song: Song)

internal fun queueRows(songs: List<Song>): List<QueueRow> {
    val seen = HashMap<String, Int>()
    return songs.map { song ->
        val nth = (seen[song.videoId] ?: 0) + 1
        seen[song.videoId] = nth
        QueueRow(if (nth == 1) song.videoId else "${song.videoId}#$nth", song)
    }
}

@Composable
private fun QueueList(
    songs: List<Song>,
    onPlay: (Song) -> Unit,
    onRemove: ((Int) -> Unit)?,
    onMove: ((from: Int, to: Int) -> Unit)?,
) {
    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val haptics = rememberHaptics()
    val drag = remember(list) { RowDrag(list) }
    val real = remember(songs) { queueRows(songs) }
    // The order on screen. It differs from the real one only while a row is being dragged.
    val shown = remember(real) { mutableStateOf(real) }
    val now by rememberUpdatedState(QueueNow(real, shown, onRemove, onMove))

    fun follow() {
        val rows = now.shown.value
        val from = rows.indexOfFirst { it.key == drag.key }
        // The last change isn't laid out yet: what is under the finger isn't known.
        if (from < 0 || from != drag.index()) return
        val over = drag.over() ?: return
        val to = rows.indexOfFirst { it.key == over }
        if (to < 0) return
        // The list holds on to its first visible row and would scroll along when that one moves.
        if (from == list.firstVisibleItemIndex || to == list.firstVisibleItemIndex) {
            list.requestScrollToItem(list.firstVisibleItemIndex, list.firstVisibleItemScrollOffset)
        }
        now.shown.value = rows.toMutableList().apply { add(to, removeAt(from)) }
        haptics.tick()
    }

    fun drop() {
        val from = now.real.indexOfFirst { it.key == drag.key }
        val to = now.shown.value.indexOfFirst { it.key == drag.key }
        val before = now.real
        if (from >= 0 && to >= 0 && from != to) now.move?.invoke(from, to)
        scope.launch {
            drag.settle()
            // Still the old order after a while: a room said no. Show what is really coming.
            delay(REFUSED_MS)
            if (now.real === before && drag.key == null) now.shown.value = before
        }
    }

    fun step(key: String, by: Int): Boolean {
        val from = now.real.indexOfFirst { it.key == key }
        val to = from + by
        if (from < 0 || to !in now.real.indices) return false
        now.move?.invoke(from, to)
        return true
    }

    val edge = with(LocalDensity.current) { 72.dp.toPx() }
    LaunchedEffect(drag.holding) {
        if (!drag.holding) return@LaunchedEffect
        // With the others in their new places, the row may be over the next one already.
        launch { snapshotFlow { list.layoutInfo }.collect { follow() } }
        // Held near an end of the list, it scrolls the list.
        snapshotFlow { drag.pull(edge) != 0f }.collectLatest { near ->
            if (!near) return@collectLatest
            var last = withFrameNanos { it }
            while (true) {
                val at = withFrameNanos { it }
                list.scrollBy(drag.pull(edge) * edge * 9f * (at - last) / 1e9f)
                last = at
            }
        }
    }

    LazyColumn(state = list, modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(bottom = 24.dp)) {
        items(shown.value, key = { it.key }) { row ->
            val held = drag.key == row.key
            QueueRowView(
                song = row.song,
                held = held,
                onClick = { onPlay(row.song) },
                onAway = if (onRemove == null) null else {
                    { now.real.indexOfFirst { it.key == row.key }.takeIf { it >= 0 }?.let { now.remove?.invoke(it) } }
                },
                handle = if (onMove == null) null else Modifier.pointerInput(row.key) {
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        down.consume()
                        drag.start(row.key)
                        haptics.hold()
                        drag(down.id) {
                            drag.by(it.positionChange().y)
                            it.consume()
                            follow()
                        }
                        drop()
                    }
                },
                onStep = if (onMove == null) null else { by -> step(row.key, by) },
                modifier = if (held) Modifier.zIndex(1f).graphicsLayer { translationY = drag.shift() } else Modifier.animateItem(),
            )
        }
        if (onRemove != null) item(key = HINT) {
            Text(
                text = if (onMove != null) "Drag the lines to change the order. Swipe a song left to remove it." else "Swipe a song left to remove it.",
                style = DotText.Caption.copy(color = Dot.Text3),
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 40.dp, vertical = 16.dp),
            )
        }
    }
}

/** What a gesture that started earlier needs to know now. */
private class QueueNow(
    val real: List<QueueRow>,
    val shown: MutableState<List<QueueRow>>,
    val remove: ((Int) -> Unit)?,
    val move: ((from: Int, to: Int) -> Unit)?,
)

/** The row under the finger: it stays there while the others make room and the list scrolls. */
@Stable
private class RowDrag(private val list: LazyListState) {
    var key by mutableStateOf<String?>(null)
        private set
    var holding by mutableStateOf(false)
        private set

    /** The row's top edge, measured from the top of the list. */
    private var top by mutableFloatStateOf(0f)

    /** How far the finger has gone since it took hold. */
    private var went by mutableFloatStateOf(0f)

    private fun place() = list.layoutInfo.visibleItemsInfo.firstOrNull { it.key == key }

    fun index(): Int = place()?.index ?: -1

    /** Read while drawing: how far from its place in the list the row is drawn. */
    fun shift(): Float = place()?.let { top - it.offset } ?: 0f

    fun start(key: String) {
        this.key = key
        holding = true
        went = 0f
        top = (place()?.offset ?: 0).toFloat()
    }

    fun by(dy: Float) {
        went += dy
        top += dy
    }

    /** The row that the middle of the held one is over. */
    fun over(): String? {
        val me = place() ?: return null
        val middle = top + me.size / 2f
        return list.layoutInfo.visibleItemsInfo
            .firstOrNull { it.key != key && it.key != HINT && middle >= it.offset && middle < it.offset + it.size }
            ?.key as? String
    }

    /**
     * -1..1: how strongly the list should scroll because the row was taken to one of its ends.
     * Taking hold of a row that is there already doesn't count.
     */
    fun pull(edge: Float): Float {
        val me = place() ?: return 0f
        val above = list.layoutInfo.viewportStartOffset + edge - top
        val below = top + me.size - (list.layoutInfo.viewportEndOffset - edge)
        return when {
            above > 0f && went < -edge / 8f && list.canScrollBackward -> -(above / edge).coerceAtMost(1f)
            below > 0f && went > edge / 8f && list.canScrollForward -> (below / edge).coerceAtMost(1f)
            else -> 0f
        }
    }

    suspend fun settle() {
        holding = false
        val mine = key
        animate(shift(), 0f, animationSpec = spring(dampingRatio = 0.82f, stiffness = 600f)) { v, _ ->
            top = (place()?.offset ?: 0) + v
        }
        if (key == mine && !holding) key = null
    }
}

@Composable
private fun LazyItemScope.QueueRowView(
    song: Song,
    held: Boolean,
    onClick: () -> Unit,
    onAway: (() -> Unit)?,
    handle: Modifier?,
    onStep: ((Int) -> Boolean)?,
    modifier: Modifier,
) {
    val lift by animateFloatAsState(if (held) 1f else 0f, spring(dampingRatio = 0.7f, stiffness = 700f), label = "queueLift")
    val ink = Dot.Text
    val sheet = Dot.Elevated
    val shape = remember { SquircleShape(18.dp) }
    val press = remember { MutableInteractionSource() }
    SwipeAway(onAway = onAway, enabled = !held && onAway != null, modifier = modifier) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp)
                .semantics(mergeDescendants = true) {
                    customActions = buildList {
                        if (onAway != null) add(CustomAccessibilityAction("Remove") { onAway(); true })
                        if (onStep != null) {
                            add(CustomAccessibilityAction("Move up") { onStep(-1) })
                            add(CustomAccessibilityAction("Move down") { onStep(1) })
                        }
                    }
                }
                .graphicsLayer {
                    val s = 1f + 0.025f * lift
                    scaleX = s
                    scaleY = s
                }
                // A held row is a card of its own, so the ones it passes over don't show through.
                .drawBehind {
                    if (lift > 0f) {
                        val outline = shape.createOutline(size, layoutDirection, this)
                        drawOutline(outline, sheet, alpha = lift.coerceIn(0f, 1f))
                        drawOutline(outline, ink, alpha = 0.06f * lift.coerceIn(0f, 1f))
                    }
                }
                .clickable(press, indication = null, role = Role.Button, onClickLabel = "Play", onClick = onClick)
                .pressScale(press)
                .padding(start = 12.dp)
                .height(64.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AsyncImage(
                model = thumb(song.thumbnail, 160),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.size(48.dp).cutOnce(Squircle.Art).background(Dot.Text.copy(alpha = 0.06f)),
            )
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = song.title,
                    fontFamily = Geist,
                    fontWeight = FontWeight.Medium,
                    fontSize = DotType.Lg,
                    color = Dot.Text,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = artistLine(song, links = false),
                    inlineContent = phoneSign(song, Dot.Text2),
                    fontFamily = Geist,
                    fontSize = DotType.Md,
                    color = Dot.Text2,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (handle != null) {
                Box(handle.width(52.dp).fillMaxHeight(), contentAlignment = Alignment.Center) {
                    Icon(
                        Icons.Rounded.DragHandle,
                        contentDescription = "Move ${song.title}",
                        tint = if (held) Dot.Text else Dot.Text3,
                        modifier = Modifier.size(22.dp),
                    )
                }
            } else {
                Spacer(Modifier.width(12.dp))
            }
        }
    }
}

/** A row that can be slid off to the left. What letting go will do shows in the gap it leaves. */
@Composable
private fun SwipeAway(onAway: (() -> Unit)?, enabled: Boolean, modifier: Modifier, content: @Composable () -> Unit) {
    val scope = rememberCoroutineScope()
    val haptics = rememberHaptics()
    var x by remember { mutableFloatStateOf(0f) }
    var far by remember { mutableStateOf(false) }
    val away by rememberUpdatedState(onAway)
    Box(modifier) {
        Row(
            modifier = Modifier
                .matchParentSize()
                // Only in the gap, never under the row itself.
                .drawWithContent { if (x < 0f) clipRect(left = size.width + x) { this@drawWithContent.drawContent() } }
                .padding(end = 26.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val tint = if (far) Dot.Red else Dot.Text2
            Text("Remove", style = DotText.Label.copy(color = tint))
            Icon(Icons.Rounded.DeleteOutline, contentDescription = null, tint = tint, modifier = Modifier.size(20.dp))
        }
        var width by remember { mutableFloatStateOf(1f) }
        Box(
            Modifier
                .graphicsLayer {
                    width = size.width
                    translationX = x
                }
                .draggable(
                    orientation = Orientation.Horizontal,
                    enabled = enabled,
                    state = rememberDraggableState { dx ->
                        x = (x + dx).coerceIn(-width, 0f)
                        val past = -x > width * AWAY
                        if (past != far) {
                            far = past
                            haptics.threshold()
                        }
                    },
                    onDragStopped = { v ->
                        val leave = (far && v < FLING) || (v < -FLING && x < 0f)
                        far = false
                        scope.launch {
                            if (leave) {
                                animate(x, -width, animationSpec = tween(160, easing = Motion.ExitEase)) { to, _ -> x = to }
                                haptics.confirm()
                                away?.invoke()
                                // Still here: it could not be removed.
                                delay(700)
                            }
                            animate(x, 0f, animationSpec = spring(dampingRatio = 0.8f, stiffness = 500f)) { to, _ -> x = to }
                        }
                    },
                ),
        ) { content() }
    }
}

/** "Removed Night Swim", with a way back. */
@Composable
private fun UndoBar(gone: Gone?, onUndo: () -> Unit, modifier: Modifier) {
    AnimatedContent(
        targetState = gone,
        transitionSpec = {
            (fadeIn(tween(160)) + slideInVertically(tween(240, easing = Motion.StandardEase)) { it / 2 }) togetherWith
                (fadeOut(tween(120)) + slideOutVertically(tween(180)) { it / 3 })
        },
        label = "queueUndo",
        modifier = modifier,
    ) { now ->
        if (now != null) {
            Row(
                modifier = Modifier
                    .padding(horizontal = 16.dp, vertical = 12.dp)
                    .fillMaxWidth()
                    .height(52.dp)
                    .clip(CircleShape)
                    .background(Dot.Text),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = now.text,
                    fontFamily = Geist,
                    fontSize = DotType.Lg,
                    color = Dot.Black,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(start = 22.dp),
                )
                val press = remember { MutableInteractionSource() }
                Box(
                    Modifier
                        .fillMaxHeight()
                        .pressScale(press)
                        .clickable(press, indication = null, role = Role.Button, onClick = onUndo)
                        .padding(horizontal = 22.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("Undo", fontFamily = Geist, fontSize = DotType.Lg, fontWeight = FontWeight.SemiBold, color = Dot.Black)
                }
            }
        }
    }
}

private const val HINT = "hint"
private const val UNDO_MS = 5_000L
private const val REFUSED_MS = 1_500L

/** How far a row must slide before letting go removes it. */
private const val AWAY = 0.35f
private const val FLING = 900f
