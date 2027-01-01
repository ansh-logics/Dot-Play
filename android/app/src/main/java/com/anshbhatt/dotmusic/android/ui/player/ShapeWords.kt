package com.anshbhatt.dotmusic.android.ui.player

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.anshbhatt.dotmusic.android.data.Song
import com.anshbhatt.dotmusic.android.data.lyrics.LyricLine
import com.anshbhatt.dotmusic.android.data.lyrics.Lyrics
import com.anshbhatt.dotmusic.android.data.lyrics.LyricsParse
import com.anshbhatt.dotmusic.android.data.lyrics.RowKind
import com.anshbhatt.dotmusic.android.data.lyrics.SyncType
import com.anshbhatt.dotmusic.android.ui.BounceMarquee
import com.anshbhatt.dotmusic.android.ui.Geist
import com.anshbhatt.dotmusic.android.ui.LoadState
import com.anshbhatt.dotmusic.android.ui.LocalLyricInk
import com.anshbhatt.dotmusic.android.ui.LocalReduceEffects
import com.anshbhatt.dotmusic.android.ui.LyricRows
import com.anshbhatt.dotmusic.android.ui.LyricSetting
import com.anshbhatt.dotmusic.android.ui.Motion
import com.anshbhatt.dotmusic.android.ui.SyncedLyricLine
import com.anshbhatt.dotmusic.android.ui.artistLine
import com.anshbhatt.dotmusic.android.ui.lyricWords
import com.anshbhatt.dotmusic.android.ui.phoneSign
import com.anshbhatt.dotmusic.android.ui.rememberLyricClock
import com.anshbhatt.dotmusic.android.ui.songArtistLinks
import com.anshbhatt.dotmusic.android.ui.styleOf
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/*
 * The words of the designs whose lyrics are part of the shape. Their page has one big place. The
 * title has it until the singing starts; then it steps aside into one small row and the line being
 * sung takes the place. Pulled up, that same line goes on into the picture, where the rest of the
 * lyrics is round it.
 */

/** Which line has the big place, at what time. Lyrics without times have none. */
class SungLines(lyrics: Lyrics) {
    private val rows = if (lyrics.syncType == SyncType.NONE) {
        emptyList()
    } else {
        LyricsParse.buildRows(lyrics)
            .filter { it.kind == RowKind.LINE && !it.line?.text.isNullOrBlank() }
            .let { all -> if (all.any { it.start > 0.0 }) all else emptyList() }
    }

    val size: Int get() = rows.size

    operator fun get(i: Int): LyricLine = rows[i].line!!

    /** Whether the next line comes without a longer break. In a short one, [i] simply stays. */
    fun goesOn(i: Int): Boolean = i in 0 until rows.lastIndex && rows[i + 1].start - rows[i].end < BREAK

    /** The line that has the place at [t] seconds, or -1 while it is the title's. */
    fun at(t: Double): Int {
        var i = -1
        for (k in rows.indices) {
            // The place takes a moment to change hands, so a line comes a little before its first word.
            if (t < rows[k].start - (if (goesOn(k - 1)) AHEAD else AHEAD_FIRST)) break
            i = k
        }
        if (i < 0 || goesOn(i)) return i
        return if (t < rows[i].end + (if (i == rows.lastIndex) STAYS_LAST else STAYS)) i else -1
    }

    private companion object {
        const val BREAK = 8.0
        const val AHEAD = 0.25
        const val AHEAD_FIRST = 0.6
        const val STAYS = 1.0
        const val STAYS_LAST = 2.5
    }
}

/** How a line goes through the big place. [place] is 0 in it, 1 for the line after it and -1 for the one before. */
internal object Ticker {
    private const val TRAVEL = 24f

    /** How far below the place, in dp. [under] says whether it waits one line [step] below. */
    fun y(place: Float, under: Boolean, step: Float): Float = when {
        place <= 0f || !under -> TRAVEL * place
        place <= 1f -> step * place
        else -> step + TRAVEL * (place - 1f)
    }

    /** How much of it is seen. That a line only waits is told by its own strength. */
    fun alpha(place: Float, under: Boolean): Float = when {
        place <= 0f -> 1f - part(-place, 0f, 0.42f)
        under -> 1f - part(place, 1f, 1.65f)
        else -> 1f - part(place, 0f, 0.65f)
    }
}

/** What stands in the big place, and how far it is on the way to what comes next. */
@Stable
internal class PageWords(lines: SungLines?, index: Int) {
    /** The song the words are from. They stay until others come, so they can fade with the song before. */
    var lines: SungLines? by mutableStateOf(if (index >= 0) lines else null)
        private set

    /** The line being sung, or -1. */
    var current by mutableIntStateOf(index)
        private set

    /** 0: the place is the title's. 1: it is the words'. */
    val turn = Animatable(if (index >= 0) 1f else 0f)

    /** Which line is in the place; between two of them while they change. */
    val at = Animatable(index.coerceAtLeast(0).toFloat())

    suspend fun go(next: SungLines?, index: Int, still: Boolean) {
        if (next == null || index < 0) {
            current = -1
            hand(0f, still)
            return
        }
        // With a new song its lyrics may be there a moment before its own time is.
        if (next !== lines) delay(200)
        if (next !== lines || turn.value < 0.5f) {
            lines = next
            at.snapTo(index.toFloat())
        } else if (abs(at.value - index) >= 2f) {
            // The song jumped: only the last step is shown.
            at.snapTo(index + if (at.value > index) 1f else -1f)
        }
        current = index
        coroutineScope {
            launch { hand(1f, still) }
            if (still) at.snapTo(index.toFloat()) else at.animateTo(index.toFloat(), tween(460, easing = Motion.StandardEase))
        }
    }

    private suspend fun hand(to: Float, still: Boolean) {
        val ms = abs(to - turn.value) * (if (still) 180 else 560)
        turn.animateTo(to, tween(ms.toInt(), easing = LinearEasing))
    }
}

/** On the way up the words fade just before they reach the shape; they pass behind it. */
private fun gone(opened: Float): Float = 1f - part(opened, 0.03f, 0.11f)

/**
 * The big place on the page: the title and the artist, or the line being sung with the next one
 * under it. A tap on the words opens all of them, and a finger pulls them up into the picture.
 * With [times] the song's two times end the artist's row, and the time gone ends the small one.
 * Where the lyrics follow a line, the ones on the page start [along] it as those in the list do.
 */
@Composable
internal fun WordsOnPage(
    ui: PlayerUi,
    deck: SongDeck,
    plan: ShapePlan,
    pull: LyricsPull,
    centered: Boolean = false,
    times: LineProgress? = null,
    along: ((baseline: Float, width: Float) -> Float)? = null,
) {
    val on by PlayerStylePref.words.collectAsState()
    val lyrics = (ui.lyrics as? LoadState.Ready<*>)?.value as? Lyrics
    val lines = remember(lyrics, on) { if (on && lyrics != null) SungLines(lyrics).takeIf { it.size > 0 } else null }
    val offset = ui.lyricsOffset
    val words = remember { PageWords(lines, lines?.at(ui.position.value / 1000.0 + offset) ?: -1) }
    val shut by remember(pull) { derivedStateOf { pull.value < 0.15f } }
    val position = remember(ui.position) { { ui.position.value } }
    // Words light up frame by frame; whole lines only need to change on time.
    val byWord = lyrics?.syncType == SyncType.WORD && words.current >= 0
    val now = rememberLyricClock(position, ui.isPlaying && shut, restMs = if (byWord) 0L else 100L)
    val index by remember(lines, offset, now) { derivedStateOf { lines?.at(now.longValue / 1000.0 + offset) ?: -1 } }
    val still = LocalReduceEffects.current
    LaunchedEffect(words, lines, index, still) { words.go(lines, index, still) }
    val time = remember(now) { { now.longValue / 1000.0 } }
    Heading(words, deck, plan, pull, centered, times)
    SungNow(words, deck, plan, pull, centered, along, time, offset)
}

/** The title and the artist: large in their own place, or in one small row above the words. */
@Composable
private fun Heading(words: PageWords, deck: SongDeck, plan: ShapePlan, pull: LyricsPull, centered: Boolean, times: LineProgress?) {
    val look = LocalPlayerLook.current
    val place = plan.words
    val left = plan.left
    val width = plan.width
    // What the times take of the two rows they are in.
    val time = if (times == null) 0f else TimesRow.width(times.total) * place.text + 14f
    val both = if (times == null) 0f else TimesRow.width(times.total) * 2f * place.text + TimesRow.BETWEEN + 16f
    val small: () -> Float = { glide(part(words.turn.value, 0f, 0.62f)) }
    val large by remember(words, pull) { derivedStateOf { small() < 0.99f && pull.value < 0.12f } }
    val row by remember(words, pull) { derivedStateOf { small() > 0.9f && pull.value < 0.04f } }
    DeckWords(deck) { song, turning ->
        BounceMarquee(
            text = remember(song.title) { AnnotatedString(song.title) },
            style = TextStyle(
                fontFamily = Geist,
                fontSize = plan.titleSize.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = (-0.03).em,
                color = look.ink,
            ),
            align = if (centered) Alignment.CenterHorizontally else Alignment.Start,
            moves = large,
            modifier = Modifier
                .standOn(
                    baseline = place.title,
                    left = if (centered) left else left - LetterRoom.value,
                    width = if (centered) width else width + LetterRoom.value,
                    centered = centered,
                    scale = { 1f - (1f - WordsPlace.SMALL / plan.titleSize) * small() },
                    lift = { (place.title - place.small) * small() + plan.carry * pull.value },
                    alpha = { (1f - part(small(), 0.9f, 1f)) * gone(pull.value) },
                )
                .then(turning),
        )
        Text(
            text = artistLine(song),
            inlineContent = phoneSign(song, look.quietOnPage),
            fontFamily = Geist,
            fontSize = WordsPlace.SMALL.sp,
            color = look.quietOnPage,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = if (centered) TextAlign.Center else TextAlign.Start,
            modifier = Modifier
                .standOn(
                    baseline = place.artist,
                    left = left,
                    width = width - both,
                    lift = { plan.carry * pull.value },
                    alpha = { (1f - 2f * small()) * gone(pull.value) },
                )
                .then(turning),
        )
        TitleRow(
            song = song,
            ink = look.ink,
            ink2 = look.quietOnPage,
            centered = centered,
            moves = row,
            modifier = Modifier
                .standOn(
                    baseline = place.small,
                    left = left,
                    width = width - time,
                    alpha = { part(small(), 0.9f, 1f) * (1f - part(pull.value, 0f, 0.035f)) },
                )
                .then(turning),
        )
    }
    if (times == null) return
    // While a finger turns to another song they belong to neither.
    val calm: () -> Float = { 1f - part(abs(deck.turn), 0.04f, 0.4f) }
    TimesRow(
        times,
        Modifier.standOn(
            baseline = place.artist,
            left = left,
            width = width,
            lift = { plan.carry * pull.value },
            alpha = { (1f - 2f * small()) * gone(pull.value) * calm() },
        ),
    )
    Row(
        Modifier.standOn(
            baseline = place.small,
            left = left,
            width = width,
            alpha = { part(small(), 0.9f, 1f) * (1f - part(pull.value, 0f, 0.035f)) * calm() },
        ),
        horizontalArrangement = Arrangement.End,
    ) { DotTime(times.elapsed, Modifier.alignByBaseline(), color = look.ink.copy(alpha = 0.72f)) }
}

/** The time gone and the song's length beside each other, at the end of a row. */
@Composable
internal fun TimesRow(times: LineProgress, modifier: Modifier = Modifier, arrangement: Arrangement.Horizontal = Arrangement.End) {
    val quiet = LocalPlayerLook.current.quietOnPage
    Row(modifier, horizontalArrangement = arrangement) {
        DotTime(times.elapsed, Modifier.alignByBaseline())
        Text(
            text = "/",
            fontFamily = Geist,
            fontSize = 12.sp,
            color = quiet,
            textAlign = TextAlign.Center,
            modifier = Modifier.alignByBaseline().width(TimesRow.BETWEEN.dp),
        )
        DotTime(times.total, Modifier.alignByBaseline())
    }
}

internal object TimesRow {
    /** From one time to the other, in dp. */
    const val BETWEEN = 15f

    /** How wide a time is, in dp: a figure and the gap after it are six of the font's dots wide, a colon two, and there is none after the last. */
    fun width(time: String): Float = (time.sumOf { if (it == ':') 2L else 6L } - 1L) * 1.6f
}

/** The title and the artist beside each other in one small row. */
@Composable
internal fun TitleRow(song: Song, ink: Color, ink2: Color, centered: Boolean, moves: Boolean, modifier: Modifier = Modifier) {
    val artist = songArtistLinks(song)
    val text = remember(song.title, artist, ink, ink2) {
        buildAnnotatedString {
            withStyle(SpanStyle(color = ink, fontWeight = FontWeight.SemiBold)) { append(song.title) }
            append("  ")
            withStyle(SpanStyle(color = ink2)) { append(artist) }
        }
    }
    BounceMarquee(
        text = text,
        style = TextStyle(fontFamily = Geist, fontSize = WordsPlace.SMALL.sp),
        align = if (centered) Alignment.CenterHorizontally else Alignment.Start,
        moves = moves,
        modifier = modifier,
    )
}

/** The line being sung, and the next one under it where both are one row high. */
@Composable
private fun SungNow(
    words: PageWords,
    deck: SongDeck,
    plan: ShapePlan,
    pull: LyricsPull,
    centered: Boolean,
    along: ((baseline: Float, width: Float) -> Float)?,
    time: () -> Double,
    offset: Double,
) {
    val there by remember(words) { derivedStateOf { words.current >= 0 || words.turn.value > 0f } }
    val lines = words.lines
    if (!there || lines == null) return
    val left = plan.left
    val width = plan.rowWidth
    val measurer = rememberTextMeasurer(cacheSize = 0)
    val density = LocalDensity.current
    val widthPx = with(density) { width.dp.roundToPx() }
    val fits = remember(lines, widthPx, density, centered, along) { LineFits(lines, widthPx, width.dp, centered, along, measurer) }
    val firstPx = with(density) { (plan.list.first - plan.list.top).dp.toPx() }
    val from by remember(words) { derivedStateOf { floor(words.at.value).toInt() } }
    val to by remember(words) { derivedStateOf { ceil(words.at.value).toInt() + 1 } }
    val here: () -> Float = { part(words.turn.value, 0.55f, 1f) }
    CompositionLocalProvider(LocalLyricInk provides LocalPlayerLook.current.ink) {
        for (k in from..to) if (k in 0 until lines.size) key(lines, k) {
            val fit = fits[k]
            val under = k > 0 && fit.rows == 1 && fits[k - 1].rows == 1 && lines.goesOn(k - 1)
            val y: () -> Float = { Ticker.y(k - words.at.value, under, WordsPlace.LINE_STEP * plan.words.text) }
            val place = Modifier.standOn(
                baseline = plan.words.first,
                // Along a line every row finds its own start, from the screen's side.
                left = if (along != null) 0f else if (centered) left else left - 1f,
                width = if (along != null) plan.w else width,
                lift = { plan.carry * pull.value - y() - 16f * (1f - smooth(here())) },
                alpha = {
                    // While a finger turns to another song the words belong to neither.
                    val calm = 1f - part(abs(deck.turn), 0.04f, 0.4f)
                    Ticker.alpha(k - words.at.value, under) * here() * calm * gone(pull.value)
                },
            )
            if (along != null) {
                Box(place) {
                    LyricRows(
                        line = lines[k],
                        isActive = k == words.current,
                        synced = true,
                        timeSec = time,
                        offset = offset,
                        setting = fit.setting,
                        along = along,
                        // Where it would be in the list: there its first row stands as high as the line being sung.
                        top = { firstPx - fit.ascent + y() * density.density },
                        measurer = measurer,
                        onClick = { pull.settle(up = true) },
                        onClickLabel = "Open lyrics",
                        indication = null,
                    )
                }
            } else {
                SyncedLyricLine(
                    line = lines[k],
                    isActive = k == words.current,
                    distance = 0,
                    timeSec = time,
                    offset = offset,
                    setting = fit.setting,
                    modifier = place
                        .clickable(remember { MutableInteractionSource() }, indication = null, onClickLabel = "Open lyrics") { pull.settle(up = true) },
                )
            }
        }
    }
}

/** How a line is set on the page: as large as it can be in a few rows. [ascent] is how far down in it the first one stands. */
private class LineFit(val setting: LyricSetting, val rows: Int, val ascent: Float)

private class LineFits(
    private val lines: SungLines,
    private val widthPx: Int,
    private val width: Dp,
    private val centered: Boolean,
    private val along: ((baseline: Float, width: Float) -> Float)?,
    private val measurer: TextMeasurer,
) {
    private val known = HashMap<Int, LineFit>()

    operator fun get(i: Int): LineFit = known.getOrPut(i) {
        val line = lines[i]
        SIZES.firstNotNullOfOrNull { (size, most) ->
            val setting = LyricSetting(
                size = size.sp,
                lineHeight = (size * WordsPlace.ROW / WordsPlace.SIZE).sp,
                sides = 0.dp,
                gap = 0.dp,
                rest = 0.dp,
                centered = centered,
                along = along,
                wide = width,
            )
            val set = measurer.measure(lyricWords(line, setting.size), setting.styleOf(line), constraints = Constraints(maxWidth = widthPx))
            if (set.lineCount <= most) LineFit(setting, set.lineCount, set.firstBaseline) else null
        } ?: error("The last size takes any number of rows")
    }

    private companion object {
        /** A size, and how many rows it may have. */
        val SIZES = listOf(WordsPlace.SIZE to 2, 25f to 2, 22f to 2, 19f to 3, 16f to Int.MAX_VALUE)
    }
}

/**
 * The title and the artist in one row under the shape, once the lyrics are open. [beside] is what
 * the two times take of that row, where it is theirs too.
 */
@Composable
internal fun OpenedTitle(
    ui: PlayerUi,
    baseline: Float,
    w: Float,
    pull: LyricsPull,
    beside: Float = 62f,
    seen: (Float) -> Float = { part(it, 0.55f, 0.85f) },
) {
    val look = LocalPlayerLook.current
    val there by remember(pull) { derivedStateOf { pull.value > 0.9f } }
    val aside = PageRoom.SIDE + beside
    TitleRow(
        song = ui.song,
        ink = look.ink,
        ink2 = look.quietOnPage,
        centered = true,
        moves = there,
        modifier = Modifier.standOn(baseline, aside, w - 2f * aside, alpha = { seen(pull.value) }),
    )
}

/** How the lyrics of [plan] are set: the line being sung stands on its place in the list. */
internal fun lyricSetting(plan: ShapePlan, centered: Boolean): LyricSetting = LyricSetting(
    size = WordsPlace.SIZE.sp,
    lineHeight = WordsPlace.ROW.sp,
    sides = PageRoom.SIDE.dp,
    gap = (WordsPlace.GAP / 2f).dp,
    rest = (plan.list.first - plan.list.top - WordsPlace.SIZE * ASCENT * plan.words.text).dp,
    centered = centered,
)

/**
 * All the lyrics at their place on the open page. They come up with the finger: the line being sung
 * starts where it stands on the shut page, and is at rest in the list when that is open. They are
 * seen between the heights [from] and [to], which may still move while the page opens. [under] can take
 * away what lies under something else on the page; it draws from the top of the list.
 */
@Composable
internal fun PulledLyrics(
    ui: PlayerUi,
    actions: PlayerActions,
    plan: ShapePlan,
    pull: LyricsPull,
    ink: Color,
    centered: Boolean = false,
    from: (Float) -> Float = { plan.list.top },
    to: (Float) -> Float = { plan.list.bottom },
    setting: LyricSetting = remember(plan, centered) { lyricSetting(plan, centered) },
    seen: (Float) -> Float = { part(it, 0.04f, 0.5f) },
    under: DrawScope.(Float) -> Unit = {},
) {
    if (LocalPlayerPreview.current) return
    val open by remember(pull) { derivedStateOf { pull.value > 0.02f } }
    // Ready a moment after the page has opened, so the first pull doesn't have to wait for them.
    var warm by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(1000)
        warm = true
    }
    if (!open && !warm) return
    // While they come up they may be seen under their place in the list, too.
    val low = maxOf(plan.list.bottom, to(0f))
    Box(
        Modifier
            .layout { measurable, _ ->
                val p = measurable.measure(Constraints.fixed(plan.w.dp.roundToPx(), (low - plan.list.top).dp.roundToPx()))
                layout(0, 0) {
                    p.placeWithLayer(0, plan.list.top.dp.roundToPx()) {
                        fade(seen(pull.value))
                        // Only while they are seen: a layer of this size takes memory.
                        if (alpha > 0f) compositingStrategy = CompositingStrategy.Offscreen
                    }
                }
            }
            .drawWithContent {
                drawContent()
                // The lines fade out at both ends of the window, so none is ever cut through.
                val top = (from(pull.value) - plan.list.top).dp.toPx()
                val bottom = (to(pull.value) - plan.list.top).dp.toPx().coerceAtLeast(top + 1f)
                val end = (34.dp.toPx() / (bottom - top)).coerceAtMost(0.5f)
                drawRect(
                    Brush.verticalGradient(
                        0f to Color.Transparent,
                        end to Color.Black,
                        1f - end to Color.Black,
                        1f to Color.Transparent,
                        startY = top,
                        endY = bottom,
                    ),
                    blendMode = BlendMode.DstIn,
                )
                under(pull.value)
            },
    ) {
        CompositionLocalProvider(LocalLyricInk provides ink) {
            SheetLyrics(
                ui = ui,
                actions = actions,
                active = open,
                setting = setting,
                // On the way up the finger moves them; they must not glide on their own too.
                glides = { pull.value > 0.98f },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(plan.list.height.dp)
                    .graphicsLayer { translationY = (1f - pull.value) * plan.carry.dp.toPx() }
                    .pullDownAtTop(pull),
            )
        }
    }
}

/** From the top of a row of Geist down to its baseline, for a size of 1. */
internal const val ASCENT = 1.005f
