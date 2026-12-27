package com.anshbhatt.dotmusic.android.data.party

data class Track(
    val videoId: String,
    val title: String,
    val artist: String,
    val thumb: String,
    val duration: Double,
)

data class QueueEntry(
    val entryId: String,
    val track: Track,
    val addedBy: String?,
)

enum class Role {
    HOST,
    CONTROLLER,
    LISTENER,
}

data class Member(
    val id: String,
    val name: String,
    val role: Role,
    val joinedAt: Long,
    val controlSince: Long?,
    val online: Boolean,
)

data class Anchor(
    val entryId: String,
    val playing: Boolean,
    val position: Double,
    val at: Long,
)

data class PublicState(
    val members: Map<String, Member>,
    val queue: List<QueueEntry>,
    val current: Int,
    val anchor: Anchor?,
    val seq: Long,
    val locked: Boolean,
) {
    val currentEntry: QueueEntry?
        get() = queue.getOrNull(current)
}

sealed interface ServerMessage {
    data class Welcome(
        val you: String,
        val state: PublicState,
        val serverTime: Long,
    ) : ServerMessage

    data class Update(
        val seq: Long,
        val by: String?,
        val kind: String,
        val state: PublicState,
    ) : ServerMessage

    data class Pong(
        val c: Double,
        val s: Long,
    ) : ServerMessage

    data class Error(
        val code: String,
    ) : ServerMessage
}
