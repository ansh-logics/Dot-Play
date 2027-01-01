package com.anshbhatt.dotmusic.android.ui

import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.LongState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.anshbhatt.dotmusic.android.data.lyrics.LyricLine
import com.anshbhatt.dotmusic.android.data.lyrics.Lyrics
import com.anshbhatt.dotmusic.android.data.lyrics.LyricsParse
import com.anshbhatt.dotmusic.android.data.lyrics.LyricsStore
import com.anshbhatt.dotmusic.android.data.lyrics.RowKind
import com.anshbhatt.dotmusic.android.data.lyrics.SyncType
import com.anshbhatt.dotmusic.android.ui.kinetic.LyricScript
import com.anshbhatt.dotmusic.android.ui.kinetic.lyricFont
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first

/** Text colour for the lyrics when they sit on something other than the page (null = page text). */
val LocalLyricInk = compositionLocalOf<Color?> { null }

/**
 * How the lyrics are set where they are part of a player's design instead of a view of their own.
 * The design fades their edges itself and has its own place for their timing.
 */
@Immutable
data class LyricSetting(
    val size: TextUnit,
    val lineHeight: TextUnit,
    /** Free space left and right of the words. */
    val sides: Dp,
    /** Free space above and under each line. */
    val gap: Dp,
    /** From the top of the view down to the line being sung. */
    val rest: Dp,
    val centered: Boolean = false,
    /** How strong the lines are that aren't being sung. */
    val waiting: Float = 0.5f,
    /**
     * Where a row of this width starts that stands so many pixels down in the view, in pixels too, when the lines follow a
     * shape beside them. It is asked while they are drawn, so the shape may move. The rows are at most [wide] then, and
     * there are no [sides].
     */
    val along: ((baseline: Float, width: Float) -> Float)? = null,
    val wide: Dp = Dp.Unspecified,
)

/** The words of a line as they are set in [LyricSetting]: large, and broken into rows of about the same length. */
internal fun LyricSetting.styleOf(line: LyricLine): TextStyle = TextStyle(
    fontFamily = lyricFont(LyricScript.detect(line.text)),
    fontSize = size,
    lineHeight = lineHeight,
    fontWeight = FontWeight.SemiBold,
    letterSpacing = (-0.02).em,
    textAlign = if (centered) TextAlign.Center else TextAlign.Start,
    lineBreak = LineBreak.Heading,
)

@Composable
fun LyricsPanel(
    state: LoadState<Lyrics>?,
    positionMs: Long,
    isPlaying: Boolean,
    offset: Double,
    onSeek: (Long) -> Unit,
    onOffsetChange: (Double) -> Unit,
    modifier: Modifier = Modifier,
) {
    val latest = rememberUpdatedState(positionMs)
    val position: () -> Long = remember(latest) { { latest.value } }
    LyricsPanel(state, position, isPlaying, offset, onSeek, onOffsetChange, modifier)
}

/** The lyrics view. [position] is read outside composition, so the song moving on never redraws the whole view. */
@Composable
fun LyricsPanel(
    state: LoadState<Lyrics>?,
    position: () -> Long,
    isPlaying: Boolean,
    offset: Double,
    onSeek: (Long) -> Unit,
    onOffsetChange: (Double) -> Unit,
    modifier: Modifier = Modifier,
    setting: LyricSetting? = null,
    /** Asked when another line is sung: whether the lyrics glide there or are there at once. */
    glides: () -> Boolean = { true },
    /** Put away, they go back to the line being sung, however far somebody has read on. */
    shown: Boolean = true,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        when {
            state == null || state is LoadState.Loading -> {
                PanelMessage("Looking for lyrics…", Modifier.weight(1f), setting)
            }
            state is LoadState.Failed -> {
                PanelMessage("Couldn't load lyrics", Modifier.weight(1f), setting)
            }
            state is LoadState.Ready<*> -> {
                val lyrics = state.value as? Lyrics
                if (lyrics == null || lyrics.lines.isEmpty()) {
                    PanelMessage("No lyrics for this song", Modifier.weight(1f), setting)
                } else {
                    SyncedLyricsBody(
                        lyrics = lyrics,
                        position = position,
                        isPlaying = isPlaying,
                        offset = offset,
                        onSeek = onSeek,
                        onOffsetChange = onOffsetChange,
                        modifier = Modifier.weight(1f),
                        setting = setting,
                        glides = glides,
                        shown = shown,
                    )
                }
            }
        }
    }
}

@Composable
private fun PanelMessage(text: String, modifier: Modifier = Modifier, setting: LyricSetting? = null) {
    val ink = LocalLyricInk.current ?: Dot.Text
    val along = setting?.along
    Box(
        modifier = modifier
            .fillMaxSize()
            .then(if (along == null) Modifier else Modifier.graphicsLayer { translationX = along(size.height / 2f + 5.dp.toPx(), 0f) }),
        contentAlignment = if (along == null) Alignment.Center else Alignment.CenterStart,
    ) {
        Text(
            text = text,
            fontSize = 15.sp,
            color = ink.copy(alpha = 0.55f),
        )
    }
}

/**
 * The song's time for its lyrics, in ms. The song's position comes a few times a second; in
 * between, this clock runs on its own: every frame, or every [restMs] where that is enough.
 */
@Composable
internal fun rememberLyricClock(position: () -> Long, isPlaying: Boolean, restMs: Long): LongState {
    val anchor = remember { longArrayOf(position(), System.nanoTime()) }
    val now = remember { mutableLongStateOf(anchor[0]) }
    val playing = rememberUpdatedState(isPlaying)
    val rest = rememberUpdatedState(restMs)
    LaunchedEffect(position) {
        snapshotFlow { position() }.collect { p ->
            anchor[0] = p
            anchor[1] = System.nanoTime()
            if (!playing.value) now.longValue = p
        }
    }
    LaunchedEffect(isPlaying) {
        // It goes on from here: the time the song stood still doesn't count.
        anchor[0] = position()
        anchor[1] = System.nanoTime()
        while (isPlaying) {
            // Nothing moves in the player while it is on its way itself.
            if (Flight.airborne) snapshotFlow { Flight.airborne }.first { !it }
            withFrameMillis {
                now.longValue = anchor[0] + ((System.nanoTime() - anchor[1]) / 1_000_000L).coerceAtMost(1500L)
            }
            if (rest.value > 0L) delay(rest.value)
        }
        // On a pause the song's position may be a moment behind; that is no reason to step back.
        val p = position()
        if (kotlin.math.abs(p - now.longValue) > 500L) now.longValue = p
    }
    return now
}

@Composable
private fun SyncedLyricsBody(
    lyrics: Lyrics,
    position: () -> Long,
    isPlaying: Boolean,
    offset: Double,
    onSeek: (Long) -> Unit,
    onOffsetChange: (Double) -> Unit,
    modifier: Modifier = Modifier,
    setting: LyricSetting? = null,
    glides: () -> Boolean = { true },
    shown: Boolean = true,
) {
    // Words light up frame by frame; whole lines only need to change on time.
    val nowMs by rememberLyricClock(position, isPlaying, restMs = if (lyrics.syncType == SyncType.WORD) 0L else 40L)
    val ink = LocalLyricInk.current ?: Dot.Text
    val rows = remember(lyrics) { LyricsParse.buildRows(lyrics) }
    val synced = lyrics.syncType != SyncType.NONE
    val timeSec: () -> Double = { nowMs / 1000.0 }
    val active by remember(rows, synced, offset) {
        derivedStateOf { if (synced) LyricsParse.activeRowIndex(rows, nowMs / 1000.0 + offset) else -1 }
    }
    val focus by remember(rows, synced, offset) {
        derivedStateOf {
            if (synced) maxOf(LyricsParse.activeRowIndex(rows, nowMs / 1000.0 + offset + 0.4), active, 0) else -1
        }
    }

    val listState = rememberLazyListState()
    var autoScrolling by remember { mutableStateOf(false) }
    var pauseUntil by remember { mutableStateOf(0L) }
    val glide = remember { LyricGlide() }
    var viewportPx by remember { mutableIntStateOf(0) }

    LaunchedEffect(listState) {
        snapshotFlow { listState.isScrollInProgress to autoScrolling }.collect { (scrolling, auto) ->
            if (scrolling && !auto) {
                glide.stop()
                pauseUntil = System.currentTimeMillis() + 3000L
            }
        }
    }

    val landscape = LocalConfiguration.current.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
    // Where the current line rests: the middle in landscape, 40% down in portrait (as on desktop).
    val anchorFrac = if (landscape) 0.5f else 0.4f
    // In a design it is the top of its text that rests somewhere, however many rows the line has.
    val rest = setting?.let { with(LocalDensity.current) { (it.rest - it.gap).toPx() } }

    /** How far a row (its top and its height) still is from there. */
    fun farFromRest(top: Int, height: Int): Float = if (rest != null) top - rest else top + height / 2f - viewportPx * anchorFrac

    // Follow the song: when the line changes, the view resizes (rotation), new lyrics arrive or they are put away.
    LaunchedEffect(focus, viewportPx, rows, shown) {
        if (!shown) pauseUntil = 0L
        if (focus < 0 || focus !in rows.indices || viewportPx == 0) return@LaunchedEffect
        while (true) {
            val remaining = pauseUntil - System.currentTimeMillis()
            if (remaining <= 0L) break
            delay(remaining)
        }
        autoScrolling = true
        try {
            val info = listState.layoutInfo
            val item = info.visibleItemsInfo.firstOrNull { it.index == focus }
            if (item == null) {
                // Far away (a seek, a new song): jump there, no glide.
                glide.stop()
                listState.scrollToItem(focus)
                val again = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.index == focus }
                if (again != null) {
                    val top = again.offset - listState.layoutInfo.viewportStartOffset
                    listState.scrollBy(farFromRest(top, again.size))
                }
            } else {
                val top = item.offset - info.viewportStartOffset
                val delta = farFromRest(top, item.size)
                if (kotlin.math.abs(delta) > viewportPx * 1.5f) {
                    glide.stop()
                    listState.scrollBy(delta)
                } else if (kotlin.math.abs(delta) >= 0.5f) {
                    // Scroll at once and draw every row back where it was; the rows then spring home.
                    val moved = listState.scrollBy(delta)
                    if (glides()) glide.retarget(moved, focus, moved > 0f) else glide.stop()
                }
            }
        } finally {
            autoScrolling = false
        }
    }
    LaunchedEffect(glide.version) {
        while (glide.moving(System.nanoTime())) {
            withFrameNanos { glide.frameNanos = System.nanoTime() }
        }
    }

    val density = LocalDensity.current
    val viewportDp = with(density) { viewportPx.toDp() }
    val along = setting?.along
    val measurer = rememberTextMeasurer(cacheSize = 0)
    // Where a line is seen in the view just now, for one that follows a shape beside it.
    val topOf: (Int) -> Float = remember(listState, glide) {
        { index ->
            val info = listState.layoutInfo
            val item = info.visibleItemsInfo.firstOrNull { it.index == index }
            (item?.offset ?: 0) - info.viewportStartOffset + glide.offsetFor(index)
        }
    }

    Column(modifier = modifier.fillMaxWidth()) {
        LazyColumn(
            state = listState,
            contentPadding = if (setting != null) {
                PaddingValues(top = setting.rest - setting.gap, bottom = (viewportDp - setting.rest).coerceAtLeast(0.dp))
            } else {
                PaddingValues(top = viewportDp * anchorFrac, bottom = viewportDp * (1f - anchorFrac))
            },
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .onSizeChanged { viewportPx = it.height }
                .then(
                    if (setting != null) Modifier else Modifier
                        .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                        .drawWithContent {
                            drawContent()
                            val h = size.height
                            if (h > 0f) {
                                val top = ((if (landscape) 28.dp else 48.dp).toPx() / h).coerceIn(0f, 0.3f)
                                val bottom = ((if (landscape) 36.dp else 88.dp).toPx() / h).coerceIn(0f, 0.4f)
                                drawRect(
                                    brush = Brush.verticalGradient(
                                        0f to Color.Transparent,
                                        top to Color.Black,
                                        1f - bottom to Color.Black,
                                        1f to Color.Transparent,
                                    ),
                                    blendMode = BlendMode.DstIn,
                                )
                            }
                        },
                ),
        ) {
            itemsIndexed(rows) { index, row ->
                val isActive = index == active
                Box(Modifier.graphicsLayer { translationY = glide.offsetFor(index) }) {
                when (row.kind) {
                    RowKind.LINE -> {
                        val line = row.line
                        if (line != null && setting != null && along != null) {
                            LyricRows(
                                line = line,
                                isActive = isActive,
                                synced = synced,
                                timeSec = timeSec,
                                offset = offset,
                                setting = setting,
                                along = along,
                                top = { topOf(index) },
                                measurer = measurer,
                                onClick = if (synced) ({ onSeek(((row.start - offset) * 1000).toLong().coerceAtLeast(0L)) }) else null,
                            )
                        } else if (line != null) {
                            val rowModifier = Modifier
                                .fillMaxWidth()
                                .then(
                                    if (synced) {
                                        Modifier.clickable {
                                            onSeek(((row.start - offset) * 1000).toLong().coerceAtLeast(0L))
                                        }
                                    } else {
                                        Modifier
                                    },
                                )
                                .padding(horizontal = setting?.sides ?: 24.dp, vertical = setting?.gap ?: 10.dp)
                            when {
                                synced -> SyncedLyricLine(
                                    line = line,
                                    isActive = isActive,
                                    distance = if (active >= 0) kotlin.math.abs(index - active) else 0,
                                    timeSec = timeSec,
                                    offset = offset,
                                    modifier = rowModifier,
                                    setting = setting,
                                )
                                else -> Text(
                                    text = line.text,
                                    fontFamily = lyricFont(LyricScript.detect(line.text)),
                                    fontSize = 20.sp,
                                    color = ink.copy(alpha = 0.9f),
                                    textAlign = if (setting?.centered == true) TextAlign.Center else null,
                                    modifier = rowModifier,
                                )
                            }
                        }
                    }
                    RowKind.INTERLUDE -> {
                        // They breathe while the song plays through a break; the frames are only drawn.
                        val breath = if (isActive && isPlaying) {
                            rememberInfiniteTransition(label = "dots").animateFloat(
                                initialValue = 0.35f,
                                targetValue = 1f,
                                animationSpec = infiniteRepeatable(
                                    tween(900, easing = Motion.StandardEase),
                                    RepeatMode.Reverse,
                                ),
                                label = "dotsAlpha",
                            ).standsStill()
                        } else {
                            null
                        }
                        Text(
                            text = "•••",
                            fontSize = setting?.size ?: 26.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = ink,
                            textAlign = if (setting?.centered == true) TextAlign.Center else null,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = if (along != null) 0.dp else setting?.sides ?: 24.dp, vertical = setting?.gap ?: 10.dp)
                                .then(if (setting != null && along != null) Modifier.beside(along, setting) { topOf(index) } else Modifier)
                                .graphicsLayer {
                                    alpha = breath?.value ?: 0.35f
                                    if (setting != null) compositingStrategy = CompositingStrategy.ModulateAlpha
                                },
                        )
                    }
                }
                }
            }
            val source = lyrics.source
            if (setting != null && source != null) item {
                Text(
                    text = "Lyrics: $source",
                    fontSize = 12.sp,
                    color = ink.copy(alpha = 0.6f),
                    textAlign = if (setting.centered) TextAlign.Center else null,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = if (along != null) 0.dp else setting.sides, vertical = setting.gap)
                        .then(if (along != null) Modifier.beside(along, setting) { topOf(rows.size) } else Modifier),
                )
            }
        }

        if (synced && !landscape && setting == null) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                ) {
                    DotIconButton(
                        icon = Icons.Rounded.Remove,
                        contentDescription = "Lyrics earlier",
                        onClick = { onOffsetChange(-0.1) },
                        kind = DotIconKind.Plain,
                        size = 44.dp,
                        tint = ink.copy(alpha = 0.7f),
                    )
                    Text(
                        text = LyricsStore.formatOffset(offset),
                        fontSize = 13.sp,
                        color = ink.copy(alpha = 0.7f),
                        modifier = Modifier
                            .clickable { onOffsetChange(0.0) }
                            .padding(horizontal = 8.dp),
                    )
                    DotIconButton(
                        icon = Icons.Rounded.Add,
                        contentDescription = "Lyrics later",
                        onClick = { onOffsetChange(0.1) },
                        kind = DotIconKind.Plain,
                        size = 44.dp,
                        tint = ink.copy(alpha = 0.7f),
                    )
                }
                if (lyrics.source != null) {
                    Text(
                        text = "Lyrics: ${lyrics.source}",
                        fontSize = 12.sp,
                        color = ink.copy(alpha = 0.4f),
                    )
                }
            }
        }
    }
}

/** The words of [line] at this size; the ones sung in the background are smaller and slanted. */
internal fun lyricWords(line: LyricLine, size: TextUnit): AnnotatedString = buildAnnotatedString {
    if (line.words.isEmpty()) append(line.text)
    for (word in line.words) {
        if (word.background) {
            withStyle(SpanStyle(fontStyle = FontStyle.Italic, fontSize = size * 0.8f)) { append(word.text) }
        } else {
            append(word.text)
        }
    }
}

@Composable
internal fun SyncedLyricLine(
    line: LyricLine,
    isActive: Boolean,
    distance: Int,
    timeSec: () -> Double,
    offset: Double,
    modifier: Modifier = Modifier,
    setting: LyricSetting? = null,
) {
    val ink = LocalLyricInk.current ?: Dot.Text
    val emphasis by animateFloatAsState(
        targetValue = if (isActive) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.9f, stiffness = 220f),
        label = "lineEmphasis",
    )
    val fade = (1f - (distance.coerceAtMost(4) * 0.07f))
    val plain = LocalTextStyle.current
    val style = remember(line, setting, plain) {
        setting?.styleOf(line) ?: plain.copy(
            fontFamily = lyricFont(LyricScript.detect(line.text)),
            fontSize = 26.sp,
            fontWeight = FontWeight.SemiBold,
            lineHeight = 34.sp,
        )
    }
    // In a design every line keeps its size and place; only its strength tells which one is sung.
    val strength: () -> Float = { if (setting == null) 1f else setting.waiting + (1f - setting.waiting) * emphasis }
    val base = if (setting != null) {
        // Faded as it is drawn: a layer for every line would only cost memory.
        Modifier.graphicsLayer {
            alpha = strength()
            compositingStrategy = CompositingStrategy.ModulateAlpha
        }
    } else {
        Modifier.graphicsLayer {
            val s = 0.9f + 0.1f * emphasis
            scaleX = s
            scaleY = s
            transformOrigin = TransformOrigin(0f, 0.5f)
            alpha = (0.34f + 0.66f * emphasis) * fade
        }
    }
    if (line.words.isEmpty()) {
        Text(text = line.text, style = style, color = ink, modifier = modifier.then(base))
        return
    }
    // Word by word: the text is laid out once, and while its line is sung each word is drawn
    // again over a dim copy of itself, brighter as it is sung. Only drawing repeats per frame.
    val text = remember(line, style) { lyricWords(line, style.fontSize) }
    var layout by remember(line) { mutableStateOf<TextLayoutResult?>(null) }
    val wordPaths = remember(layout, line) {
        val l = layout ?: return@remember emptyList()
        var at = 0
        line.words.map { word ->
            val end = (at + word.text.length).coerceAtMost(l.layoutInput.text.length)
            val path = if (end > at) l.getPathForRange(at, end) else null
            at = end
            path
        }
    }
    Text(
        text = text,
        style = style,
        color = if (isActive && setting == null) ink.copy(alpha = 0.38f) else ink,
        onTextLayout = { layout = it },
        modifier = modifier
            .then(base)
            .drawWithContent {
                val l = layout
                if (isActive && setting != null && l != null) {
                    // Words not sung yet stay as strong as the whole line was while it waited.
                    drawText(l, color = ink, alpha = setting.waiting / strength())
                } else {
                    drawContent()
                }
                if (!isActive || l == null) return@drawWithContent
                val t = timeSec() + offset
                line.words.forEachIndexed { i, word ->
                    val path = wordPaths.getOrNull(i) ?: return@forEachIndexed
                    val dur = (word.end - word.start).coerceAtLeast(0.12)
                    val p = ((t - word.start) / dur).toFloat().coerceIn(0f, 1f)
                    val eased = 1f - (1f - p) * (1f - p) // ease-out
                    if (eased <= 0f) return@forEachIndexed
                    clipPath(path) { drawText(l, color = ink, alpha = if (word.background) eased * 0.5f else eased) }
                }
            },
    )
}

/**
 * The desktop app's lyric glide (lyricSpring.ts): the list scrolls at once, every row is drawn
 * back where it was and springs home (mass 1, stiffness 100, damping 18). Rows behind the move
 * start 50 ms apart (up to 4 rows), so the lines follow one another. A move that starts while
 * the last one is still running keeps its speed, so quick lines flow on.
 */
private class LyricGlide {
    var version by mutableIntStateOf(0)
    var frameNanos by mutableLongStateOf(0L)
    private var start = 0L
    private var pos = 0f
    private var vel = 0f
    private var focus = 0
    private var forward = true
    private var stagger = false

    private fun elapsed(now: Long) = (now - start) / 1_000_000_000f

    fun moving(now: Long) = start != 0L && elapsed(now) < DURATION_S + STAGGER_S * STAGGER_ROWS

    fun stop() {
        if (start == 0L) return
        start = 0L
        pos = 0f
        vel = 0f
        frameNanos = System.nanoTime()
        version++
    }

    fun retarget(delta: Float, focusIdx: Int, forwardMove: Boolean) {
        val now = System.nanoTime()
        val retargeting = moving(now)
        var p = 0f
        var v = 0f
        if (retargeting) {
            val (sp, sv) = sample(pos, vel, elapsed(now))
            p = sp
            v = sv
        }
        pos = p + delta
        vel = v
        start = now
        focus = focusIdx
        forward = forwardMove
        stagger = !retargeting
        frameNanos = now
        version++
    }

    /** This row's offset from its resting place, in px. Reads [frameNanos], so it redraws each frame. */
    fun offsetFor(index: Int): Float {
        val now = frameNanos
        if (start == 0L) return 0f
        val steps = if (forward) index - focus else focus - index
        val delay = if (stagger && steps > 0) minOf(steps, STAGGER_ROWS) * STAGGER_S else 0f
        val t = (now - start) / 1_000_000_000f - delay
        if (t >= DURATION_S) return 0f
        return sample(pos, vel, maxOf(0f, t)).first
    }

    private companion object {
        const val FREQUENCY = 10f // sqrt(stiffness / mass)
        const val DECAY = 9f // damping / (2 * mass)
        const val DURATION_S = 1.2f
        const val STAGGER_S = 0.05f
        const val STAGGER_ROWS = 4

        fun sample(position: Float, velocity: Float, t: Float): Pair<Float, Float> {
            val omega = kotlin.math.sqrt(FREQUENCY * FREQUENCY - DECAY * DECAY)
            val decay = kotlin.math.exp(-DECAY * t)
            val cos = kotlin.math.cos(omega * t)
            val sin = kotlin.math.sin(omega * t)
            val b = (velocity + DECAY * position) / omega
            return decay * (position * cos + b * sin) to
                decay * (velocity * cos - (DECAY * b + omega * position) * sin)
        }
    }
}
