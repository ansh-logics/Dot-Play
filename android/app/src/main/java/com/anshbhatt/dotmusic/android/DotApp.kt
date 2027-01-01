package com.anshbhatt.dotmusic.android

import android.app.Application
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import coil.ImageLoader
import coil.ImageLoaderFactory
import com.anshbhatt.dotmusic.android.auth.AuthStore
import com.anshbhatt.dotmusic.android.local.PhoneCovers
import com.anshbhatt.dotmusic.android.local.PhoneStore
import com.anshbhatt.dotmusic.android.data.innertube.InnerTubeXResolver
import com.anshbhatt.dotmusic.android.data.innertube.StreamResolver
import com.anshbhatt.dotmusic.android.data.innertube.YouTubeSession
import com.anshbhatt.dotmusic.android.playback.AudioCache
import com.anshbhatt.dotmusic.android.ui.VideoFrames

class DotApp : Application(), ImageLoaderFactory {
    lateinit var authStore: AuthStore
        private set

    @OptIn(UnstableApi::class)
    override fun onCreate() {
        super.onCreate()
        PhoneStore.init(this)
        authStore = AuthStore(this)
        if (authStore.isSignedIn) {
            YouTubeSession.adoptSession(
                cookie = authStore.cookie,
                pageId = authStore.pageId,
                dataSyncId = authStore.dataSyncId,
                authUser = authStore.authUser,
                clientVersion = authStore.clientVersion,
            )
        }
        StreamResolver.premiumAudio = { authStore.premiumAudio }
        StreamResolver.ensureNewPipeInitialized()
        AudioCache.init(this)
        InnerTubeXResolver.init(this)
    }

    override fun newImageLoader(): ImageLoader = ImageLoader.Builder(this)
        .components {
            add(VideoFrames())
            add(PhoneCovers.Factory())
        }
        .crossfade(220)
        .build()
}
