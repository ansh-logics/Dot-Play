package com.anshbhatt.dotmusic.android.playback

import com.anshbhatt.dotmusic.android.data.Song
import kotlin.random.Random

data class QueuedSong(
    val song: Song,
    val userQueued: Boolean = false,
    /** Nobody chose it: autoplay put it there because nothing else was waiting. */
    val suggested: Boolean = false,
)

enum class RepeatMode {
    OFF,
    ALL,
    ONE,
}

data class QueueSession(
    val history: List<Song> = emptyList(),
    val current: Song? = null,
    val upcoming: List<QueuedSong> = emptyList(),
    val isAutoplay: Boolean = false,
)

data class AddResult(
    val session: QueueSession,
    val accepted: Boolean,
    val playedNow: Boolean = false,
)

data class AdvanceResult(
    val session: QueueSession,
    val needsAutoplay: Boolean,
)

object QueueManager {

    const val MAX_HISTORY = 50

    fun isValid(song: Song?): Boolean =
        song != null && song.videoId.isNotBlank()

    fun pushHistory(history: List<Song>, song: Song?): List<Song> {
        if (!isValid(song) || song == null) return history
        val next = history + song
        return if (next.size > MAX_HISTORY) next.takeLast(MAX_HISTORY) else next
    }

    fun addToUpcoming(session: QueueSession, song: Song?): AddResult {
        if (!isValid(song) || song == null) {
            return AddResult(session, accepted = false, playedNow = false)
        }
        if (session.upcoming.any { it.song.videoId == song.videoId }) {
            return AddResult(session, accepted = false, playedNow = false)
        }
        val nextUpcoming = session.upcoming + QueuedSong(song, userQueued = true)
        return AddResult(
            session = session.copy(upcoming = nextUpcoming),
            accepted = true,
            playedNow = false,
        )
    }

    fun playNext(session: QueueSession, song: Song?): AddResult {
        if (!isValid(song) || song == null) {
            return AddResult(session, accepted = false, playedNow = false)
        }
        if (session.current == null) {
            return AddResult(
                session = session.copy(current = song, isAutoplay = false),
                accepted = true,
                playedNow = true,
            )
        }
        if (session.upcoming.any { it.song.videoId == song.videoId }) {
            return AddResult(session, accepted = false, playedNow = false)
        }
        val nextUpcoming = listOf(QueuedSong(song, userQueued = true)) + session.upcoming
        return AddResult(
            session = session.copy(upcoming = nextUpcoming),
            accepted = true,
            playedNow = false,
        )
    }

    fun appendAll(session: QueueSession, songs: List<Song>): QueueSession {
        if (songs.isEmpty()) return session
        val existingIds = session.upcoming.mapTo(HashSet()) { it.song.videoId }
        val additions = mutableListOf<QueuedSong>()
        for (song in songs) {
            if (isValid(song) && existingIds.add(song.videoId)) {
                additions.add(QueuedSong(song, userQueued = true))
            }
        }
        if (additions.isEmpty()) return session
        return session.copy(upcoming = session.upcoming + additions)
    }

    fun reorder(session: QueueSession, fromIndex: Int, toIndex: Int): QueueSession {
        if (
            fromIndex == toIndex ||
            fromIndex !in session.upcoming.indices ||
            toIndex !in session.upcoming.indices
        ) {
            return session
        }
        val mutable = session.upcoming.toMutableList()
        val moved = mutable.removeAt(fromIndex)
        mutable.add(toIndex, moved)
        return session.copy(upcoming = mutable)
    }

    fun remove(session: QueueSession, index: Int): QueueSession {
        if (index !in session.upcoming.indices) return session
        return session.copy(
            upcoming = session.upcoming.filterIndexed { i, _ -> i != index },
        )
    }

    fun clear(session: QueueSession): QueueSession =
        session.copy(upcoming = emptyList())

    fun restore(session: QueueSession, removed: List<Pair<Int, QueuedSong>>): QueueSession {
        val mutable = session.upcoming.toMutableList()
        val present = mutable.mapTo(HashSet()) { it.song.videoId }
        session.current?.let { present.add(it.videoId) }

        for ((index, item) in removed) {
            if (!isValid(item.song) || !present.add(item.song.videoId)) continue
            mutable.add(index.coerceIn(0, mutable.size), item)
        }

        return if (mutable.size == session.upcoming.size) {
            session
        } else {
            session.copy(upcoming = mutable)
        }
    }

    fun playTrack(
        session: QueueSession,
        song: Song,
        context: List<Song>? = null,
        isAutoplay: Boolean = false,
        keepUserQueuedOnly: Boolean = false,
    ): QueueSession {
        if (!isValid(song)) return session

        val nextHistory = if (isValid(session.current)) {
            pushHistory(session.history, session.current)
        } else {
            session.history
        }

        val kept = if (keepUserQueuedOnly) {
            session.upcoming.filter { it.userQueued && it.song.videoId != song.videoId }
        } else {
            null
        }

        val nextUpcoming: List<QueuedSong> = if (!context.isNullOrEmpty()) {
            val chosenIdx = context.indexOfFirst { it.videoId == song.videoId }
            val candidates = if (chosenIdx != -1) {
                context.drop(chosenIdx + 1)
            } else {
                context.filter { it.videoId != song.videoId }
            }
            val seen = HashSet<String>().apply {
                add(song.videoId)
                kept?.forEach { add(it.song.videoId) }
            }
            val combined = (kept ?: emptyList()).toMutableList()
            for (candidate in candidates) {
                if (isValid(candidate) && seen.add(candidate.videoId)) {
                    combined.add(QueuedSong(candidate, suggested = isAutoplay))
                }
            }
            combined
        } else if (kept != null) {
            kept
        } else {
            session.upcoming.filter { it.song.videoId != song.videoId }
        }

        return session.copy(
            history = nextHistory,
            current = song,
            upcoming = nextUpcoming,
            isAutoplay = isAutoplay,
        )
    }

    /**
     * Whether a tap on a song leaves the queue as it is. An empty queue is filled from the list the song
     * is in. A playlist or an album ([wholeList]) also takes the place of songs that were only suggested.
     */
    fun tapKeepsQueue(session: QueueSession, wholeList: Boolean): Boolean =
        if (wholeList) session.upcoming.any { !it.suggested } else session.upcoming.isNotEmpty()

    /** Plays [song] at once. What is waiting stays in its order, only the song itself isn't in it twice. */
    fun playAlone(session: QueueSession, song: Song): QueueSession =
        if (session.current?.videoId == song.videoId) session else playTrack(session, song)

    /**
     * Steps back to a song that was already played. What played after it, and the song that was
     * on, go back to the front of the queue in the order they were played, so "next" returns to
     * them. History keeps only what came before it. Nothing changes if the song isn't there.
     */
    fun rewind(session: QueueSession, song: Song): QueueSession {
        val index = session.history.indexOfLast { it.videoId == song.videoId }
        if (!isValid(song) || index == -1) return session

        val replay = session.history.drop(index + 1) + listOfNotNull(session.current?.takeIf { isValid(it) })
        val back = replay.map { it.videoId }.toSet() + song.videoId
        val onlySuggested = session.upcoming.isNotEmpty() && session.upcoming.all { it.suggested }
        return session.copy(
            history = session.history.take(index),
            current = session.history[index],
            // A song can't be queued twice: what goes back in front replaces any later copy.
            upcoming = replay.distinctBy { it.videoId }.filter { it.videoId != song.videoId }.map { QueuedSong(it, suggested = onlySuggested) } +
                session.upcoming.filter { it.song.videoId !in back },
        )
    }

    fun advance(session: QueueSession, repeat: RepeatMode = RepeatMode.OFF): AdvanceResult {
        val nextHistory = if (isValid(session.current)) {
            pushHistory(session.history, session.current)
        } else {
            session.history
        }

        val current = session.current
        val upcoming = if (
            repeat == RepeatMode.ALL &&
            isValid(current) &&
            current != null &&
            session.upcoming.none { it.song.videoId == current.videoId }
        ) {
            session.upcoming + QueuedSong(current)
        } else {
            session.upcoming
        }

        return if (upcoming.isNotEmpty()) {
            AdvanceResult(
                session = session.copy(
                    history = nextHistory,
                    current = upcoming.first().song,
                    upcoming = upcoming.drop(1),
                    isAutoplay = false,
                ),
                needsAutoplay = false,
            )
        } else {
            AdvanceResult(
                session = session.copy(
                    history = nextHistory,
                    current = null,
                    upcoming = emptyList(),
                    isAutoplay = false,
                ),
                needsAutoplay = true,
            )
        }
    }

    fun shuffle(
        session: QueueSession,
        from: Int = 0,
        random: Random = Random.Default,
    ): QueueSession {
        val mutable = session.upcoming.toMutableList()
        val start = from.coerceIn(0, mutable.size)
        for (i in mutable.lastIndex downTo start + 1) {
            val j = random.nextInt(start, i + 1)
            val tmp = mutable[i]
            mutable[i] = mutable[j]
            mutable[j] = tmp
        }
        return session.copy(upcoming = mutable)
    }

    fun unshuffle(session: QueueSession, savedOrder: List<String>): QueueSession {
        val stillQueued = LinkedHashMap<String, QueuedSong>(session.upcoming.size)
        for (item in session.upcoming) {
            stillQueued[item.song.videoId] = item
        }
        val restored = ArrayList<QueuedSong>(session.upcoming.size)
        for (videoId in savedOrder) {
            val item = stillQueued.remove(videoId)
            if (item != null) {
                restored.add(item)
            }
        }
        for (item in session.upcoming) {
            if (stillQueued.containsKey(item.song.videoId)) {
                restored.add(item)
            }
        }
        return session.copy(upcoming = restored)
    }

    fun sanitize(session: QueueSession): QueueSession {
        val history = session.history.filter { isValid(it) }.takeLast(MAX_HISTORY)
        val current = session.current?.takeIf { isValid(it) }
        val seen = HashSet<String>()
        val upcoming = mutableListOf<QueuedSong>()
        for (item in session.upcoming) {
            if (isValid(item.song) && seen.add(item.song.videoId)) {
                upcoming.add(item)
            }
        }
        return session.copy(
            history = history,
            current = current,
            upcoming = upcoming,
        )
    }
}
