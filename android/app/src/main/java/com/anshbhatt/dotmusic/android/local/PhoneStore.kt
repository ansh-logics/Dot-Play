package com.anshbhatt.dotmusic.android.local

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import androidx.compose.runtime.Immutable
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

@Immutable
sealed interface PhoneState {
    /** Android lets the app see the music only once the person has said yes. */
    data object Closed : PhoneState
    data object Looking : PhoneState
    data object Failed : PhoneState
    data class Here(val library: PhoneLibrary) : PhoneState
}

/**
 * The music files on this phone. Nothing is read before someone looks at them or plays one, and
 * from then on the list follows the files: a song that is copied to the phone shows up by itself.
 */
@SuppressLint("StaticFieldLeak") // The application, which lives as long as this does.
object PhoneStore {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val asked = Channel<Unit>(Channel.CONFLATED)
    private val _state = MutableStateFlow<PhoneState>(PhoneState.Closed)
    val state: StateFlow<PhoneState> = _state.asStateFlow()

    internal var app: Context? = null
        private set

    /** Files have come or gone since they were last read. */
    @Volatile private var changed = false
    private var watching = false

    val permission: String
        get() = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) Manifest.permission.READ_MEDIA_AUDIO else Manifest.permission.READ_EXTERNAL_STORAGE

    val isAllowed: Boolean
        get() = app?.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    /** What is known of the music right now, without looking. */
    val here: PhoneLibrary? get() = (state.value as? PhoneState.Here)?.library

    fun init(context: Context) {
        if (app != null) return
        app = context.applicationContext
        PhoneLikes.init(context)
        scope.launch { for (once in asked) read() }
    }

    /** Looks for music if that is allowed and needed. Cheap: a page can call it whenever it is shown. */
    @Synchronized
    fun open(again: Boolean = false) {
        if (!isAllowed) {
            _state.value = PhoneState.Closed
            return
        }
        when (state.value) {
            is PhoneState.Here -> if (!again && !changed) return
            PhoneState.Looking -> return
            PhoneState.Closed, PhoneState.Failed -> _state.value = PhoneState.Looking
        }
        asked.trySend(Unit)
    }

    /** The music, read first if it hasn't been. Empty when the app may not see it. */
    suspend fun library(): PhoneLibrary {
        open()
        return (state.first { it != PhoneState.Looking } as? PhoneState.Here)?.library ?: PhoneLibrary.Empty
    }

    private fun read() {
        val context = app ?: return
        changed = false
        _state.value = try {
            watch(context)
            PhoneState.Here(PhoneLibrary(files(context)))
        } catch (_: SecurityException) {
            PhoneState.Closed
        } catch (_: Exception) {
            // What was found before is still better than nothing.
            here?.let { PhoneState.Here(it) } ?: PhoneState.Failed
        }
    }

    private fun watch(context: Context) {
        if (watching) return
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                if (changed) return
                changed = true
                // An album arrives one file at a time. When nobody is looking, the next look reads it.
                scope.launch {
                    delay(SETTLE_MS)
                    if (_state.subscriptionCount.value > 0) open()
                }
            }
        }
        context.contentResolver.registerContentObserver(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, true, observer)
        watching = true
    }

    private fun files(context: Context): List<PhoneFile> {
        val hasPath = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
        val hasAlbumArtist = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
        @Suppress("DEPRECATION") // Only read on phones that have nothing newer.
        val path = if (hasPath) MediaStore.Audio.Media.RELATIVE_PATH else MediaStore.Audio.Media.DATA
        val columns = listOfNotNull(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.ALBUM,
            MediaStore.Audio.Media.ALBUM_ID,
            MediaStore.Audio.Media.TRACK,
            MediaStore.Audio.Media.YEAR,
            MediaStore.Audio.Media.DURATION,
            MediaStore.Audio.Media.DATE_ADDED,
            MediaStore.Audio.Media.DISPLAY_NAME,
            path,
            if (hasAlbumArtist) MediaStore.Audio.Media.ALBUM_ARTIST else null,
        )
        val query = context.contentResolver.query(
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
            columns.toTypedArray(),
            "${MediaStore.Audio.Media.IS_MUSIC} != 0",
            null,
            null,
        ) ?: error("The phone's list of media didn't answer")
        return query.use { rows ->
            val at = columns.associateWith(rows::getColumnIndexOrThrow)
            fun text(column: String): String = at[column]?.let(rows::getString).orEmpty()
            fun number(column: String): Long = rows.getLong(at.getValue(column))
            buildList(rows.count) {
                while (rows.moveToNext()) {
                    val name = text(MediaStore.Audio.Media.DISPLAY_NAME)
                    add(
                        PhoneFile(
                            number = number(MediaStore.Audio.Media._ID),
                            title = text(MediaStore.Audio.Media.TITLE),
                            artist = text(MediaStore.Audio.Media.ARTIST),
                            album = text(MediaStore.Audio.Media.ALBUM),
                            albumNumber = number(MediaStore.Audio.Media.ALBUM_ID),
                            albumArtist = if (hasAlbumArtist) text(MediaStore.Audio.Media.ALBUM_ARTIST) else "",
                            track = number(MediaStore.Audio.Media.TRACK).toInt(),
                            year = number(MediaStore.Audio.Media.YEAR).toInt(),
                            durationMs = number(MediaStore.Audio.Media.DURATION),
                            added = number(MediaStore.Audio.Media.DATE_ADDED),
                            fileName = name,
                            folder = if (hasPath) text(path) else text(path).removeSuffix(name),
                        ),
                    )
                }
            }
        }
    }

    private const val SETTLE_MS = 1_200L
}
