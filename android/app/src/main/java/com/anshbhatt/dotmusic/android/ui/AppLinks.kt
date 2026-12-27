package com.anshbhatt.dotmusic.android.ui

import android.content.Context
import android.content.Intent
import com.anshbhatt.dotmusic.android.MainActivity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Ways into the app from outside it: the notification, the system's media card and our widgets
 * open straight on the player, holding the app's icon offers a few places (res/xml/shortcuts.xml).
 */
object AppLinks {
    private const val OPEN_PLAYER = "com.anshbhatt.dotmusic.android.OPEN_PLAYER"

    /** What holding the app's icon offers. */
    enum class Place(internal val action: String) {
        /** The player, with the last song going on. */
        PLAY("com.anshbhatt.dotmusic.android.PLAY"),
        SEARCH("com.anshbhatt.dotmusic.android.SEARCH"),
        LIBRARY("com.anshbhatt.dotmusic.android.LIBRARY"),
    }

    private val _playerWanted = MutableStateFlow(false)

    /** True from the moment something outside asked for the player until the screen has opened it. */
    val playerWanted: StateFlow<Boolean> = _playerWanted.asStateFlow()

    private val _placeWanted = MutableStateFlow<Place?>(null)

    /** Set from the moment one of the icon's places was chosen until the screen has gone there. */
    val placeWanted: StateFlow<Place?> = _placeWanted.asStateFlow()

    fun playerIntent(context: Context): Intent = Intent(context, MainActivity::class.java)
        .setAction(OPEN_PLAYER)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)

    /** Call with every intent the activity gets. */
    fun handle(intent: Intent?) {
        val action = intent?.action ?: return
        // Reopened from the recent apps: the phone sends along what the app was once opened with.
        if (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return
        if (action == OPEN_PLAYER) _playerWanted.value = true
        Place.entries.firstOrNull { it.action == action }?.let { _placeWanted.value = it }
    }

    /** The player is open: don't open it again when the screen comes back. */
    fun playerOpened() {
        _playerWanted.value = false
    }

    fun placeOpened() {
        _placeWanted.value = null
    }
}
