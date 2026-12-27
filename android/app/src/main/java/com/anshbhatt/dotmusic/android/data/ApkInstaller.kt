package com.anshbhatt.dotmusic.android.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.net.URI
import java.net.HttpURLConnection
import java.net.URL

/**
 * Downloads a release APK into the app's cache and hands it to Android's installer, the way the
 * desktop app updates itself. Android still shows its own install confirmation (no app can skip
 * it), and the first time it asks the user to let dot(.)music install apps.
 */
object ApkInstaller {
    sealed interface State {
        data object Idle : State
        data class Downloading(val fraction: Float?) : State
        data class Ready(val file: File) : State
        data class Failed(val message: String) : State
    }

    private val _state = MutableStateFlow<State>(State.Idle)
    val state: StateFlow<State> = _state.asStateFlow()

    /** Only https downloads from GitHub are accepted. */
    internal fun isTrustedUrl(url: String): Boolean {
        val uri = runCatching { URI(url) }.getOrNull() ?: return false
        val host = uri.host?.lowercase() ?: return false
        return uri.scheme == "https" && (host == "github.com" || host.endsWith(".githubusercontent.com"))
    }

    fun reset() {
        _state.value = State.Idle
    }

    /** Downloads the APK (reporting progress), then opens the installer. */
    suspend fun downloadAndInstall(context: Context, url: String, version: String) {
        if (_state.value is State.Downloading) return
        if (!isTrustedUrl(url)) {
            _state.value = State.Failed("That download link isn't from GitHub.")
            return
        }
        _state.value = State.Downloading(null)
        val file = runCatching { download(context, url, version) }.getOrElse {
            _state.value = State.Failed("Download failed. Check your connection and try again.")
            return
        }
        _state.value = State.Ready(file)
        install(context, file)
    }

    private suspend fun download(context: Context, url: String, version: String): File = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "updates").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() } // keep only the newest download
        val out = File(dir, "dot-music-${version.replace(Regex("[^0-9A-Za-z._-]"), "")}.apk")
        val part = File(dir, out.name + ".part")
        var conn = URL(url).openConnection() as HttpURLConnection
        // GitHub answers release downloads with a redirect to its file host.
        var hops = 0
        while (true) {
            conn.instanceFollowRedirects = false
            conn.connectTimeout = 15_000
            conn.readTimeout = 30_000
            val code = conn.responseCode
            if (code in 300..399 && hops < 5) {
                val next = conn.getHeaderField("Location") ?: error("redirect without location")
                conn.disconnect()
                check(isTrustedUrl(next)) { "redirect left GitHub" }
                conn = URL(next).openConnection() as HttpURLConnection
                hops++
                continue
            }
            check(code == 200) { "HTTP $code" }
            break
        }
        val total = conn.contentLengthLong
        conn.inputStream.use { input ->
            part.outputStream().use { output ->
                val buf = ByteArray(64 * 1024)
                var done = 0L
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    output.write(buf, 0, n)
                    done += n
                    if (total > 0) _state.value = State.Downloading((done.toFloat() / total).coerceIn(0f, 1f))
                }
            }
        }
        conn.disconnect()
        check(part.renameTo(out)) { "could not save the download" }
        out
    }

    /** Opens Android's installer for a downloaded APK, or first the "install unknown apps" switch. */
    fun install(context: Context, file: File) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !context.packageManager.canRequestPackageInstalls()) {
            context.startActivity(
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
            return
        }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.updates", file)
        context.startActivity(
            Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }
}
