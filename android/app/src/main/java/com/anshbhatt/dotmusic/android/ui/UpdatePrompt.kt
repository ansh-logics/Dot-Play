package com.anshbhatt.dotmusic.android.ui

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.anshbhatt.dotmusic.android.BuildConfig
import com.anshbhatt.dotmusic.android.data.ApkInstaller
import com.anshbhatt.dotmusic.android.data.AppRelease
import com.anshbhatt.dotmusic.android.data.AppUpdate
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

object UpdateCheck {
    private const val PREFS = "dot_update"
    private const val KEY_LAST_CHECK = "last_check"
    private const val KEY_SKIPPED = "skipped"
    private const val CHECK_INTERVAL_MS = 12L * 60 * 60 * 1000

    private var prefs: SharedPreferences? = null

    private val _available = MutableStateFlow<AppRelease?>(null)
    val available: StateFlow<AppRelease?> = _available.asStateFlow()

    private val _checking = MutableStateFlow(false)
    val checking: StateFlow<Boolean> = _checking.asStateFlow()

    fun init(context: Context) {
        if (prefs == null) {
            prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        }
    }

    suspend fun check(force: Boolean = false) {
        if (_checking.value) return
        if (!force) {
            val lastCheck = prefs?.getLong(KEY_LAST_CHECK, 0L) ?: 0L
            if (System.currentTimeMillis() - lastCheck < CHECK_INTERVAL_MS) return
        }
        _checking.value = true
        try {
            val release = AppUpdate.fetchLatest()
            if (release != null) {
                prefs?.edit()?.putLong(KEY_LAST_CHECK, System.currentTimeMillis())?.apply()
                val skipped = prefs?.getString(KEY_SKIPPED, null)
                if (AppUpdate.isNewer(release.version, BuildConfig.VERSION_NAME) && (force || release.version != skipped)) {
                    _available.value = release
                } else {
                    _available.value = null
                }
            }
        } finally {
            _checking.value = false
        }
    }

    fun skip(version: String) {
        prefs?.edit()?.putString(KEY_SKIPPED, version)?.apply()
        _available.value = null
    }

    fun dismiss() {
        _available.value = null
    }
}

@Composable
fun UpdatePrompt() {
    val release by UpdateCheck.available.collectAsStateWithLifecycle()
    val current = release ?: return
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val install by ApkInstaller.state.collectAsStateWithLifecycle()
    val body = remember(current.notes) {
        current.notes
            .trim()
            .takeIf { it.isNotEmpty() }
            ?.lines()
            ?.take(4)
            ?.joinToString("\n")
            ?: "A new version is ready."
    }

    DotDialog(
        onDismiss = { UpdateCheck.dismiss() },
        title = "dot(.)music ${current.version} is out",
        actions = {
            DotButton(
                text = "Later",
                onClick = { UpdateCheck.skip(current.version) },
                kind = DotButtonKind.Ghost,
                small = true,
            )
            // Like the desktop app: download inside the app, then open Android's installer.
            DotButton(
                text = when (val s = install) {
                    is ApkInstaller.State.Downloading -> s.fraction?.let { "Downloading ${(it * 100).toInt()}%" } ?: "Downloading…"
                    is ApkInstaller.State.Ready -> "Install"
                    is ApkInstaller.State.Failed -> "Try again"
                    ApkInstaller.State.Idle -> "Update"
                },
                onClick = {
                    val apk = current.apkUrl
                    val s = install
                    when {
                        s is ApkInstaller.State.Ready -> ApkInstaller.install(context, s.file)
                        apk != null -> scope.launch { ApkInstaller.downloadAndInstall(context, apk, current.version) }
                        current.pageUrl.isNotBlank() -> {
                            runCatching {
                                context.startActivity(
                                    Intent(Intent.ACTION_VIEW, Uri.parse(current.pageUrl))
                                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                                )
                            }
                            UpdateCheck.dismiss()
                        }
                    }
                },
                kind = DotButtonKind.Primary,
                enabled = install !is ApkInstaller.State.Downloading,
                small = true,
            )
        },
    ) {
        Text(
            text = body,
            style = DotText.Body.copy(color = Dot.Text2),
        )
        (install as? ApkInstaller.State.Failed)?.let {
            Text(
                text = it.message,
                style = DotText.Caption.copy(color = Dot.Red),
            )
        }
    }
}
