package com.anshbhatt.dotmusic.android.data.party

import android.content.Context
import android.content.SharedPreferences
import android.os.SystemClock
import android.util.Log
import com.anshbhatt.dotmusic.android.playback.RoomFollower
import java.util.concurrent.TimeUnit
import kotlin.math.roundToLong
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener

sealed interface PartyStatus {
    data object Idle : PartyStatus
    data object Connecting : PartyStatus
    data object Live : PartyStatus
    data object Reconnecting : PartyStatus
    data class Ended(val reason: String) : PartyStatus
}

object PartyClient {
    private const val TAG = "DotParty"
    private const val PREFS_NAME = "dot_party"
    private const val KEY_NAME = "name"
    private const val KEY_ID_PREFIX = "id:"

    private const val CLOSE_NORMAL = 1000
    private const val CLOSE_REPLACED = 4000
    private const val CLOSE_REMOVED = 4001
    private const val CLOSE_REFUSED = 4002

    private const val KEEPALIVE_EVERY_MS = 20_000L
    private const val SYNC_SPACING_MS = 100L
    private const val RESYNC_EVERY_MS = 300_000L
    private val BACKOFF_MS = longArrayOf(1000L, 2000L, 4000L, 8000L, 15000L)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val httpClient = OkHttpClient.Builder()
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .build()

    private var prefs: SharedPreferences? = null

    private val _status = MutableStateFlow<PartyStatus>(PartyStatus.Idle)
    val status: StateFlow<PartyStatus> = _status.asStateFlow()

    private val _state = MutableStateFlow<PublicState?>(null)
    val state: StateFlow<PublicState?> = _state.asStateFlow()

    private val _you = MutableStateFlow<String?>(null)
    val you: StateFlow<String?> = _you.asStateFlow()

    private val _roomId = MutableStateFlow<String?>(null)
    val roomId: StateFlow<String?> = _roomId.asStateFlow()

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 16)
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    private var activeSocket: WebSocket? = null
    private var wantConnection = false
    private var createNext = false
    private var attempt = 0
    private var followerStarted = false

    private var currentMemberId: String? = null
    private var currentSecret: String? = null
    private var currentName: String = ""

    private val samples = ArrayList<ClockSample>(ClockSync.MAX_SAMPLES)
    private var offset: Double? = null
    private var pongsSinceWelcome = 0

    private var keepaliveJob: Job? = null
    private var syncJob: Job? = null
    private var resyncJob: Job? = null
    private var reconnectJob: Job? = null

    fun init(context: Context) {
        if (prefs != null) return
        prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    fun inRoom(): Boolean {
        if (_roomId.value == null) return false
        return when (_status.value) {
            PartyStatus.Connecting,
            PartyStatus.Live,
            PartyStatus.Reconnecting -> true
            PartyStatus.Idle,
            is PartyStatus.Ended -> false
        }
    }

    fun myRole(): Role? {
        val id = _you.value ?: return null
        return _state.value?.members?.get(id)?.role
    }

    fun canControl(): Boolean {
        val role = myRole()
        return role == Role.HOST || role == Role.CONTROLLER
    }

    fun serverNow(): Long? {
        val off = offset ?: return null
        return SystemClock.elapsedRealtime() + off.roundToLong()
    }

    fun create(name: String) {
        resetConnection()
        val id = PartyProtocol.newRoomId()
        val memberId = PartyProtocol.newMemberId()
        val secret = PartyProtocol.newSecret()
        saveIdentity(id, memberId, secret, name)

        _roomId.value = id
        _state.value = null
        _you.value = null
        currentMemberId = memberId
        currentSecret = secret
        currentName = name
        createNext = true
        wantConnection = true
        attempt = 0
        _status.value = PartyStatus.Connecting
        openSocket(PartyProtocol.socketUrl(id))
    }

    fun join(roomId: String, name: String) {
        resetConnection()
        val (memberId, secret) = loadOrCreateIdentity(roomId, name)

        _roomId.value = roomId
        _state.value = null
        _you.value = null
        currentMemberId = memberId
        currentSecret = secret
        currentName = name
        createNext = false
        wantConnection = true
        attempt = 0
        _status.value = PartyStatus.Connecting
        openSocket(PartyProtocol.socketUrl(roomId))
    }

    fun leave() {
        wantConnection = false
        cancelAllJobs()
        val socket = activeSocket
        activeSocket = null
        if (socket != null) {
            socket.send(PartyProtocol.leave())
            socket.close(CLOSE_NORMAL, null)
        }
        if (followerStarted) {
            followerStarted = false
            RoomFollower.stop()
        }
        clearSessionState()
        _status.value = PartyStatus.Idle
    }

    fun play(position: Double, at: Long): Boolean =
        sendFrame(PartyProtocol.play(position, at))

    fun pause(position: Double): Boolean =
        sendFrame(PartyProtocol.pause(position))

    fun seek(position: Double, at: Long): Boolean =
        sendFrame(PartyProtocol.seek(position, at))

    fun setTrack(track: Track): Boolean =
        sendFrame(PartyProtocol.setTrack(track))

    fun queueAdd(tracks: List<Track>, next: Boolean = false): Boolean =
        sendFrame(PartyProtocol.queueAdd(tracks, next))

    fun queueRemove(entryId: String): Boolean =
        sendFrame(PartyProtocol.queueRemove(entryId))

    fun queueMove(entryId: String, toIndex: Int): Boolean =
        sendFrame(PartyProtocol.queueMove(entryId, toIndex))

    fun next(): Boolean =
        sendFrame(PartyProtocol.next())

    fun previous(): Boolean =
        sendFrame(PartyProtocol.previous())

    fun playEntry(entryId: String): Boolean =
        sendFrame(PartyProtocol.playEntry(entryId))

    fun ended(entryId: String): Boolean =
        sendFrame(PartyProtocol.ended(entryId))

    fun grant(id: String): Boolean =
        sendFrame(PartyProtocol.grant(id))

    fun revoke(id: String): Boolean =
        sendFrame(PartyProtocol.revoke(id))

    fun kick(id: String): Boolean =
        sendFrame(PartyProtocol.kick(id))

    fun lock(): Boolean =
        sendFrame(PartyProtocol.lock())

    fun unlock(): Boolean =
        sendFrame(PartyProtocol.unlock())

    private fun sendFrame(frame: String): Boolean {
        val socket = activeSocket ?: return false
        return socket.send(frame)
    }

    private fun openSocket(url: String) {
        reconnectJob?.cancel()
        reconnectJob = null
        val request = Request.Builder().url(url).build()
        val createdSocket = httpClient.newWebSocket(
            request,
            object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    scope.launch {
                        if (webSocket !== activeSocket) return@launch
                        val memberId = currentMemberId ?: return@launch
                        val secret = currentSecret ?: return@launch
                        webSocket.send(PartyProtocol.join(memberId, secret, currentName, createNext))
                        startKeepalive(webSocket)
                    }
                }

                override fun onMessage(webSocket: WebSocket, text: String) {
                    scope.launch {
                        if (webSocket !== activeSocket) return@launch
                        handleMessage(webSocket, text)
                    }
                }

                override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                    webSocket.close(CLOSE_NORMAL, null)
                    scope.launch {
                        handleSocketEnd(webSocket, code)
                    }
                }

                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                    scope.launch {
                        handleSocketEnd(webSocket, code)
                    }
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    scope.launch {
                        handleSocketEnd(webSocket, null)
                    }
                }
            },
        )
        activeSocket = createdSocket
    }

    private fun handleMessage(socket: WebSocket, text: String) {
        if (text == "pong") return
        val msg = PartyProtocol.parse(text) ?: return
        when (msg) {
            is ServerMessage.Welcome -> {
                createNext = false
                attempt = 0
                samples.clear()
                offset = null
                pongsSinceWelcome = 0
                _you.value = msg.you
                _state.value = msg.state
                _status.value = PartyStatus.Connecting
                startClockSync(socket)
                if (!followerStarted) {
                    followerStarted = true
                    RoomFollower.start()
                }
            }

            is ServerMessage.Pong -> {
                val now = SystemClock.elapsedRealtime().toDouble()
                samples.add(ClockSample(sent = msg.c, received = now, server = msg.s))
                if (samples.size > ClockSync.MAX_SAMPLES) {
                    samples.removeAt(0)
                }
                offset = ClockSync.bestOffset(samples)
                pongsSinceWelcome++
                if (pongsSinceWelcome >= ClockSync.MAX_SAMPLES && _status.value == PartyStatus.Connecting) {
                    _status.value = PartyStatus.Live
                }
            }

            is ServerMessage.Update -> {
                _state.value = msg.state
            }

            is ServerMessage.Error -> {
                if (msg.code in PartyProtocol.TERMINAL_ERRORS) {
                    endRoom(friendlyError(msg.code))
                } else if (msg.code == "notAllowed") {
                    _messages.tryEmit("Only the host or a controller can do that.")
                }
            }
        }
    }

    private fun handleSocketEnd(webSocket: WebSocket, code: Int?) {
        if (webSocket !== activeSocket) return
        Log.d(TAG, "socket closed: code=$code")
        activeSocket = null
        cancelConnectionJobs()

        if (!wantConnection) return

        if (code != null && PartyProtocol.isTerminalClose(code)) {
            val reason = when (code) {
                CLOSE_REMOVED -> "You were removed from the room."
                CLOSE_REPLACED -> "Opened on another screen."
                CLOSE_REFUSED -> "Couldn't join this room."
                else -> "Disconnected from room."
            }
            endRoom(reason)
            return
        }

        _status.value = PartyStatus.Reconnecting
        val waitMs = BACKOFF_MS[minOf(attempt, BACKOFF_MS.lastIndex)]
        attempt++
        reconnectJob?.cancel()
        reconnectJob = scope.launch {
            delay(waitMs)
            val id = _roomId.value ?: return@launch
            if (wantConnection && activeSocket == null) {
                openSocket(PartyProtocol.socketUrl(id))
            }
        }
    }

    private fun endRoom(reason: String) {
        wantConnection = false
        cancelAllJobs()
        val socket = activeSocket
        activeSocket = null
        socket?.close(CLOSE_NORMAL, null)
        if (followerStarted) {
            followerStarted = false
            RoomFollower.stop()
        }
        clearSessionState()
        _status.value = PartyStatus.Ended(reason)
    }

    private fun resetConnection() {
        wantConnection = false
        cancelAllJobs()
        val socket = activeSocket
        activeSocket = null
        socket?.close(CLOSE_NORMAL, null)
        if (followerStarted) {
            followerStarted = false
            RoomFollower.stop()
        }
        clearSessionState()
    }

    private fun clearSessionState() {
        _roomId.value = null
        _state.value = null
        _you.value = null
        currentMemberId = null
        currentSecret = null
        samples.clear()
        offset = null
        pongsSinceWelcome = 0
        createNext = false
        attempt = 0
    }

    private fun startKeepalive(socket: WebSocket) {
        keepaliveJob?.cancel()
        keepaliveJob = scope.launch {
            while (isActive && activeSocket === socket) {
                delay(KEEPALIVE_EVERY_MS)
                if (activeSocket === socket) {
                    socket.send("ping")
                }
            }
        }
    }

    private fun startClockSync(socket: WebSocket) {
        syncJob?.cancel()
        resyncJob?.cancel()
        syncJob = scope.launch {
            repeat(ClockSync.MAX_SAMPLES) { i ->
                if (i > 0) delay(SYNC_SPACING_MS)
                if (activeSocket === socket) {
                    socket.send(PartyProtocol.ping(SystemClock.elapsedRealtime().toDouble()))
                }
            }
        }
        resyncJob = scope.launch {
            while (isActive && activeSocket === socket) {
                delay(RESYNC_EVERY_MS)
                if (activeSocket === socket) {
                    socket.send(PartyProtocol.ping(SystemClock.elapsedRealtime().toDouble()))
                }
            }
        }
    }

    private fun cancelConnectionJobs() {
        keepaliveJob?.cancel()
        keepaliveJob = null
        syncJob?.cancel()
        syncJob = null
        resyncJob?.cancel()
        resyncJob = null
    }

    private fun cancelAllJobs() {
        cancelConnectionJobs()
        reconnectJob?.cancel()
        reconnectJob = null
    }

    private fun loadOrCreateIdentity(roomId: String, name: String): Pair<String, String> {
        val raw = prefs?.getString("$KEY_ID_PREFIX$roomId", null)
        if (raw != null) {
            val parts = raw.split(':', limit = 2)
            if (parts.size == 2 && parts[0].isNotBlank() && parts[1].isNotBlank()) {
                prefs?.edit()?.putString(KEY_NAME, name)?.apply()
                return parts[0] to parts[1]
            }
        }
        val memberId = PartyProtocol.newMemberId()
        val secret = PartyProtocol.newSecret()
        saveIdentity(roomId, memberId, secret, name)
        return memberId to secret
    }

    private fun saveIdentity(roomId: String, memberId: String, secret: String, name: String) {
        prefs?.edit()
            ?.putString("$KEY_ID_PREFIX$roomId", "$memberId:$secret")
            ?.putString(KEY_NAME, name)
            ?.apply()
    }

    private fun friendlyError(code: String): String = when (code) {
        "full" -> "This room is full."
        "badSecret" -> "Couldn't rejoin this room."
        "kicked" -> "You were removed from the room."
        "noRoom" -> "That room doesn't exist any more."
        "locked" -> "This room is locked."
        "badName" -> "Pick a different name."
        else -> "Disconnected from room."
    }
}
