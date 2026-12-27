package com.anshbhatt.dotmusic.android.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

class RecentStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun load(): List<Song> {
        val raw = prefs.getString(KEY_SONGS, null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            val list = ArrayList<Song>(arr.length())
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                list.add(
                    Song(
                        videoId = o.optString("videoId"),
                        url = o.optString("url"),
                        title = o.optString("title"),
                        artist = o.optString("artist"),
                        durationSec = o.optLong("durationSec"),
                        thumbnail = if (o.has("thumbnail") && !o.isNull("thumbnail")) {
                            o.getString("thumbnail")
                        } else {
                            null
                        },
                    )
                )
            }
            list
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun add(song: Song): List<Song> {
        val current = load().filterNot { it.videoId == song.videoId }
        val updated = (listOf(song) + current).take(MAX)
        val arr = JSONArray()
        for (item in updated) {
            val obj = JSONObject().apply {
                put("videoId", item.videoId)
                put("url", item.url)
                put("title", item.title)
                put("artist", item.artist)
                put("durationSec", item.durationSec)
                if (item.thumbnail != null) {
                    put("thumbnail", item.thumbnail)
                }
            }
            arr.put(obj)
        }
        prefs.edit().putString(KEY_SONGS, arr.toString()).apply()
        return updated
    }

    private companion object {
        const val PREFS_NAME = "dot_recent"
        const val KEY_SONGS = "songs"
        const val MAX = 30
    }
}
