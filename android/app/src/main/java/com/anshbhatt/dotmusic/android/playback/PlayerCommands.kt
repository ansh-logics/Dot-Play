package com.anshbhatt.dotmusic.android.playback

import android.app.PendingIntent
import android.content.Context
import android.content.Intent

/**
 * Buttons that live outside the app (our widgets). They work whether or not the player is
 * running: if it isn't, it starts, takes up the saved queue and plays.
 */
object PlayerCommands {
    enum class Command(internal val action: String) {
        TOGGLE("com.anshbhatt.dotmusic.android.TOGGLE"),
        PREVIOUS("com.anshbhatt.dotmusic.android.PREVIOUS"),
        NEXT("com.anshbhatt.dotmusic.android.NEXT"),
    }

    /**
     * What a button sends. Only for buttons with something to play ([QueueStore.saved] has a
     * song); with an empty queue open the app instead.
     */
    fun pendingIntent(context: Context, command: Command): PendingIntent = PendingIntent.getForegroundService(
        context,
        command.ordinal,
        Intent(context, PlaybackService::class.java).setAction(command.action),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    internal fun from(intent: Intent?): Command? = Command.entries.firstOrNull { it.action == intent?.action }
}
