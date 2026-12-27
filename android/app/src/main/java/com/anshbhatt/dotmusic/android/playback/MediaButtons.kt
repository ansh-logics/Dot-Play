package com.anshbhatt.dotmusic.android.playback

import android.content.Context
import android.content.Intent
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaButtonReceiver

/**
 * Lets a headset button or the phone's media card start the music again after the app was closed.
 * Android ends an app that is started this way and then plays nothing, so it only starts when
 * there is a song to go on with.
 */
@OptIn(UnstableApi::class)
class MediaButtons : MediaButtonReceiver() {
    override fun shouldStartForegroundService(context: Context, intent: Intent): Boolean =
        QueueStore.saved(context).session.current != null
}
