package com.anshbhatt.dotmusic.android.auth

import android.annotation.SuppressLint
import android.util.Log
import android.webkit.ConsoleMessage
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject

private const val MUSIC_ORIGIN = "https://music.youtube.com"
private const val LOGIN_URL =
    "https://accounts.google.com/ServiceLogin" +
        "?ltmpl=music&service=youtube&prompt=select_account" +
        "&continue=https%3A%2F%2Fmusic.youtube.com%2F"
private const val TAG = "DotMusicAuth"

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun YtMusicLoginOverlay(
    mode: WebSessionMode,
    initialCookie: String? = null,
    verifying: Boolean = false,
    onDismiss: () -> Unit,
    onCaptured: (CapturedSession, onAccepted: (Boolean) -> Unit) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    var webView by remember { mutableStateOf<WebView?>(null) }
    var pageReady by remember { mutableStateOf(false) }
    var captureFailed by remember { mutableStateOf(false) }
    var captureRequest by remember { mutableIntStateOf(0) }

    val currentOnCaptured by rememberUpdatedState(onCaptured)

    LaunchedEffect(captureRequest) {
        if (captureRequest == 0) return@LaunchedEffect
        val view = webView
        if (view == null) {
            captureFailed = true
            return@LaunchedEffect
        }
        captureFrom(
            view = view,
            onCaptured = { session ->
                currentOnCaptured(session) { accepted ->
                    if (!accepted) captureFailed = true
                }
            },
            onUnavailable = { captureFailed = true },
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background)
            .systemBarsPadding(),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier
                .fillMaxWidth()
                .background(colors.surface)
                .padding(horizontal = 8.dp, vertical = 6.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f),
            ) {
                IconButton(onClick = onDismiss) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Close",
                        tint = colors.onSurface,
                    )
                }
                Column(modifier = Modifier.padding(end = 8.dp)) {
                    Text(
                        text = if (mode == WebSessionMode.SIGN_IN) {
                            "Sign in to YouTube Music"
                        } else {
                            "Switch YouTube channel"
                        },
                        color = colors.onSurface,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = when {
                            captureFailed -> "Session not ready yet — finish signing in first"
                            pageReady -> "Tap Confirm once your profile is loaded"
                            else -> "Sign in with Google and select your channel"
                        },
                        color = if (captureFailed) colors.primary else colors.onSurfaceVariant,
                        fontSize = 12.sp,
                    )
                }
            }

            if (pageReady) {
                TextButton(
                    onClick = {
                        captureFailed = false
                        captureRequest++
                    },
                    enabled = !verifying,
                ) {
                    Text(
                        text = if (verifying) "Checking…" else "Use profile",
                        color = colors.primary,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }

        AndroidView(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            factory = { context ->
                if (mode != WebSessionMode.SIGN_IN) {
                    initialCookie?.let(BrowserSession::installGoogleCookies)
                }
                WebView(context).apply {
                    if (mode == WebSessionMode.SIGN_IN) {
                        clearCache(true)
                        clearHistory()
                        clearFormData()
                    }
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    CookieManager.getInstance().setAcceptCookie(true)
                    CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                    webChromeClient = object : WebChromeClient() {
                        override fun onConsoleMessage(consoleMessage: ConsoleMessage?): Boolean = true
                    }
                    webViewClient = object : WebViewClient() {
                        override fun onPageFinished(view: WebView?, url: String?) {
                            pageReady = url?.startsWith(MUSIC_ORIGIN) == true
                        }
                    }
                    webView = this
                    if (mode == WebSessionMode.SIGN_IN) {
                        // Start clean, and load the sign-in page only once the old cookies are really gone:
                        // loading while deletions are still being applied wipes Google's test cookie.
                        WebStorage.getInstance().deleteAllData()
                        val view = this
                        CookieManager.getInstance().removeAllCookies {
                            CookieManager.getInstance().flush()
                            view.loadUrl(LOGIN_URL)
                        }
                    } else {
                        loadUrl("$MUSIC_ORIGIN/")
                    }
                }
            },
        )
    }
}

private fun captureFrom(
    view: WebView,
    onCaptured: (CapturedSession) -> Unit,
    onUnavailable: () -> Unit,
) {
    val cookies = CookieManager.getInstance().getCookie(MUSIC_ORIGIN)
    if (cookies == null || !AuthStore.hasApiSid(cookies)) {
        onUnavailable()
        return
    }
    CookieManager.getInstance().flush()

    view.evaluateJavascript(YTCFG_PROBE) { raw ->
        val config = raw.parseConfig()
        val loggedIn = config?.get("loggedIn")?.let {
            it is JsonPrimitive && it.content == "true"
        } == true
        if (config == null || !loggedIn) {
            Log.w(TAG, "Capture requested before page exposed a signed-in identity")
            onUnavailable()
            return@evaluateJavascript
        }
        val pageId = config.string("pageId")
        onCaptured(
            CapturedSession(
                cookie = cookies,
                dataSyncId = pageId ?: normalizeDataSyncId(config.string("dataSyncId")),
                pageId = pageId,
                authUser = config.string("authUser"),
                visitorData = config.string("visitorData"),
                clientVersion = config.string("clientVersion"),
                loggedIn = true,
            ),
        )
    }
}

private const val YTCFG_PROBE = """
(function () {
  try {
    if (!window.ytcfg || !window.ytcfg.get) return null;
    var get = function (key) {
      var value = window.ytcfg.get(key);
      return (value === undefined || value === null || value === '') ? null : String(value);
    };
    return {
      loggedIn: String(!!window.ytcfg.get('LOGGED_IN')),
      pageId: get('DELEGATED_SESSION_ID'),
      dataSyncId: get('DATASYNC_ID'),
      authUser: get('SESSION_INDEX'),
      visitorData: get('VISITOR_DATA'),
      clientVersion: get('INNERTUBE_CLIENT_VERSION')
    };
  } catch (e) {
    return null;
  }
})()
"""

private val json = Json { ignoreUnknownKeys = true }

private fun String?.parseConfig(): JsonObject? =
    this?.let { runCatching { json.parseToJsonElement(it).jsonObject }.getOrNull() }

private fun JsonObject.string(key: String): String? =
    (this[key] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
