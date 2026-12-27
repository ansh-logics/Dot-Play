package com.anshbhatt.dotmusic.android.ui

private val W_PARAM = Regex("""^=w\d+-h\d+[^/]*$""")
private val S_PARAM = Regex("""^=s\d+[^/]*$""")

/** Asks Google's image host for a cover of about `px` pixels instead of the 800px default. Other hosts are returned unchanged. */
fun thumb(url: String?, px: Int): String? {
    if (url.isNullOrBlank()) return null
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
