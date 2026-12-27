package com.anshbhatt.dotmusic.android.ui.player

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.anshbhatt.dotmusic.android.data.Song
import com.anshbhatt.dotmusic.android.data.party.PartyClient
import com.anshbhatt.dotmusic.android.playback.QueueStore
import com.anshbhatt.dotmusic.android.ui.Haptics
import com.anshbhatt.dotmusic.android.ui.rememberHaptics
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.sign

/** A song in the deck. It stays the same object while it moves from place to place, so its cover is loaded once. */
@Stable
class DeckCard(song: Song) {
    var song by mutableStateOf(song)
        internal set
}

/**
 * The playing song, the one before it and the next few, as cards that a finger can move. Stack
 * piles them up; Orbit slides them through its round window.
 *
 * [turn] is how many cards they have moved on: 0 = the playing song is in front, 1 = the next one
 * has taken its place, -1 = the one before is back. When the song changes (a flick, a button, or
 * the song simply ended) the cards are counted anew from the new song, which moves nothing on the
 * screen, and then they settle. So a flick, a button and the end of a song all look the same.
 */
@Stable
class SongDeck(
    song: Song,
    next: List<Song>,
    before: Song?,
    private val scope: CoroutineScope,
    private val haptics: Haptics?,
) {
    /** In order: what has played, the playing song, what comes. */
    var cards by mutableStateOf((listOfNotNull(before) + song + next.take(AHEAD)).map(::DeckCard))
        private set

    /** Where the playing song is in [cards]. */
    var front by mutableIntStateOf(if (before == null) 0 else 1)
        private set

    /** Skips asked for whose song hasn't started yet. The cards already show it and wait there. */
    var waiting by mutableIntStateOf(0)
        private set

    /** Goes up with every skip asked for. */
    var asked by mutableIntStateOf(0)
        private set

    /** Asks the app to skip: 1 for the next song, -1 for the one before. */
    internal var onSkip: (Int) -> Unit = {}

    private var pulled by mutableFloatStateOf(0f)
    private var velocity = 0f
    private var dragged = 0f
    private var held = false

    /** Another song began under the finger, so letting go only lets its card come to the front. */
    private var overtaken = false
    private var moving: Job? = null

    /** Past the last card there is nothing to move to, so they only give way a little. Read it only while drawing. */
    val turn: Float
        get() {
            val last = cards.lastIndex - front
            return when {
                pulled > last -> last + give(pulled - last)
                pulled < -front -> -front - give(-front - pulled)
                else -> pulled
            }
        }

    /** Where a card is now: 0 in front, 1 the one behind it, -1 gone. */
    fun placeOf(card: DeckCard): Float = cards.indexOf(card) - front - turn

    fun grab() {
        moving?.cancel()
        held = true
        overtaken = false
        dragged = 0f
    }

    /** Moves the cards on by a share of a card. One tick when letting go would start to skip. */
    fun drag(cardsOn: Float) {
        val before = flickWay(dragged, 0f)
        dragged += cardsOn
        pulled += cardsOn
        val now = flickWay(dragged, 0f)
        if (now != 0 && now != before && !overtaken && canGo(now)) haptics?.threshold()
    }

    /** The finger lets go at [speed] cards a second. */
    fun letGo(speed: Float) {
        held = false
        velocity = speed
        val way = if (overtaken) 0 else flickWay(dragged, speed)
        if (way != 0 && canGo(way)) {
            // A quick flick skips before the finger has got far enough to feel it.
            if (flickWay(dragged, 0f) != way) haptics?.threshold()
            if (front + waiting + way in cards.indices) {
                waiting += way
                asked++
            }
            onSkip(way)
        }
        settle()
    }

    /** Back always does something: without an earlier song it starts this one again. */
    private fun canGo(way: Int) = way < 0 || front + waiting + way < cards.size

    /** The song skipped to never started: the cards go back to the one that plays. */
    fun giveUp() {
        waiting = 0
        if (!held) settle()
    }

    /** Another song plays, or the queue has changed. */
    fun play(song: Song, next: List<Song>, before: Song?) {
        val step = stepTo(song, next)
        val at = front + step
        val ahead = if (at < 0) listOf(DeckCard(song)) + cards else cards.drop(at)
        val behind = cards.take(at.coerceAtLeast(0))
        val coming = (listOf(song) + next.take(AHEAD)).mapIndexed { i, s ->
            ahead.getOrNull(i)?.takeIf { it.song.videoId == s.videoId }?.also { it.song = s } ?: DeckCard(s)
        }
        // Cards that are still flying off stay until they are gone.
        val gone = if (step > 0 || before == null || behind.lastOrNull()?.song?.videoId == before.videoId) behind else listOf(DeckCard(before))
        cards = gone + coming
        front = gone.size
        pulled -= step
        val expected = step == 0 || waiting.sign == step.sign && abs(waiting) >= abs(step)
        waiting = if (expected) waiting - step else 0
        if (!expected) overtaken = true
        if (!held) settle()
    }

    /** How many cards on [song] is: 1 for the next one, more for one picked further down, -1 for the one before. */
    private fun stepTo(song: Song, next: List<Song>): Int {
        val shown = cards[front].song.videoId
        if (song.videoId == shown) {
            // The same song can be in the queue twice: then what comes after it tells that it has moved on.
            val twin = cards.getOrNull(front + waiting)?.song?.videoId == shown
            val after = cards.getOrNull(front + waiting + 1)?.song?.videoId
            return if (twin && next.firstOrNull()?.videoId == after) waiting else 0
        }
        val ahead = cards.drop(front + 1).indexOfFirst { it.song.videoId == song.videoId } + 1
        val back = next.firstOrNull()?.videoId == shown || cards.getOrNull(front - 1)?.song?.videoId == song.videoId
        return when {
            ahead == 1 && waiting >= 0 -> 1
            back -> -1
            else -> ahead.coerceAtLeast(1)
        }
    }

    private fun settle() {
        moving?.cancel()
        if (pulled == waiting.toFloat() && velocity == 0f) return tidy()
        moving = scope.launch {
            animate(pulled, waiting.toFloat(), velocity, spring(dampingRatio = 0.9f, stiffness = 260f, visibilityThreshold = 0.0005f)) { v, speed ->
                pulled = v
                velocity = speed
            }
            velocity = 0f
            tidy()
        }
    }

    /** Of the cards that have flown off only the last is kept, to come back to. */
    private fun tidy() {
        if (waiting != 0 || front < 2) return
        cards = cards.drop(front - 1)
        front = 1
    }

    private fun give(past: Float) = GIVE * past / (past + GIVE)

    private companion object {
        /** One more than Stack shows, so its cover is there by the time it is needed. */
        const val AHEAD = 4

        /** The most the cards give way where there is nothing to move to, in cards. */
        const val GIVE = 0.16f
    }
}

/**
 * What letting go does: 1 skips, -1 goes back, 0 lets the card spring back. A quick flick decides,
 * unless it takes back what was dragged; without one it is how far the card was moved.
 */
fun flickWay(dragged: Float, speed: Float): Int = when {
    abs(speed) > 1.7f -> if (dragged.sign == speed.sign) speed.sign.toInt() else 0
    abs(dragged) > 0.26f -> dragged.sign.toInt()
    else -> 0
}

@Composable
fun rememberSongDeck(ui: PlayerUi, actions: PlayerActions): SongDeck {
    val scope = rememberCoroutineScope()
    val haptics = rememberHaptics()
    val before = songBefore(ui)
    val deck = remember { SongDeck(ui.song, ui.next, before, scope, haptics) }
    deck.onSkip = { way -> if (way > 0) actions.next() else goBack(ui, actions) }
    LaunchedEffect(deck, ui.song, ui.next, before) { deck.play(ui.song, ui.next, before) }
    LaunchedEffect(deck, deck.asked) {
        if (deck.waiting == 0) return@LaunchedEffect
        delay(3500)
        if (deck.waiting != 0) deck.giveUp()
    }
    return deck
}

/** The song before this one, when it is this phone's own queue that plays. */
@Composable
private fun songBefore(ui: PlayerUi): Song? {
    val session by QueueStore.session.collectAsStateWithLifecycle()
    return if (!ui.remote && session.current?.videoId == ui.song.videoId) session.history.lastOrNull() else null
}

/**
 * Plays the song before. The app's "previous" only starts the song again when it is past its first
 * seconds, but a flick has already brought the song before back, so then it is asked once more.
 */
private fun goBack(ui: PlayerUi, actions: PlayerActions) {
    val session = QueueStore.session.value
    val ownQueue = !ui.remote && !PartyClient.inRoom() && session.current?.videoId == ui.song.videoId && session.history.isNotEmpty()
    actions.previous()
    if (ownQueue && QueueStore.session.value === session) actions.previous()
}

/** A finger moving the cards sideways; a card is [distance] from its place to the next. */
@Composable
fun Modifier.deckDrag(deck: SongDeck, distance: Dp): Modifier {
    val px = with(LocalDensity.current) { distance.toPx() }
    return draggable(
        state = rememberDraggableState { deck.drag(-it / px) },
        orientation = Orientation.Horizontal,
        enabled = !LocalPlayerPreview.current,
        onDragStarted = { deck.grab() },
        onDragStopped = { deck.letGo(-it / px) },
    )
}
