package com.anshbhatt.dotmusic.android.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import okhttp3.Request

data class AppRelease(
    val version: String,
    val tag: String,
    val pageUrl: String,
    val apkUrl: String?,
    val notes: String,
)

object AppUpdate {
    const val REPO = "ansh-logics/Dot-Play"
    const val TAG_PREFIX = "android-v"

    /** Pure: parse the GitHub releases JSON array (as returned by GET /repos/{REPO}/releases) and return the newest
     *  non-draft release whose tag starts with TAG_PREFIX (pre-releases count — this is a beta), or null.
     *  version = tag without the prefix. apkUrl = browser_download_url of the first asset whose name ends with ".apk".
     *  pageUrl = html_url. notes = body (first 600 chars). Newest = highest version by compareVersions, not list order. */
    fun pickLatest(json: String): AppRelease? {
        val root = runCatching { Json.parseToJsonElement(json) }.getOrNull() as? JsonArray ?: return null
        var best: AppRelease? = null
        for (element in root) {
            val obj = element as? JsonObject ?: continue
            val isDraft = (obj["draft"] as? JsonPrimitive)?.booleanOrNull ?: false
            if (isDraft) continue
            val tag = (obj["tag_name"] as? JsonPrimitive)?.contentOrNull ?: continue
            if (!tag.startsWith(TAG_PREFIX)) continue
            val version = tag.removePrefix(TAG_PREFIX)
            val pageUrl = (obj["html_url"] as? JsonPrimitive)?.contentOrNull ?: ""
            val notes = ((obj["body"] as? JsonPrimitive)?.contentOrNull ?: "").take(600)
            val assets = obj["assets"] as? JsonArray
            val apkUrl = assets?.firstNotNullOfOrNull { assetEl ->
                val asset = assetEl as? JsonObject ?: return@firstNotNullOfOrNull null
                val name = (asset["name"] as? JsonPrimitive)?.contentOrNull ?: return@firstNotNullOfOrNull null
                if (!name.endsWith(".apk", ignoreCase = true)) return@firstNotNullOfOrNull null
                (asset["browser_download_url"] as? JsonPrimitive)?.contentOrNull
            }
            val candidate = AppRelease(
                version = version,
                tag = tag,
                pageUrl = pageUrl,
                apkUrl = apkUrl,
                notes = notes,
            )
            if (best == null || compareVersions(candidate.version, best.version) > 0) {
                best = candidate
            }
        }
        return best
    }

    /** Pure: compare dotted versions numerically ("0.1.10" > "0.1.9"); missing parts count as 0; a suffix after '-'
     *  is ignored ("0.2.0-beta" == "0.2.0"). Returns negative / 0 / positive. */
    fun compareVersions(a: String, b: String): Int {
        val partsA = a.substringBefore('-').trim().split('.')
        val partsB = b.substringBefore('-').trim().split('.')
        val len = maxOf(partsA.size, partsB.size)
        for (i in 0 until len) {
            val va = partsA.getOrNull(i)?.toIntOrNull() ?: 0
            val vb = partsB.getOrNull(i)?.toIntOrNull() ?: 0
            if (va != vb) return va.compareTo(vb)
        }
        return 0
    }

    /** Pure: true when [latest] is newer than [current]. */
    fun isNewer(latest: String, current: String): Boolean = compareVersions(latest, current) > 0

    /** Network: fetch https://api.github.com/repos/$REPO/releases?per_page=20 with header Accept: application/vnd.github+json
     *  and User-Agent "dotmusic-android", using the app's existing OkHttp client if one is exposed in data/Http.kt
     *  (read it), else a new OkHttpClient. Runs on Dispatchers.IO. Returns null on any error (never throws). */
    suspend fun fetchLatest(): AppRelease? = withContext(Dispatchers.IO) {
        try {
            val request = Request.Builder()
                .url("https://api.github.com/repos/$REPO/releases?per_page=20")
                .header("Accept", "application/vnd.github+json")
                .header("User-Agent", "dotmusic-android")
                .get()
                .build()
            Http.client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@withContext null
                pickLatest(response.body.string())
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            null
        }
    }
}
