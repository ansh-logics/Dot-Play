package com.anshbhatt.dotmusic.android.data

import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/**
 * Shared OkHttp transport for InnerTube/InnerTubeX, stream probes, and ExoPlayer media fetches.
 * Sharing DNS, address family (IPv4/IPv6), and connection pooling ensures googlevideo URLs
 * minted by player requests match the network context of the media requests that fetch them.
 */
object Http {
    val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .dispatcher(Dispatcher().apply { maxRequestsPerHost = 16 })
        .connectionPool(ConnectionPool(16, 5, TimeUnit.MINUTES))
        .build()
}
