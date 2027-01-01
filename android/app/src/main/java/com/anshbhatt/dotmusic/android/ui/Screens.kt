package com.anshbhatt.dotmusic.android.ui

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import com.anshbhatt.dotmusic.android.auth.AccountProfile
import com.anshbhatt.dotmusic.android.auth.WebSessionMode
import com.anshbhatt.dotmusic.android.auth.YtMusicLoginOverlay
import com.anshbhatt.dotmusic.android.data.ArtistLookup
import com.anshbhatt.dotmusic.android.data.ArtistPage
import com.anshbhatt.dotmusic.android.data.BlockedArtists
import com.anshbhatt.dotmusic.android.data.ItemKind
import com.anshbhatt.dotmusic.android.data.LikeStatus
import com.anshbhatt.dotmusic.android.data.MusicItem
import com.anshbhatt.dotmusic.android.data.PlaylistEdit
import com.anshbhatt.dotmusic.android.data.PlaylistPage
import com.anshbhatt.dotmusic.android.data.Song
import com.anshbhatt.dotmusic.android.data.lyrics.Lyrics
import com.anshbhatt.dotmusic.android.data.party.PartyClient
import com.anshbhatt.dotmusic.android.data.scrobble.Scrobbler
import com.anshbhatt.dotmusic.android.local.PhoneId
import com.anshbhatt.dotmusic.android.playback.Device
import com.anshbhatt.dotmusic.android.playback.Handoff
import com.anshbhatt.dotmusic.android.playback.QueueSession
import com.anshbhatt.dotmusic.android.playback.QueueStore
import com.anshbhatt.dotmusic.android.playback.RepeatMode
import com.anshbhatt.dotmusic.android.playback.SleepTimer
import com.anshbhatt.dotmusic.android.ui.player.PlayerBackground
import com.anshbhatt.dotmusic.android.ui.player.PlayerStylePref
import com.anshbhatt.dotmusic.android.ui.pod.PodApp
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.haze
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

@Suppress("UNCHECKED_CAST")
@Composable
fun DotScreen(vm: PlayerViewModel) {
    val error by vm.error.collectAsStateWithLifecycle()
    val current by vm.current.collectAsStateWithLifecycle()
    val isPlaying by vm.isPlaying.collectAsStateWithLifecycle()
    val isBuffering by vm.isBuffering.collectAsStateWithLifecycle()
    val homeVm: HomeViewModel = viewModel()
    val libVm: LibraryViewModel = viewModel()
    val searchVm: SearchViewModel = viewModel()
    val likesVm: LikesViewModel = viewModel()
    val lyricsVm: LyricsViewModel = viewModel()
    val playlistActions: PlaylistActionsViewModel = viewModel()
    val likeStatuses by likesVm.statuses.collectAsStateWithLifecycle()
    val lyricsState by lyricsVm.lyrics.collectAsStateWithLifecycle()
    val lyricsOffset by lyricsVm.offset.collectAsStateWithLifecycle()
    val sheetSong by playlistActions.sheetSong.collectAsStateWithLifecycle()
    val saveOptions by playlistActions.options.collectAsStateWithLifecycle()
    val owned by libVm.owned.collectAsStateWithLifecycle()
    val blocked by BlockedArtists.list.collectAsStateWithLifecycle()
    val history by libVm.history.collectAsStateWithLifecycle()
    val showingHistory by libVm.showingHistory.collectAsStateWithLifecycle()
    val libTab by libVm.tab.collectAsStateWithLifecycle()
    val libTabs by libVm.tabs.collectAsStateWithLifecycle()
    val pages by libVm.pages.collectAsStateWithLifecycle()
    var nav by rememberSaveable(stateSaver = NavStacks.Saver) { mutableStateOf(NavStacks()) }
    val openPage: (Route) -> Unit = { nav = nav.open(it) }
    val back: () -> Unit = { nav = nav.back() ?: nav }
    // What the card shows goes along, so the page has its title and cover from the first frame.
    val openItem: (MusicItem) -> Unit = { item ->
        val preview = PagePreview(item.title, item.thumbnail.ifBlank { null }, item.subtitle)
        when (item.kind) {
            ItemKind.SONG -> item.song?.let { vm.playSong(listOf(it), 0) }
            ItemKind.ALBUM, ItemKind.PLAYLIST -> openPage(Route.Playlist(item.id, preview))
            ItemKind.ARTIST -> openPage(Route.Artist(item.id, preview))
        }
    }
    val openMood: (MoodTile) -> Unit = { openPage(Route.Playlist("mood:" + it.id, PagePreview(it.label))) }
    val recent by homeVm.recent.collectAsStateWithLifecycle()
    val quickPicks by homeVm.quickPicks.collectAsStateWithLifecycle()
    val loadingPicks by homeVm.loadingPicks.collectAsStateWithLifecycle()
    LaunchedEffect(current?.videoId) { current?.let(homeVm::onPlayed) }
    LaunchedEffect(current?.videoId) { lyricsVm.load(current) }
    val account by vm.account.collectAsStateWithLifecycle()
    val feed by homeVm.feed.collectAsStateWithLifecycle()
    val loadingMore by homeVm.loadingMore.collectAsStateWithLifecycle()
    // Another account has other pages. What is loaded stays when only the screen was made anew.
    val accountId = account?.let { "${it.name} ${it.email}" }
    var shownAccount by rememberSaveable { mutableStateOf(accountId) }
    LaunchedEffect(accountId) {
        val changed = accountId != shownAccount
        shownAccount = accountId
        if (changed) { nav = nav.withoutPages(); libVm.reset(); likesVm.clear() }
        if (changed || homeVm.feed.value !is FeedState.Ready) homeVm.reload()
    }
    LaunchedEffect(current?.videoId, account) {
        val id = current?.videoId
        if (id != null && (account != null || PhoneId.isSong(id))) likesVm.ensure(id)
    }
    val premiumAudio by vm.premiumAudio.collectAsStateWithLifecycle()
    val verifyingSession by vm.verifyingSession.collectAsStateWithLifecycle()
    val session by vm.session.collectAsStateWithLifecycle()
    val repeat by vm.repeat.collectAsStateWithLifecycle()
    val shuffle by vm.shuffle.collectAsStateWithLifecycle()
    val rate by vm.rate.collectAsStateWithLifecycle()
    val sleep by vm.sleep.collectAsStateWithLifecycle()
    val crossfade by vm.crossfade.collectAsStateWithLifecycle()
    val activeDevice by vm.activeDevice.collectAsStateWithLifecycle()
    val switching by vm.switching.collectAsStateWithLifecycle()
    val context = LocalContext.current
    LaunchedEffect(Unit) { Effects.init(context) }
    LaunchedEffect(Unit) { SkinPref.init(context) }
    LaunchedEffect(Unit) { UpdateCheck.check() }
    val reduceEffects by Effects.reduce.collectAsStateWithLifecycle()
    val skin by SkinPref.skin.collectAsStateWithLifecycle()
    val toast: (String) -> Unit = { Toast.makeText(context, it, Toast.LENGTH_SHORT).show() }
    LaunchedEffect(Unit) {
        vm.queueMessages.collect { toast(it) }
    }
    LaunchedEffect(Unit) {
        vm.deviceMessages.collect { toast(it) }
    }
    LaunchedEffect(Unit) {
        vm.roomMessages.collect { toast(it) }
    }
    LaunchedEffect(Unit) {
        likesVm.messages.collect { toast(it) }
    }
    LaunchedEffect(Unit) {
        playlistActions.messages.collect { toast(it) }
    }
    LaunchedEffect(Unit) {
        libVm.messages.collect { toast(it) }
    }
    LaunchedEffect(Unit) {
        Scrobbler.messages.collect { toast(it) }
    }

    var expanded by rememberSaveable { mutableStateOf(false) }
    // Tapping an artist's name closes the player and opens the page at once; the page finds the artist.
    val openArtistByName: (String) -> Unit = { name ->
        expanded = false
        val here = nav.page.route as? Route.Artist
        val onPhone = PhoneId.artistName(name)
        when {
            onPhone != null -> if (!here?.id.equals(name, ignoreCase = true)) openPage(Route.Artist(name, PagePreview(onPhone)))
            !here?.name.equals(name, ignoreCase = true) -> openPage(Route.Artist(null, PagePreview(name)))
        }
    }
    val artistIds = remember { mutableStateMapOf<String, String>() }
    var fanOpen by remember { mutableStateOf(false) }
    var fanHover by remember { mutableStateOf<Tab?>(null) }
    val haptics = rememberHaptics()
    val fanMinPx = with(LocalDensity.current) { 44.dp.toPx() }
    val tabsButton = remember { Spot() }
    val shellScope = rememberCoroutineScope()
    val header = rememberHeaderSlide()
    val homeListState = rememberLazyListState()
    val topTaps = remember { Tab.entries.associateWith { TopTaps() } }
    // A tap on the tab you are on: back to its first page, and from there to its top. Only Search closes.
    fun goToTab(t: Tab) {
        fanOpen = false
        fanHover = null
        if (t == Tab.SEARCH) {
            nav = nav.search()
            return
        }
        if (t != nav.tab || nav.stack.isNotEmpty()) {
            nav = nav.tap(t)
            return
        }
        topTaps.getValue(t).tap()
        if (t == Tab.HOME) {
            header.settle(0f)
            shellScope.launch { homeListState.animateScrollToItem(0) }
        }
    }
    var showDevices by rememberSaveable { mutableStateOf(false) }
    var showAccountDialog by rememberSaveable { mutableStateOf(false) }
    var showQueue by rememberSaveable { mutableStateOf(false) }
    var loginMode by remember { mutableStateOf<WebSessionMode?>(null) }
    val focusManager = LocalFocusManager.current
    val hazeState = remember { HazeState() }
    val overlayHaze = remember { OverlayHazeHolder() }
    val menuHost = remember { GlassMenuHost() }
    val songMenu = remember { SongMenu() }
    var homeFocusArt by remember { mutableStateOf<String?>(null) }
    val backdropUrl = homeFocusArt?.takeIf { nav.page == PageAt(Tab.HOME) } ?: current?.thumbnail
    val glassLight = rememberGlassLight(if (skin == Skin.GLASS) backdropUrl else null)
    LaunchedEffect(current?.thumbnail, skin) {
        // The player opens with its background ready.
        if (skin == Skin.GLASS) prepareCoverWash(context, current?.thumbnail)
    }
    LaunchedEffect(nav.page.key) {
        header.settle(0f)
        focusManager.clearFocus()
    }
    // A search field left in focus would take the first press of Back from the player.
    LaunchedEffect(expanded) { if (expanded) focusManager.clearFocus() }
    val roomControl = rememberRoomControl()
    val computer = activeDevice as? Device.Computer
    val upNext = session.upcoming.map { it.song }
    // Only this phone's own queue can be put back together; in a room its order is for those in control.
    val moveUpNext = if (computer == null && roomControl != false) vm::moveInQueue else null
    val removeUpNext = if (roomControl != false) vm::removeFromQueue else null
    val undoUpNext = if (computer == null && roomControl == null) vm::undoRemoveFromQueue else null
    val clearUpNext = if (computer == null && roomControl == null) vm::clearQueue else null

    Box(
        modifier = Modifier.fillMaxSize()
    ) {
        CompositionLocalProvider(
            LocalHazeState provides hazeState,
            LocalOverlayHaze provides overlayHaze,
            LocalReduceEffects provides reduceEffects,
            LocalSkin provides skin,
            LocalGlassLight provides glassLight,
            LocalGlassMenuHost provides menuHost,
            LocalOpenArtist provides openArtistByName,
            LocalSongMenu provides songMenu,
            LocalSongActions provides SongActions(
                saveToPlaylist = playlistActions::openSaveSheet,
                toggleBlock = { s ->
                    BlockedArtists.artistToBlock(s)?.let { a ->
                        if (BlockedArtists.isSongBlocked(s, blocked)) {
                            BlockedArtists.remove(a)
                            toast("${a.name} can be picked again")
                        } else {
                            BlockedArtists.add(a)
                            toast("${a.name} won't be picked for you")
                        }
                    }
                },
                isBlocked = { s -> BlockedArtists.isSongBlocked(s, blocked) },
                playNext = vm::playNext,
                addToQueue = vm::addToQueue,
            ),
        ) {
        if (skin != Skin.POD) {
        LaunchedEffect(error) { error?.let(toast) }
        OpenFromOutside(vm) { place ->
            showQueue = false
            showDevices = false
            fanOpen = false
            expanded = place == AppLinks.Place.PLAY
            when (place) {
                AppLinks.Place.PLAY -> Unit
                AppLinks.Place.SEARCH -> nav = nav.start(Tab.SEARCH)
                AppLinks.Place.LIBRARY -> nav = nav.start(Tab.LIBRARY)
            }
        }
        val signature = skin == Skin.SIGNATURE
        val fit = rememberDockFit()
        val motion = remember { PageMotion(nav.page) }
        BehindPlayer {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .then(if (reduceEffects || skin.solid) Modifier else Modifier.haze(hazeState))
        ) {
            ArtworkBackdrop(imageUrl = backdropUrl)
            PageHost(
                nav = nav,
                motion = motion,
                onBack = back,
                paper = { if (signature) Box(Modifier.fillMaxSize().background(Dot.Black)) else ArtworkBackdrop(backdropUrl) },
                // Signature: Search is a circle that grows from its button, and closes into it.
                reveals = { signature && it == PageAt(Tab.SEARCH) },
                modifier = if (signature) {
                    // Pages live on a sheet whose bottom corners curve over the dark base. It ends
                    // above the bar, with 10 dp of breathing room between the two and below the bar.
                    Modifier
                        .fillMaxSize()
                        .navigationBarsPadding()
                        .padding(bottom = (fit.circle + 20f).dp)
                        .sheet()
                        .background(Dot.Black)
                } else {
                    Modifier.fillMaxSize()
                },
            ) { page ->
                val onHome = page == PageAt(Tab.HOME)
                val statusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
                val pageTop = when (page.route) {
                    is Route.Playlist, is Route.Artist -> 0.dp   // these pages handle the status bar themselves (edge-to-edge hero)
                    Route.Settings, Route.Remote -> statusTop
                    null -> if (onHome) 0.dp else statusTop + TabTop
                }
                CompositionLocalProvider(LocalTopTaps provides topTaps.getValue(page.tab).takeIf { page.route == null }) {
                val scroll = rememberPageScroll(header.takeIf { onHome })
                Box(
                    Modifier
                        .fillMaxSize()
                        .then(if (signature) Modifier else Modifier.navigationBarsPadding())
                        .padding(top = pageTop)
                        .nestedScroll(scroll),
                ) {
                val top = page.route
                if (top != null) {
                    when (top) {
                        is Route.Playlist -> if (top.id == PhoneId.EVERYTHING) OnThisPhoneScreen(
                            currentVideoId = current?.videoId,
                            onBack = back,
                            onOpen = openItem,
                            onPlayList = vm::playFrom,
                            onPlaySong = vm::playSongInList,
                            onPlayNext = vm::playNext,
                            onAddToQueue = vm::addToQueue,
                        ) else PhonePage(PhoneId.isAlbum(top.id), reload = { libVm.openPlaylist(top.id) }) {
                        // The page loads what it shows, so it also does when it comes back from a saved state.
                        LaunchedEffect(top.id, accountId) {
                            if (top.id.startsWith("mood:")) {
                                libVm.openMood(top.id.removePrefix("mood:"), likeStatuses.filterValues { it == LikeStatus.LIKE }.keys)
                            } else {
                                libVm.openPlaylist(top.id)
                            }
                        }
                        PlaylistPageScreen(
                            state = (pages[top.key] as? LoadState<PlaylistPage>) ?: LoadState.Loading,
                            currentVideoId = current?.videoId,
                            onBack = back,
                            onRetry = {
                                if (top.id.startsWith("mood:")) {
                                    libVm.openMood(
                                        top.id.removePrefix("mood:"),
                                        likeStatuses.filterValues { it == LikeStatus.LIKE }.keys,
                                        force = true,
                                    )
                                } else {
                                    libVm.openPlaylist(top.id, force = true)
                                }
                            },
                            onPlayList = vm::playFrom,
                            onPlaySong = vm::playSongInList,
                            onShuffle = { songs -> vm.playFrom(songs.shuffled(), 0) },
                            onRadio = { id -> libVm.radio(id, null) { vm.playFrom(it, 0) } },
                            onPlayNext = vm::playNext,
                            onAddToQueue = vm::addToQueue,
                            owned = PlaylistEdit.normalize(top.id) in owned,
                            onToggleSave = { libVm.toggleSave(top.id) },
                            onEdit = { n, d, p -> libVm.editPlaylist(top.id, n, d, p) },
                            onDelete = { libVm.deletePlaylist(top.id) { nav = nav.without(top) } },
                            onRemoveTrack = { i -> libVm.removeTrack(top.id, i) },
                            onMoveTrack = { f, t -> libVm.moveTrack(top.id, f, t) },
                            preview = top.preview,
                        )
                        }
                        is Route.Artist -> PhonePage(PhoneId.isArtist(top.id), reload = { top.id?.let(libVm::openArtist) }) {
                        // From a tap on a name the page is open while the artist is being found.
                        val id = top.id ?: artistIds[top.name]
                        LaunchedEffect(id, accountId) {
                            if (id != null) {
                                libVm.openArtist(id)
                                return@LaunchedEffect
                            }
                            val found = ArtistLookup.find(top.name)
                            if (found != null) {
                                artistIds[top.name] = found
                            } else {
                                toast("Couldn't find ${top.name}")
                                nav = nav.without(top)
                            }
                        }
                        ArtistPageScreen(
                            state = (id?.let { pages["artist:$it"] } as? LoadState<ArtistPage>) ?: LoadState.Loading,
                            currentVideoId = current?.videoId,
                            onBack = back,
                            onRetry = { id?.let { libVm.openArtist(it, force = true) } },
                            onPlaySong = vm::playSongInList,
                            onShuffle = { songs -> vm.playFrom(songs.shuffled(), 0) },
                            onRadio = { id, videoId -> libVm.radio(id, videoId) { vm.playFrom(it, 0) } },
                            onOpen = openItem,
                            onPlayNext = vm::playNext,
                            onAddToQueue = vm::addToQueue,
                            onToggleSubscribe = { id?.let(libVm::toggleSubscribe) },
                            preview = top.preview,
                        )
                        }
                        Route.Settings -> SettingsScreen(
                            onBack = back,
                            onOpenUrl = { url -> context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) },
                        )
                        Route.Remote -> RemoteScreen(
                            onBack = back,
                        )
                    }
                } else if (page.tab == Tab.HOME) {
                    HomeScreen(
                        feed = feed,
                        recent = recent,
                        quickPicks = quickPicks,
                        loadingMore = loadingMore,
                        currentVideoId = current?.videoId,
                        isPlaying = isPlaying,
                        onPlaySong = vm::playSong,
                        onPlayNext = vm::playNext,
                        onAddToQueue = vm::addToQueue,
                        onTogglePlay = vm::togglePlay,
                        onMood = openMood,
                        onSignIn = { loginMode = WebSessionMode.SIGN_IN },
                        onRetry = homeVm::reload,
                        onNearEnd = homeVm::loadMore,
                        listState = homeListState,
                        onBackdrop = { homeFocusArt = it },
                        onSeeAll = { nav = nav.start(Tab.LIBRARY); libVm.showHistory() },
                        onHistory = { nav = nav.start(Tab.LIBRARY); libVm.showHistory() },
                        onOpen = openItem,
                    )
                } else if (page.tab == Tab.EXPLORE) {
                    ExploreScreen(
                        onMood = openMood,
                    )
                } else if (page.tab == Tab.TOGETHER) {
                    ListenTogetherScreen(
                        defaultName = account?.name ?: android.os.Build.MODEL,
                        currentVideoId = current?.videoId,
                        onBack = back,
                    )
                } else if (page.tab == Tab.LIBRARY) {
                    LaunchedEffect(libTab, accountId) { libVm.load(libTab) }
                    LibraryScreen(
                        signedIn = account != null,
                        tab = libTab,
                        state = libTabs[libTab] ?: LoadState.Loading,
                        showingHistory = showingHistory,
                        history = history,
                        onSelectHistory = libVm::showHistory,
                        onRetryHistory = { libVm.loadHistory(force = true) },
                        currentVideoId = current?.videoId,
                        onSelectTab = libVm::selectTab,
                        onRetry = { libVm.load(libTab, force = true) },
                        onSignIn = { loginMode = WebSessionMode.SIGN_IN },
                        onOpen = openItem,
                        onPlayList = vm::playFrom,
                        onPlaySong = vm::playSongInList,
                        onPlayNext = vm::playNext,
                        onAddToQueue = vm::addToQueue,
                    )
                } else {
                    SearchScreen(
                        vm = searchVm,
                        currentVideoId = current?.videoId,
                        onPlaySong = vm::playSong,
                        onOpen = openItem,
                        onPlayNext = vm::playNext,
                        onAddToQueue = vm::addToQueue,
                    )
                }
                }
                if (onHome) {
                    val scrolled by remember {
                        derivedStateOf { homeListState.firstVisibleItemIndex > 0 || homeListState.firstVisibleItemScrollOffset > 24 }
                    }
                    LaunchedEffect(homeListState, scroll) {
                        // However the list gets to its top (other content, a jump), the header is there.
                        snapshotFlow { homeListState.firstVisibleItemIndex == 0 && !homeListState.canScrollBackward }
                            .collect { if (it) scroll.toTop() }
                    }
                    HeaderFade(backdropUrl, scrolled, away = { header.away })
                } else if (page.route == null && (page.tab == Tab.EXPLORE || page.tab == Tab.TOGETHER || skin == Skin.CASSETTE)) {
                    // Library and Search keep their own title or field above their lists.
                    HeaderFade(backdropUrl, scroll.scrolled, solid = TabTop, melt = 22.dp)
                }
                BarFade(backdropUrl, own = page.route?.let { ownArt(it, pages, artistIds) }, scroll)
                }
            }
        }

        ShellHeader(
            shown = { motion.share { it.route == null } * (1f - header.away) },
            home = { motion.share { it == PageAt(Tab.HOME) } },
            account = account,
            onLogo = {
                // The logo goes Home; on Home already, it scrolls back to the top.
                focusManager.clearFocus()
                goToTab(Tab.HOME)
            },
            onAccount = { if (account != null) showAccountDialog = true else loginMode = WebSessionMode.SIGN_IN },
            onSettings = { openPage(Route.Settings) },
            onRemote = { openPage(Route.Remote) },
            modifier = Modifier.align(Alignment.TopCenter),
        )

        CompositionLocalProvider(LocalOnBase provides signature) {
        val barSession = rememberBarSession(session)
        val autoplay by QueueStore.autoplay.collectAsStateWithLifecycle()
        val dock = remember(barSession, computer, roomControl, autoplay) {
            // In a room run by someone else the songs around this one are theirs to choose.
            val known = if (roomControl == false) barSession.copy(history = emptyList(), upcoming = emptyList()) else barSession
            dockQueue(known, own = computer == null && roomControl == null, more = autoplay)
        }
        val playerStyle by PlayerStylePref.style.collectAsStateWithLifecycle()
        DockRow(
            fit = fit,
            hasSong = dock != null,
            strip = { TabStrip(nav.tab, ::goToTab, height = fit.circle.dp, it) },
            tabs = {
                TabsButton(
                    // On Search the right circle is already search; show the tab you came from.
                    tab = nav.mainTab,
                    size = fit.circle.dp,
                    onClick = { fanOpen = true },
                    modifier = Modifier.reportTo(tabsButton),
                    joystick = Modifier.fanJoystick(
                        minDistancePx = fanMinPx,
                        onHoldStart = {
                            fanHover = null
                            fanOpen = true
                            haptics.hold()
                        },
                        onHover = { i ->
                            fanHover = i?.let { FanTabs[it] }
                            if (i != null) haptics.tick()
                        },
                        onRelease = { i, pointed ->
                            fanHover = null
                            // Held without sliding, the fan stays open for a tap.
                            if (i != null) goToTab(FanTabs[i]) else if (pointed) fanOpen = false
                        },
                    ),
                )
            },
            player = { modifier ->
                var shownDock by remember { mutableStateOf(dock) }
                if (dock != null) shownDock = dock
                shownDock?.let { songs ->
                    MiniPlayer(
                        queue = songs,
                        isPlaying = isPlaying,
                        isBuffering = isBuffering,
                        position = vm.positionMs,
                        duration = vm.durationMs,
                        playingOn = computer?.let(Handoff::deviceName),
                        style = playerStyle,
                        fit = fit,
                        actions = DockActions(
                            togglePlay = vm::togglePlay,
                            previous = vm::previous,
                            next = vm::next,
                            stepBack = {
                                // The song before this one, also in the middle of a song.
                                if (computer == null && roomControl == null) QueueStore.seekToMs(0L)
                                vm.previous()
                            },
                            open = { expanded = true },
                            more = {
                                val liked = likeStatuses[songs.song.videoId] == LikeStatus.LIKE
                                songMenu.show(
                                    songs.song,
                                    listOfNotNull(
                                        SongMenuEntry(
                                            if (liked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                                            if (liked) "Unlike" else "Like",
                                        ) { likesVm.toggle(songs.song.videoId) },
                                        SongMenuEntry(Icons.AutoMirrored.Rounded.QueueMusic, "Up next") { showQueue = true },
                                        SongMenuEntry(
                                            Icons.Rounded.Devices,
                                            computer?.let { "Playing on " + Handoff.deviceName(it).replaceFirstChar(Char::lowercase) } ?: "Play on another device",
                                        ) { showDevices = true },
                                        // On a narrow screen its button has no room in the bar.
                                        SongMenuEntry(Icons.Rounded.SkipPrevious, "Previous song", vm::previous).takeIf { !fit.previous },
                                    ),
                                )
                            },
                        ),
                        modifier = modifier
                            // Swipe up and the player opens under the finger.
                            .then(if (skin != Skin.CASSETTE) Modifier.expandPlayerOnDrag { expanded = it } else Modifier),
                    )
                }
            },
            search = {
                SearchButton(
                    on = nav.tab == Tab.SEARCH,
                    size = fit.circle.dp,
                    onClick = { goToTab(Tab.SEARCH) },
                    modifier = Modifier.reportTo(Flight.searchButton),
                )
            },
            modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 10.dp),
        )

        if (fanOpen) BackHandler { fanOpen = false }
        TabFan(
            open = fanOpen,
            current = nav.tab,
            hovered = fanHover,
            origin = tabsButton,
            onSelect = ::goToTab,
            onClose = { fanOpen = false; fanHover = null },
        )
        }
        }

        var lastPlayerSong by remember { mutableStateOf<Song?>(null) }
        if (current != null) lastPlayerSong = current
        val playerContent: @Composable () -> Unit = playerContent@{
            val playing = current ?: lastPlayerSong ?: return@playerContent
            NowPlayingHost(
                song = playing,
                isPlaying = isPlaying,
                isBuffering = isBuffering,
                positionFlow = vm.positionMs,
                durationFlow = vm.durationMs,
                upNext = upNext,
                hasPrevious = true,
                onTogglePlay = vm::togglePlay,
                onSeekTo = vm::seekTo,
                onPrevious = vm::previous,
                onNext = vm::next,
                onPlay = { s -> vm.playQueued(upNext.indexOf(s)) },
                onDismiss = { expanded = false },
                shuffle = shuffle,
                repeat = repeat,
                onToggleShuffle = vm::toggleShuffle,
                onCycleRepeat = vm::cycleRepeat,
                onRemoveUpNext = removeUpNext,
                onMoveUpNext = moveUpNext,
                onUndoUpNext = undoUpNext,
                onClearUpNext = clearUpNext,
                liked = current?.videoId?.let { likeStatuses[it] }?.let { it == LikeStatus.LIKE },
                onToggleLike = { current?.videoId?.let(likesVm::toggle) },
                lyricsState = lyricsState,
                lyricsOffset = lyricsOffset,
                onLyricsOffsetChange = lyricsVm::changeOffset,
                rate = rate,
                sleep = sleep,
                crossfade = crossfade,
                onRate = vm::setRate,
                onSleepMinutes = vm::setSleepMinutes,
                onSleepEndOfTrack = vm::setSleepEndOfTrack,
                onCancelSleep = vm::cancelSleep,
                onCrossfade = vm::setCrossfade,
                deviceLabel = Handoff.deviceName(activeDevice),
                remote = computer != null,
                onDevices = { showDevices = true },
            )
        }
        if (skin == Skin.CASSETTE) {
            AnimatedVisibility(
                visible = expanded && current != null,
                enter = Motion.playerEnter,
                exit = Motion.playerExit,
            ) {
                BackHandler(enabled = expanded) { expanded = false }
                playerContent()
            }
        } else {
            // The mini player grows into the player while its cover flies to its full size
            // (SignatureMotion.kt). Signature: the whole dark bar rises. Glass and Plain: the
            // pill itself opens up, with the blurred cover already showing in Glass.
            val cover = (current ?: lastPlayerSong)?.thumbnail
            PlayerExpand(
                visible = expanded && current != null,
                fromColor = if (signature) BaseColors.Base else PlainColors.Panel,
                toColor = if (!signature) PlainColors.Page else if (Dot.isLight) Dot.Black else BaseColors.Base,
                cover = cover,
                fromPill = !signature,
                background = if (skin == Skin.GLASS) ({ PlayerBackground(cover) }) else null,
                onBack = { expanded = false },
            ) { playerContent() }
        }

        GlassMenuLayer(menuHost, hazeState)
        BackHandler(enabled = menuHost.request != null) { menuHost.request = null }

        // Over the player the sheets are glass in front of it, not of the page underneath.
        CompositionLocalProvider(LocalHazeState provides (overlayHaze.state ?: hazeState)) {
            SongMenuLayer(songMenu)
            if (showQueue) {
                QueueSheet(
                    upNext = upNext,
                    onPlay = { s -> vm.playQueued(upNext.indexOf(s)) },
                    onRemove = removeUpNext,
                    onDismiss = { showQueue = false },
                    onMove = moveUpNext,
                    onUndo = undoUpNext,
                    onClear = clearUpNext,
                )
            }
        }

        if (showAccountDialog && account != null) {
            AccountDialog(
                account = account!!,
                premiumAudio = premiumAudio,
                onPremiumAudioChange = vm::setPremiumAudio,
                onSwitchChannel = {
                    showAccountDialog = false
                    loginMode = WebSessionMode.SWITCH_CHANNEL
                },
                onSignOut = {
                    showAccountDialog = false
                    vm.signOut()
                },
                onDismiss = { showAccountDialog = false },
            )
        }

        loginMode?.let { mode ->
            BackHandler { loginMode = null }
            YtMusicLoginOverlay(
                mode = mode,
                initialCookie = if (mode == WebSessionMode.SWITCH_CHANNEL) vm.activeCookie else null,
                verifying = verifyingSession,
                onDismiss = { loginMode = null },
                onCaptured = { session, onAccepted ->
                    vm.onWebSession(session) { accepted ->
                        onAccepted(accepted)
                        if (accepted) loginMode = null
                    }
                },
            )
        }
        } else {
            PodApp(
                vm = vm,
                homeVm = homeVm,
                libVm = libVm,
                searchVm = searchVm,
                likesVm = likesVm,
                lyricsVm = lyricsVm,
                playlistActions = playlistActions,
                accountName = account?.name,
                signedIn = account != null,
            )
        }

        CompositionLocalProvider(LocalHazeState provides (overlayHaze.state ?: hazeState)) {
            sheetSong?.let { song ->
                SaveToPlaylistSheet(
                    song = song,
                    options = saveOptions,
                    onToggle = playlistActions::toggle,
                    onCreate = playlistActions::create,
                    onDismiss = playlistActions::closeSheet,
                )
            }

            if (showDevices) {
                DevicePickerSheet(
                    devices = vm.availableDevices(),
                    active = activeDevice,
                    switching = switching,
                    onSelect = { d ->
                        vm.selectDevice(d)
                        showDevices = false
                    },
                    onPairComputer = {
                        showDevices = false
                        expanded = false
                        openPage(Route.Remote)
                    },
                    onDismiss = { showDevices = false },
                )
            }
        }

        DotGrain(Modifier.fillMaxSize())
        }
        UpdatePrompt()
    }
}

/** The cover a page lies on in Glass; null for pages that lie on the playing song's. */
private fun ownArt(route: Route, pages: Map<String, LoadState<Any>>, artistIds: Map<String, String>): String? {
    val art = when (route) {
        is Route.Playlist -> {
            val page = (pages[route.key] as? LoadState.Ready)?.value as? PlaylistPage
            if (page == null) route.preview?.art else page.thumbnail ?: page.tracks.firstOrNull()?.thumbnail
        }
        is Route.Artist -> {
            val page = (pages["artist:" + (route.id ?: artistIds[route.name])] as? LoadState.Ready)?.value as? ArtistPage
            page?.thumbnail ?: route.preview?.art
        }
        Route.Settings, Route.Remote -> null
    }
    return art?.takeIf { it.isNotBlank() }
}

/** In a Listen Together room: whether this phone may change what plays. Null outside of one. */
@Composable
private fun rememberRoomControl(): Boolean? {
    fun now(): Boolean? = if (PartyClient.inRoom()) PartyClient.canControl() else null
    val control by remember {
        combine(PartyClient.status, PartyClient.roomId, PartyClient.state, PartyClient.you) { _, _, _, _ -> now() }
    }.collectAsStateWithLifecycle(initialValue = remember { now() })
    return control
}

/**
 * What the bar shows. The player takes a moment to come up with the last queue after a start;
 * until then it is read from where it was saved, so the bar doesn't change under the finger.
 */
@Composable
private fun rememberBarSession(session: QueueSession): QueueSession {
    val context = LocalContext.current
    var saved by remember { mutableStateOf(if (session.current == null) QueueStore.saved(context).session else null) }
    LaunchedEffect(Unit) {
        delay(3_000)
        saved = null
    }
    return if (session.current == null) saved ?: session else session
}

/**
 * Ways in from outside: the notification and the widgets lead to the player, holding the app's
 * icon to a few places. [go] opens them; PLAY stands for the player.
 */
@Composable
private fun OpenFromOutside(vm: PlayerViewModel, go: (AppLinks.Place) -> Unit) {
    val open by rememberUpdatedState(go)
    val player by AppLinks.playerWanted.collectAsStateWithLifecycle()
    val place by AppLinks.placeWanted.collectAsStateWithLifecycle()
    // Right after a start the last song takes a moment to come back.
    suspend fun songIsBack() = withTimeoutOrNull(4_000) { vm.current.first { it != null } } != null
    LaunchedEffect(player) {
        if (!player) return@LaunchedEffect
        if (songIsBack()) open(AppLinks.Place.PLAY)
        AppLinks.playerOpened()
    }
    LaunchedEffect(place) {
        val wanted = place ?: return@LaunchedEffect
        if (wanted != AppLinks.Place.PLAY) {
            open(wanted)
        } else if (songIsBack()) {
            open(wanted)
            // The player may not be listening yet. A computer or a room is asked only once.
            val own = vm.activeDevice.value !is Device.Computer && !PartyClient.inRoom()
            for (attempt in 1..(if (own) 8 else 1)) {
                if (vm.isPlaying.value || vm.isBuffering.value) break
                vm.togglePlay()
                delay(500)
            }
        }
        AppLinks.placeOpened()
    }
}

@Composable
private fun AccountDialog(
    account: AccountProfile,
    premiumAudio: Boolean,
    onPremiumAudioChange: (Boolean) -> Unit,
    onSwitchChannel: () -> Unit,
    onSignOut: () -> Unit,
    onDismiss: () -> Unit,
) {
    if (LocalSkin.current == Skin.SIGNATURE) {
        // Signature: a centred profile, the audio setting on a soft card, full-width buttons.
        DotDialog(onDismiss = onDismiss, title = "Account") {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    modifier = Modifier
                        .size(76.dp)
                        .clip(CircleShape)
                        .background(Dot.Elevated),
                    contentAlignment = Alignment.Center,
                ) {
                    // What shows without a picture, or until it is there.
                    Icon(Icons.Rounded.Person, contentDescription = null, tint = Dot.Text2, modifier = Modifier.size(36.dp))
                    AsyncImage(
                        model = account.avatarUrl,
                        contentDescription = account.name,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = account.name,
                    style = DotText.Heading,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (account.email.isNotBlank()) {
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = account.email,
                        style = DotText.Caption,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(Squircle.Tile)
                    .background(Dot.Elevated)
                    .padding(horizontal = 14.dp, vertical = 12.dp),
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                    Text(
                        text = "YouTube Premium audio",
                        style = DotText.BodyStrong,
                    )
                    Text(
                        text = "Higher quality sound (256 kbps). Needs an active Premium plan.",
                        style = DotText.Caption,
                    )
                }
                DotSwitch(
                    checked = premiumAudio,
                    onCheckedChange = onPremiumAudioChange,
                )
            }
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                DotButton("Switch channel", onSwitchChannel, modifier = Modifier.fillMaxWidth(), kind = DotButtonKind.Secondary)
                DotButton("Sign out", onSignOut, modifier = Modifier.fillMaxWidth(), kind = DotButtonKind.Accent)
                DotButton("Done", onDismiss, modifier = Modifier.fillMaxWidth(), kind = DotButtonKind.Primary)
            }
        }
        return
    }
    DotDialog(
        onDismiss = onDismiss,
        title = account.name,
        actions = {
            DotButton("Switch channel", onSwitchChannel, kind = DotButtonKind.Ghost, small = true)
            DotButton("Done", onDismiss, kind = DotButtonKind.Secondary, small = true)
            DotButton("Sign out", onSignOut, kind = DotButtonKind.Accent, small = true)
        },
    ) {
        if (account.avatarUrl != null || account.email.isNotBlank()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (account.avatarUrl != null) {
                    AsyncImage(
                        model = account.avatarUrl,
                        contentDescription = account.name,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(Dot.Card),
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                }
                if (account.email.isNotBlank()) {
                    Text(
                        text = account.email,
                        style = DotText.Caption,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 4.dp),
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                Text(
                    text = "YouTube Premium audio",
                    style = DotText.Body,
                )
                Text(
                    text = "Higher quality sound (256 kbps). Needs an active Premium plan.",
                    style = DotText.Caption,
                )
            }
            DotSwitch(
                checked = premiumAudio,
                onCheckedChange = onPremiumAudioChange,
            )
        }
    }
}

@Composable
private fun NowPlayingHost(
    song: Song,
    isPlaying: Boolean,
    isBuffering: Boolean,
    positionFlow: StateFlow<Long>,
    durationFlow: StateFlow<Long>,
    upNext: List<Song>,
    hasPrevious: Boolean,
    onTogglePlay: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onPlay: (Song) -> Unit,
    onDismiss: () -> Unit,
    shuffle: Boolean,
    repeat: RepeatMode,
    onToggleShuffle: () -> Unit,
    onCycleRepeat: () -> Unit,
    onRemoveUpNext: ((Int) -> Unit)?,
    onMoveUpNext: ((from: Int, to: Int) -> Unit)? = null,
    onUndoUpNext: (() -> Unit)? = null,
    onClearUpNext: (() -> Unit)? = null,
    liked: Boolean?,
    onToggleLike: () -> Unit,
    lyricsState: LoadState<Lyrics>?,
    lyricsOffset: Double,
    onLyricsOffsetChange: (Double) -> Unit,
    rate: Float,
    sleep: SleepTimer?,
    crossfade: Int,
    onRate: (Float) -> Unit,
    onSleepMinutes: (Int) -> Unit,
    onSleepEndOfTrack: () -> Unit,
    onCancelSleep: () -> Unit,
    onCrossfade: (Int) -> Unit,
    deviceLabel: String,
    remote: Boolean,
    onDevices: () -> Unit,
) {
    // Passed on as a State and read only where it is drawn, so its ticks don't redraw the player.
    val position = positionFlow.collectAtRest()
    val durationMs by durationFlow.collectAsStateWithLifecycle()
    NowPlayingScreen(
        song = song,
        isPlaying = isPlaying,
        isBuffering = isBuffering,
        position = position,
        durationMs = durationMs,
        upNext = upNext,
        hasPrevious = hasPrevious,
        onTogglePlay = onTogglePlay,
        onSeekTo = onSeekTo,
        onPrevious = onPrevious,
        onNext = onNext,
        onPlay = onPlay,
        onDismiss = onDismiss,
        shuffle = shuffle,
        repeat = repeat,
        onToggleShuffle = onToggleShuffle,
        onCycleRepeat = onCycleRepeat,
        onRemoveUpNext = onRemoveUpNext,
        onMoveUpNext = onMoveUpNext,
        onUndoUpNext = onUndoUpNext,
        onClearUpNext = onClearUpNext,
        liked = liked,
        onToggleLike = onToggleLike,
        lyricsState = lyricsState,
        lyricsOffset = lyricsOffset,
        onLyricsOffsetChange = onLyricsOffsetChange,
        rate = rate,
        sleep = sleep,
        crossfade = crossfade,
        onRate = onRate,
        onSleepMinutes = onSleepMinutes,
        onSleepEndOfTrack = onSleepEndOfTrack,
        onCancelSleep = onCancelSleep,
        onCrossfade = onCrossfade,
        deviceLabel = deviceLabel,
        remote = remote,
        onDevices = onDevices,
    )
}

fun formatTime(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val min = totalSec / 60L
    val sec = totalSec % 60L
    return "$min:${sec.toString().padStart(2, '0')}"
}
