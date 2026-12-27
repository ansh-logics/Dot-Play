package com.anshbhatt.dotmusic.android.data

import java.util.concurrent.ConcurrentHashMap

/**
 * A song only carries its artist's name, so tapping the name finds the artist's page id by
 * searching YouTube Music's artists for the first credited name. Found ids are kept for the session.
 */
object ArtistLookup {
    private val cache = ConcurrentHashMap<String, String>()
    private val splitter = Regex("\\s*(?:,|&|\\s+x\\s+|\\s+feat\\.?\\s+|\\s+ft\\.?\\s+|\\s+and\\s+)\\s*", RegexOption.IGNORE_CASE)

    /** "Farak , 10A & Saswat Balan" -> "Farak"; "Dua Lipa feat. DaBaby" -> "Dua Lipa". */
    internal fun primaryArtist(name: String): String = name.split(splitter).first().trim()

    /**
     * Splits a credit line into names and the separators between them, in order, so each name can
     * be its own link: "A, B & C" -> [A, ", ", B, " & ", C]. The flag marks names.
     */
    fun creditParts(text: String): List<Pair<String, Boolean>> {
        val parts = mutableListOf<Pair<String, Boolean>>()
        var last = 0
        for (m in splitter.findAll(text)) {
            if (m.range.first > last) parts += text.substring(last, m.range.first) to true
            parts += m.value to false
            last = m.range.last + 1
        }
        if (last < text.length) parts += text.substring(last) to true
        return parts.map { (t, isName) -> t to (isName && t.isNotBlank()) }
    }

    suspend fun find(name: String): String? {
        val primary = primaryArtist(name)
        if (primary.isEmpty()) return null
        val key = primary.lowercase()
        cache[key]?.let { return it }
        val artists = runCatching { Search.search(primary, SearchFilter.ARTISTS).artists }.getOrDefault(emptyList())
        val pick = artists.firstOrNull { it.title.equals(primary, ignoreCase = true) } ?: artists.firstOrNull()
        return pick?.id?.also { cache[key] = it }
    }
}
