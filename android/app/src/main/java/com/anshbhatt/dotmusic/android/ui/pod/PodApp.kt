package com.anshbhatt.dotmusic.android.ui.pod

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.SystemClock
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.anshbhatt.dotmusic.android.data.ArtistPage
import com.anshbhatt.dotmusic.android.data.ItemKind
import com.anshbhatt.dotmusic.android.data.LibraryTab
import com.anshbhatt.dotmusic.android.data.LikeStatus
import com.anshbhatt.dotmusic.android.data.Moods
import com.anshbhatt.dotmusic.android.data.MusicItem
import com.anshbhatt.dotmusic.android.data.PlaylistPage
import com.anshbhatt.dotmusic.android.data.Song
import com.anshbhatt.dotmusic.android.local.PhoneId
import com.anshbhatt.dotmusic.android.local.PhoneStore
import com.anshbhatt.dotmusic.android.ui.AvailableSkins
import com.anshbhatt.dotmusic.android.ui.Dot
import com.anshbhatt.dotmusic.android.ui.FeedState
import com.anshbhatt.dotmusic.android.ui.HomeViewModel
import com.anshbhatt.dotmusic.android.ui.LibraryViewModel
import com.anshbhatt.dotmusic.android.ui.LikesViewModel
import com.anshbhatt.dotmusic.android.ui.ListenTogetherScreen
import com.anshbhatt.dotmusic.android.ui.LoadState
import com.anshbhatt.dotmusic.android.ui.LyricsViewModel
import com.anshbhatt.dotmusic.android.ui.PlayerViewModel
import com.anshbhatt.dotmusic.android.ui.PlaylistActionsViewModel
import com.anshbhatt.dotmusic.android.ui.SearchViewModel
import com.anshbhatt.dotmusic.android.ui.SettingsScreen
import com.anshbhatt.dotmusic.android.ui.SkinPref
import kotlin.math.abs
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

enum class PodOverlay { SETTINGS, TOGETHER }

private data class PodEntry(
    val row: PodRow,
    val song: Song? = null,
    val onSelect: () -> Unit,
)

private data class PodPageData(
    val entries: List<PodEntry> = emptyList(),
    val loading: Boolean = false,
    val emptyText: String = "Nothing here",
)

@Composable
fun PodApp(
    vm: PlayerViewModel,
    homeVm: HomeViewModel,
    libVm: LibraryViewModel,
    searchVm: SearchViewModel,
    likesVm: LikesViewModel,
    lyricsVm: LyricsViewModel,
    playlistActions: PlaylistActionsViewModel,
    accountName: String?,
    signedIn: Boolean,
) {
    val context = LocalContext.current
    LaunchedEffect(Unit) { PodClicker.init(context) }

    var stack by remember { mutableStateOf(PodStack()) }
    var visibleRows by rememberSaveable { mutableIntStateOf(7) }
    var npMode by rememberSaveable { mutableStateOf(NowPlayingMode.NORMAL) }
    var upNextFrame by remember { mutableStateOf(PodFrame(PodPage.NowPlaying)) }
    var scrubMs by remember { mutableStateOf<Long?>(null) }
    var volumeShownUntil by remember { mutableLongStateOf(0L) }
    var currentVolume by remember { mutableStateOf<Float?>(null) }
    var letter by remember { mutableStateOf<Char?>(null) }
    var letterToken by remember { mutableIntStateOf(0) }
    var scrubToken by remember { mutableIntStateOf(0) }
    var bounceKey by remember { mutableIntStateOf(0) }
    var bounceDir by remember { mutableIntStateOf(0) }

    var keyboardOpen by rememberSaveable { mutableStateOf(false) }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var dialLetter by remember { mutableStateOf<String?>(null) }
    var overlay by rememberSaveable { mutableStateOf<PodOverlay?>(null) }

    var playedQueue by remember { mutableStateOf<List<Song>>(emptyList()) }
    var pendingShuffle by remember { mutableStateOf(false) }

    val current by vm.current.collectAsStateWithLifecycle()
    val isPlaying by vm.isPlaying.collectAsStateWithLifecycle()
    val positionMs by vm.positionMs.collectAsStateWithLifecycle()
    val durationMs by vm.durationMs.collectAsStateWithLifecycle()
    val session by vm.session.collectAsStateWithLifecycle()
    val upNext = remember(session) { session.upcoming.map { it.song } }

    val feed by homeVm.feed.collectAsStateWithLifecycle()
    val quickPicks by homeVm.quickPicks.collectAsStateWithLifecycle()
    val recent by homeVm.recent.collectAsStateWithLifecycle()

    val libTabs by libVm.tabs.collectAsStateWithLifecycle()
    val pages by libVm.pages.collectAsStateWithLifecycle()
    val history by libVm.history.collectAsStateWithLifecycle()

    val searchResults by searchVm.results.collectAsStateWithLifecycle()
    val searchRecents by searchVm.recents.collectAsStateWithLifecycle()
    val searchSuggestions by searchVm.suggestions.collectAsStateWithLifecycle()
    val likeStatuses by likesVm.statuses.collectAsStateWithLifecycle()
    val lyricsState by lyricsVm.lyrics.collectAsStateWithLifecycle()
    val lyricsOffset by lyricsVm.offset.collectAsStateWithLifecycle()

    val podBody by PodPrefs.body.collectAsStateWithLifecycle()
    // Status/navigation bar icons: dark on the light bodies, light on the black one; restored on leaving the Pod.
    val hostView = androidx.compose.ui.platform.LocalView.current
    androidx.compose.runtime.SideEffect {
        val window = (hostView.context as? android.app.Activity)?.window ?: return@SideEffect
        val bars = androidx.core.view.WindowCompat.getInsetsController(window, hostView)
        val lightBody = podBody != PodBody.BLACK
        bars.isAppearanceLightStatusBars = lightBody
        bars.isAppearanceLightNavigationBars = lightBody
    }
    androidx.compose.runtime.DisposableEffect(Unit) {
        onDispose {
            val window = (hostView.context as? android.app.Activity)?.window ?: return@onDispose
            val bars = androidx.core.view.WindowCompat.getInsetsController(window, hostView)
            bars.isAppearanceLightStatusBars = false
            bars.isAppearanceLightNavigationBars = false
        }
    }
    val screenStyle by PodPrefs.screen.collectAsStateWithLifecycle()
    val clickerOn by PodPrefs.clicker.collectAsStateWithLifecycle()
    val hapticsOn by PodPrefs.haptics.collectAsStateWithLifecycle()
    val retroTyping by PodPrefs.retroTyping.collectAsStateWithLifecycle()
    val tipsSeen by PodPrefs.tipsSeen.collectAsStateWithLifecycle()
    var tipIndex by remember { mutableIntStateOf(0) }
    LaunchedEffect(tipsSeen) {
        if (!tipsSeen) tipIndex = 0
    }
    val skin by SkinPref.skin.collectAsStateWithLifecycle()
    val theme = remember(screenStyle) { PodThemes.lcd(screenStyle) }

    var batteryPercent by remember { mutableIntStateOf(100) }
    LaunchedEffect(context) {
        while (isActive) {
            val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            if (intent != null) {
                val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
                val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
                if (level >= 0 && scale > 0) {
                    batteryPercent = ((level * 100) / scale).coerceIn(0, 100)
                }
            }
            delay(60_000L)
        }
    }

    LaunchedEffect(volumeShownUntil) {
        val remaining = volumeShownUntil - SystemClock.uptimeMillis()
        if (remaining > 0L) {
            delay(remaining)
            currentVolume = null
        } else {
            currentVolume = null
        }
    }

    LaunchedEffect(letterToken) {
        if (letterToken > 0) {
            delay(600L)
            letter = null
        }
    }

    LaunchedEffect(scrubToken) {
        if (scrubToken > 0) {
            delay(700L)
            val target = scrubMs
            if (target != null) {
                vm.seekTo(target)
                scrubMs = null
            }
        }
    }

    val currentFrame = stack.current
    val page = currentFrame.page

    LaunchedEffect(page) {
        letter = null
        dialLetter = null
        when (page) {
            PodPage.Playlists -> if (signedIn) libVm.load(LibraryTab.PLAYLISTS)
            PodPage.LikedSongs -> if (signedIn) libVm.load(LibraryTab.SONGS)
            PodPage.Artists -> if (signedIn) libVm.load(LibraryTab.ARTISTS)
            PodPage.Albums -> if (signedIn) libVm.load(LibraryTab.ALBUMS)
            is PodPage.Playlist -> libVm.openPlaylist(page.id)
            is PodPage.Artist -> libVm.openArtist(page.id)
            PodPage.History -> libVm.loadHistory()
            is PodPage.Mood -> libVm.openMood(
                page.id,
                likeStatuses.filterValues { it == LikeStatus.LIKE }.keys,
            )
            is PodPage.SongActions -> if (signedIn || PhoneId.isSong(page.song.videoId)) likesVm.ensure(page.song.videoId)
            PodPage.NowPlaying -> if (signedIn || PhoneId.isSong(current?.videoId)) current?.videoId?.let(likesVm::ensure)
            else -> Unit
        }
    }

    LaunchedEffect(searchQuery) {
        searchVm.onQueryChange(searchQuery)
        if (searchQuery.isNotBlank() && (!keyboardOpen || retroTyping)) {
            delay(450L)
            searchVm.submit(searchQuery)
        }
    }

    fun openPlayer() {
        npMode = NowPlayingMode.NORMAL
        scrubMs = null
        stack = stack.push(PodPage.NowPlaying)
    }

    fun playAndOpen(songs: List<Song>, index: Int) {
        if (songs.isEmpty()) return
        playedQueue = songs
        vm.playFrom(songs, index.coerceIn(0, songs.lastIndex))
        openPlayer()
    }

    /** One song out of a list: the queue stays as it is. */
    fun playSongAndOpen(songs: List<Song>, index: Int) {
        if (songs.isEmpty()) return
        playedQueue = songs
        vm.playSongInList(songs, index.coerceIn(0, songs.lastIndex))
        openPlayer()
    }

    fun playQueuedAndOpen(index: Int) {
        vm.playQueued(index)
        openPlayer()
    }

    fun openPhoneSongs() {
        stack = stack.push(PodPage.Playlist(PhoneId.EVERYTHING, "On This Phone"))
    }
    // After a no the page still opens: it says what is missing.
    val askForMusic = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { openPhoneSongs() }

    fun startShuffleSongs() {
        val songsState = libTabs[LibraryTab.SONGS]
        if (songsState is LoadState.Ready) {
            val likedSongs = songsState.value.mapNotNull { it.song }
            if (likedSongs.isNotEmpty()) {
                playAndOpen(likedSongs.shuffled(), 0)
                return
            }
        } else if (signedIn && songsState !is LoadState.Failed) {
            pendingShuffle = true
            libVm.load(LibraryTab.SONGS)
            return
        }
        if (quickPicks.isNotEmpty()) {
            playAndOpen(quickPicks.shuffled(), 0)
        } else {
            Toast.makeText(context, "No songs to shuffle yet", Toast.LENGTH_SHORT).show()
        }
    }

    val likedTabState = libTabs[LibraryTab.SONGS]
    LaunchedEffect(likedTabState, pendingShuffle) {
        if (!pendingShuffle) return@LaunchedEffect
        when (likedTabState) {
            is LoadState.Ready -> {
                pendingShuffle = false
                val likedSongs = likedTabState.value.mapNotNull { it.song }
                if (likedSongs.isNotEmpty()) {
                    playAndOpen(likedSongs.shuffled(), 0)
                } else if (quickPicks.isNotEmpty()) {
                    playAndOpen(quickPicks.shuffled(), 0)
                } else {
                    Toast.makeText(context, "No songs to shuffle yet", Toast.LENGTH_SHORT).show()
                }
            }
            is LoadState.Failed -> {
                pendingShuffle = false
                if (quickPicks.isNotEmpty()) {
                    playAndOpen(quickPicks.shuffled(), 0)
                } else {
                    Toast.makeText(context, "No songs to shuffle yet", Toast.LENGTH_SHORT).show()
                }
            }
            else -> Unit
        }
    }

    fun musicItemEntries(items: List<MusicItem>): List<PodEntry> {
        val songsOnPage = items.mapNotNull { it.song }
        return items.map { item ->
            if (item.kind == ItemKind.SONG && item.song != null) {
                val song = item.song
                PodEntry(
                    row = PodRow(
                        title = item.title,
                        subtitle = item.subtitle.ifBlank { song.artist },
                        thumbnail = item.thumbnail ?: song.thumbnail,
                        chevron = false,
                    ),
                    song = song,
                    onSelect = {
                        val idx = songsOnPage.indexOf(song).coerceAtLeast(0)
                        playSongAndOpen(songsOnPage, idx)
                    },
                )
            } else {
                PodEntry(
                    row = PodRow(
                        title = item.title,
                        subtitle = item.subtitle.ifBlank { null },
                        thumbnail = item.thumbnail,
                        chevron = true,
                    ),
                    onSelect = {
                        when (item.kind) {
                            ItemKind.ARTIST -> stack = stack.push(PodPage.Artist(item.id, item.title))
                            ItemKind.ALBUM, ItemKind.PLAYLIST -> stack = stack.push(PodPage.Playlist(item.id, item.title))
                            ItemKind.SONG -> Unit
                        }
                    },
                )
            }
        }
    }

    fun libraryPageData(tab: LibraryTab): PodPageData {
        if (!signedIn) {
            return PodPageData(emptyText = "Sign in from Settings > More settings")
        }
        return when (val state = libTabs[tab]) {
            null, is LoadState.Loading -> PodPageData(loading = true)
            is LoadState.Failed -> PodPageData(emptyText = state.message)
            is LoadState.Ready -> PodPageData(entries = musicItemEntries(state.value))
        }
    }

    fun songListEntries(songs: List<Song>): List<PodEntry> =
        songs.mapIndexed { idx, song ->
            PodEntry(
                row = PodRow(
                    title = song.title,
                    subtitle = song.artist,
                    thumbnail = song.thumbnail,
                    chevron = false,
                ),
                song = song,
                onSelect = { playSongAndOpen(songs, idx) },
            )
        }

    fun dataFor(p: PodPage): PodPageData = when (p) {
        PodPage.Main -> PodPageData(
            entries = buildList {
                if (current != null) {
                    add(
                        PodEntry(PodRow("Now Playing", chevron = true)) {
                            npMode = NowPlayingMode.NORMAL
                            scrubMs = null
                            stack = stack.push(PodPage.NowPlaying)
                        },
                    )
                }
                add(PodEntry(PodRow("Music", chevron = true)) { stack = stack.push(PodPage.Music) })
                add(PodEntry(PodRow("For You", chevron = true)) { stack = stack.push(PodPage.ForYou) })
                add(PodEntry(PodRow("Moods", chevron = true)) { stack = stack.push(PodPage.Moods) })
                add(PodEntry(PodRow("Search", chevron = true)) {
                    if (!retroTyping) keyboardOpen = true
                    stack = stack.push(PodPage.Search)
                })
                add(PodEntry(PodRow("Listen Together", chevron = true)) { overlay = PodOverlay.TOGETHER })
                add(PodEntry(PodRow("Shuffle Songs", chevron = false)) { startShuffleSongs() })
                add(PodEntry(PodRow("Settings", chevron = true)) { stack = stack.push(PodPage.Settings) })
            },
        )

        PodPage.Music -> PodPageData(
            entries = listOf(
                PodEntry(PodRow("Playlists", chevron = true)) { stack = stack.push(PodPage.Playlists) },
                PodEntry(PodRow("Liked Songs", chevron = true)) { stack = stack.push(PodPage.LikedSongs) },
                PodEntry(PodRow("Artists", chevron = true)) { stack = stack.push(PodPage.Artists) },
                PodEntry(PodRow("Albums", chevron = true)) { stack = stack.push(PodPage.Albums) },
                PodEntry(PodRow("History", chevron = true)) { stack = stack.push(PodPage.History) },
                PodEntry(PodRow("On This Phone", chevron = true)) { if (PhoneStore.isAllowed) openPhoneSongs() else askForMusic.launch(PhoneStore.permission) },
            ),
        )

        PodPage.Playlists -> libraryPageData(LibraryTab.PLAYLISTS)
        PodPage.LikedSongs -> libraryPageData(LibraryTab.SONGS)
        PodPage.Artists -> libraryPageData(LibraryTab.ARTISTS)
        PodPage.Albums -> libraryPageData(LibraryTab.ALBUMS)

        is PodPage.Playlist -> when (val state = pages["playlist:${p.id}"]) {
            null, is LoadState.Loading -> PodPageData(loading = true)
            is LoadState.Failed -> PodPageData(emptyText = state.message)
            is LoadState.Ready -> {
                val tracks = (state.value as? PlaylistPage)?.tracks.orEmpty()
                PodPageData(entries = songListEntries(tracks))
            }
        }

        is PodPage.Artist -> when (val state = pages["artist:${p.id}"]) {
            null, is LoadState.Loading -> PodPageData(loading = true)
            is LoadState.Failed -> PodPageData(emptyText = state.message)
            is LoadState.Ready -> {
                val artist = state.value as? ArtistPage
                val songEntries = artist?.songs?.let(::songListEntries).orEmpty()
                val releaseEntries = (artist?.albums.orEmpty() + artist?.singles.orEmpty()).map { item ->
                    PodEntry(
                        row = PodRow(
                            title = item.title,
                            subtitle = item.subtitle.ifBlank { null },
                            thumbnail = item.thumbnail,
                            chevron = true,
                        ),
                        onSelect = { stack = stack.push(PodPage.Playlist(item.id, item.title)) },
                    )
                }
                PodPageData(entries = songEntries + releaseEntries)
            }
        }

        PodPage.History -> when (val state = history) {
            is LoadState.Loading -> PodPageData(loading = true)
            is LoadState.Failed -> PodPageData(emptyText = state.message)
            is LoadState.Ready -> {
                val songs = state.value.flatMap { shelf -> shelf.items.mapNotNull { it.song } }
                PodPageData(entries = songListEntries(songs))
            }
        }

        PodPage.ForYou -> PodPageData(
            entries = buildList {
                add(PodEntry(PodRow("Quick Picks", chevron = true)) { stack = stack.push(PodPage.Shelf(-1, "Quick Picks")) })
                add(PodEntry(PodRow("Jump Back In", chevron = true)) { stack = stack.push(PodPage.Shelf(-2, "Jump Back In")) })
                val readyFeed = feed as? FeedState.Ready
                if (readyFeed != null) {
                    readyFeed.shelves.forEachIndexed { index, shelf ->
                        add(
                            PodEntry(PodRow(shelf.title, chevron = true)) {
                                stack = stack.push(PodPage.Shelf(index, shelf.title))
                            },
                        )
                    }
                }
            },
        )

        is PodPage.Shelf -> {
            val songs = when (p.index) {
                -1 -> quickPicks
                -2 -> recent
                else -> (feed as? FeedState.Ready)?.shelves?.getOrNull(p.index)?.items.orEmpty()
            }
            PodPageData(entries = songListEntries(songs))
        }

        PodPage.Moods -> PodPageData(
            entries = Moods.MOODS.map { mood ->
                PodEntry(PodRow(mood.label, chevron = true)) {
                    stack = stack.push(PodPage.Mood(mood.id, mood.label))
                }
            },
        )

        is PodPage.Mood -> when (val state = pages["playlist:mood:${p.id}"]) {
            null, is LoadState.Loading -> PodPageData(loading = true)
            is LoadState.Failed -> PodPageData(emptyText = state.message)
            is LoadState.Ready -> {
                val tracks = (state.value as? PlaylistPage)?.tracks.orEmpty()
                PodPageData(entries = songListEntries(tracks))
            }
        }

        PodPage.Search -> when {
            searchQuery.isBlank() -> PodPageData(
                entries = searchRecents.map { q ->
                    PodEntry(PodRow(title = q, trailing = "↺")) {
                        searchQuery = q
                        keyboardOpen = false
                        searchVm.submit(q)
                        stack = stack.replaceCurrent(PodFrame(PodPage.Search))
                    }
                },
                emptyText = "Type to search",
            )
            keyboardOpen -> PodPageData(
                entries = searchSuggestions.map { s ->
                    PodEntry(PodRow(title = s)) {
                        searchQuery = s
                        keyboardOpen = false
                        searchVm.submit(s)
                        stack = stack.replaceCurrent(PodFrame(PodPage.Search))
                    }
                },
                emptyText = "No suggestions",
            )
            else -> when (val state = searchResults) {
                null -> PodPageData(entries = emptyList(), emptyText = "No results")
                is LoadState.Loading -> PodPageData(loading = true)
                is LoadState.Failed -> PodPageData(emptyText = state.message)
                is LoadState.Ready -> {
                    val res = state.value
                    val items = buildList {
                        res.top?.let { add(it) }
                        addAll(res.artists)
                        addAll(res.songs)
                        addAll(res.albums)
                        addAll(res.playlists)
                    }
                    PodPageData(entries = musicItemEntries(items), emptyText = "No results")
                }
            }
        }

        PodPage.Settings -> PodPageData(
            entries = listOf(
                PodEntry(PodRow("Skin", trailing = skin.label)) {
                    val next = AvailableSkins[(AvailableSkins.indexOf(skin) + 1) % AvailableSkins.size]
                    SkinPref.set(next)
                },
                PodEntry(
                    PodRow(
                        "Body",
                        trailing = when (podBody) {
                            PodBody.WHITE -> "White"
                            PodBody.BLACK -> "Black"
                            PodBody.SILVER -> "Silver"
                        },
                    ),
                ) {
                    val next = PodBody.entries[(PodBody.entries.indexOf(podBody) + 1) % PodBody.entries.size]
                    PodPrefs.setBody(next)
                },
                PodEntry(
                    PodRow(
                        "Screen",
                        trailing = when (screenStyle) {
                            PodScreenStyle.COLOUR -> "Colour"
                            PodScreenStyle.MONO -> "Mono"
                        },
                    ),
                ) {
                    val next = PodScreenStyle.entries[(PodScreenStyle.entries.indexOf(screenStyle) + 1) % PodScreenStyle.entries.size]
                    PodPrefs.setScreen(next)
                },
                PodEntry(PodRow("Click sound", trailing = if (clickerOn) "On" else "Off")) {
                    PodPrefs.setClicker(!clickerOn)
                },
                PodEntry(PodRow("Vibration", trailing = if (hapticsOn) "On" else "Off")) {
                    PodPrefs.setHaptics(!hapticsOn)
                },
                PodEntry(PodRow("Retro typing", trailing = if (retroTyping) "On" else "Off")) {
                    PodPrefs.setRetroTyping(!retroTyping)
                },
                PodEntry(PodRow("Show tips again")) {
                    PodPrefs.setTipsSeen(false)
                },
                PodEntry(PodRow("More settings…", chevron = true)) {
                    overlay = PodOverlay.SETTINGS
                },
            ),
        )

        is PodPage.SongActions -> {
            val s = p.song
            val liked = likeStatuses[s.videoId] == LikeStatus.LIKE
            PodPageData(
                entries = listOfNotNull(
                    PodEntry(PodRow("Play Next")) {
                        vm.playNext(s)
                        Toast.makeText(context, "Done", Toast.LENGTH_SHORT).show()
                        stack = stack.pop()
                    },
                    PodEntry(PodRow("Add to Up Next")) {
                        vm.addToQueue(s)
                        Toast.makeText(context, "Done", Toast.LENGTH_SHORT).show()
                        stack = stack.pop()
                    },
                    if (PhoneId.isSong(s.videoId)) null else PodEntry(PodRow("Save to Playlist")) {
                        playlistActions.openSaveSheet(s)
                    },
                    PodEntry(PodRow(if (liked) "Unlike" else "Like")) {
                        likesVm.toggle(s.videoId)
                        Toast.makeText(context, "Done", Toast.LENGTH_SHORT).show()
                        stack = stack.pop()
                    },
                    PodEntry(PodRow("Search this Artist")) {
                        searchQuery = s.artist
                        keyboardOpen = false
                        searchVm.onQueryChange(s.artist)
                        searchVm.submit(s.artist)
                        stack = stack.pop().push(PodPage.Search)
                    },
                ),
            )
        }

        PodPage.NowPlaying -> PodPageData()
    }

    val pageData = dataFor(page)
    val pageRows = remember(pageData.entries) { pageData.entries.map { it.row } }

    val latestPage by rememberUpdatedState(page)
    val latestFrame by rememberUpdatedState(currentFrame)
    val latestEntries by rememberUpdatedState(pageData.entries)
    val latestVisibleRows by rememberUpdatedState(visibleRows)
    val latestNpMode by rememberUpdatedState(npMode)
    val latestCurrent by rememberUpdatedState(current)
    val latestPositionMs by rememberUpdatedState(positionMs)
    val latestDurationMs by rememberUpdatedState(durationMs)
    val latestUpNext by rememberUpdatedState(upNext)
    val latestUpNextFrame by rememberUpdatedState(upNextFrame)
    val latestKeyboardOpen by rememberUpdatedState(keyboardOpen)
    val latestRetroTyping by rememberUpdatedState(retroTyping)
    val latestSearchQuery by rememberUpdatedState(searchQuery)
    val latestTipsSeen by rememberUpdatedState(tipsSeen)

    fun advanceTip() {
        if (tipIndex < 2) {
            tipIndex++
        } else {
            PodPrefs.setTipsSeen(true)
        }
    }

    fun adjustVolume(steps: Int): Boolean {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return false
        val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        val cur = am.getStreamVolume(AudioManager.STREAM_MUSIC)
        val next = PodScrub.volumeIndex(cur, steps, max)
        am.setStreamVolume(AudioManager.STREAM_MUSIC, next, 0)
        currentVolume = if (max > 0) next.toFloat() / max.toFloat() else 0f
        volumeShownUntil = SystemClock.uptimeMillis() + 1500L
        return next != cur
    }

    fun handleMenu() {
        when {
            overlay != null -> overlay = null
            latestPage == PodPage.Search && latestKeyboardOpen -> keyboardOpen = false
            latestPage == PodPage.Search && latestRetroTyping && latestSearchQuery.isNotBlank() -> {
                searchQuery = PodLetters.apply(latestSearchQuery, PodLetters.DELETE)
            }
            latestPage == PodPage.NowPlaying && latestNpMode != NowPlayingMode.NORMAL -> {
                scrubMs = null
                npMode = NowPlayingMode.NORMAL
            }
            else -> stack = stack.pop()
        }
    }

    BackHandler(enabled = overlay != null || stack.canGoBack || npMode != NowPlayingMode.NORMAL || keyboardOpen) {
        handleMenu()
    }

    val wheelActions = remember {
        PodWheelActions(
            onStep = { rows ->
                if (!latestTipsSeen) return@PodWheelActions false
                when (latestPage) {
                    PodPage.NowPlaying -> when (latestNpMode) {
                        NowPlayingMode.NORMAL, NowPlayingMode.LYRICS -> adjustVolume(rows)
                        NowPlayingMode.SCRUB -> {
                            val base = scrubMs ?: latestPositionMs
                            val step = PodScrub.seekStepMs(latestDurationMs)
                            val next = PodScrub.clampPosition(base + rows * step, latestDurationMs)
                            val changed = next != base
                            scrubMs = next
                            scrubToken++
                            changed
                        }
                        NowPlayingMode.UP_NEXT -> {
                            val moved = PodNav.move(latestUpNextFrame, rows, latestUpNext.size, latestVisibleRows)
                            upNextFrame = moved
                            moved.selected != latestUpNextFrame.selected
                        }
                    }
                    PodPage.Search -> {
                        val moved = PodNav.move(latestFrame, rows, latestEntries.size, latestVisibleRows)
                        stack = stack.replaceCurrent(moved)
                        if (moved.selected == latestFrame.selected && rows != 0) {
                            bounceDir = if (rows > 0) 1 else -1
                            bounceKey++
                            false
                        } else {
                            moved.selected != latestFrame.selected
                        }
                    }
                    else -> {
                        val moved = PodNav.move(latestFrame, rows, latestEntries.size, latestVisibleRows)
                        stack = stack.replaceCurrent(moved)
                        if (abs(rows) >= 2 && latestEntries.isNotEmpty()) {
                            letter = PodNav.indexLetter(latestEntries[moved.selected].row.title)
                            letterToken++
                        }
                        if (moved.selected == latestFrame.selected && rows != 0) {
                            bounceDir = if (rows > 0) 1 else -1
                            bounceKey++
                            false
                        } else {
                            moved.selected != latestFrame.selected
                        }
                    }
                }
            },
            onCenter = {
                if (!latestTipsSeen) {
                    advanceTip()
                    return@PodWheelActions
                }
                when (latestPage) {
                    PodPage.NowPlaying -> {
                        if (latestNpMode == NowPlayingMode.UP_NEXT && latestUpNext.isNotEmpty()) {
                            val idx = latestUpNextFrame.selected.coerceIn(0, latestUpNext.lastIndex)
                            playQueuedAndOpen(idx)
                        } else {
                            scrubMs = null
                            npMode = latestNpMode.next()
                        }
                    }
                    PodPage.Search -> {
                        if (latestRetroTyping) {
                            searchQuery = PodLetters.apply(latestSearchQuery, PodLetters.SPACE)
                        } else {
                            latestEntries.getOrNull(latestFrame.selected)?.onSelect?.invoke()
                        }
                    }
                    else -> {
                        latestEntries.getOrNull(latestFrame.selected)?.onSelect?.invoke()
                    }
                }
            },
            onCenterHold = {
                if (!latestTipsSeen) return@PodWheelActions
                when (latestPage) {
                    PodPage.NowPlaying -> {
                        latestCurrent?.let { stack = stack.push(PodPage.SongActions(it)) }
                    }
                    PodPage.Search -> {
                        if (latestRetroTyping) {
                            if (latestSearchQuery.isNotBlank()) {
                                keyboardOpen = false
                                searchVm.submit(latestSearchQuery)
                                stack = stack.replaceCurrent(PodFrame(PodPage.Search))
                            }
                        } else {
                            latestEntries.getOrNull(latestFrame.selected)?.song?.let {
                                stack = stack.push(PodPage.SongActions(it))
                            }
                        }
                    }
                    else -> {
                        latestEntries.getOrNull(latestFrame.selected)?.song?.let {
                            stack = stack.push(PodPage.SongActions(it))
                        }
                    }
                }
            },
            onMenu = {
                if (!latestTipsSeen) return@PodWheelActions
                handleMenu()
            },
            onMenuHold = {
                if (!latestTipsSeen) return@PodWheelActions
                overlay = null
                keyboardOpen = false
                scrubMs = null
                npMode = NowPlayingMode.NORMAL
                stack = stack.home()
            },
            onPrev = {
                if (!latestTipsSeen) return@PodWheelActions
                vm.previous()
            },
            onNext = {
                if (!latestTipsSeen) return@PodWheelActions
                vm.next()
            },
            onSeekHold = { dir ->
                if (!latestTipsSeen) return@PodWheelActions
                val target = PodScrub.clampPosition(latestPositionMs + dir * 5_000L, latestDurationMs)
                vm.seekTo(target)
            },
            onPlayPause = {
                if (!latestTipsSeen) return@PodWheelActions
                vm.togglePlay()
            },
        )
    }

    val title = when (page) {
        PodPage.Main -> "dot(.)"
        PodPage.Music -> "Music"
        PodPage.Playlists -> "Playlists"
        PodPage.LikedSongs -> "Liked Songs"
        PodPage.Artists -> "Artists"
        PodPage.Albums -> "Albums"
        PodPage.History -> "History"
        PodPage.ForYou -> "For You"
        is PodPage.Shelf -> page.title
        PodPage.Moods -> "Moods"
        is PodPage.Mood -> page.label
        is PodPage.Playlist -> page.title
        is PodPage.Artist -> page.name
        PodPage.Search -> "Search"
        PodPage.Settings -> "Settings"
        PodPage.NowPlaying -> when (npMode) {
            NowPlayingMode.LYRICS -> "Lyrics"
            NowPlayingMode.UP_NEXT -> "Up Next"
            else -> "Now Playing"
        }
        is PodPage.SongActions -> page.song.title
    }

    val indexText = remember(current, playedQueue) {
        val curId = current?.videoId
        if (curId != null) {
            val idx = playedQueue.indexOfFirst { it.videoId == curId }
            if (idx >= 0) "${idx + 1} of ${playedQueue.size}" else ""
        } else {
            ""
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        PodShell(
            body = podBody,
            screen = {
                PodLcd(
                    theme = theme,
                    title = title,
                    isPlaying = if (current != null) isPlaying else null,
                    batteryPercent = batteryPercent,
                    onBack = if (page == PodPage.Main) null else ({ handleMenu() }),
                ) {
                    when (page) {
                        PodPage.Main -> PodMainMenu(
                            theme = theme,
                            rows = pageRows,
                            frame = currentFrame,
                            coverUrl = current?.thumbnail,
                            coverCaption = current?.title,
                            onVisibleRows = { visibleRows = it },
                            onTap = { idx ->
                                stack = stack.replaceCurrent(PodNav.select(currentFrame, idx, pageData.entries.size, visibleRows))
                                pageData.entries.getOrNull(idx)?.onSelect?.invoke()
                            },
                            onScrollRows = { delta ->
                                stack = stack.replaceCurrent(PodNav.move(currentFrame, delta, pageData.entries.size, visibleRows))
                            },
                        )

                        PodPage.NowPlaying -> if (npMode == NowPlayingMode.LYRICS) {
                            PodLyricsScreen(
                                theme = theme,
                                song = current,
                                isPlaying = isPlaying,
                                positionMs = positionMs,
                                durationMs = durationMs,
                                lyricsState = lyricsState,
                                lyricsOffset = lyricsOffset,
                                embedded = true,
                                onClose = { npMode = NowPlayingMode.NORMAL },
                                onSeek = vm::seekTo,
                                onPrevious = vm::previous,
                                onTogglePlay = vm::togglePlay,
                                onNext = vm::next,
                            )
                        } else {
                            PodNowPlaying(
                                theme = theme,
                                mode = npMode,
                                song = current,
                                indexText = indexText,
                                isPlaying = isPlaying,
                                positionMs = positionMs,
                                durationMs = durationMs,
                                scrubMs = scrubMs,
                                volume = currentVolume,
                                lyricsState = lyricsState,
                                lyricsOffset = lyricsOffset,
                                upNext = upNext,
                                upNextFrame = upNextFrame,
                                onUpNextVisibleRows = { visibleRows = it },
                                onTapUpNext = { idx ->
                                    if (idx in upNext.indices) {
                                        playQueuedAndOpen(idx)
                                    }
                                },
                                onScrollUpNext = { delta ->
                                    upNextFrame = PodNav.move(upNextFrame, delta, upNext.size, visibleRows)
                                },
                                onTapScreen = {
                                    npMode = npMode.next()
                                    scrubMs = null
                                },
                            )
                        }

                        PodPage.Search -> {
                            val sectionTitle = when {
                                searchQuery.isBlank() -> "Recent searches"
                                keyboardOpen -> "Suggestions"
                                else -> "Results"
                            }
                            PodSearch(
                                theme = theme,
                                query = searchQuery,
                                keyboardOpen = keyboardOpen,
                                retro = retroTyping,
                                dialLetter = dialLetter,
                                sectionTitle = sectionTitle,
                                rows = pageRows,
                                frame = currentFrame,
                                loading = pageData.loading,
                                emptyText = pageData.emptyText,
                                onVisibleRows = { visibleRows = it },
                                onTapRow = { idx ->
                                    stack = stack.replaceCurrent(PodNav.select(currentFrame, idx, pageData.entries.size, visibleRows))
                                    pageData.entries.getOrNull(idx)?.onSelect?.invoke()
                                },
                                onLongPressRow = { idx ->
                                    pageData.entries.getOrNull(idx)?.song?.let {
                                        stack = stack.push(PodPage.SongActions(it))
                                    }
                                },
                                onScrollRows = { delta ->
                                    stack = stack.replaceCurrent(PodNav.move(currentFrame, delta, pageData.entries.size, visibleRows))
                                },
                                onTapField = { keyboardOpen = true },
                                onKeyboardText = { searchQuery = it },
                                onKeyboardDone = {
                                    keyboardOpen = false
                                    if (searchQuery.isNotBlank()) {
                                        searchVm.submit(searchQuery)
                                        stack = stack.replaceCurrent(PodFrame(PodPage.Search))
                                    }
                                },
                            )
                        }

                        else -> PodList(
                            theme = theme,
                            rows = pageRows,
                            frame = currentFrame,
                            loading = pageData.loading,
                            emptyText = pageData.emptyText,
                            letter = letter,
                            onVisibleRows = { visibleRows = it },
                            onTap = { idx ->
                                stack = stack.replaceCurrent(PodNav.select(currentFrame, idx, pageData.entries.size, visibleRows))
                                pageData.entries.getOrNull(idx)?.onSelect?.invoke()
                            },
                            onLongPress = { idx ->
                                pageData.entries.getOrNull(idx)?.song?.let {
                                    stack = stack.push(PodPage.SongActions(it))
                                }
                            },
                            onScrollRows = { delta ->
                                stack = stack.replaceCurrent(PodNav.move(currentFrame, delta, pageData.entries.size, visibleRows))
                            },
                            bounceKey = bounceKey,
                            bounceDir = bounceDir,
                        )
                    }

                    if (!tipsSeen) {
                        val (tipTitle, tipBody) = when (tipIndex) {
                            0 -> "Scroll" to "Turn your thumb around the wheel, or just swipe up and down on it. Each step clicks."
                            1 -> "Select & options" to "Press the centre to open or play. Hold the centre for song options."
                            else -> "Back & home" to "MENU goes back (or swipe right on the screen). Hold MENU to jump home."
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(theme.background.copy(alpha = 0.96f))
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null,
                                ) { advanceTip() }
                                .padding(14.dp),
                        ) {
                            Column(
                                modifier = Modifier.fillMaxSize(),
                                verticalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(
                                        text = tipTitle,
                                        fontFamily = theme.font,
                                        fontSize = theme.titleSize,
                                        fontWeight = FontWeight.Bold,
                                        color = theme.text,
                                    )
                                    Text(
                                        text = tipBody,
                                        fontFamily = theme.font,
                                        fontSize = theme.subSize,
                                        color = theme.text,
                                    )
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = "${tipIndex + 1}/3",
                                        fontFamily = theme.font,
                                        fontSize = theme.subSize,
                                        color = theme.subText,
                                    )
                                    Text(
                                        text = "Centre ▸ next",
                                        fontFamily = theme.font,
                                        fontSize = theme.subSize,
                                        color = theme.subText,
                                    )
                                }
                            }
                        }
                    }
                }
            },
            wheel = { d ->
                val useMomentum = when (page) {
                    PodPage.NowPlaying, PodPage.Settings -> false
                    PodPage.Search -> !retroTyping && pageRows.size > 12
                    else -> pageRows.size > 12
                }
                PodClickWheel(
                    podBody,
                    d,
                    wheelActions,
                    momentum = useMomentum,
                    dial = page == PodPage.Search && retroTyping,
                    onDialHover = { dialLetter = it },
                    onDialType = { searchQuery = PodLetters.apply(searchQuery, it) },
                )
            },
        )

        when (overlay) {
            PodOverlay.SETTINGS -> Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Dot.Black)
                    .systemBarsPadding(),
            ) {
                SettingsScreen(
                    onBack = { overlay = null },
                    onOpenUrl = { url -> context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) },
                )
            }

            PodOverlay.TOGETHER -> Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Dot.Black)
                    .systemBarsPadding(),
            ) {
                ListenTogetherScreen(
                    defaultName = accountName ?: Build.MODEL,
                    currentVideoId = current?.videoId,
                    onBack = { overlay = null },
                )
            }

            null -> Unit
        }
    }
}
