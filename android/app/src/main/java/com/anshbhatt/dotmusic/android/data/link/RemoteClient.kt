package com.anshbhatt.dotmusic.android.data.link

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener

sealed interface RemoteStatus {
    data object NotPaired : RemoteStatus
    data object Idle : RemoteStatus
    data object Connecting : RemoteStatus
    data object ComputerOffline : RemoteStatus
    data object AwaitingApproval : RemoteStatus
    data object Connected : RemoteStatus
    data object Denied : RemoteStatus
    data class Error(val message: String) : RemoteStatus
}

object RemoteClient {
    private const val TAG = "DotRemote"
    private const val PREFS_NAME = "dot_remote_secure"
    private const val KEY_ORIGIN = "origin"
    private const val KEY_ROOM = "room"
    private const val KEY_PEER = "peer"
    private const val KEY_DEVICE_SECRET = "deviceSecret"
    private const val KEY_OS = "os"
    private const val KEY_SEQ = "seq"

    private const val PING_EVERY_MS = 15_000L
    private const val SILENCE_LIMIT_MS = 35_000L
    private const val PAIR_TIMEOUT_MS = 100_000L
    private const val CLOSE_NORMAL = 1000
    private const val CLOSE_REPLACED = 4000
    private const val CLOSE_KICKED = 4001
    private val BACKOFF_MS = longArrayOf(0L, 300L, 1000L, 2000L, 4000L)

    private data class PendingPairing(
        val link: PairLink,
        val peer: String,
        val deviceSecret: ByteArray,
        val deviceKey: ByteArray,
        val deviceName: String,
        var pairSent: Boolean = false,
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val httpClient = OkHttpClient.Builder()
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .build()

    private var prefs: SharedPreferences? = null

    private var origin: String? = null
    private var room: String? = null
    private var peer: String? = null
    private var deviceSecret: ByteArray? = null
    private var deviceKey: ByteArray? = null
    private var storedSeq: Long = 0L

    private var pendingPairing: PendingPairing? = null
    private var activeSocket: WebSocket? = null
    private var wantConnection = false
    private var reconnectAttempt = 0
    private var lastHeardMs = 0L
    private var lastSearchId = 0

    private var heartbeatJob: Job? = null
    private var reconnectJob: Job? = null
    private var pairTimeoutJob: Job? = null

    private val _status = MutableStateFlow<RemoteStatus>(RemoteStatus.NotPaired)
    val status: StateFlow<RemoteStatus> = _status.asStateFlow()

    private val _nowPlaying = MutableStateFlow<Pair<RemoteNowPlaying, Long>?>(null)
    val nowPlaying: StateFlow<Pair<RemoteNowPlaying, Long>?> = _nowPlaying.asStateFlow()

    private val _state = MutableStateFlow<RemoteState?>(null)
    val state: StateFlow<RemoteState?> = _state.asStateFlow()

    private val _searchResults = MutableStateFlow<List<RemoteSearchResult>>(emptyList())
    val searchResults: StateFlow<List<RemoteSearchResult>> = _searchResults.asStateFlow()

    private val _computerOs = MutableStateFlow<String?>(null)
    val computerOs: StateFlow<String?> = _computerOs.asStateFlow()

    val isPaired: Boolean
        get() = origin != null && room != null && peer != null && deviceKey != null

    fun init(context: Context) {
        if (prefs != null) return
        val appContext = context.applicationContext
        val masterKey = MasterKey.Builder(appContext)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
        val store = EncryptedSharedPreferences.create(
            appContext,
            PREFS_NAME,
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        )
        prefs = store

        val savedOrigin = store.getString(KEY_ORIGIN, null)
        val savedRoom = store.getString(KEY_ROOM, null)
        val savedPeer = store.getString(KEY_PEER, null)
        val savedSecretB64 = store.getString(KEY_DEVICE_SECRET, null)
        val savedOs = store.getString(KEY_OS, null)
        storedSeq = store.getLong(KEY_SEQ, 0L)

        val decodedSecret = savedSecretB64?.let {
            runCatching { RemoteCrypto.unb64(it) }.getOrNull()
        }?.takeIf { it.size == 32 }

        if (savedOrigin != null && savedRoom != null && savedPeer != null && decodedSecret != null) {
            origin = savedOrigin
            room = savedRoom
            peer = savedPeer
            deviceSecret = decodedSecret
            deviceKey = RemoteCrypto.key(decodedSecret, RemoteCrypto.DEVICE_INFO)
            _computerOs.value = savedOs
            setStatus(RemoteStatus.Idle)
        } else {
            setStatus(RemoteStatus.NotPaired)
        }
    }

    fun pair(link: PairLink, deviceName: String) {
        closeSocket(CLOSE_NORMAL)
        cancelTimers()

        val newPeer = RemoteProtocol.newPeerId()
        val newSecret = RemoteCrypto.randomBytes(32)
        val newKey = RemoteCrypto.key(newSecret, RemoteCrypto.DEVICE_INFO)
        pendingPairing = PendingPairing(
            link = link,
            peer = newPeer,
            deviceSecret = newSecret,
            deviceKey = newKey,
            deviceName = deviceName,
        )
        wantConnection = true
        reconnectAttempt = 0
        setStatus(RemoteStatus.Connecting)
        openSocket(RemoteProtocol.socketUrl(link.relayOrigin, link.room, newPeer))
    }

    fun connect() {
        val currentOrigin = origin ?: return
        val currentRoom = room ?: return
        val currentPeer = peer ?: return
        if (activeSocket != null) return

        wantConnection = true
        reconnectAttempt = 0
        setStatus(RemoteStatus.Connecting)
        openSocket(RemoteProtocol.socketUrl(currentOrigin, currentRoom, currentPeer))
    }

    fun disconnect() {
        wantConnection = false
        pendingPairing = null
        cancelTimers()
        closeSocket(CLOSE_NORMAL)
        setStatus(if (isPaired) RemoteStatus.Idle else RemoteStatus.NotPaired)
    }

    fun forget() {
        disconnect()
        prefs?.edit()?.clear()?.apply()
        origin = null
        room = null
        peer = null
        deviceSecret = null
        deviceKey = null
        storedSeq = 0L
        _nowPlaying.value = null
        _state.value = null
        _searchResults.value = emptyList()
        _computerOs.value = null
        setStatus(RemoteStatus.NotPaired)
    }

    fun play() = send { RemoteProtocol.action(it, "play") }
    fun pause() = send { RemoteProtocol.action(it, "pause") }
    fun toggle() = send { RemoteProtocol.action(it, "toggle") }
    fun next() = send { RemoteProtocol.action(it, "next") }
    fun previous() = send { RemoteProtocol.action(it, "previous") }
    fun seek(sec: Double) = send { RemoteProtocol.action(it, "seek", position = sec) }

    fun playQueueItem(videoId: String) = send { seq ->
        RemoteProtocol.command(
            seq,
            buildJsonObject {
                put("type", "playQueueItem")
                put("videoId", videoId)
            },
        )
    }

    fun removeQueueItem(index: Int, videoId: String) = send { seq ->
        RemoteProtocol.command(
            seq,
            buildJsonObject {
                put("type", "removeQueueItem")
                put("index", index)
                put("videoId", videoId)
            },
        )
    }

    fun playNextQueueItem(videoId: String) = send { seq ->
        RemoteProtocol.command(
            seq,
            buildJsonObject {
                put("type", "moveQueueItem")
                put("videoId", videoId)
                put("to", 0)
            },
        )
    }

    fun toggleShuffle() = send { seq ->
        RemoteProtocol.command(seq, buildJsonObject { put("type", "toggleShuffle") })
    }

    fun cycleRepeat() = send { seq ->
        RemoteProtocol.command(seq, buildJsonObject { put("type", "cycleRepeat") })
    }

    fun toggleMute() = send { seq ->
        RemoteProtocol.command(seq, buildJsonObject { put("type", "toggleMute") })
    }

    fun toggleLike() = send { seq ->
        RemoteProtocol.command(seq, buildJsonObject { put("type", "toggleLike") })
    }

    fun setVolume(volume: Int) = send { seq ->
        RemoteProtocol.command(
            seq,
            buildJsonObject {
                put("type", "setVolume")
                put("volume", volume.coerceIn(0, 100))
            },
        )
    }

    fun search(q: String) {
        val id = ++lastSearchId
        _searchResults.value = emptyList()
        if (q.isBlank()) return
        send { seq -> RemoteProtocol.search(seq, id, q) }
    }

    fun playTrack(r: RemoteSearchResult) = sendTrackCommand("playTrack", r)
    fun playNextTrack(r: RemoteSearchResult) = sendTrackCommand("playNextTrack", r)
    fun queueTrack(r: RemoteSearchResult) = sendTrackCommand("queueTrack", r)

    private fun sendTrackCommand(type: String, r: RemoteSearchResult) {
        runCatching {
            send { seq ->
                RemoteProtocol.trackCommand(seq, type, r.videoId, r.title, r.artist, r.thumbnailUrl)
            }
        }
    }

    private inline fun send(build: (Long) -> JsonObject) {
        val seq = RemoteProtocol.nextSeq(storedSeq, System.currentTimeMillis())
        storedSeq = seq
        prefs?.edit()?.putLong(KEY_SEQ, seq)?.apply()
        send(build(seq))
    }

    private fun send(json: JsonObject) {
        val socket = activeSocket ?: return
        val key = pendingPairing?.deviceKey ?: deviceKey ?: return
        val activePeer = pendingPairing?.peer ?: peer ?: return
        val type = json["type"]?.jsonPrimitive?.contentOrNull
        if (type == "cmd") {
            val cmd = json["cmd"]?.jsonObject
            val cmdKind = cmd?.get("type")?.jsonPrimitive?.contentOrNull
                ?: cmd?.get("action")?.jsonPrimitive?.contentOrNull
            Log.d(TAG, "send: cmd ($cmdKind)")
        } else {
            Log.d(TAG, "send: $type")
        }
        val frame = RemoteProtocol.messageFrame(key, activePeer, json)
        socket.send(frame)
    }

    private fun openSocket(url: String) {
        reconnectJob?.cancel()
        reconnectJob = null
        lastHeardMs = System.currentTimeMillis()
        val request = Request.Builder().url(url).build()
        var createdSocket: WebSocket? = null
        createdSocket = httpClient.newWebSocket(
            request,
            object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    scope.launch {
                        if (webSocket !== activeSocket) return@launch
                        Log.d(TAG, "socket open")
                        reconnectAttempt = 0
                        lastHeardMs = System.currentTimeMillis()
                        startHeartbeat()
                    }
                }

                override fun onMessage(webSocket: WebSocket, text: String) {
                    scope.launch {
                        if (webSocket !== activeSocket) return@launch
                        lastHeardMs = System.currentTimeMillis()
                        handleIncomingText(text)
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

    private fun handleIncomingText(text: String) {
        when (val frame = RemoteProtocol.parseFrame(text)) {
            null -> return
            is RemoteProtocol.Incoming.Host -> handleHostPresence(frame.online)
            is RemoteProtocol.Incoming.Sealed -> handleSealedFrame(frame.blob)
        }
    }

    private fun handleHostPresence(online: Boolean) {
        Log.d(TAG, if (online) "host online" else "host offline")
        if (!online) {
            setStatus(RemoteStatus.ComputerOffline)
            return
        }
        val pending = pendingPairing
        if (pending != null) {
            if (!pending.pairSent) {
                pending.pairSent = true
                val frame = RemoteProtocol.pairFrame(
                    pending.link.pairSecret,
                    pending.peer,
                    pending.deviceName,
                    pending.deviceSecret,
                )
                activeSocket?.send(frame)
                setStatus(RemoteStatus.AwaitingApproval)
                startPairTimeout()
            }
        } else if (isPaired) {
            setStatus(RemoteStatus.Connected)
            send { RemoteProtocol.hello(it) }
        }
    }

    private fun handleSealedFrame(blob: String) {
        val pending = pendingPairing
        val key = pending?.deviceKey ?: deviceKey ?: return
        val activePeer = pending?.peer ?: peer ?: return
        val plain = RemoteCrypto.open(key, "$activePeer|down", blob)
        if (plain == null) {
            Log.d(TAG, "could not open a message")
            return
        }
        val msgType = runCatching {
            (Json.parseToJsonElement(plain) as? JsonObject)?.get("type")?.jsonPrimitive?.contentOrNull
        }.getOrNull()
        Log.d(TAG, "recv: ${msgType ?: "unknown"}")
        when (val msg = RemoteProtocol.parseMessage(plain)) {
            is RemoteMessage.Paired -> {
                if (pending == null) return
                pairTimeoutJob?.cancel()
                pairTimeoutJob = null
                origin = pending.link.relayOrigin
                room = pending.link.room
                peer = pending.peer
                deviceSecret = pending.deviceSecret
                deviceKey = pending.deviceKey
                pendingPairing = null

                val os = pending.link.os
                prefs?.edit()?.apply {
                    putString(KEY_ORIGIN, origin)
                    putString(KEY_ROOM, room)
                    putString(KEY_PEER, peer)
                    putString(KEY_DEVICE_SECRET, RemoteCrypto.b64(pending.deviceSecret))
                    if (os != null) putString(KEY_OS, os) else remove(KEY_OS)
                    apply()
                }
                _computerOs.value = os
                setStatus(RemoteStatus.Connected)
                send { RemoteProtocol.hello(it) }
            }
            RemoteMessage.Denied -> {
                pairTimeoutJob?.cancel()
                pairTimeoutJob = null
                wantConnection = false
                pendingPairing = null
                cancelTimers()
                closeSocket(CLOSE_NORMAL)
                setStatus(RemoteStatus.Denied)
            }
            RemoteMessage.Revoked -> {
                forget()
                setStatus(RemoteStatus.Error("Your computer removed this phone."))
            }
            is RemoteMessage.NowPlaying -> {
                _nowPlaying.value = msg.data?.let { it to System.currentTimeMillis() }
            }
            is RemoteMessage.State -> {
                _state.value = msg.data
            }
            is RemoteMessage.Search -> {
                if (msg.id == lastSearchId) {
                    _searchResults.value = msg.results
                }
            }
            is RemoteMessage.Host -> {
                _computerOs.value = msg.os
                if (isPaired && msg.os != null) {
                    prefs?.edit()?.putString(KEY_OS, msg.os)?.apply()
                }
            }
            null -> Unit
        }
    }

    private fun handleSocketEnd(webSocket: WebSocket, code: Int?) {
        if (webSocket !== activeSocket) return
        Log.d(TAG, "socket closed: code=$code")
        activeSocket = null
        heartbeatJob?.cancel()
        heartbeatJob = null

        when (code) {
            CLOSE_REPLACED -> {
                wantConnection = false
                cancelTimers()
                setStatus(RemoteStatus.Error("Opened on another screen."))
                return
            }
            CLOSE_KICKED -> {
                forget()
                setStatus(RemoteStatus.Error("Your computer removed this phone."))
                return
            }
        }

        if (!wantConnection) return

        val url = currentSocketUrl() ?: return
        val delayMs = BACKOFF_MS[minOf(reconnectAttempt, BACKOFF_MS.lastIndex)]
        reconnectAttempt++
        if (_status.value == RemoteStatus.Connected) {
            setStatus(RemoteStatus.Connecting)
        }
        reconnectJob?.cancel()
        reconnectJob = scope.launch {
            delay(delayMs)
            if (wantConnection && activeSocket == null) {
                openSocket(url)
            }
        }
    }

    private fun currentSocketUrl(): String? {
        val pending = pendingPairing
        if (pending != null) {
            return RemoteProtocol.socketUrl(pending.link.relayOrigin, pending.link.room, pending.peer)
        }
        val currentOrigin = origin ?: return null
        val currentRoom = room ?: return null
        val currentPeer = peer ?: return null
        return RemoteProtocol.socketUrl(currentOrigin, currentRoom, currentPeer)
    }

    private fun startHeartbeat() {
        heartbeatJob?.cancel()
        heartbeatJob = scope.launch {
            while (isActive) {
                delay(PING_EVERY_MS)
                val socket = activeSocket ?: break
                if (System.currentTimeMillis() - lastHeardMs > SILENCE_LIMIT_MS) {
                    closeSocket(CLOSE_NORMAL)
                    if (wantConnection) {
                        reconnectAttempt = 0
                        currentSocketUrl()?.let(::openSocket)
                    }
                    break
                } else {
                    socket.send("ping")
                }
            }
        }
    }

    private fun startPairTimeout() {
        pairTimeoutJob?.cancel()
        pairTimeoutJob = scope.launch {
            delay(PAIR_TIMEOUT_MS)
            if (pendingPairing != null) {
                wantConnection = false
                pendingPairing = null
                cancelTimers()
                closeSocket(CLOSE_NORMAL)
                setStatus(RemoteStatus.Error("No answer from your computer. Show a new QR code and try again."))
            }
        }
    }

    private fun setStatus(next: RemoteStatus) {
        if (_status.value == next) return
        _status.value = next
        val label = if (next is RemoteStatus.Error) "Error: ${next.message}" else next::class.simpleName
        Log.d(TAG, "status -> $label")
    }

    private fun closeSocket(code: Int) {
        val socket = activeSocket ?: return
        activeSocket = null
        socket.close(code, null)
    }

    private fun cancelTimers() {
        heartbeatJob?.cancel()
        heartbeatJob = null
        reconnectJob?.cancel()
        reconnectJob = null
        pairTimeoutJob?.cancel()
        pairTimeoutJob = null
    }
}
