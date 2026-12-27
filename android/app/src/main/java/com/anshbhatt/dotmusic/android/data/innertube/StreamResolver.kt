package com.anshbhatt.dotmusic.android.data.innertube

import android.os.SystemClock
import android.util.Log
import com.anshbhatt.dotmusic.android.data.Http
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.ConnectionPool
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.RequestBody.Companion.toRequestBody
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Request
import org.schabi.newpipe.extractor.downloader.Response
import org.schabi.newpipe.extractor.exceptions.AccountTerminatedException
import org.schabi.newpipe.extractor.exceptions.AgeRestrictedContentException
import org.schabi.newpipe.extractor.exceptions.GeographicRestrictionException
import org.schabi.newpipe.extractor.exceptions.PaidContentException
import org.schabi.newpipe.extractor.exceptions.PrivateContentException
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException
import org.schabi.newpipe.extractor.exceptions.SoundCloudGoPlusContentException
import org.schabi.newpipe.extractor.exceptions.UnsupportedContentInCountryException
import org.schabi.newpipe.extractor.exceptions.YoutubeMusicPremiumContentException
import org.schabi.newpipe.extractor.localization.Localization
import org.schabi.newpipe.extractor.stream.AudioStream
import org.schabi.newpipe.extractor.stream.DeliveryMethod
import org.schabi.newpipe.extractor.stream.StreamType
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * Resolves a YouTube videoId into a directly playable, verified audio URL:
 * 1. InnerTubeX (multi-client catalog + remote cipher + BotGuard PoToken)
 * 2. Real-byte range probe (> 1 MiB offset) using the minting client's headers
 * 3. NewPipeExtractor failsafe (watch-page extraction serialized behind a mutex)
 */
object StreamResolver {

    private const val TAG = "DotMusicStream"
    private const val INNERTUBEX_ATTEMPTS = 3
    private const val EXTRACTION_ATTEMPTS = 3
    private const val EXTRACTION_RETRY_MS = 1000L
    private const val EXTRACTOR_TIMEOUT_SECONDS = 5L
    private const val PING_INTERVAL_SECONDS = 5L
    private const val PROBE_TIMEOUT_SECONDS = 6L
    private const val AUTH_BOUNDARY_BYTES = 1024L * 1024
    private const val PROBE_READ_BYTES = 16L * 1024
    private const val URL_TTL_MS = 20 * 60 * 1000L
    private const val UNPLAYABLE_TTL_MS = 10 * 60 * 1000L
    private const val MAX_REMEMBERED = 32
    private const val NEXT_ENDPOINT = "/youtubei/v1/next"
    private const val EMPTY_NEXT_RESPONSE =
        """{"responseContext":{},"contents":{},"currentVideoEndpoint":{},"trackingParams":""}"""

    private val REFUSAL_CODES = setOf(403, 404, 410)

    @Volatile
    var premiumAudio: () -> Boolean = { false }

    fun forgetResolved() {
        recent.clear()
    }

    fun onSessionChanged() {
        InnerTubeXResolver.onSessionChanged()
        recent.clear()
        unplayable.clear()
    }

    class PermanentlyUnplayableException(reason: String) : IOException(reason)

    data class Stream(
        val url: String,
        val kbps: Int,
        val mimeType: String,
    )

    private class Resolved(val url: String, val at: Long)
    private class Verdict(val reason: String, val at: Long)

    private enum class Probe {
        OK,
        REFUSED,
        UNREACHABLE,
    }

    private val recent = ConcurrentHashMap<String, Resolved>()
    private val unplayable = ConcurrentHashMap<String, Verdict>()
    private val inFlight = ConcurrentHashMap<String, Deferred<Stream>>()
    private val resolverScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val extractionGate = Mutex()

    private val extractorClient by lazy {
        Http.client.newBuilder()
            .connectionPool(ConnectionPool(4, 30, TimeUnit.SECONDS))
            .pingInterval(PING_INTERVAL_SECONDS, TimeUnit.SECONDS)
            .callTimeout(EXTRACTOR_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .build()
    }

    val newPipeDownloader: Downloader = object : Downloader() {
        override fun execute(request: Request): Response {
            if (NEXT_ENDPOINT in request.url()) {
                return Response(200, "OK", emptyMap(), EMPTY_NEXT_RESPONSE, request.url())
            }
            val body = if (request.httpMethod() == "GET" || request.httpMethod() == "HEAD") {
                null
            } else {
                request.dataToSend()?.toRequestBody()
            }
            val builder = okhttp3.Request.Builder()
                .method(request.httpMethod(), body)
                .url(request.url())

            var hasUserAgent = false
            request.headers().forEach { (name, values) ->
                if (name.equals("User-Agent", ignoreCase = true) && values.isNotEmpty()) {
                    hasUserAgent = true
                }
                when {
                    values.size > 1 -> {
                        builder.removeHeader(name)
                        values.forEach { builder.addHeader(name, it) }
                    }
                    values.size == 1 -> builder.header(name, values[0])
                }
            }
            if (!hasUserAgent) {
                builder.header(
                    "User-Agent",
                    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
                        "(KHTML, like Gecko) Chrome/141.0.0.0 Safari/537.36",
                )
            }

            val response = extractorClient.newCall(builder.build()).execute()
            if (response.code == 429) {
                response.close()
                throw ReCaptchaException("reCaptcha Challenge requested", request.url())
            }
            return Response(
                response.code,
                response.message,
                response.headers.toMultimap(),
                response.body.string(),
                response.request.url.toString(),
            )
        }
    }

    private val init by lazy {
        NewPipe.init(newPipeDownloader, Localization("en", "US"))
    }

    private val prober by lazy {
        Http.client.newBuilder()
            .callTimeout(PROBE_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .build()
    }

    fun ensureNewPipeInitialized() {
        init
    }

    suspend fun resolve(videoId: String): String {
        init

        recent[videoId]
            ?.takeIf { SystemClock.elapsedRealtime() - it.at < URL_TTL_MS }
            ?.let { return it.url }

        unplayableReason(videoId)?.let { throw PermanentlyUnplayableException(it) }

        val stream = coalescedResolve(videoId)
        remember(videoId, stream.url)
        return stream.url
    }

    fun mediaHeadersFor(url: String): Map<String, String> =
        InnerTubeXResolver.headersFor(url) ?: PlayerClient.forStreamUrl(url).mediaHeaders()

    fun onPlaybackRefused(url: String, responseCode: Int) {
        if (responseCode !in REFUSAL_CODES) return
        if (url.toHttpUrlOrNull()?.host?.endsWith("googlevideo.com") != true) return
        val videoId = InnerTubeXResolver.onRefused(url)
            ?: recent.entries.firstOrNull { it.value.url == url }?.key
            ?: return
        recent.remove(videoId)
    }

    fun isLiveUrl(url: String): Boolean {
        val parsed = url.toHttpUrlOrNull() ?: return false
        return parsed.queryParameter("live") == "1" ||
            parsed.queryParameter("source") == "yt_live_broadcast"
    }

    private suspend fun coalescedResolve(videoId: String): Stream {
        inFlight[videoId]?.let { return it.await() }
        val walk = resolverScope.async(start = CoroutineStart.LAZY) {
            resolveUncached(videoId)
        }
        val running = inFlight.putIfAbsent(videoId, walk)
        if (running != null) {
            walk.cancel()
            return running.await()
        }
        walk.invokeOnCompletion { inFlight.remove(videoId, walk) }
        walk.start()
        return walk.await()
    }

    private suspend fun resolveUncached(videoId: String): Stream {
        val start = SystemClock.elapsedRealtime()
        val stream = try {
            innerTubeXStream(videoId)
                ?.let { found ->
                    if (!isLiveUrl(found.url)) found
                    else liveHlsStream(videoId) ?: found
                }
                ?: run {
                    Log.w(TAG, "InnerTubeX found no usable stream for $videoId; falling back to NewPipe")
                    newPipeStream(videoId)
                }
        } catch (e: CancellationException) {
            throw e
        } catch (e: LinkageError) {
            throw IOException("Stream resolution cannot run on this device: $e", e)
        } catch (e: Exception) {
            Log.w(TAG, "resolve failed for $videoId after ${SystemClock.elapsedRealtime() - start}ms", e)
            permanentReason(e)?.let { reason ->
                rememberUnplayable(videoId, reason)
                throw PermanentlyUnplayableException(reason)
            }
            throw e
        }
        Log.d(TAG, "Resolved $videoId in ${SystemClock.elapsedRealtime() - start}ms")
        return stream
    }

    private suspend fun innerTubeXStream(videoId: String): Stream? {
        val skip = mutableSetOf<String>()
        repeat(INNERTUBEX_ATTEMPTS) {
            val found = try {
                InnerTubeXResolver.extract(videoId, skip, premiumAudio())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "InnerTubeX failed for $videoId: ${e.javaClass.simpleName}: ${e.message}")
                return null
            } ?: return null

            val verdict = probe(found.url)
            if (verdict == Probe.OK) {
                Log.d(TAG, "Resolved $videoId via InnerTubeX ${found.profileId} @ ${found.kbps}kbps")
                return Stream(found.url, found.kbps, found.mimeType)
            }
            Log.w(TAG, "InnerTubeX ${found.profileId} failed probe for $videoId: $verdict")
            skip += found.profileId
        }
        return null
    }

    private fun probe(url: String): Probe {
        val length = url.toHttpUrlOrNull()?.queryParameter("clen")?.toLongOrNull()
        val start = if (length != null && length > AUTH_BOUNDARY_BYTES + PROBE_READ_BYTES) {
            AUTH_BOUNDARY_BYTES
        } else {
            0L
        }
        val window = PlayerClient.rangeBytesFor(url)
        val range = when {
            window != Long.MAX_VALUE -> "bytes=$start-${minOf(start + window, length ?: Long.MAX_VALUE) - 1}"
            length != null -> "bytes=$start-${length - 1}"
            else -> "bytes=$start-"
        }
        val builder = okhttp3.Request.Builder()
            .url(url)
            .header("Range", range)
        mediaHeadersFor(url).forEach { (name, value) -> builder.header(name, value) }

        return try {
            prober.newCall(builder.build()).execute().use { response ->
                val contentType = response.header("Content-Type")
                val verdict = when {
                    response.code in REFUSAL_CODES -> Probe.REFUSED
                    response.code !in 200..299 && response.code != 416 -> Probe.UNREACHABLE
                    contentType?.startsWith("audio/") != true -> Probe.REFUSED
                    !response.body.source().request(PROBE_READ_BYTES) -> Probe.UNREACHABLE
                    else -> Probe.OK
                }
                if (verdict != Probe.OK) {
                    Log.w(TAG, "probe $verdict: HTTP ${response.code} type=$contentType range=$range")
                }
                verdict
            }
        } catch (e: Exception) {
            Log.w(TAG, "probe failed: ${e.message}")
            Probe.UNREACHABLE
        }
    }

    private suspend fun newPipeStream(videoId: String): Stream {
        var failure: Exception? = null
        repeat(EXTRACTION_ATTEMPTS) { attempt ->
            if (attempt > 0) delay(EXTRACTION_RETRY_MS * attempt)
            try {
                return extractNewPipeStream(videoId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: LinkageError) {
                throw IOException("Extractor cannot run on this device: $e", e)
            } catch (e: Exception) {
                permanentReason(e)?.let { throw e }
                Log.w(TAG, "NewPipe attempt ${attempt + 1} failed for $videoId: ${e.message}")
                failure = e
            }
        }
        throw failure ?: IllegalStateException("Track unavailable: no audio streams")
    }

    private suspend fun extractNewPipeStream(videoId: String): Stream = extractionGate.withLock {
        withContext(Dispatchers.IO) {
            val extractor = ServiceList.YouTube.getStreamExtractor(
                "https://www.youtube.com/watch?v=$videoId",
            )
            extractor.fetchPage()
            val candidates: List<AudioStream> = extractor.audioStreams
                .filter {
                    !it.content.isNullOrBlank() &&
                        it.deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP
                }
            val best = candidates.maxByOrNull { it.averageBitrate }
                ?: error("Track unavailable: no audio streams")
            Stream(
                url = best.content,
                kbps = best.averageBitrate,
                mimeType = best.format?.mimeType.orEmpty(),
            )
        }
    }

    private suspend fun liveHlsStream(videoId: String): Stream? = try {
        extractionGate.withLock {
            withContext(Dispatchers.IO) {
                val extractor = ServiceList.YouTube.getStreamExtractor(
                    "https://www.youtube.com/watch?v=$videoId",
                )
                extractor.fetchPage()
                val live = extractor.streamType == StreamType.LIVE_STREAM ||
                    extractor.streamType == StreamType.AUDIO_LIVE_STREAM
                extractor.hlsUrl.takeIf { live && it.isNotBlank() }?.let {
                    Stream(url = it, kbps = 0, mimeType = "application/x-mpegURL")
                }
            }
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w(TAG, "live HLS lookup failed for $videoId: ${e.message}")
        null
    }

    private fun permanentReason(e: Throwable): String? = when (e) {
        is PermanentlyUnplayableException -> e.message ?: "This track cannot be played"
        is AgeRestrictedContentException ->
            if (YouTubeSession.cookie == null) {
                "This track is age-restricted. Sign in to YouTube to play it."
            } else {
                "YouTube will not serve this age-restricted track to this app."
            }
        is GeographicRestrictionException -> "This track isn't available in your country"
        is UnsupportedContentInCountryException -> "This track isn't available in your country"
        is PaidContentException -> "This track is paid content"
        is YoutubeMusicPremiumContentException -> "This track needs YouTube Music Premium"
        is PrivateContentException -> "This track is private"
        is AccountTerminatedException -> "The channel behind this track was terminated"
        is SoundCloudGoPlusContentException -> "This track needs SoundCloud Go+"
        else -> e.cause?.takeIf { it !== e }?.let(::permanentReason)
    }

    private fun unplayableReason(videoId: String): String? {
        val entry = unplayable[videoId] ?: return null
        if (SystemClock.elapsedRealtime() - entry.at < UNPLAYABLE_TTL_MS) return entry.reason
        unplayable.remove(videoId)
        return null
    }

    private fun rememberUnplayable(videoId: String, reason: String) {
        if (unplayable.size > MAX_REMEMBERED) unplayable.clear()
        unplayable[videoId] = Verdict(reason, SystemClock.elapsedRealtime())
    }

    private fun remember(videoId: String, url: String) {
        if (recent.size >= MAX_REMEMBERED) {
            val cutoff = SystemClock.elapsedRealtime() - URL_TTL_MS
            recent.entries.removeAll { it.value.at < cutoff }
            if (recent.size >= MAX_REMEMBERED) recent.clear()
        }
        recent[videoId] = Resolved(url, SystemClock.elapsedRealtime())
    }
}
