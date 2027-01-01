package com.anshbhatt.dotmusic.android.ui

private val W_PARAM = Regex("""^=w\d+-h\d+[^/]*$""")
private val S_PARAM = Regex("""^=s\d+[^/]*$""")

/** Pixels of the finer cover the player shows once it is at rest: enough for the width of any phone, and still a small download. */
internal const val FINE_COVER = 1400

/** The same for a cover that is as high as the screen. */
internal const val FINEST_COVER = 2048

private val FRAME = Regex("""^https?://i\.ytimg\.com/vi(?:_webp)?/([A-Za-z0-9_-]{11})/([a-z0-9]+)[^/]*$""")

/** The still pictures of a video, the largest first. Only the last is there for every video. */
private val FRAMES = listOf("maxresdefault", "hq720", "sddefault", "hqdefault")

/** Up to this size the small picture of a video will do. It has no black bars, as the ones of middling size have. */
private const val SMALL_FRAME = 240

private fun frame(videoId: String, name: String) = "https://i.ytimg.com/vi/$videoId/$name.jpg"

/** The next smaller picture of the same video, null if [url] isn't one or is the last. */
internal fun smallerFrame(url: String): String? {
    val (videoId, name) = FRAME.find(url)?.destructured ?: return null
    val at = FRAMES.indexOf(name)
    return if (at < 0) null else FRAMES.getOrNull(at + 1)?.let { frame(videoId, it) }
}

/**
 * Asks for a cover of about `px` pixels: Google's image host makes it in that size, and of a video's still pictures the
 * right one is taken (see [VideoFrames] for videos that miss the large one). Other addresses are returned unchanged.
 */
fun thumb(url: String?, px: Int): String? {
    if (url.isNullOrBlank()) return null
    FRAME.find(url)?.let { return frame(it.groupValues[1], if (px > SMALL_FRAME) FRAMES.first() else "mqdefault") }
    if (!url.contains("googleusercontent.com", ignoreCase = true) &&
        !url.contains("ggpht.com", ignoreCase = true)
    ) {
        return url
    }
    val wIdx = url.lastIndexOf("=w")
    val sIdx = url.lastIndexOf("=s")
    val idx = maxOf(wIdx, sIdx)
    if (idx < 0) return url
    val tail = url.substring(idx)
    if ('/' in tail) return url
    return when {
        idx == wIdx && W_PARAM.matches(tail) -> url.substring(0, idx) + "=w$px-h$px-l90-rj"
        idx == sIdx && S_PARAM.matches(tail) -> url.substring(0, idx) + "=s$px-l90-rj"
        else -> url
    }
}
