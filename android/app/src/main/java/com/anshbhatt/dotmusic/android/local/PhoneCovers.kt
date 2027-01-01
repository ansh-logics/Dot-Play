package com.anshbhatt.dotmusic.android.local

import android.content.ContentUris
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.drawable.BitmapDrawable
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.util.Size
import coil.ImageLoader
import coil.decode.DataSource
import coil.fetch.DrawableResult
import coil.fetch.FetchResult
import coil.fetch.Fetcher
import coil.request.Options
import coil.size.Dimension
import kotlinx.coroutines.runInterruptible
import kotlin.math.max
import kotlin.math.min

/**
 * Finds the cover of a song that is a file on this phone. Its address is the file's own, so every
 * place that shows covers shows these too. Small ones come from the phone's own store of small
 * pictures; for a big one the picture inside the file is opened, because the phone's are only
 * half a screen wide. A file without any gets a drawn one, so that no player ever has a hole.
 */
internal class PhoneCovers private constructor(private val number: Long, private val options: Options) : Fetcher {

    override suspend fun fetch(): FetchResult = runInterruptible {
        val wanted = wanted(options)
        val small = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && wanted <= phonesOwn(options.context)
        val inFile = if (small) null else inFile(options.context, number, wanted)
        val picture = inFile?.picture
            ?: ofPhone(options.context, number, wanted)
            ?: PhoneCoverArt.draw(PhoneStore.here?.file(number)?.albumNumber ?: number, wanted)
        val ready = if (options.config == Bitmap.Config.HARDWARE) picture.copy(Bitmap.Config.HARDWARE, false) ?: picture else picture
        DrawableResult(
            drawable = BitmapDrawable(options.context.resources, ready),
            // Whether asking for a bigger one would bring a better one.
            isSampled = wanted < BIGGEST && inFile?.isWhole != true,
            dataSource = DataSource.DISK,
        )
    }

    private class InFile(val picture: Bitmap, val isWhole: Boolean)

    private fun inFile(context: Context, number: Long, wanted: Int): InFile? {
        val bytes = MediaMetadataRetriever().let { file ->
            try {
                file.setDataSource(context, Uri.parse(PhoneId.address(number)))
                file.embeddedPicture
            } catch (_: RuntimeException) {
                // Gone, not allowed, or not something this phone can read.
                null
            } finally {
                runCatching { file.release() }
            }
        } ?: return null
        val shape = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, shape)
        val side = min(shape.outWidth, shape.outHeight)
        if (side <= 0) return null
        val whole = side <= wanted
        val how = BitmapFactory.Options()
        if (!whole) {
            // Halved while it is read as often as possible, then brought to the exact size.
            how.inSampleSize = Integer.highestOneBit(max(1, side / wanted))
            how.inScaled = true
            how.inDensity = side / how.inSampleSize
            how.inTargetDensity = wanted
        }
        val picture = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, how) ?: return null
        picture.density = Bitmap.DENSITY_NONE
        return InFile(picture, whole)
    }

    /** The picture the phone keeps for the song: from the file, or one that lies next to it in the folder. */
    private fun ofPhone(context: Context, number: Long, wanted: Int): Bitmap? = try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            context.contentResolver.loadThumbnail(Uri.parse(PhoneId.address(number)), Size(wanted, wanted), null)
        } else {
            PhoneStore.here?.file(number)?.albumNumber?.let { album ->
                context.contentResolver.openInputStream(ContentUris.withAppendedId(OldAlbumArt, album))?.use(BitmapFactory::decodeStream)
            }
        }
    } catch (_: Exception) {
        null
    }

    class Factory : Fetcher.Factory<Uri> {
        override fun create(data: Uri, options: Options, imageLoader: ImageLoader): Fetcher? =
            if (data.scheme == "content") PhoneId.addressNumber(data.toString())?.let { PhoneCovers(it, options) } else null
    }

    companion object {
        /** No player shows a cover bigger than this. */
        private const val BIGGEST = 1200
        private val OldAlbumArt = Uri.parse("content://media/external/audio/albumart")

        private fun wanted(options: Options): Int {
            val width = (options.size.width as? Dimension.Pixels)?.px
            val height = (options.size.height as? Dimension.Pixels)?.px
            return (listOfNotNull(width, height).maxOrNull() ?: BIGGEST).coerceIn(32, BIGGEST)
        }

        /** How wide the pictures are that Android itself keeps for songs. */
        private fun phonesOwn(context: Context): Int = context.resources.displayMetrics.let { min(it.widthPixels, it.heightPixels) } / 2
    }
}
