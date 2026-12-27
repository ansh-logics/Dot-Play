package com.anshbhatt.dotmusic.android.ui

import android.app.Activity
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.anshbhatt.dotmusic.android.BuildConfig
import com.anshbhatt.dotmusic.android.data.BlockedArtists
import com.anshbhatt.dotmusic.android.data.scrobble.Scrobbler
import com.anshbhatt.dotmusic.android.playback.Crossfade
import com.anshbhatt.dotmusic.android.playback.QueueStore
import com.anshbhatt.dotmusic.android.ui.player.PlayerStylePref
import com.anshbhatt.dotmusic.android.ui.player.WordsSwitch
import com.anshbhatt.dotmusic.android.ui.pod.PodBody
import com.anshbhatt.dotmusic.android.ui.pod.PodPrefs
import com.anshbhatt.dotmusic.android.ui.pod.PodScreenStyle
import com.anshbhatt.dotmusic.android.widget.WidgetGallery
import kotlinx.coroutines.launch

@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    onOpenUrl: (String) -> Unit,
) {
    var widgets by rememberSaveable { mutableStateOf(false) }
    val list = rememberLazyListState()
    // There only while it is needed, so it is asked before the way back that leaves the settings.
    if (widgets) BackHandler { widgets = false }
    AnimatedContent(
        targetState = widgets,
        transitionSpec = {
            val from = if (targetState) 1 else -1
            (fadeIn(tween(Motion.MEDIUM, delayMillis = 60)) + slideInHorizontally(spring(dampingRatio = 0.9f, stiffness = 300f)) { from * it / 8 }) togetherWith
                (fadeOut(tween(120)) + slideOutHorizontally(tween(180)) { -from * it / 12 })
        },
        label = "settings",
        modifier = Modifier.fillMaxSize(),
    ) { inWidgets ->
        if (inWidgets) WidgetsPage(onBack = { widgets = false }) else SettingsList(list, onBack, onOpenUrl, onWidgets = { widgets = true })
    }
}

@Composable
private fun SettingsList(list: LazyListState, onBack: () -> Unit, onOpenUrl: (String) -> Unit, onWidgets: () -> Unit) {
    val skin by SkinPref.skin.collectAsStateWithLifecycle()
    val blocked by BlockedArtists.list.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxSize()) {
        CardPageBar("Settings", onBack)
        LazyColumn(
            state = list,
            contentPadding = PaddingValues(bottom = barRoom(150.dp)),
            modifier = Modifier.weight(1f).fillMaxWidth().meltTop(list),
        ) {
            appearance(skin)
            group("playback", "Playback") { CrossfadeRow() }
            group("home-screen", "Home screen") {
                CardRow("Widgets", about = "Your music on the phone's home screen.", onClick = onWidgets) { Further() }
            }
            group("lastfm", "Last.fm") { LastFmRow(onOpenUrl) }
            if (Scrobbler.available) item(key = "lastfm-note") { Footnote("Songs count after half their length or 4 minutes.") }
            group("blocked", "Artists you don't want played") {
                Column(Modifier.animateContentSize(spring(dampingRatio = 0.9f, stiffness = 300f))) {
                    if (blocked.isEmpty()) CardRow("Nobody yet", about = "Hold a song and pick Don't play to add its artist.")
                    blocked.forEachIndexed { i, artist ->
                        key("${artist.name}:${artist.browseId}") {
                            if (i > 0) RowLine()
                            CardRow(artist.name) { DotButton("Allow", { BlockedArtists.remove(artist) }, small = true) }
                        }
                    }
                }
            }
            group("about", "About") {
                CardRow("Version") { Text(BuildConfig.VERSION_NAME, style = DotText.Body.copy(color = Dot.Text2)) }
                RowLine()
                UpdateRow()
            }
        }
    }
}

/** A titled card. */
private fun LazyListScope.group(key: String, title: String, content: @Composable () -> Unit) {
    item(key = "$key-title", contentType = "title") { GroupLabel(title) }
    item(key = key) { CardGroup { content() } }
}

/** How the app looks. What only one skin has is only there with that skin. */
private fun LazyListScope.appearance(skin: Skin) {
    item(key = "look-title", contentType = "title") { GroupLabel("Appearance", above = 8.dp) }
    item(key = "look") {
        CardGroup {
            Column(Modifier.padding(horizontal = CardEdge, vertical = 16.dp)) {
                RowWords("Skin", skin.about)
                val change = LocalLookChange.current
                SkinRow(skin, { change { SkinPref.set(it) } }, Modifier.padding(top = 14.dp))
            }
            // The other two have a player of their own.
            if (skin == Skin.SIGNATURE || skin == Skin.GLASS || skin == Skin.PLAIN) {
                RowLine()
                PlayerDesigns()
            }
        }
    }
    if (skin == Skin.SIGNATURE) item(key = "colours") { CardGroup(Modifier.animateItem().padding(top = 10.dp)) { Colours() } }
    if (skin == Skin.POD) item(key = "pod") { CardGroup(Modifier.animateItem().padding(top = 10.dp)) { PodLook() } }
    item(key = "effects") { CardGroup(Modifier.animateItem().padding(top = 10.dp)) { Smoothness() } }
}

@Composable
private fun PlayerDesigns() {
    val style by PlayerStylePref.style.collectAsStateWithLifecycle()
    Column(Modifier.padding(horizontal = CardEdge, vertical = 16.dp)) {
        RowWords("Player design", "${style.line}.")
        PlayerDesignRow(style, PlayerStylePref::set, Modifier.padding(top = 14.dp))
    }
    if (style.hasWords) {
        val words by PlayerStylePref.words.collectAsStateWithLifecycle()
        RowLine()
        SwitchRow(WordsSwitch.TITLE, WordsSwitch.ABOUT, words, PlayerStylePref::setWords)
    }
}

@Composable
private fun Colours() {
    val change = LocalLookChange.current
    val family by ThemePrefs.family.collectAsStateWithLifecycle()
    val mode by ThemePrefs.mode.collectAsStateWithLifecycle()
    ChoiceRow(
        "Colours", null, ThemeFamily.entries.map { it.label }, family.ordinal, { change { ThemePrefs.setFamily(ThemeFamily.entries[it]) } },
        colours = remember {
            ThemeFamily.entries.map {
                Palettes.resolve(Skin.SIGNATURE, it, ThemeMode.LIGHT, false).bg to Palettes.resolve(Skin.SIGNATURE, it, ThemeMode.DARK, true).bg
            }
        },
    )
    RowLine()
    ChoiceRow(
        "Light or dark", if (mode == ThemeMode.SYSTEM) "Follows your phone." else "Stays ${mode.label.lowercase()}.",
        ThemeMode.entries.map { it.label }, mode.ordinal, { change { ThemePrefs.setMode(ThemeMode.entries[it]) } },
    )
}

@Composable
private fun PodLook() {
    val body by PodPrefs.body.collectAsStateWithLifecycle()
    val screen by PodPrefs.screen.collectAsStateWithLifecycle()
    ChoiceRow("Pod body", null, listOf("White", "Black", "Silver"), body.ordinal, { PodPrefs.setBody(PodBody.entries[it]) })
    RowLine()
    ChoiceRow("Pod screen", null, listOf("Colour", "Mono"), screen.ordinal, { PodPrefs.setScreen(PodScreenStyle.entries[it]) })
}

@Composable
private fun Smoothness() {
    val reduce by Effects.reduce.collectAsStateWithLifecycle()
    val hz by DisplayPrefs.hz.collectAsStateWithLifecycle()
    val activity = LocalContext.current as? Activity
    val rates = remember(activity) {
        activity?.let { readDisplayModes(it) }?.let { (modes, current) -> RefreshRate.choices(modes, current) } ?: listOf(0)
    }
    SwitchRow("Reduce effects", "Turns off blur for smoother scrolling on slower phones.", reduce, Effects::setReduce)
    if (rates.size > 1) {
        RowLine()
        ChoiceRow(
            "Screen refresh rate", "Higher is smoother and uses more battery.", rates.map { if (it == 0) "Auto" else "$it Hz" },
            rates.indexOf(hz).coerceAtLeast(0), { DisplayPrefs.setHz(rates[it]) },
        )
    }
}

@Composable
private fun CrossfadeRow() {
    val seconds by QueueStore.crossfade.collectAsStateWithLifecycle()
    ChoiceRow(
        "Crossfade", crossfadeText(seconds), Crossfade.CHOICES.map { if (it == 0) "Off" else "$it s" },
        Crossfade.CHOICES.indexOf(seconds).coerceAtLeast(0), { QueueStore.setCrossfade(Crossfade.CHOICES[it]) },
    )
}

internal fun crossfadeText(seconds: Int): String =
    if (seconds <= 0) "Off: one song ends, then the next begins." else "The last $seconds seconds of a song blend into the next one."

@Composable
private fun LastFmRow(onOpenUrl: (String) -> Unit) {
    val user by Scrobbler.user.collectAsStateWithLifecycle()
    val pending by Scrobbler.pending.collectAsStateWithLifecycle()
    val connecting by Scrobbler.connecting.collectAsStateWithLifecycle()
    when {
        !Scrobbler.available -> CardRow("Not available in this build")
        user != null -> CardRow("Connected as $user", about = waitingText(pending)) {
            DotButton("Disconnect", { Scrobbler.disconnect() }, small = true)
        }
        connecting -> CardRow("Waiting for Last.fm", about = "Approve dot(.)music in the Last.fm page, then come back.") {
            DotButton("Cancel", { Scrobbler.cancelConnect() }, small = true)
        }
        else -> CardRow("Not connected", about = "Connect it to keep a record of what you play.", onClick = { Scrobbler.connect(onOpenUrl) }) {
            Shown { DotButton("Connect", { Scrobbler.connect(onOpenUrl) }, kind = DotButtonKind.Primary, small = true) }
        }
    }
}

/** Songs played without a connection are sent later. */
internal fun waitingText(pending: Int): String = when (pending) {
    0 -> "What you play shows up in your profile."
    1 -> "1 song is waiting to be sent."
    else -> "$pending songs are waiting to be sent."
}

@Composable
private fun UpdateRow() {
    val checking by UpdateCheck.checking.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val check: () -> Unit = {
        scope.launch {
            UpdateCheck.check(force = true)
            if (UpdateCheck.available.value == null) Toast.makeText(context, "You're on the latest version", Toast.LENGTH_SHORT).show()
        }
    }
    CardRow("Check for updates", about = if (checking) "Checking…" else null, onClick = check, enabled = !checking) {
        if (checking) DotLoader(size = 20.dp) else Shown { DotButton("Check", check, small = true) }
    }
}

/** A button in a line that is one button as a whole: read out once, not twice. */
@Composable
private fun Shown(button: @Composable () -> Unit) = Row(Modifier.clearAndSetSemantics { }) { button() }

/** This line opens a page. */
@Composable
private fun Further() = Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, tint = Dot.Text2, modifier = Modifier.size(24.dp))

@Composable
private fun Footnote(text: String) = Text(
    text,
    style = DotText.Caption.copy(lineHeight = 17.sp),
    modifier = Modifier.padding(start = TabEdge + CardEdge, end = TabEdge + CardEdge, top = 10.dp),
)

@Composable
private fun WidgetsPage(onBack: () -> Unit) {
    val scroll = rememberScrollState()
    Column(Modifier.fillMaxSize()) {
        CardPageBar("Widgets", onBack)
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .meltTop(scroll)
                .verticalScroll(scroll)
                .padding(start = TabEdge, end = TabEdge, top = 8.dp, bottom = barRoom(150.dp)),
        ) { WidgetGallery(Modifier.fillMaxWidth()) }
    }
}
