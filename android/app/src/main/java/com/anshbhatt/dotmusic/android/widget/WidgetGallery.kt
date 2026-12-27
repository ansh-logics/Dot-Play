package com.anshbhatt.dotmusic.android.widget

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.os.Bundle
import android.os.SystemClock
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.PointMode
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.anshbhatt.dotmusic.android.R
import com.anshbhatt.dotmusic.android.data.lyrics.LyricsStore
import com.anshbhatt.dotmusic.android.playback.NowPlaying
import com.anshbhatt.dotmusic.android.playback.QueueStore
import com.anshbhatt.dotmusic.android.ui.Dot
import com.anshbhatt.dotmusic.android.ui.DotButton
import com.anshbhatt.dotmusic.android.ui.DotText
import com.anshbhatt.dotmusic.android.ui.DotType
import com.anshbhatt.dotmusic.android.ui.LocalSkin
import com.anshbhatt.dotmusic.android.ui.Skin
import com.anshbhatt.dotmusic.android.ui.ThemeState
import com.anshbhatt.dotmusic.android.ui.cardShape
import com.anshbhatt.dotmusic.android.ui.glassPane
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Our home screen widgets, each as it would look right now, with a button that adds it. */
@Composable
fun WidgetGallery(modifier: Modifier = Modifier) {
    val easel = rememberEasel()
    val shown = rememberShown()
    Column(modifier, verticalArrangement = Arrangement.spacedBy(28.dp)) {
        if (!easel.canAdd) {
            Text(
                "To add one, hold an empty spot on your home screen, tap Widgets and look for dot(.)music.",
                style = DotText.Caption,
                modifier = Modifier.padding(horizontal = 6.dp),
            )
        }
        WideWidget(WidgetKind.CURVE, easel, shown)
        Row(Modifier.height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            HalfWidget(WidgetKind.MATRIX, easel, shown, Modifier.weight(1f).fillMaxHeight())
            HalfWidget(WidgetKind.ORBIT, easel, shown, Modifier.weight(1f).fillMaxHeight())
        }
        WideWidget(WidgetKind.LYRICS, easel, shown)
        WideWidget(WidgetKind.PILL, easel, shown)
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Tray(easel, Modifier.weight(1f)) { WidgetPicture(WidgetKind.DOT, 1f, easel, shown, Modifier.size(84.dp)) }
            Column(Modifier.weight(1f)) {
                About(WidgetKind.DOT)
                AddButton(WidgetKind.DOT, easel, shown, Modifier.padding(top = 10.dp))
            }
        }
    }
}

@Composable
private fun WideWidget(kind: WidgetKind, easel: Easel, shown: Shown?) {
    Column {
        Tray(easel, Modifier.fillMaxWidth()) {
            WidgetPicture(kind, if (kind == WidgetKind.PILL) 4.2f else 1.9f, easel, shown, Modifier.fillMaxWidth())
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.padding(start = 6.dp, end = 2.dp, top = 12.dp),
        ) {
            About(kind, Modifier.weight(1f))
            AddButton(kind, easel, shown)
        }
    }
}

@Composable
private fun HalfWidget(kind: WidgetKind, easel: Easel, shown: Shown?, modifier: Modifier) {
    Column(modifier) {
        Tray(easel, Modifier.fillMaxWidth()) { WidgetPicture(kind, 1f, easel, shown, Modifier.fillMaxWidth()) }
        About(kind, Modifier.padding(start = 6.dp, end = 6.dp, top = 12.dp))
        // The buttons of two neighbours stay in line when only one text needs another line.
        Spacer(Modifier.weight(1f))
        AddButton(kind, easel, shown, Modifier.padding(start = 6.dp, top = 10.dp))
    }
}

@Composable
private fun About(kind: WidgetKind, modifier: Modifier = Modifier) {
    Column(modifier) {
        Text(stringResource(kind.nameRes), style = DotText.BodyStrong.copy(fontSize = DotType.Lg))
        Text(stringResource(kind.lineRes), style = DotText.Caption, modifier = Modifier.padding(top = 2.dp))
    }
}

/** Nothing where the launcher can't be asked: there the text at the top says how it is done. */
@Composable
private fun AddButton(kind: WidgetKind, easel: Easel, shown: Shown?, modifier: Modifier = Modifier) {
    if (!easel.canAdd) return
    val name = stringResource(kind.nameRes)
    val scope = rememberCoroutineScope()
    DotButton("Add", { scope.launch { easel.add(kind, shown) } }, modifier.semantics { contentDescription = "Add the $name widget" }, small = true)
}

/** A piece of home screen for a widget to lie on. */
@Composable
private fun Tray(easel: Easel, modifier: Modifier, content: @Composable () -> Unit) {
    // Goes round the widget's own corner at an even distance.
    val shape = cardShape((easel.phone.corner + 12f).dp)
    val point = Dot.Text.copy(alpha = 0.08f)
    val ground = when (LocalSkin.current) {
        Skin.SIGNATURE -> Modifier.clip(shape).background(Dot.Elevated)
        Skin.GLASS -> Modifier.glassPane(shape, 0.7f)
        else -> Modifier.clip(shape).background(Dot.Card).border(1.dp, Dot.BorderSubtle, shape)
    }
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .then(ground)
            .drawWithCache {
                val pitch = 11.dp.toPx()
                val columns = (size.width / pitch).toInt()
                val rows = (size.height / pitch).toInt()
                val left = (size.width - (columns - 1) * pitch) / 2f
                val top = (size.height - (rows - 1) * pitch) / 2f
                val points = List(columns * rows) { Offset(left + it % columns * pitch, top + it / columns * pitch) }
                onDrawBehind { drawPoints(points, PointMode.Points, point, strokeWidth = 2.dp.toPx(), cap = StrokeCap.Round) }
            }
            .padding(12.dp),
    ) { content() }
}

/** One widget, [ratio] times as wide as it is high, drawn by what draws the real ones. */
@Composable
private fun WidgetPicture(kind: WidgetKind, ratio: Float, easel: Easel, shown: Shown?, modifier: Modifier) {
    val name = stringResource(kind.nameRes)
    BoxWithConstraints(modifier.aspectRatio(ratio).semantics { contentDescription = "$name widget" }) {
        val place = Place(maxWidth.value, maxHeight.value)
        // Its words may still be on the way: better nothing yet than a picture that changes at once.
        val now = shown?.takeIf { kind != WidgetKind.LYRICS || it.wordsKnown }
        val scene = now?.let { Scene(kind, it.state, easel.look, it.art, easel.phone.corner, easel.phone.textScale) }
        val steps = scene?.layout(place.width, place.height)?.steps ?: 0
        val picture by produceState<ImageBitmap?>(null, easel, place, now?.art, now?.state?.frame(kind, steps)) {
            if (scene != null) value = easel.draw(scene, place)
        }
        picture?.let { Image(it, contentDescription = null, modifier = Modifier.fillMaxSize()) }
    }
}

/** What it takes to draw the widgets in the app's look, and to hand one to the launcher. */
private class Easel(private val context: Context, val look: WidgetLook, val phone: Phone) {
    private val painter by lazy { WidgetPainter(context) }

    // One at a time: they share the painter.
    @OptIn(ExperimentalCoroutinesApi::class)
    private val thread = Dispatchers.Default.limitedParallelism(1)
    private val manager: AppWidgetManager? = AppWidgetManager.getInstance(context)

    val canAdd: Boolean = manager?.isRequestPinAppWidgetSupported == true

    suspend fun draw(scene: Scene, place: Place): ImageBitmap = withContext(thread) { painter.paint(scene, place, phone.density).asImageBitmap() }

    /** Asks the launcher to add one. It shows the widget once more and lets its owner place it. */
    suspend fun add(kind: WidgetKind, shown: Shown?) {
        val now = shown ?: return
        val preview = withContext(thread) {
            WidgetViews(context, painter).build(kind, now.state, now.art, WidgetLooks(look, look), phone, placesOf(null, kind, phone.density))
        }
        val extras = Bundle().apply { putParcelable(AppWidgetManager.EXTRA_APPWIDGET_PREVIEW, preview) }
        manager?.requestPinAppWidget(ComponentName(context, kind.provider), extras, null)
    }
}

@Composable
private fun rememberEasel(): Easel {
    val context = LocalContext.current.applicationContext
    val configuration = LocalConfiguration.current
    val skin = LocalSkin.current
    val palette = ThemeState.palette
    return remember(configuration, skin, palette) { Easel(context, WidgetLook.of(skin, palette), Phone.of(context)) }
}

/** What the widgets in the gallery show, with the cover for it. */
private class Shown(val state: WidgetState, val art: WidgetArt?, val wordsKnown: Boolean)

/** The song that is on, or was the last one; before the first song a made-up one. */
@Composable
private fun rememberShown(): Shown? {
    val context = LocalContext.current.applicationContext
    var shown by remember { mutableStateOf<Shown?>(null) }
    LaunchedEffect(Unit) {
        LyricsStore.init(context)
        combine(NowPlaying.song, NowPlaying.playing, NowPlaying.jumps) { song, _, _ -> song }.collectLatest { on ->
            val saved = if (on == null) QueueStore.saved(context) else null
            val song = on ?: saved?.session?.current
            if (song == null) {
                val art = withContext(Dispatchers.IO) { WidgetDemo.art(context) }
                shown = Shown(WidgetDemo.state(WidgetKind.LYRICS), art, wordsKnown = true)
                return@collectLatest
            }
            coroutineScope {
                val art = shown?.takeIf { it.state.song == song }?.art ?: loadCover(context, song)
                val words = async { runCatching { loadWords(song) }.getOrNull() }
                val patience = SystemClock.elapsedRealtime() + WORDS_PATIENCE_MS
                while (true) {
                    val state = WidgetState(
                        song = song,
                        playing = NowPlaying.playing.value,
                        positionMs = saved?.positionMs ?: NowPlaying.positionMs(),
                        durationMs = NowPlaying.durationMs().takeIf { it > 0L } ?: (song.durationSec * 1000L),
                    )
                    val known = words.isCompleted || SystemClock.elapsedRealtime() > patience
                    shown = Shown(state.singing(if (words.isCompleted) words.await() else null), art, known)
                    if (words.isCompleted && !state.playing) break
                    delay(if (words.isCompleted) 500L else 150L)
                }
            }
        }
    }
    return shown
}

/** How long the Lyrics widget stays out of the gallery while its words are looked for. */
private const val WORDS_PATIENCE_MS = 1_500L

private val WidgetKind.nameRes: Int
    get() = when (this) {
        WidgetKind.DOT -> R.string.widget_dot_name
        WidgetKind.PILL -> R.string.widget_pill_name
        WidgetKind.MATRIX -> R.string.widget_matrix_name
        WidgetKind.ORBIT -> R.string.widget_orbit_name
        WidgetKind.CURVE -> R.string.widget_curve_name
        WidgetKind.LYRICS -> R.string.widget_lyrics_name
    }

private val WidgetKind.lineRes: Int
    get() = when (this) {
        WidgetKind.DOT -> R.string.widget_dot_line
        WidgetKind.PILL -> R.string.widget_pill_line
        WidgetKind.MATRIX -> R.string.widget_matrix_line
        WidgetKind.ORBIT -> R.string.widget_orbit_line
        WidgetKind.CURVE -> R.string.widget_curve_line
        WidgetKind.LYRICS -> R.string.widget_lyrics_line
    }
