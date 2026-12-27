package com.anshbhatt.dotmusic.android.data.scrobble

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.anshbhatt.dotmusic.android.BuildConfig
import com.anshbhatt.dotmusic.android.data.Song
import kotlinx.coroutines.CancellationException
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
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

object Scrobbler {

    private const val PREFS_NAME = "dot_scrobble_secure"
    private const val KEY_USER = "lastfm_user"
    private const val KEY_SESSION = "lastfm_key"
    private const val QUEUE_FILE_NAME = "scrobble_queue.json"
    private const val INITIAL_FLUSH_DELAY_MS = 20_000L
    private const val RETRY_INTERVAL_MS = 5 * 60_000L
    private const val AUTH_TIMEOUT_MS = 180_000L
    private const val AUTH_POLL_MS = 3_000L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val flushMutex = Mutex()
    private val queueLock = Any()

    private val _user = MutableStateFlow<String?>(null)
    val user: StateFlow<String?> = _user.asStateFlow()

    private val _pending = MutableStateFlow(0)
    val pending: StateFlow<Int> = _pending.asStateFlow()

    private val _connecting = MutableStateFlow(false)
    val connecting: StateFlow<Boolean> = _connecting.asStateFlow()

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 16)
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    val available: Boolean
        get() = BuildConfig.LASTFM_API_KEY.isNotBlank() && BuildConfig.LASTFM_API_SECRET.isNotBlank()

    private var initialized = false
    private var prefs: SharedPreferences? = null
    private var queueFile: File? = null
    private var queueLoaded = false
    private var queue: List<Pending> = emptyList()

    private var connectJob: Job? = null
    @Volatile
    private var connectAttempt = 0L

    private val tracker = ListenTracker()
    private var playVideoId: String? = null
    private var playStartedAt: Double? = null
    private var playNowPlaying = false
    private var playScrobbled = false

    @Synchronized
    fun init(context: Context) {
        if (initialized) return
        initialized = true
        val appContext = context.applicationContext
        prefs = openEncryptedPrefs(appContext)
        queueFile = File(appContext.filesDir, QUEUE_FILE_NAME)

        val savedUser = prefs?.getString(KEY_USER, null)?.takeIf { it.isNotBlank() }
        val savedKey = prefs?.getString(KEY_SESSION, null)?.takeIf { it.isNotBlank() }
        _user.value = if (savedUser != null && savedKey != null) savedUser else null

        synchronized(queueLock) {
            ensureQueueLoadedLocked()
        }

        scope.launch {
            delay(INITIAL_FLUSH_DELAY_MS)
            while (isActive) {
                if (_pending.value > 0) {
                    flush()
                }
                delay(RETRY_INTERVAL_MS)
            }
        }
    }

    fun connect(openUrl: (String) -> Unit) {
        if (!available) {
            emitMessage("Last.fm isn't set up in this build.")
            return
        }
        val attempt = ++connectAttempt
        connectJob?.cancel()
        _connecting.value = true

        connectJob = scope.launch {
            try {
                val apiKey = BuildConfig.LASTFM_API_KEY
                val secret = BuildConfig.LASTFM_API_SECRET
                val token = LastFm.getToken(apiKey, secret)
                if (attempt != connectAttempt) return@launch

                withContext(Dispatchers.Main) {
                    openUrl(LastFm.authUrl(apiKey, token))
                }

                val deadline = System.currentTimeMillis() + AUTH_TIMEOUT_MS
                while (System.currentTimeMillis() < deadline) {
                    delay(AUTH_POLL_MS)
                    if (attempt != connectAttempt) return@launch

                    val session = LastFm.getSession(apiKey, secret, token)
                    if (session != null) {
                        if (attempt != connectAttempt) return@launch
                        saveCredentials(session)
                        _user.value = session.username
                        emitMessage("Connected to Last.fm as ${session.username}")
                        flush()
                        return@launch
                    }
                }

                if (attempt == connectAttempt) {
                    emitMessage("Last.fm wasn't approved in time. Try again.")
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                if (attempt == connectAttempt) {
                    emitMessage("Couldn't connect to Last.fm. Try again.")
                }
            } finally {
                if (attempt == connectAttempt) {
                    _connecting.value = false
                }
            }
        }
    }

    fun cancelConnect() {
        connectAttempt++
        connectJob?.cancel()
        connectJob = null
        _connecting.value = false
    }

    fun disconnect() {
        clearCredentials()
        _user.value = null
        _pending.value = 0
        scope.launch {
            clearQueueAndSave()
        }
        emitMessage("Disconnected from Last.fm")
    }

    fun onPlayback(song: Song?, positionSec: Double, playing: Boolean) {
        if (!available || _user.value == null || song == null || song.videoId.isBlank()) return

        if (song.videoId != playVideoId) {
            playVideoId = song.videoId
            playStartedAt = null
            playNowPlaying = false
            playScrobbled = false
            tracker.reset()
        }

        if (tracker.update(positionSec, playing)) {
            playStartedAt = null
            playNowPlaying = false
            playScrobbled = false
            return
        }

        if (!playing) return

        val startedAt = playStartedAt
            ?: (System.currentTimeMillis() / 1000.0 - positionSec).also { playStartedAt = it }
        val durationSec = song.durationSec.toDouble()

        if (!playNowPlaying) {
            playNowPlaying = true
            val listen = Scrobble.buildListen(
                title = song.title,
                artist = song.artist,
                durationSec = durationSec,
                startedAt = startedAt,
                videoId = song.videoId,
            )
            if (listen.isValid()) {
                scope.launch {
                    val sk = sessionKey() ?: return@launch
                    val result = LastFm.nowPlaying(
                        BuildConfig.LASTFM_API_KEY,
                        BuildConfig.LASTFM_API_SECRET,
                        sk,
                        listen,
                    )
                    if (result == LastFmResult.SIGNED_OUT) {
                        clearCredentials()
                        _user.value = null
                    }
                }
            }
        }

        val threshold = Scrobble.threshold(durationSec)
        if (!playScrobbled && threshold != null && tracker.heard >= threshold) {
            playScrobbled = true
            val listen = Scrobble.buildListen(
                title = song.title,
                artist = song.artist,
                durationSec = durationSec,
                startedAt = startedAt,
                videoId = song.videoId,
            )
            if (listen.isValid()) {
                scope.launch {
                    enqueueAndSave(Pending(listen = listen, lastfm = true))
                    flush()
                }
            }
        }
    }

    private suspend fun flush() {
        flushMutex.withLock {
            while (available) {
                val sk = sessionKey() ?: break
                val batch = synchronized(queueLock) {
                    ensureQueueLoadedLocked()
                    Scrobble.batch(queue)
                }
                if (batch.isEmpty()) break

                when (LastFm.scrobble(BuildConfig.LASTFM_API_KEY, BuildConfig.LASTFM_API_SECRET, sk, batch)) {
                    LastFmResult.OK, LastFmResult.REJECTED -> markSentAndSave(batch)
                    LastFmResult.RETRY -> break
                    LastFmResult.SIGNED_OUT -> {
                        clearCredentials()
                        _user.value = null
                        clearQueueAndSave()
                        emitMessage("Last.fm signed you out. Connect again in Settings.")
                        break
                    }
                }
            }
        }
    }

    private fun enqueueAndSave(item: Pending) {
        synchronized(queueLock) {
            ensureQueueLoadedLocked()
            val next = Scrobble.enqueue(queue, item)
            if (next != queue) {
                queue = next
                saveQueueLocked()
            }
            _pending.value = queue.size
        }
    }

    private fun markSentAndSave(sent: List<Listen>) {
        synchronized(queueLock) {
            ensureQueueLoadedLocked()
            val next = Scrobble.markSent(queue, sent)
            if (next != queue) {
                queue = next
                saveQueueLocked()
            }
            _pending.value = queue.size
        }
    }

    private fun clearQueueAndSave() {
        synchronized(queueLock) {
            queueLoaded = true
            if (queue.isNotEmpty()) {
                queue = emptyList()
                saveQueueLocked()
            } else {
                queueFile?.takeIf { it.exists() }?.let { saveQueueLocked() }
            }
            _pending.value = 0
        }
    }

    private fun ensureQueueLoadedLocked() {
        if (queueLoaded) return
        queueLoaded = true
        val file = queueFile ?: return
        val raw = runCatching { if (file.exists()) file.readText() else null }.getOrNull()
        queue = Scrobble.decodeQueue(raw)
        _pending.value = queue.size
    }

    private fun saveQueueLocked() {
        val file = queueFile ?: return
        runCatching {
            file.parentFile?.mkdirs()
            file.writeText(Scrobble.encodeQueue(queue))
        }
    }

    private fun sessionKey(): String? =
        prefs?.getString(KEY_SESSION, null)?.takeIf { it.isNotBlank() }

    private fun saveCredentials(session: LastFmSession) {
        prefs?.edit()
            ?.putString(KEY_USER, session.username)
            ?.putString(KEY_SESSION, session.key)
            ?.apply()
    }

    private fun clearCredentials() {
        prefs?.edit()
            ?.remove(KEY_USER)
            ?.remove(KEY_SESSION)
            ?.apply()
    }

    private fun emitMessage(text: String) {
        _messages.tryEmit(text)
    }

    @Suppress("DEPRECATION")
    private fun openEncryptedPrefs(context: Context): SharedPreferences =
        EncryptedSharedPreferences.create(
            context,
            PREFS_NAME,
            MasterKey.Builder(context).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build(),
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        )
}
