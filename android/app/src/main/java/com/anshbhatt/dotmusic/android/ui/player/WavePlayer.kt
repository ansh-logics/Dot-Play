package com.anshbhatt.dotmusic.android.ui.player

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.anshbhatt.dotmusic.android.ui.SquircleShape

/**
 * Wave: the cover runs off the top and sides of the screen and ends in a wave whose crest rolls
 * over previous, play and next. The song runs along under it, and the title lies on the page.
 */
@Composable
fun WavePlayer(ui: PlayerUi, actions: PlayerActions, landscape: Boolean, modifier: Modifier = Modifier) {
    if (noRoomForCurve(landscape)) {
        CardsPlayer(ui, actions, landscape, modifier)
        return
    }
    val seek = rememberSeek(ui, actions)
    val progress = rememberLineProgress(ui, seek)
    PlayerFrame(
        ui = ui,
        actions = actions,
        seek = seek,
        landscape = landscape,
        hero = { m ->
            if (landscape) {
                Box(m.fillMaxSize().playerCard(SquircleShape(CoverCorner))) { SideWave(ui, actions, progress) }
            } else {
                CompositionLocalProvider(LocalPlayerLook provides pageLook()) { TallWave(ui, actions, progress, m) }
            }
        },
        side = { m -> SideControls(ui, actions, seek = null, modifier = m) },
        modifier = modifier,
        bleed = true,
    )
}

@Composable
private fun TallWave(ui: PlayerUi, actions: PlayerActions, progress: LineProgress, modifier: Modifier) {
    ClockOnCover(ui.song.thumbnail)
    CoverAbove(
        most = 0.80f,
        cover = {
            CurvedCoverArea(ui, actions, progress, plan = ::waveCover) { PageTopButtons(ui, actions) }
        },
        under = { SongOnPage(ui, actions, progress, Modifier) },
        modifier = modifier,
    )
}

/** Sideways the wave is a card; the title is beside it. */
@Composable
private fun SideWave(ui: PlayerUi, actions: PlayerActions, progress: LineProgress) {
    CoverAbove(
        most = 1f,
        cover = {
            CurvedCoverArea(ui, actions, progress, plan = ::waveCover, onCard = true) { PlayerTopButtons(ui, actions, Modifier.padding(14.dp)) }
        },
        under = { DotTimeRow(progress, Modifier.padding(start = PageSide, end = PageSide, top = 6.dp, bottom = 16.dp)) },
    )
}

/** The times under the ends of the line, a big title, the artist and like, then the quiet buttons. */
@Composable
private fun SongOnPage(ui: PlayerUi, actions: PlayerActions, progress: LineProgress, modifier: Modifier) {
    val look = LocalPlayerLook.current
    Column(modifier.padding(horizontal = PageSide), verticalArrangement = Arrangement.SpaceBetween) {
        DotTimeRow(progress, Modifier.padding(top = 4.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            PlayerTitle(
                song = ui.song,
                modifier = Modifier.weight(1f).offset(x = -LetterRoom),
                size = 34.sp,
                artistSize = 16.sp,
                ink2 = look.quietOnPage,
            )
            Spacer(Modifier.width(6.dp))
            LikeButton(ui, actions, Modifier.offset(x = 12.dp))
        }
        Spacer(Modifier.height(4.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            // The icons' own margins hang outside, so what is seen lines up with the title.
            ShuffleButton(ui, actions, Modifier.offset(x = (-14).dp))
            RepeatButton(ui, actions)
            QueueButton(actions, Modifier.offset(x = 12.dp))
        }
    }
}

/**
 * The Wave for an area of [w] x [h] pixels, [dp] pixels to a dp. The cover hangs low on the left
 * and its crest on the right is a single arc that passes all three buttons at the same distance.
 */
fun waveCover(w: Float, h: Float, dp: Float): CurvedCover {
    val narrow = w < 345f * dp
    val big = (if (narrow) 68f else 74f) * dp
    val small = (if (narrow) 48f else 50f) * dp
    val back = 22f * dp
    val spacing = (big + small) / 2f + 10f * dp
    val side = PageSide.value * dp
    val cap = CurveRoom.LINE / 2f * dp
    val play = disc(w - side - small / 2f - spacing, h - 6f * dp - small / 2f - back, big)
    val previous = disc(play.x - spacing, play.y + back, small)
    val next = disc(play.x + spacing, play.y + back, small)
    val behind = cradle(play.radius, next.radius, spacing, back)
    val crest = Bite(play.x, play.y + behind, behind + play.radius + (CurveRoom.BUTTON + 2f + CurveRoom.COVER) * dp)

    // Without the buttons the cover would end in this gentle swell; the crest is pushed up out of it.
    val low = h - (CurveRoom.COVER + CurveRoom.KNOB_HELD + 1f) * dp
    val mid = low - 24f * dp
    val cut = sampleCurve(
        listOf(
            Cubic(0f, low - 26f * dp, w * 0.08f, low - 9f * dp, w * 0.12f, low, w * 0.2f, low),
            Cubic(w * 0.2f, low, w * 0.32f, low, w * 0.4f, mid, w * 0.55f, mid),
            Cubic(w * 0.55f, mid, w * 0.7f, mid, w * 0.85f, mid, w, mid),
        ),
        w = 1f,
        h = 1f,
    ).bentAround(listOf(crest), fillet = 56f * dp)
    return CurvedCover(
        picture = Size(w, cut.ys.max()),
        cut = cut,
        far = Offset(w, 0f),
        // Its round ends stop at the page's edge, exactly over the title's first letter.
        line = cut.parallel(-CurveRoom.COVER * dp).only { x, _ -> x in (side + cap)..(w - side - cap) },
        down = false,
        play = play,
        previous = previous,
        next = next,
    )
}
