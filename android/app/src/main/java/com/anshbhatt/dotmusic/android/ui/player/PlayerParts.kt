package com.anshbhatt.dotmusic.android.ui.player

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import coil.compose.AsyncImage
import com.anshbhatt.dotmusic.android.data.Song
import com.anshbhatt.dotmusic.android.playback.RepeatMode
import com.anshbhatt.dotmusic.android.ui.BounceMarquee
import com.anshbhatt.dotmusic.android.ui.Dot
import com.anshbhatt.dotmusic.android.ui.DotLoader
import com.anshbhatt.dotmusic.android.ui.DotType
import com.anshbhatt.dotmusic.android.ui.Geist
import com.anshbhatt.dotmusic.android.ui.SquircleShape
import com.anshbhatt.dotmusic.android.ui.artistLine
import com.anshbhatt.dotmusic.android.ui.formatTime
import com.anshbhatt.dotmusic.android.ui.phoneSign
import com.anshbhatt.dotmusic.android.ui.pressScale
import com.anshbhatt.dotmusic.android.ui.thumb

/* The pieces every player design is put together from. Colours come from LocalPlayerLook. */

private fun Modifier.button(label: String): Modifier = semantics(mergeDescendants = true) {
    contentDescription = label
    role = Role.Button
}

/** A round translucent button that floats on the artwork (always light on a dark veil). */
@Composable
fun OnArtButton(icon: ImageVector, label: String, onClick: () -> Unit, modifier: Modifier = Modifier, tint: Color = Color.White) {
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier = modifier
            .button(label)
            .size(44.dp)
            .pressScale(interaction)
            .clip(CircleShape)
            .background(Color.Black.copy(alpha = 0.32f))
            .clickable(interactionSource = interaction, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(22.dp))
    }
}

/** Close on the left, "playing on" and more on the right: the same three buttons on every design. */
@Composable
fun PlayerTopButtons(ui: PlayerUi, actions: PlayerActions, modifier: Modifier = Modifier) {
    val look = LocalPlayerLook.current
    Row(modifier = modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        OnArtButton(Icons.Rounded.KeyboardArrowDown, "Close", actions.close)
        Spacer(Modifier.weight(1f))
        OnArtButton(Icons.Rounded.Devices, "Playing on", actions.devices, tint = if (ui.remote) look.mark else Color.White)
        Spacer(Modifier.width(8.dp))
        OnArtButton(Icons.Rounded.MoreHoriz, "More", actions.more)
    }
}

/** An icon with no background (like, queue, shuffle, repeat). */
@Composable
fun QuietButton(icon: ImageVector, label: String, onClick: () -> Unit, tint: Color, modifier: Modifier = Modifier) {
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier = modifier
            .button(label)
            .size(44.dp)
            .pressScale(interaction)
            .clip(CircleShape)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(24.dp))
    }
}

/** A round button (previous, next). [fill] is its disc; leave it clear on a curved edge. */
@Composable
fun RoundButton(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 56.dp,
    enabled: Boolean = true,
    fill: Color = LocalPlayerLook.current.soft,
    tint: Color = LocalPlayerLook.current.ink,
    iconSize: Dp = size * 0.5f,
    interaction: MutableInteractionSource = remember { MutableInteractionSource() },
) {
    Box(
        modifier = modifier
            .button(label)
            .size(size)
            .pressScale(interaction)
            .clip(CircleShape)
            .background(fill)
            .clickable(enabled = enabled, interactionSource = interaction, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            icon,
            contentDescription = null,
            tint = tint.copy(alpha = tint.alpha * if (enabled) 1f else 0.35f),
            modifier = Modifier.size(iconSize),
        )
    }
}

@Composable
fun PreviousButton(
    actions: PlayerActions,
    modifier: Modifier = Modifier,
    size: Dp = 56.dp,
    fill: Color = LocalPlayerLook.current.soft,
    interaction: MutableInteractionSource = remember { MutableInteractionSource() },
) = RoundButton(Icons.Rounded.SkipPrevious, "Previous", actions.previous, modifier, size, fill = fill, interaction = interaction)

@Composable
fun NextButton(
    ui: PlayerUi,
    actions: PlayerActions,
    modifier: Modifier = Modifier,
    size: Dp = 56.dp,
    fill: Color = LocalPlayerLook.current.soft,
    interaction: MutableInteractionSource = remember { MutableInteractionSource() },
) = RoundButton(Icons.Rounded.SkipNext, "Next", actions.next, modifier, size, enabled = ui.canSkipNext, fill = fill, interaction = interaction)

/** Play and pause. A circle by default; give it a width to make it a pill. */
@Composable
fun PlayButton(
    ui: PlayerUi,
    actions: PlayerActions,
    modifier: Modifier = Modifier,
    height: Dp = 72.dp,
    width: Dp = height,
    /** Null for the player's accent, which glides from song to song and so is read while drawing. */
    fill: Color? = null,
    tint: Color = LocalPlayerLook.current.onAccent,
    glyph: Dp = height * 0.44f,
    interaction: MutableInteractionSource = remember { MutableInteractionSource() },
) {
    val look = LocalPlayerLook.current
    Box(
        modifier = modifier
            .button(if (ui.isPlaying) "Pause" else "Play")
            .size(width = width, height = height)
            .pressScale(interaction)
            .clip(CircleShape)
            .drawBehind { drawRect(fill ?: look.accent) }
            .clickable(interactionSource = interaction, indication = null, onClick = actions.togglePlay),
        contentAlignment = Alignment.Center,
    ) {
        if (ui.isBuffering) {
            DotLoader(size = glyph * 0.8f, color = tint)
        } else {
            PlayPauseGlyph(ui.isPlaying, tint, Modifier.size(glyph))
        }
    }
}

/** The play triangle and the pause bars as one shape that turns from one into the other. */
@Composable
fun PlayPauseGlyph(playing: Boolean, color: Color, modifier: Modifier = Modifier) {
    val morph by animateFloatAsState(if (playing) 1f else 0f, spring(dampingRatio = 0.85f, stiffness = 700f), label = "playPause")
    val path = remember { Path() }
    Canvas(modifier) {
        val s = size.minDimension
        val left = (size.width - s) / 2f
        val top = (size.height - s) / 2f
        fun x(play: Float, pause: Float) = left + s * (play + (pause - play) * morph)
        fun y(play: Float, pause: Float) = top + s * (play + (pause - play) * morph)
        path.rewind()
        // Left half of the triangle -> left bar.
        path.moveTo(x(0.27f, 0.25f), y(0.17f, 0.19f))
        path.lineTo(x(0.56f, 0.38f), y(0.34f, 0.19f))
        path.lineTo(x(0.56f, 0.38f), y(0.66f, 0.81f))
        path.lineTo(x(0.27f, 0.25f), y(0.83f, 0.81f))
        path.close()
        // Right half -> right bar.
        path.moveTo(x(0.56f, 0.62f), y(0.34f, 0.19f))
        path.lineTo(x(0.84f, 0.75f), y(0.50f, 0.19f))
        path.lineTo(x(0.84f, 0.75f), y(0.50f, 0.81f))
        path.lineTo(x(0.56f, 0.62f), y(0.66f, 0.81f))
        path.close()
        drawPath(path, color)
        drawPath(path, color, style = Stroke(width = s * 0.075f, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

@Composable
fun LikeButton(ui: PlayerUi, actions: PlayerActions, modifier: Modifier = Modifier) {
    val look = LocalPlayerLook.current
    val on = ui.liked == true
    QuietButton(
        icon = if (on) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
        label = if (on) "Unlike" else "Like",
        onClick = actions.toggleLike,
        tint = if (on) look.mark else look.ink2,
        modifier = modifier,
    )
}

@Composable
fun ShuffleButton(ui: PlayerUi, actions: PlayerActions, modifier: Modifier = Modifier) {
    val look = LocalPlayerLook.current
    QuietButton(Icons.Rounded.Shuffle, if (ui.shuffle) "Shuffle, on" else "Shuffle, off", actions.toggleShuffle, if (ui.shuffle) look.mark else look.ink2, modifier)
}

@Composable
fun RepeatButton(ui: PlayerUi, actions: PlayerActions, modifier: Modifier = Modifier) {
    val look = LocalPlayerLook.current
    QuietButton(
        icon = if (ui.repeat == RepeatMode.ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
        label = when (ui.repeat) {
            RepeatMode.OFF -> "Repeat, off"
            RepeatMode.ONE -> "Repeat, this song"
            else -> "Repeat, on"
        },
        onClick = actions.cycleRepeat,
        tint = if (ui.repeat != RepeatMode.OFF) look.mark else look.ink2,
        modifier = modifier,
    )
}

@Composable
fun QueueButton(actions: PlayerActions, modifier: Modifier = Modifier) =
    QuietButton(Icons.AutoMirrored.Rounded.QueueMusic, "Up next", actions.queue, LocalPlayerLook.current.ink2, modifier)

/** Like, shuffle, repeat and the queue in one quiet row. */
@Composable
fun PlayerUtilityRow(ui: PlayerUi, actions: PlayerActions, modifier: Modifier = Modifier, like: Boolean = true) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (like) LikeButton(ui, actions)
        ShuffleButton(ui, actions)
        RepeatButton(ui, actions)
        QueueButton(actions)
    }
}

/**
 * Title and artist. The title is always one line: a long one slides to its end and back. Each
 * artist's name opens their page.
 */
@Composable
fun PlayerTitle(
    song: Song,
    modifier: Modifier = Modifier,
    size: TextUnit = DotType.Xl2,
    artistSize: TextUnit = DotType.Lg,
    centered: Boolean = false,
    ink: Color = LocalPlayerLook.current.ink,
    ink2: Color = LocalPlayerLook.current.ink2,
) {
    Column(modifier) {
        BounceMarquee(
            text = remember(song.title) { AnnotatedString(song.title) },
            style = TextStyle(
                fontFamily = Geist,
                fontSize = size,
                lineHeight = size * 1.22f,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = if (size.value >= 22f) (-0.02).em else (-0.005).em,
                color = ink,
            ),
            align = if (centered) Alignment.CenterHorizontally else Alignment.Start,
        )
        Text(
            text = artistLine(song),
            inlineContent = phoneSign(song, ink2),
            fontFamily = Geist,
            fontSize = artistSize,
            color = ink2,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = if (centered) TextAlign.Center else TextAlign.Start,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 1.dp),
        )
    }
}

/** A time that follows the song but is only laid out again when its text changes. */
@Composable
fun TimeText(ms: () -> Long, modifier: Modifier = Modifier, color: Color = LocalPlayerLook.current.ink2, fontSize: TextUnit = DotType.Sm) {
    val text by remember(ms) { derivedStateOf { formatTime(ms()) } }
    Text(
        text = text,
        fontFamily = Geist,
        fontSize = fontSize,
        fontWeight = FontWeight.Medium,
        // Figures of one width, so the time doesn't wobble as it counts.
        style = TextStyle(fontFeatureSettings = "tnum"),
        color = color,
        maxLines = 1,
        softWrap = false,
        modifier = modifier,
    )
}

/**
 * Time runs from left to right everywhere, also where people read the other way; so do the line
 * it moves along and the buttons for the song before and the next one.
 */
@Composable
fun TimeFlow(content: @Composable () -> Unit) =
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr, content = content)

/** Time gone on the left, the song's length on the right (once it is known). */
@Composable
fun TimeRow(seek: SeekState, modifier: Modifier = Modifier) = TimeFlow {
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        TimeText(remember(seek) { { seek.shownMs } })
        SongLength(seek)
    }
}

@Composable
private fun SongLength(seek: SeekState) {
    if (seek.known) TimeText(remember(seek) { { seek.durationMs } })
}

/** The straight progress line: it thickens under the finger, and its knob is where the song is. */
@Composable
fun SeekLine(seek: SeekState, modifier: Modifier = Modifier, thickness: Dp = 5.dp) {
    val look = LocalPlayerLook.current
    val line by animateDpAsState(if (seek.dragging) thickness * 2 else thickness, spring(stiffness = 600f), label = "seekLine")
    Canvas(
        modifier
            .fillMaxWidth()
            .height(32.dp)
            .seekSemantics(seek)
            .pointerInput(seek) { detectTapGestures { seek.jump(it.x / size.width) } }
            .pointerInput(seek) {
                detectHorizontalDragGestures(
                    onDragStart = { seek.start(it.x / size.width) },
                    onDragEnd = { seek.end() },
                    onDragCancel = { seek.cancel() },
                    onHorizontalDrag = { change, _ ->
                        change.consume()
                        seek.move(change.position.x / size.width)
                    },
                )
            },
    ) {
        val h = line.toPx()
        val y = size.height / 2f
        val knob = if (seek.dragging) 9.dp.toPx() else 7.dp.toPx()
        val x = knob + (size.width - 2 * knob) * seek.fraction
        val corner = CornerRadius(h / 2f)
        drawRoundRect(look.track, Offset(0f, y - h / 2f), Size(size.width, h), corner)
        drawRoundRect(look.accent, Offset(0f, y - h / 2f), Size(x, h), corner)
        drawCircle(look.accent, knob, Offset(x, y))
    }
}

/** The cover, filling its space; the next song's fades in over it. [shape] cuts it. */
@Composable
fun PlayerCover(imageUrl: String?, modifier: Modifier = Modifier, shape: Shape? = null) {
    val rested = rememberRested()
    Crossfade(
        targetState = imageUrl,
        animationSpec = tween(360),
        label = "playerCover",
        modifier = modifier
            .then(if (shape != null) Modifier.clip(shape) else Modifier)
            .background(Dot.Elevated),
    ) { url ->
        AsyncImage(
            model = thumb(url, 800),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
        if (rested && url == imageUrl) FinerCover(url, modifier = Modifier.fillMaxSize())
    }
}

/**
 * What is left of the player while the lyrics are up: cover, title, play and next, with the
 * song's progress as a line along the bottom.
 */
@Composable
fun CompactHeader(ui: PlayerUi, actions: PlayerActions, seek: SeekState, modifier: Modifier = Modifier) {
    val look = LocalPlayerLook.current
    Box(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(68.dp)
                .padding(start = 8.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AsyncImage(
                model = thumb(ui.song.thumbnail, 160),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(52.dp)
                    .clip(SquircleShape(14.dp))
                    .background(look.soft),
            )
            PlayerTitle(
                song = ui.song,
                size = DotType.Xl,
                artistSize = DotType.Md,
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 12.dp),
            )
            PlayButton(ui, actions, height = 48.dp)
            RoundButton(Icons.Rounded.SkipNext, "Next", actions.next, size = 44.dp, enabled = ui.canSkipNext, fill = Color.Transparent, iconSize = 28.dp)
        }
        Canvas(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
                .height(2.dp),
        ) {
            val r = CornerRadius(size.height / 2f)
            drawRoundRect(look.track, cornerRadius = r)
            drawRoundRect(look.accent, size = Size(size.width * seek.fraction, size.height), cornerRadius = r)
        }
    }
}

/**
 * The controls beside the player when the phone is held sideways: low, so the lyrics under it
 * keep their room. A design that shows the progress and buttons itself passes [seek] = null.
 */
@Composable
fun SideControls(ui: PlayerUi, actions: PlayerActions, seek: SeekState?, modifier: Modifier = Modifier) {
    BoxWithConstraints(modifier.playerCard(remember { SquircleShape(32.dp) }, roomy = true)) {
        if (maxWidth < 330.dp) SlimControls(ui, actions, seek) else WideControls(ui, actions, seek)
    }
}

/** For half a split screen: the title keeps a line to itself. */
@Composable
private fun SlimControls(ui: PlayerUi, actions: PlayerActions, seek: SeekState?) {
    Column(Modifier.fillMaxWidth().padding(start = 14.dp, end = 8.dp, top = 8.dp, bottom = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            PlayerTitle(ui.song, Modifier.weight(1f), artistSize = DotType.Base)
            LikeButton(ui, actions)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            if (seek != null) {
                TimeFlow {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        PreviousButton(actions, size = 44.dp, fill = Color.Transparent)
                        PlayButton(ui, actions, height = 48.dp)
                        NextButton(ui, actions, size = 44.dp, fill = Color.Transparent)
                    }
                }
            } else {
                ShuffleButton(ui, actions)
                RepeatButton(ui, actions)
            }
            QueueButton(actions)
        }
        if (seek != null) TimeFlow { SeekLine(seek, Modifier.fillMaxWidth().padding(end = 6.dp)) }
    }
}

@Composable
private fun WideControls(ui: PlayerUi, actions: PlayerActions, seek: SeekState?) {
    Column(Modifier.fillMaxWidth().padding(start = 18.dp, end = 12.dp, top = 12.dp, bottom = if (seek != null) 6.dp else 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            PlayerTitle(ui.song, Modifier.weight(1f), artistSize = DotType.Base)
            Spacer(Modifier.width(8.dp))
            LikeButton(ui, actions)
            if (seek != null) {
                TimeFlow {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        PreviousButton(actions, size = 48.dp, fill = Color.Transparent)
                        PlayButton(ui, actions, height = 52.dp)
                        NextButton(ui, actions, size = 48.dp, fill = Color.Transparent)
                    }
                }
            } else {
                ShuffleButton(ui, actions)
                RepeatButton(ui, actions)
            }
            QueueButton(actions)
        }
        if (seek != null) {
            TimeFlow {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TimeText(remember(seek) { { seek.shownMs } })
                    SeekLine(seek, Modifier.weight(1f).padding(horizontal = 12.dp))
                    SongLength(seek)
                    Spacer(Modifier.width(4.dp))
                    ShuffleButton(ui, actions)
                    RepeatButton(ui, actions)
                }
            }
        }
    }
}
