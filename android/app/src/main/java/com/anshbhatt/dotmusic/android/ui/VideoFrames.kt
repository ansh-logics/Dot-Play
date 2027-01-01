package com.anshbhatt.dotmusic.android.ui

import coil.intercept.Interceptor
import coil.network.HttpException
import coil.request.ErrorResult
import coil.request.ImageResult
import java.util.concurrent.ConcurrentHashMap

/**
 * Not every video has its still picture in the largest size. Where that is missing, the next smaller one is loaded in
 * its place, and from then on asked for at once.
 */
internal class VideoFrames : Interceptor {
    private val there = ConcurrentHashMap<String, String>()

    override suspend fun intercept(chain: Interceptor.Chain): ImageResult {
        val request = chain.request
        val asked = request.data as? String
        if (asked == null || smallerFrame(asked) == null) return chain.proceed(request)
        var url = there[asked] ?: asked
        while (true) {
            val result = chain.proceed(if (url == asked) request else request.newBuilder().data(url).build())
            if (!result.missing()) return result
            url = smallerFrame(url) ?: return result
            there[asked] = url
        }
    }

    /** Only an answer that it isn't there counts: without a connection every size fails. */
    private fun ImageResult.missing() = this is ErrorResult && (throwable as? HttpException)?.response?.code == 404
}
