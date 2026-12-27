package com.anshbhatt.dotmusic.android.playback

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.annotation.OptIn
import androidx.core.graphics.drawable.toBitmap
import androidx.media3.common.util.BitmapLoader
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import com.anshbhatt.dotmusic.android.ui.thumb
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.guava.future
import java.io.ByteArrayOutputStream
import java.io.IOException

/**
 * Covers for the notification, the lock screen and the phone's media card. They come from the
 * same cache as the covers in the app, so they show at once and without a connection too.
 */
@OptIn(UnstableApi::class)
internal class CoverLoader(context: Context) : BitmapLoader {
    private val app = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun supportsMimeType(mimeType: String): Boolean = Util.isBitmapFactorySupportedMimeType(mimeType)

    override fun decodeBitmap(data: ByteArray): ListenableFuture<Bitmap> = scope.future { load(data) }

    // The same address the player asks for: usually the picture is already here.
    override fun loadBitmap(uri: Uri): ListenableFuture<Bitmap> = scope.future { load(address(uri.toString())) }

    /** The cover as a small file, for a card that is shown while the app isn't running. */
    suspend fun file(url: String?): ByteArray? {
        val cover = runCatching { load(address(url ?: return null)) }.getOrNull() ?: return null
        return ByteArrayOutputStream().use { out ->
            Bitmap.createScaledBitmap(cover, CARD_PX, CARD_PX * cover.height / cover.width, true)
                .compress(Bitmap.CompressFormat.JPEG, 88, out)
            out.toByteArray()
        }
    }

    private fun address(url: String): String = thumb(url, COVER_PX) ?: url

    private suspend fun load(data: Any): Bitmap {
        val request = ImageRequest.Builder(app).data(data).size(COVER_PX).allowHardware(false).build()
        val result = app.imageLoader.execute(request) as? SuccessResult ?: throw IOException("No cover")
        return result.drawable.toBitmap()
    }

    private companion object {
        const val COVER_PX = 800
        const val CARD_PX = 320
    }
}
