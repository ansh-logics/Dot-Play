import { useCallback, useEffect, useEffectEvent, useMemo, useRef, useState } from "react";
import { AnimatePresence } from "motion/react";
import "./App.css";
import { isDeviceId } from "./lib/deviceId";
import { DOWNLOADS } from "./lib/features";
import { DeviceView } from "./views/DeviceView";
import { PlaybackDecks } from "./components/PlaybackDecks";
import { ArtistNavigationContext } from "./components/ArtistLinks";
import { MusicContextMenu, type MusicContextTarget } from "./components/MusicContextMenu";
import { Toast } from "./components/Toast";
import { UpdatePrompt } from "./components/UpdatePrompt";
import { SearchBar } from "./components/SearchBar";
import { SidebarNav } from "./components/sidebar/SidebarNav";
import { PlayerPill } from "./components/PlayerPill";
import { SidebarPlayer } from "./components/sidebar/SidebarPlayer";
import { useAppSkin } from "./lib/appTheme";
import { useLaunch } from "./lib/launch";
import { PAGE_LOADING, usePageMotion } from "./lib/motion";
import { SidebarQueue } from "./components/sidebar/SidebarQueue";
import { AccountCard } from "./components/sidebar/AccountCard";
import { SettingsModal } from "./components/modals/SettingsModal";
import { SupportModal } from "./components/modals/SupportModal";
import { CommandPalette } from "./components/CommandPalette";
import { uniqueCommands, type PaletteCommand } from "./lib/commandPalette";
import { comboFor, comboKeys, useKeyOverrides, type KeyAction } from "./lib/keyBindings";
import { usePinnedPlaylists } from "./lib/pinnedPlaylists";
import { ListenTogetherStatus } from "./components/listenTogether/ListenTogetherStatus";
import { RejoinPrompt } from "./components/listenTogether/RejoinPrompt";
import { NowPlaying } from "./components/now-playing/NowPlaying";
import { ArtworkBackdrop, useArtworkTheme } from "./components/ArtworkTheme";
import { HomeView } from "./views/HomeView";
import { HistoryView } from "./views/HistoryView";
import { StatsView } from "./views/StatsView";
import { DownloadsView } from "./views/DownloadsView";
import { useListeningTracker } from "./lib/useListeningTracker";
import { startOfflineExtras } from "./lib/offlineExtras";
import { useAutoDownload } from "./lib/useAutoDownload";
import { resumeDownloads } from "./lib/downloads";
import { LibraryView } from "./views/LibraryView";
import { PlaylistView } from "./views/PlaylistView";
import { ArtistView } from "./views/ArtistView";
import { ImportView } from "./views/ImportView";
import { SearchLandingView } from "./views/SearchLandingView";
import { PlaybackExtrasContext } from "./components/now-playing/playbackExtrasContext";
import { PlaybackRateContext } from "./components/now-playing/useLyricClock";
import { SearchResultsView } from "./views/SearchResultsView";
import { ListenTogetherView } from "./views/ListenTogetherView";
import type { CardClickHandler, CardContextMenuHandler, NavTab } from "./views/types";
import { ArrowLeft } from "lucide-react";
import { WithCurrentTime } from "./lib/playbackClock";
import { fetchArtist, getLibraryTab, getPlaylistDetails, getRadio, getRelatedRecommendations, getSong, getSongAlbumId, loadRemainingPlaylistPages, type ArtistPage, type PlaylistDetails, type PlaylistTrack, type SearchResult } from "./lib/search";
import { shareUrl } from "./lib/shareLink";
import { parseMusicLink } from "./lib/musicLink";
import {
  deleteLocalPlaylist,
  getLocalPlaylist,
  isLocalPlaylistId,
  listLocalPlaylists,
  saveLocalPlaylist,
  toCard,
  toPlaylistDetails,
  type LocalPlaylist,
} from "./lib/imports";
import { createPlaylist, deletePlaylist, movePlaylistSong, getPlaylistsForSong, setArtistSubscribed, setPlaylistSaved, setSongInPlaylist, type PlaylistChanges } from "./lib/playlists";
import { EditPlaylistModal } from "./components/modals/EditPlaylistModal";
import { ownsPlaylist, playlistEditKind, withoutLocalSong } from "./lib/playlistEdit";
import { cacheTracks } from "./lib/trackCache";
import { FOR_YOU, MOOD_TILES, clearMoodMixes, getMoodMix, hasForYou, isMoodPlaylistId, moodTileForPlaylistId, type MoodTile } from "./lib/moods";
import { CardGrid } from "./components/TrackCard";
import { SectionHeader } from "./components/SectionHeader";
import { loadFeedbackPrefs, saveFeedbackPrefs, type FeedbackPrefs } from "./lib/feedback";
import { HISTORY_REFRESH_MS } from "./lib/listeningHistory";
import { useAccountData } from "./lib/useAccountData";
import { clearLikes, isDisliked, isLiked, isSignInExpired, setDisliked, setLiked } from "./lib/likes";
import { SaveToPlaylistModal } from "./components/modals/SaveToPlaylistModal";
import { SongInfoModal } from "./components/modals/SongInfoModal";
import { blockArtist, unblockArtist, type BlockedArtist } from "./lib/blockedArtists";
import { NewPlaylistModal } from "./components/modals/NewPlaylistModal";
import { RemotePairModal } from "./components/modals/RemotePairModal";
import { answerPairRequest, type PairRequest } from "./lib/remote";
import { useKeyboardShortcuts } from "./lib/useKeyboardShortcuts";
import { announceSong } from "./lib/songNotifications";
import { applyGlobalShortcuts } from "./lib/desktopSettings";
import type { ShowToast, ToastAction } from "./lib/toast";
import { isRealMove, moveItem } from "./lib/reorder";
import { EMPTY_HISTORY, stepBack, stepForward, visit, type Page, type PageHistory } from "./lib/pageHistory";
import { listen } from "@tauri-apps/api/event";
import { getCurrentWindow } from "@tauri-apps/api/window";
import { isTauriEnvironment } from "./lib/search";
import { arrange, useHomeLayout } from "./lib/homeLayout";
import { reportInstall } from "./lib/usageCount";
import { applyDisplayChoices, applyIdleMinutes, loadIdleMinutes, openImmersive, saveIdleMinutes, type IdleMinutes } from "./lib/immersive";
import { usePlayback } from "./lib/usePlayback";
import { useListenTogether, useRoomSync, type RoomSeed } from "./lib/listenTogether/useListenTogether";
import { toTrack } from "./lib/listenTogether/roomControls";
import { identityFromProfile, loadName } from "./lib/listenTogether/identity";
import { useSearch } from "./lib/useSearch";

/** The last step of Esc: the window goes to the Dock (F brings it back). A full-screen
 *  window stays as it is: Esc there stops at Home. */
async function minimiseUnlessFullScreen() {
  const win = getCurrentWindow();
  try {
    if (!(await win.isFullscreen())) await win.minimize();
  } catch {
    // not permitted or not in the app
  }
}

/** Start loading the next home shelves this close (px) to the bottom of the page. */
const LOAD_MORE_THRESHOLD = 450;

function App() {
  useLaunch();
  const [activeNav, setActiveNav] = useState<NavTab>("home");
  const [showProfileMenu, setShowProfileMenu] = useState(false);
  const [showSettingsModal, setShowSettingsModal] = useState(false);
  const [showSupportModal, setShowSupportModal] = useState(false);
  const [showPalette, setShowPalette] = useState(false);
  const [showQueue, setShowQueue] = useState(false);
  const [showNowPlaying, setShowNowPlaying] = useState(false);
  const [toastMessage, setToastMessage] = useState<string | null>(null);
  const [contextTarget, setContextTarget] = useState<MusicContextTarget | null>(null);

  const [selectedPlaylist, setSelectedPlaylist] = useState<PlaylistDetails | null>(null);
  const [isLoadingPlaylist, setIsLoadingPlaylist] = useState(false);
  const [playlistError, setPlaylistError] = useState<string | null>(null);
  /** The open mood mix's own playlists on YouTube Music, shown under its songs. */
  const [moodSources, setMoodSources] = useState<SearchResult[]>([]);
  const playlistRequestRef = useRef(0);
  /** The artist page under the same rules: one at a time, and only the latest request may show. */
  const [selectedArtist, setSelectedArtist] = useState<ArtistPage | null>(null);
  const [isLoadingArtist, setIsLoadingArtist] = useState(false);
  const [artistError, setArtistError] = useState<string | null>(null);
  const artistRequestRef = useRef(0);
  /** The open playlist when it's an import kept on this Mac. */
  const [openLocal, setOpenLocal] = useState<LocalPlaylist | null>(null);
  const [localPlaylists, setLocalPlaylists] = useState<LocalPlaylist[]>([]);
  const [importOpen, setImportOpen] = useState(false);
  const [importBusy, setImportBusy] = useState(false);
  const refreshLocalPlaylists = useCallback(() => {
    if (isTauriEnvironment()) listLocalPlaylists().then(setLocalPlaylists, console.error);
  }, []);
  useEffect(refreshLocalPlaylists, [refreshLocalPlaylists]);
  const importedCards = useMemo(() => localPlaylists.map(toCard), [localPlaylists]);

  const [feedbackPrefs, setFeedbackPrefs] = useState<FeedbackPrefs>(loadFeedbackPrefs);
  const updateFeedbackPrefs = useCallback((patch: Partial<FeedbackPrefs>) => {
    setFeedbackPrefs((prev) => {
      const next = { ...prev, ...patch };
      saveFeedbackPrefs(next);
      return next;
    });
  }, []);

  const [immersiveIdle, setImmersiveIdle] = useState<IdleMinutes>(loadIdleMinutes);
  useEffect(() => {
    applyIdleMinutes(loadIdleMinutes());
    applyDisplayChoices();
  }, []);
  const updateImmersiveIdle = useCallback((minutes: IdleMinutes) => {
    setImmersiveIdle(minutes);
    saveIdleMinutes(minutes);
  }, []);

  const searchInputRef = useRef<HTMLInputElement>(null);
  const contentRef = useRef<HTMLElement>(null);

  const [toastAction, setToastAction] = useState<ToastAction | null>(null);
  const showToast = useCallback<ShowToast>((msg, action) => {
    setToastMessage(msg);
    setToastAction(action ?? null);
  }, []);
  const dismissToast = useCallback(() => {
    setToastMessage(null);
    setToastAction(null);
  }, []);

  const search = useSearch();
  const { searchQuery, setSearchQuery, rememberSearch } = search;
  const isSearchActive = searchQuery.trim().length > 0;
  const searchQueryRef = useRef(searchQuery);
  useEffect(() => {
    searchQueryRef.current = searchQuery;
  }, [searchQuery]);

  const account = useAccountData({
    showToast,
    isSearchActive,
    onSignedOut: () => {
      // Abandon a playlist still loading, so the old account's playlist can't appear afterwards.
      playlistRequestRef.current++;
      setIsLoadingPlaylist(false);
      setPlaylistError(null);
      setSelectedPlaylist(null);
      setOpenLocal(null);
      artistRequestRef.current++;
      setIsLoadingArtist(false);
      setArtistError(null);
      setSelectedArtist(null);
      setActiveNav((current) => (current === "library" || current === "history" ? "home" : current));
      playback.clearSessionHistory();
      clearLikes();
      clearMoodMixes();
      setSaveTarget(null);
      setShowNewPlaylist(false);
    },
  });

  const { isLoggedIn } = account;
  // Mixes are ordered for whoever was using the app: signing in or out starts them afresh.
  useEffect(() => {
    clearMoodMixes();
  }, [isLoggedIn]);
  const [saveTarget, setSaveTarget] = useState<SearchResult | null>(null);
  /** The song whose Song Info sheet is open. */
  const [infoTarget, setInfoTarget] = useState<SearchResult | null>(null);
  const [showNewPlaylist, setShowNewPlaylist] = useState(false);
  const [showEditPlaylist, setShowEditPlaylist] = useState(false);
  /** The queue's songs while it is being saved as a playlist. */
  const [queueToSave, setQueueToSave] = useState<string[] | null>(null);
  const openSaveToPlaylist = useCallback(
    (track: SearchResult) => {
      if (isLoggedIn) setSaveTarget(track);
      else showToast("Sign in to save songs to playlists.");
    },
    [isLoggedIn, showToast],
  );
  const { initiateLogin } = account;
  /** Says why a like or dislike didn't go through; an expired sign-in gets a way to sign in. */
  const showRatingError = useCallback(
    (error: unknown, message: string) => {
      console.warn("[DOT Music] Rating a song failed:", error);
      if (isSignInExpired(error)) {
        showToast("Your YouTube Music sign-in has expired.", { label: "Sign in", run: () => void initiateLogin() });
      } else showToast(message);
    },
    [initiateLogin, showToast],
  );
  const toggleLike = useCallback(
    async (track: SearchResult) => {
      if (isDeviceId(track.videoId)) {
        showToast("Songs on this computer can't be added to Liked Music.");
        return;
      }
      if (!isLoggedIn) {
        showToast("Sign in to like songs.");
        return;
      }
      const liked = !isLiked(track.videoId);
      try {
        await setLiked(track.videoId, liked);
        if (liked) showToast("Added to Liked Music");
        else {
          showToast("Removed from Liked Music", {
            label: "Undo",
            run: () =>
              void setLiked(track.videoId, true).catch((error) =>
                showRatingError(error, "Couldn't update Liked Music. Try again."),
              ),
          });
        }
      } catch (error) {
        showRatingError(error, "Couldn't update Liked Music. Try again.");
      }
    },
    [isLoggedIn, showToast, showRatingError],
  );

  const toggleDislike = useCallback(
    async (track: SearchResult) => {
      if (isDeviceId(track.videoId)) return;
      if (!isLoggedIn) {
        showToast("Sign in to dislike songs.");
        return;
      }
      const disliked = !isDisliked(track.videoId);
      try {
        await setDisliked(track.videoId, disliked);
        showToast(disliked ? "Marked as disliked" : "Dislike removed");
      } catch (error) {
        showRatingError(error, "Couldn't update your rating. Try again.");
      }
    },
    [isLoggedIn, showToast, showRatingError],
  );

  const copyLink = useCallback(
    async (item: SearchResult) => {
      const url = shareUrl(item);
      if (!url) return;
      try {
        await navigator.clipboard.writeText(url);
        showToast("Link copied");
      } catch {
        showToast("Couldn't copy the link.");
      }
    },
    [showToast],
  );

  // Blocking takes effect on what the app picks next; songs already in the queue stay.
  const toggleArtistBlock = useCallback(
    (artist: BlockedArtist, block: boolean) => {
      if (block) {
        blockArtist(artist);
        showToast(`${artist.name} won't be picked for you`, { label: "Undo", run: () => unblockArtist(artist) });
      } else {
        unblockArtist(artist);
        showToast(`${artist.name} can be picked again`);
      }
    },
    [showToast],
  );

  // The songs of whichever detail page is open, so "next" walks through them in order.
  const playableTracks = useMemo(() => {
    const fromPlaylist = selectedPlaylist?.tracks.filter((t) => !t.missing);
    if (fromPlaylist) return fromPlaylist;
    return selectedArtist?.songs
      .filter((t) => !t.missing)
      .map((t): SearchResult => ({
        videoId: t.videoId,
        title: t.title,
        artist: t.artist,
        artists: t.artists,
        thumbnailUrl: t.thumbnailUrl,
        playlistId: selectedArtist.songsPlaylistId,
        itemType: "song",
      }));
  }, [selectedPlaylist, selectedArtist]);
  const listenTogether = useListenTogether({ showToast });
  // Counts this install (a random id, at most once a day). Not from dev runs or the browser.
  useEffect(() => {
    if (isTauriEnvironment() && !import.meta.env.DEV) void reportInstall();
  }, []);
  const playback = usePlayback({
    showToast,
    onPlaybackRecorded: account.addToHistory,
    playlistTracks: playableTracks,
    canLike: isLoggedIn,
    onToggleLike: toggleLike,
    room: listenTogether.hooks,
  });
  useRoomSync(listenTogether, playback);
  const { currentTrack, selectTrack } = playback;
  // Real listening time for the Stats page (counted only while a song is playing).
  useListeningTracker(playback.clock, currentTrack ?? null, playback.playerState === "playing");
  // Saves each download's cover and lyrics next to it (and fills in older downloads), and puts
  // songs that hadn't finished downloading when the app closed back in the queue.
  useEffect(() => {
    if (!DOWNLOADS) return;
    startOfflineExtras();
    void resumeDownloads();
  }, []);
  // Downloads a song by itself once enough of it is heard (when turned on in Downloads).
  useAutoDownload(playback.clock, DOWNLOADS ? (currentTrack ?? null) : null, playback.playerState === "playing", playback.duration);
  // What a new room starts with: the song on now, at its position at that moment.
  const roomSeedRef = useRef<() => RoomSeed | null>(() => null);
  useEffect(() => {
    roomSeedRef.current = () =>
      currentTrack?.videoId && !isDeviceId(currentTrack.videoId)
        ? {
            track: toTrack(currentTrack),
            position: playback.clock.get(),
            paused: playback.playerState !== "playing" && playback.playerState !== "buffering",
          }
        : null;
  });
  const getRoomSeed = useCallback(() => roomSeedRef.current(), []);
  const artworkTheme = useArtworkTheme(currentTrack);
  // Signature (the default) or Glass: which player and frame the app uses.
  const appSkin = useAppSkin();
  const { playbackRate, changePlaybackRate, sleepTimer, startSleepTimer, sleepAtEndOfTrack, cancelSleepTimer } = playback;
  const extrasContext = useMemo(
    () => ({
      playbackRate,
      canChangeRate: true,
      changePlaybackRate,
      sleepTimer,
      startSleepTimer,
      sleepAtEndOfTrack,
      cancelSleepTimer,
    }),
    [playbackRate, changePlaybackRate, sleepTimer, startSleepTimer, sleepAtEndOfTrack, cancelSleepTimer],
  );

  const currentVideoId = currentTrack?.videoId;
  // A new song announces itself when the listener asked for that and the app isn't in front.
  const announceCurrentSong = useEffectEvent(() => announceSong(currentTrack ?? null));
  useEffect(() => {
    if (currentVideoId) announceCurrentSong();
  }, [currentVideoId]);
  const currentPlaylistId = currentTrack?.playlistId;
  // System-wide playback keys, if the listener turned them on, are taken again at launch.
  useEffect(() => applyGlobalShortcuts(), []);

  // Home feed: one shelf feeds the Top Picks carousel and is left out of the shelf list so
  // it isn't shown twice. A shelf near the top that fills the carousel (6 or more) is
  // preferred; YouTube Music sometimes leads with a short one, which leaves it looking empty.
  const { homeSections, historySections } = account;
  const topPicksShelfIndex = useMemo(() => {
    if (homeSections.length === 0) return -1;
    const full = homeSections.slice(0, 4).findIndex((s) => s.items.length >= 6);
    if (full !== -1) return full;
    const idx = homeSections.findIndex((s) => s.items.length >= 3);
    return idx === -1 ? 0 : idx;
  }, [homeSections]);
  const topPicksItems = useMemo(
    () => (topPicksShelfIndex >= 0 ? homeSections[topPicksShelfIndex].items.slice(0, 8) : []),
    [homeSections, topPicksShelfIndex],
  );
  // The queue panels show the merged history as one list of songs, newest first.
  const recentHistory = useMemo(
    () => historySections.flatMap((s) => s.items).filter((i) => Boolean(i.videoId)).slice(0, 50),
    [historySections],
  );

  // What Top Picks shows (Settings, General): YouTube Music's suggestions, the listener's liked
  // songs or what they played lately. Their own pick falls back to the suggestions while it is
  // empty (signed out, nothing liked or played yet).
  const homeLayout = useHomeLayout();
  const [likedPicks, setLikedPicks] = useState<SearchResult[]>([]);
  useEffect(() => {
    if (homeLayout.topPicks !== "liked" || !isLoggedIn) return;
    let cancelled = false;
    void getLibraryTab("songs")
      .then((songs) => {
        if (!cancelled) setLikedPicks(songs.filter((song) => Boolean(song.videoId)).slice(0, 8));
      })
      .catch((err: unknown) => console.warn("[DOT Music] Liked songs for Top Picks failed:", err));
    return () => {
      cancelled = true;
    };
  }, [homeLayout.topPicks, isLoggedIn]);
  const homeTopPicks = useMemo(() => {
    const own =
      homeLayout.topPicks === "liked"
        ? likedPicks
        : homeLayout.topPicks === "recent"
          ? recentHistory.filter((item, i, all) => all.findIndex((other) => other.videoId === item.videoId) === i).slice(0, 8)
          : [];
    return own.length > 0 ? { items: own, shelfIndex: -1 } : { items: topPicksItems, shelfIndex: topPicksShelfIndex };
  }, [homeLayout.topPicks, likedPicks, recentHistory, topPicksItems, topPicksShelfIndex]);
  // The shelves listed under Top Picks, for the order setting.
  const homeShelfTitles = useMemo(
    () =>
      homeSections
        .filter((_, i) => !(homeTopPicks.items.length > 0 && i === homeTopPicks.shelfIndex))
        .map((section) => section.title),
    [homeSections, homeTopPicks],
  );

  const featuredPlaylists = useMemo(() => {
    const seen = new Set<string>();
    const list: SearchResult[] = [];
    for (const s of homeSections) {
      for (const item of s.items) {
        if (item.itemType === "playlist" && item.playlistId && !seen.has(item.playlistId)) {
          seen.add(item.playlistId);
          list.push(item);
        }
      }
    }
    return list;
  }, [homeSections]);

  // Artists: the same one-at-a-time, latest-request-wins shape as a playlist open.
  const closeArtist = useCallback(() => {
    // Also abandons an artist still loading (and its error), so it can't pop in afterwards.
    artistRequestRef.current++;
    setIsLoadingArtist(false);
    setArtistError(null);
    setSelectedArtist(null);
  }, []);

  // One level of history between detail pages: an album opened from an artist page goes back
  // to that artist, and an artist opened from a playlist's row goes back to the playlist.
  const openArtistIdRef = useRef<string | null>(null);
  const openPlaylistIdRef = useRef<string | null>(null);
  useEffect(() => {
    openArtistIdRef.current = selectedArtist?.id ?? null;
  }, [selectedArtist]);
  useEffect(() => {
    openPlaylistIdRef.current = selectedPlaylist?.id ?? null;
  }, [selectedPlaylist]);
  /** The pages Back and Forward lead to. */
  const pageHistoryRef = useRef<PageHistory>(EMPTY_HISTORY);
  /** Set while Back or Forward reopens a page, so that reopening doesn't record a new step. */
  const travellingRef = useRef(false);
  const rememberReturn = useCallback((previous: Page | null) => {
    if (travellingRef.current) travellingRef.current = false;
    else pageHistoryRef.current = visit(pageHistoryRef.current, previous);
  }, []);

  // A mood tile: its mix is built by the backend, then shown as a playlist page.
  const { storedHistory } = account;
  const openMood = useCallback(
    async (tile: MoodTile) => {
      rememberReturn(null);
      const requestId = ++playlistRequestRef.current;
      setIsLoadingPlaylist(true);
      setPlaylistError(null);
      setSelectedPlaylist(null);
      setOpenLocal(null);
      setImportOpen(false);
      closeArtist();
      try {
        const mix = await getMoodMix(tile, storedHistory);
        if (requestId !== playlistRequestRef.current) return;
        setMoodSources(mix.sources);
        setSelectedPlaylist(mix.playlist);
        cacheTracks(mix.playlist.tracks);
      } catch (err) {
        if (requestId !== playlistRequestRef.current) return;
        setPlaylistError(
          tile.id === FOR_YOU
            ? "Could not build your mix. Play a few songs and try again."
            : `Could not load the ${tile.label} mix.`,
        );
        console.error(err);
      } finally {
        if (requestId === playlistRequestRef.current) setIsLoadingPlaylist(false);
      }
    },
    [storedHistory, closeArtist, rememberReturn],
  );
  // "For you" needs listening history to go on; without any it is left out.
  // In the listener's order (Settings, General).
  const moodTiles = useMemo(() => {
    const order = arrange(MOOD_TILES.map((tile) => tile.id), homeLayout.moods);
    return order
      .map((id) => MOOD_TILES.find((tile) => tile.id === id))
      .filter((tile): tile is MoodTile => tile !== undefined)
      .filter((tile) => tile.id !== FOR_YOU || hasForYou(storedHistory));
  }, [storedHistory, homeLayout.moods]);

  // Playlists: only the latest request may fill the view.
  const openPlaylist = useCallback(async (playlistId: string) => {
    // A mood mix has no page on YouTube Music: it is rebuilt (or read from today's copy).
    const moodTile = moodTileForPlaylistId(playlistId);
    if (moodTile) return openMood(moodTile);
    const fromArtist = openArtistIdRef.current;
    const fromPlaylist = openPlaylistIdRef.current;
    // Opened from another page, Back returns to that page.
    rememberReturn(
      fromArtist ? { kind: "artist", id: fromArtist } : fromPlaylist ? { kind: "playlist", id: fromPlaylist } : null,
    );
    const requestId = ++playlistRequestRef.current;
    setIsLoadingPlaylist(true);
    setPlaylistError(null);
    setSelectedPlaylist(null);
    setOpenLocal(null);
    setImportOpen(false);
    // A playlist opened from an artist page (or the other way round) replaces it: one
    // detail page at a time, and Back leaves it the same way it arrived.
    closeArtist();
    try {
      const local = isLocalPlaylistId(playlistId) ? await getLocalPlaylist(playlistId) : null;
      const details = local ? toPlaylistDetails(local) : await getPlaylistDetails(playlistId);
      if (requestId !== playlistRequestRef.current) return;
      setOpenLocal(local);
      setSelectedPlaylist(details);
      if (details.tracks && details.tracks.length > 0) {
        cacheTracks(details.tracks);
      }
      // Big playlists (Liked Music…) come in pages of about 100; the first shows at once and
      // the rest fill in behind it.
      if (details.continuation) {
        setIsLoadingPlaylist(false);
        await loadRemainingPlaylistPages(
          details,
          (more) => {
            cacheTracks(more);
            setSelectedPlaylist((current) =>
              current && current.id === details.id ? { ...current, tracks: [...current.tracks, ...more] } : current,
            );
          },
          () => requestId === playlistRequestRef.current,
        );
      }
    } catch (err) {
      if (requestId !== playlistRequestRef.current) return;
      setPlaylistError("Could not load playlist details.");
      console.error(err);
    } finally {
      if (requestId === playlistRequestRef.current) setIsLoadingPlaylist(false);
    }
  }, [closeArtist, openMood, rememberReturn]);

  const closePlaylist = useCallback(() => {
    // Also abandons a playlist still loading (and its error), so it can't pop in afterwards.
    playlistRequestRef.current++;
    setIsLoadingPlaylist(false);
    setPlaylistError(null);
    setSelectedPlaylist(null);
    setOpenLocal(null);
  }, []);
  const dismissPlaylistError = useCallback(() => setPlaylistError(null), []);

  // Opening an artist by its channel id. It takes over the page exactly like a playlist:
  // one level deep, so Back and Esc leave it the way they leave a playlist.
  const openArtist = useCallback(
    async (browseId: string) => {
      // The artist already on screen (their own name in their top songs): nothing to do.
      if (browseId === openArtistIdRef.current) return;
      const fromPlaylist = openPlaylistIdRef.current;
      const fromArtist = openArtistIdRef.current;
      rememberReturn(
        fromPlaylist ? { kind: "playlist", id: fromPlaylist } : fromArtist ? { kind: "artist", id: fromArtist } : null,
      );
      const requestId = ++artistRequestRef.current;
      setIsLoadingArtist(true);
      setArtistError(null);
      setSelectedArtist(null);
      closePlaylist();
      setImportOpen(false);
      // Now Playing covers the page it would jump to, so it goes first.
      setShowNowPlaying(false);
      try {
        const page = await fetchArtist(browseId);
        if (requestId !== artistRequestRef.current) return;
        setSelectedArtist(page);
      } catch (err) {
        if (requestId !== artistRequestRef.current) return;
        setArtistError("Could not load this artist.");
        console.error(err);
      } finally {
        if (requestId === artistRequestRef.current) setIsLoadingArtist(false);
      }
    },
    [closePlaylist, rememberReturn],
  );

  // Anything that opens "a collection" by id: artist channels (UC…) get the artist page.
  const openCollection = useCallback(
    (id: string) => (id.startsWith("UC") ? openArtist(id) : openPlaylist(id)),
    [openArtist, openPlaylist],
  );

  // Back and Forward through the detail pages opened, as far as they go; past the first
  // one, Back returns to the list (Home, Search, Library) the page was opened from.
  const travelTo = useCallback(
    (target: Page) => {
      closePlaylist();
      closeArtist();
      travellingRef.current = true;
      void (target.kind === "artist" ? openArtist(target.id) : openPlaylist(target.id));
    },
    [closeArtist, closePlaylist, openArtist, openPlaylist],
  );
  const currentPage = (): Page | null =>
    openArtistIdRef.current
      ? { kind: "artist", id: openArtistIdRef.current }
      : openPlaylistIdRef.current
        ? { kind: "playlist", id: openPlaylistIdRef.current }
        : null;
  /** Set by Back until the page it leads to is there: going back fades, without the rise. */
  const wentBackRef = useRef(false);
  const goBack = useCallback(() => {
    wentBackRef.current = true;
    const { history, target } = stepBack(pageHistoryRef.current, currentPage());
    pageHistoryRef.current = history;
    if (target) travelTo(target);
    else {
      closePlaylist();
      closeArtist();
    }
  }, [closeArtist, closePlaylist, travelTo]);
  const goForward = useCallback(() => {
    const { history, target } = stepForward(pageHistoryRef.current, currentPage());
    pageHistoryRef.current = history;
    if (target) travelTo(target);
  }, [travelTo]);

  const handleCardClick = useCallback<CardClickHandler>(
    (item) => {
      rememberSearch(searchQueryRef.current);
      // Albums and playlists are pages behind a browse id; songs just play.
      // Artist cards carry the artist's channel id (UC…): that's an artist page, not a playlist.
      if (item.playlistId?.startsWith("UC")) {
        void openArtist(item.playlistId);
      } else if ((item.itemType === "playlist" || item.itemType === "album") && item.playlistId) {
        void openPlaylist(item.playlistId);
      } else if (item.videoId) {
        selectTrack(item);
      }
    },
    [openArtist, openPlaylist, rememberSearch, selectTrack],
  );

  const handleContextMenu = useCallback<CardContextMenuHandler>((e, track, source, extra) => {
    e.preventDefault();
    e.stopPropagation();
    setContextTarget({
      track,
      source,
      upcomingIndex: extra?.upcomingIndex,
      contextList: extra?.contextList,
      x: e.clientX,
      y: e.clientY,
    });
  }, []);

  const closeContextMenu = useCallback(() => setContextTarget(null), []);

  const { handleSelectUpcoming } = playback;
  const handleContextPlayNow = useCallback(
    (track: SearchResult, contextList?: SearchResult[]) => {
      // Playing a song from the queue panel itself keeps the queue as it is.
      if (contextTarget?.source === "upcoming" || contextTarget?.source === "history") {
        handleSelectUpcoming(track);
        return;
      }
      selectTrack(track, contextTarget?.source === "playlist" ? contextList : undefined);
    },
    [contextTarget?.source, handleSelectUpcoming, selectTrack],
  );

  // The menu may have been open while the queue moved; remove the song it was opened on.
  const { removeUpcomingTrack } = playback;
  const contextVideoId = contextTarget?.track.videoId;
  const handleContextRemove = useCallback(
    (index: number) => {
      if (contextVideoId) removeUpcomingTrack(index, contextVideoId);
    },
    [contextVideoId, removeUpcomingTrack],
  );

  // Remove from Playlist. An imported playlist is always the listener's; a YouTube Music
  // one only when it is among their own, which is asked once per opened playlist.
  const openPlaylistId = selectedPlaylist?.id;
  const openPlaylistProbe = selectedPlaylist?.tracks.find((t) => t.videoId)?.videoId;
  const [ownedPlaylistId, setOwnedPlaylistId] = useState<string | null>(null);
  useEffect(() => {
    if (!openPlaylistId || !openPlaylistProbe || !isLoggedIn) return;
    if (playlistEditKind(openPlaylistId) !== "account") return;
    let stale = false;
    getPlaylistsForSong(openPlaylistProbe).then(
      (own) => {
        if (!stale && ownsPlaylist(openPlaylistId, own)) setOwnedPlaylistId(openPlaylistId);
      },
      () => {},
    );
    return () => {
      stale = true;
    };
  }, [openPlaylistId, openPlaylistProbe, isLoggedIn]);
  const openPlaylistEditKind = openPlaylistId ? playlistEditKind(openPlaylistId) : null;
  const canRemoveFromPlaylist =
    openPlaylistEditKind === "local" ||
    (openPlaylistEditKind === "account" && isLoggedIn && ownedPlaylistId === openPlaylistId);

  const removeFromPlaylist = useCallback(
    async (songs: SearchResult[]) => {
      const playlistId = openPlaylistId;
      const videoIds = [...new Set(songs.map((t) => t.videoId).filter(Boolean))];
      if (!playlistId || videoIds.length === 0) return;
      // Songs already gone from YouTube Music when a later one fails still leave the page.
      const removed: string[] = [];
      const dropRemoved = () =>
        setSelectedPlaylist((current) =>
          current && current.id === playlistId
            ? { ...current, tracks: current.tracks.filter((t) => !removed.includes(t.videoId)) }
            : current,
        );
      try {
        if (openLocal && openLocal.id === playlistId) {
          const saved = await saveLocalPlaylist(videoIds.reduce(withoutLocalSong, openLocal));
          setOpenLocal(saved);
          setLocalPlaylists((list) => list.map((p) => (p.id === saved.id ? saved : p)));
          setSelectedPlaylist((current) => (current && current.id === playlistId ? toPlaylistDetails(saved) : current));
        } else {
          for (const videoId of videoIds) {
            await setSongInPlaylist(playlistId, videoId, false);
            removed.push(videoId);
          }
          dropRemoved();
        }
        showToast(videoIds.length === 1 ? "Removed from playlist" : `Removed ${videoIds.length} songs from playlist`);
      } catch {
        dropRemoved();
        showToast(
          removed.length > 0
            ? `Removed ${removed.length} of ${videoIds.length} songs. Try the rest again.`
            : "Couldn't remove from the playlist. Try again.",
        );
      }
    },
    [openLocal, openPlaylistId, showToast],
  );

  // Drag to reorder. The page shows the new order at once; an imported playlist is saved
  // on this Mac, a YouTube Music one is moved there and put back here if that fails.
  const openPlaylistTracks = selectedPlaylist?.tracks;
  const moveInPlaylist = useCallback(
    async (from: number, to: number) => {
      const playlistId = openPlaylistId;
      const tracks = openPlaylistTracks;
      if (!playlistId || !tracks || !isRealMove(tracks.length, from, to)) return;
      const showTracks = (next: PlaylistTrack[]) =>
        setSelectedPlaylist((current) => (current && current.id === playlistId ? { ...current, tracks: next } : current));
      if (openLocal && openLocal.id === playlistId) {
        // Shown at once, so the row stays where it was dropped while the playlist saves.
        showTracks(moveItem(tracks, from, to));
        try {
          const saved = await saveLocalPlaylist({ ...openLocal, tracks: moveItem(openLocal.tracks, from, to) });
          setOpenLocal(saved);
          setLocalPlaylists((list) => list.map((p) => (p.id === saved.id ? saved : p)));
          setSelectedPlaylist((current) => (current && current.id === playlistId ? toPlaylistDetails(saved) : current));
        } catch {
          showTracks(tracks);
          showToast("Couldn't save the new order. Try again.");
        }
        return;
      }
      const moved = tracks[from].setVideoId;
      const before = to < tracks.length ? tracks[to].setVideoId : undefined;
      if (!moved || (to < tracks.length && !before)) {
        showToast("This song can't be moved.");
        return;
      }
      showTracks(moveItem(tracks, from, to));
      try {
        await movePlaylistSong(playlistId, moved, before);
      } catch {
        showTracks(tracks);
        showToast("Couldn't move the song. Try again.");
      }
    },
    [openLocal, openPlaylistId, openPlaylistTracks, showToast],
  );

  // Start Radio: the song, then songs like it. A song that is already playing keeps
  // playing; only what comes after it changes.
  const { handleClearUpcoming, handleAppendTracksToQueue } = playback;
  const playingVideoId = playback.currentTrack?.videoId;
  const startRadio = useCallback(
    async (track: SearchResult) => {
      if (!track.videoId) return;
      const radio = await getRelatedRecommendations(track.videoId, 20);
      if (radio.length === 0) {
        showToast("Couldn't start a radio for this song.");
        return;
      }
      if (track.videoId === playingVideoId) {
        handleClearUpcoming();
        handleAppendTracksToQueue(radio);
      } else {
        selectTrack(track, [track, ...radio]);
      }
      showToast("Radio started");
    },
    [handleAppendTracksToQueue, handleClearUpcoming, playingVideoId, selectTrack, showToast],
  );

  // Page buttons: the radio of an album, playlist or artist, Save to library and Subscribe.
  const startPageRadio = useCallback(
    async (playlistId: string, videoId?: string) => {
      try {
        const radio = await getRadio(playlistId, videoId);
        if (radio.length === 0) {
          showToast("Couldn't start the radio.");
          return;
        }
        selectTrack(radio[0], radio);
        showToast("Radio started");
      } catch {
        showToast("Couldn't start the radio. Try again.");
      }
    },
    [selectTrack, showToast],
  );

  const openPlaylistSaveId = selectedPlaylist?.saveId;
  const { fetchLibrary: refreshLibrary } = account;
  const openPlaylistSaved = Boolean(selectedPlaylist?.saved);
  const togglePlaylistSaved = useCallback(async () => {
    if (!openPlaylistId || !openPlaylistSaveId) return;
    if (!isLoggedIn) {
      showToast("Sign in to save to your library.");
      return;
    }
    const playlistId = openPlaylistId;
    const saved = !openPlaylistSaved;
    // Shown at once, and put back if YouTube Music refuses.
    const show = (value: boolean) =>
      setSelectedPlaylist((current) => (current && current.id === playlistId ? { ...current, saved: value } : current));
    show(saved);
    try {
      await setPlaylistSaved(openPlaylistSaveId, saved);
      showToast(saved ? "Saved to your library" : "Removed from your library");
      void refreshLibrary();
    } catch {
      show(!saved);
      showToast("Couldn't update your library. Try again.");
    }
  }, [refreshLibrary, isLoggedIn, openPlaylistId, openPlaylistSaveId, openPlaylistSaved, showToast]);

  // Editing and deleting one of the listener's own YouTube Music playlists.
  const ownsOpenPlaylist = openPlaylistEditKind === "account" && isLoggedIn && ownedPlaylistId === openPlaylistId;
  const openPlaylistTitle = selectedPlaylist?.title ?? "";
  const applyPlaylistEdit = useCallback(
    (changes: PlaylistChanges) => {
      setShowEditPlaylist(false);
      setSelectedPlaylist((current) =>
        current && current.id === openPlaylistId
          ? { ...current, title: changes.title ?? current.title, description: changes.description ?? current.description }
          : current,
      );
      showToast("Playlist updated");
      void refreshLibrary();
    },
    [openPlaylistId, refreshLibrary, setShowEditPlaylist, showToast],
  );
  const deleteOpenPlaylist = useCallback(() => {
    if (!openPlaylistId) return;
    deletePlaylist(openPlaylistId).then(
      () => {
        closePlaylist();
        showToast(`Deleted ${openPlaylistTitle}`);
        void refreshLibrary();
      },
      () => showToast("Couldn't delete the playlist. Try again."),
    );
  }, [closePlaylist, openPlaylistId, openPlaylistTitle, refreshLibrary, showToast]);
  const upcomingSongs = playback.session.upcoming;
  const saveQueueAsPlaylist = useCallback(() => {
    const ids = [...new Set(upcomingSongs.map((song) => song.videoId).filter((id) => id && !isDeviceId(id)))];
    if (ids.length > 0) setQueueToSave(ids);
    else showToast("Songs on this computer can't be saved to a YouTube Music playlist.");
  }, [setQueueToSave, showToast, upcomingSongs]);

  const openArtistPageId = selectedArtist?.id;
  const openArtistChannelId = selectedArtist?.channelId;
  const openArtistSubscribed = Boolean(selectedArtist?.subscribed);
  const toggleArtistSubscribed = useCallback(async () => {
    if (!openArtistPageId || !openArtistChannelId) return;
    if (!isLoggedIn) {
      showToast("Sign in to subscribe to artists.");
      return;
    }
    const artistId = openArtistPageId;
    const subscribed = !openArtistSubscribed;
    const show = (value: boolean) =>
      setSelectedArtist((current) => (current && current.id === artistId ? { ...current, subscribed: value } : current));
    show(subscribed);
    try {
      await setArtistSubscribed(openArtistChannelId, subscribed);
      showToast(subscribed ? "Subscribed" : "Unsubscribed");
    } catch {
      show(!subscribed);
      showToast("Couldn't update your subscription. Try again.");
    }
  }, [isLoggedIn, openArtistChannelId, openArtistPageId, openArtistSubscribed, showToast]);
  const artistRadio = selectedArtist?.radio;
  const startArtistRadio = useCallback(() => {
    if (artistRadio) void startPageRadio(artistRadio.playlistId, artistRadio.videoId);
  }, [artistRadio, startPageRadio]);
  const openPlaylistRadioId = selectedPlaylist?.radioId;
  const startPlaylistRadio = useCallback(() => {
    if (openPlaylistRadioId) void startPageRadio(openPlaylistRadioId);
  }, [openPlaylistRadioId, startPageRadio]);

  const goToAlbum = useCallback(
    async (track: SearchResult) => {
      try {
        const albumId = await getSongAlbumId(track.videoId);
        if (albumId) void openPlaylist(albumId);
        else showToast("This song isn't on an album.");
      } catch {
        showToast("Couldn't open the album. Try again.");
      }
    },
    [openPlaylist, showToast],
  );

  // Navigation
  const { fetchHistory, refreshHistoryIfStale, fetchLibrary, librarySections } = account;
  const focusSearch = useCallback(() => {
    searchInputRef.current?.focus();
    setActiveNav("search");
  }, []);

  const handleNavigate = useCallback(
    (tab: NavTab) => {
      setActiveNav(tab);
      if (tab === "search") {
        searchInputRef.current?.focus();
        return;
      }
      setSearchQuery("");
      closePlaylist();
      closeArtist();
      setImportOpen(false);
      if (tab === "library" && isLoggedIn && librarySections.length === 0) void fetchLibrary();
    },
    [setSearchQuery, closePlaylist, closeArtist, isLoggedIn, librarySections.length, fetchLibrary],
  );

  // History page: opening it fetches YouTube's history when the saved copy is 5+ minutes
  // old, and while it stays open it re-fetches every 5 minutes.
  const isHistoryPageOpen =
    activeNav === "history" &&
    !isSearchActive &&
    !selectedPlaylist &&
    !isLoadingPlaylist &&
    !playlistError &&
    !selectedArtist &&
    !isLoadingArtist &&
    !artistError;
  useEffect(() => {
    if (!isHistoryPageOpen || !isLoggedIn) return;
    refreshHistoryIfStale();
    const timer = window.setInterval(refreshHistoryIfStale, HISTORY_REFRESH_MS);
    return () => window.clearInterval(timer);
  }, [isHistoryPageOpen, isLoggedIn, refreshHistoryIfStale]);

  // Opening Playlists with nothing loaded yet fetches it.

  useEffect(() => {
    if (activeNav === "library" && isLoggedIn && librarySections.length === 0) {
      void fetchLibrary();
    }
  }, [activeNav, isLoggedIn, librarySections.length, fetchLibrary]);

  const handleQueryChange = useCallback(
    (query: string) => {
      setSearchQuery(query);
      setActiveNav("search");
      setImportOpen(false);
      // A failed playlist's or artist's error screen would otherwise hide the results.
      setPlaylistError(null);
      setArtistError(null);
    },
    [setSearchQuery],
  );
  const clearSearch = useCallback(() => setSearchQuery(""), [setSearchQuery]);

  // A YouTube or YouTube Music link pasted (or typed and entered) in the search field opens
  // what it points at. Returns false for anything that isn't such a link.
  const openMusicLink = useCallback(
    (text: string): boolean => {
      const link = parseMusicLink(text);
      if (!link) return false;
      setSearchQuery("");
      if (link.kind === "artist") void openArtist(link.id);
      else if (link.kind === "playlist" || link.kind === "album") void openPlaylist(link.id);
      else
        getSong(link.videoId).then(
          (song) => (song ? selectTrack(song) : showToast("Couldn't find the song in that link.")),
          () => showToast("Couldn't open that link. Try again."),
        );
      return true;
    },
    [openArtist, openPlaylist, selectTrack, setSearchQuery, showToast],
  );
  const handleSearchSubmit = useCallback(
    (query: string) => {
      if (!openMusicLink(query)) rememberSearch(query);
    },
    [openMusicLink, rememberSearch],
  );
  // A detail page (playlist or artist) is showing, so a click in the field must not steal it.
  const hasOpenPlaylist = selectedPlaylist !== null || selectedArtist !== null;
  const handleSearchFocus = useCallback(() => {
    if (!hasOpenPlaylist) setActiveNav("search");
  }, [hasOpenPlaylist]);

  const { selectRecentSearch } = search;
  const handleSelectRecent = useCallback(
    (query: string) => {
      selectRecentSearch(query);
      setActiveNav("search");
    },
    [selectRecentSearch],
  );

  // Account
  const { signOut, refreshAuthSession } = account;
  const handleSignIn = useCallback(
    (switchAccount: boolean) => void initiateLogin(switchAccount),
    [initiateLogin],
  );
  const handleSignInFresh = useCallback(() => void initiateLogin(false), [initiateLogin]);
  const handleSignOut = useCallback(() => {
    setShowProfileMenu(false);
    void signOut();
  }, [signOut]);
  const handleRetrySync = useCallback(() => void refreshAuthSession(), [refreshAuthSession]);

  const openSupport = useCallback(() => setShowSupportModal(true), []);
  const openSettings = useCallback(() => setShowSettingsModal(true), []);
  const toggleQueue = useCallback(() => setShowQueue((open) => !open), []);
  const openNowPlaying = useCallback(() => setShowNowPlaying(true), []);
  const closeNowPlaying = useCallback(() => setShowNowPlaying(false), []);

  // Phone Remote: a phone asks to pair (or gave up waiting).
  const [pairRequest, setPairRequest] = useState<PairRequest | null>(null);
  useEffect(() => {
    if (!isTauriEnvironment()) return;
    let disposed = false;
    const unlisteners: Array<() => void> = [];
    const keep = (fn: () => void) => (disposed ? fn() : unlisteners.push(fn));
    void listen<PairRequest>("remote-pair-request", ({ payload }) => setPairRequest(payload)).then(keep);
    void listen<{ id: string }>("remote-pair-closed", ({ payload }) =>
      setPairRequest((current) => (current?.id === payload.id ? null : current)),
    ).then(keep);
    return () => {
      disposed = true;
      unlisteners.forEach((fn) => fn());
    };
  }, []);

  // Esc in immersive mode and F while minimised (both from Rust) bring the window back with
  // the player open.
  const hasTrackRef = useRef(false);
  useEffect(() => {
    hasTrackRef.current = Boolean(currentTrack);
  }, [currentTrack]);
  useEffect(() => {
    if (!isTauriEnvironment()) return;
    let disposed = false;
    let unlisten: (() => void) | undefined;
    void listen("open-now-playing", () => {
      // Nothing playing: the window just comes back, on Home.
      if (hasTrackRef.current) setShowNowPlaying(true);
    }).then((fn) => (disposed ? fn() : (unlisten = fn)));
    return () => {
      disposed = true;
      unlisten?.();
    };
  }, []);

  // Infinite scroll on the home feed, checked at most every 150 ms.
  const { loadMoreShelves } = account;
  useEffect(() => {
    const container = contentRef.current;
    if (!container) return;

    let debounceTimer: number | undefined;
    const handleScroll = () => {
      if (debounceTimer) return;
      debounceTimer = window.setTimeout(() => {
        debounceTimer = undefined;
        const { scrollTop, scrollHeight, clientHeight } = container;
        if (scrollHeight - (scrollTop + clientHeight) < LOAD_MORE_THRESHOLD) {
          void loadMoreShelves();
        }
      }, 150);
    };

    container.addEventListener("scroll", handleScroll, { passive: true });
    return () => {
      container.removeEventListener("scroll", handleScroll);
      if (debounceTimer) window.clearTimeout(debounceTimer);
    };
  }, [loadMoreShelves]);

  useKeyboardShortcuts({
    onEscape: () => {
      if (showPalette) setShowPalette(false);
      else if (pairRequest) {
        void answerPairRequest(pairRequest.id, false).catch(() => {});
        setPairRequest(null);
      } else if (contextTarget) closeContextMenu(); // the menu closes itself; nothing else should
      else if (saveTarget) setSaveTarget(null);
      else if (infoTarget) setInfoTarget(null);
      else if (showEditPlaylist) setShowEditPlaylist(false);
      else if (queueToSave) setQueueToSave(null);
      else if (showNewPlaylist) setShowNewPlaylist(false);
      else if (showSettingsModal) setShowSettingsModal(false);
      else if (showSupportModal) setShowSupportModal(false);
      else if (showProfileMenu) setShowProfileMenu(false);
      else if (showQueue) setShowQueue(false);
      // Also a page still loading or showing an error, not only a loaded one.
      else if (selectedPlaylist || isLoadingPlaylist || playlistError) goBack();
      else if (selectedArtist || isLoadingArtist || artistError) goBack();
      // Esc never abandons an import that's still merging.
      else if (importOpen) {
        if (!importBusy) setImportOpen(false);
      }
      else if (document.activeElement === searchInputRef.current) searchInputRef.current?.blur();
      else if (isSearchActive) clearSearch();
      // Nothing left to close: back to Home, then minimise (but never out of full screen).
      else if (activeNav !== "home") handleNavigate("home");
      else if (isTauriEnvironment()) void minimiseUnlessFullScreen();
      else return false;
      return true;
    },
    onTogglePlayPause: playback.togglePlayPause,
    onSeekRelative: playback.seekRelative,
    onToggleNowPlaying: () => {
      if (!currentTrack) return false;
      setShowNowPlaying((open) => !open);
      return true;
    },
    onFocusSearch: focusSearch,
    onOpenImmersive: openImmersive,
    onShowShortcuts: () => setShowSupportModal(true),
    onNext: () => void playback.handleNextTrack(),
    onPrevious: playback.handlePreviousTrack,
    onVolumeStep: (delta) => playback.changeVolume(playback.volume + delta),
    onToggleMute: playback.toggleMute,
    onToggleShuffle: playback.toggleShuffle,
    onCycleRepeat: playback.cycleRepeatMode,
    onToggleLike: () => {
      if (currentTrack) void toggleLike(currentTrack);
    },
    onGoBack: goBack,
    onGoForward: goForward,
    onTogglePalette: () => setShowPalette((open) => !open),
  });

  // The "go to anything" box: pages, actions and playlists. Only put together while it is open.
  const keyOverrides = useKeyOverrides();
  const pinnedPlaylists = usePinnedPlaylists();
  const paletteCommands = (): PaletteCommand[] => {
    const keys = (action: KeyAction) => {
      const combo = comboFor(action, keyOverrides);
      return combo ? comboKeys(combo) : undefined;
    };
    const playlist = (card: { playlistId?: string; title: string }, kind: string): PaletteCommand[] =>
      card.playlistId
        ? [{ id: `list-${card.playlistId.replace(/^VL/, "")}`, title: card.title, group: "Playlists", keywords: kind, run: () => openCollection(card.playlistId!) }]
        : [];
    return uniqueCommands([
      { id: "go-home", title: "Home", group: "Go to", run: () => handleNavigate("home") },
      { id: "go-search", title: "Search", group: "Go to", keywords: "find", keys: keys("search"), run: () => handleNavigate("search") },
      { id: "go-library", title: "Playlists & Library", group: "Go to", keywords: "albums artists songs liked saved", run: () => handleNavigate("library") },
      { id: "go-history", title: "History", group: "Go to", keywords: "recently played", run: () => handleNavigate("history") },
      { id: "go-stats", title: "Stats", group: "Go to", keywords: "minutes listened top songs artists streak", run: () => handleNavigate("stats") },
      ...(isTauriEnvironment()
        ? [{ id: "go-device", title: "On device", group: "Go to", keywords: "local files folders offline flac hi-res computer", run: () => handleNavigate("device") }]
        : []),
      ...(DOWNLOADS
        ? [{ id: "go-downloads", title: "Downloads", group: "Go to", keywords: "offline flac hi-res queue progress", run: () => handleNavigate("downloads") }]
        : []),
      { id: "go-together", title: "Listen Together", group: "Go to", keywords: "friends party room", run: () => handleNavigate("together") },
      { id: "go-import", title: "Import Playlist", group: "Go to", keywords: "spotify apple transfer", run: openImport },
      { id: "play-pause", title: "Play / pause", group: "Playback", keywords: "stop resume", keys: keys("playPause"), run: playback.togglePlayPause },
      { id: "play-next", title: "Next song", group: "Playback", keywords: "skip", keys: keys("next"), run: () => void playback.handleNextTrack() },
      { id: "play-previous", title: "Previous song", group: "Playback", keywords: "back", keys: keys("previous"), run: playback.handlePreviousTrack },
      { id: "play-shuffle", title: "Shuffle", group: "Playback", keywords: "random", keys: keys("shuffle"), run: playback.toggleShuffle },
      { id: "play-repeat", title: "Repeat: off, all, one", group: "Playback", keywords: "loop", keys: keys("repeat"), run: playback.cycleRepeatMode },
      { id: "play-mute", title: "Mute", group: "Playback", keywords: "volume sound silence", keys: keys("mute"), run: playback.toggleMute },
      ...(currentTrack
        ? [
            { id: "play-like", title: "Like the song playing", group: "Playback", keywords: "heart favourite favorite", keys: keys("like"), run: () => void toggleLike(currentTrack) },
            { id: "open-now-playing", title: "Now Playing", group: "Playback", keywords: "player lyrics full screen", keys: keys("nowPlaying"), run: () => setShowNowPlaying(true) },
          ]
        : []),
      { id: "open-queue", title: "Queue", group: "Playback", keywords: "up next", run: () => setShowQueue(true) },
      ...(isTauriEnvironment()
        ? [{ id: "open-immersive", title: "Immersive mode", group: "Playback", keywords: "clock displays screensaver", keys: keys("immersive"), run: openImmersive }]
        : []),
      ...(isLoggedIn ? [{ id: "new-playlist", title: "New Playlist", group: "App", keywords: "create add", run: () => setShowNewPlaylist(true) }] : []),
      { id: "open-settings", title: "Settings", group: "App", keywords: "preferences options shortcuts keys appearance lyrics", run: openSettings },
      { id: "open-shortcuts", title: "Keyboard shortcuts and help", group: "App", keywords: "keys support", keys: keys("shortcuts"), run: openSupport },
      ...pinnedPlaylists.flatMap((pin) => playlist(pin, `pinned ${pin.itemType}`)),
      ...importedCards.flatMap((card) => playlist(card, "imported playlist")),
      ...librarySections.flatMap((section) => section.items.flatMap((card) => playlist(card, card.itemType ?? "playlist"))),
    ]);
  };

  const browse = {
    currentVideoId,
    currentPlaylistId,
    onCardClick: handleCardClick,
    onContextMenu: handleContextMenu,
  };

  const openImport = useCallback(() => {
    closePlaylist();
    closeArtist();
    setImportOpen(true);
  }, [closePlaylist, closeArtist]);
  const closeImport = useCallback(() => setImportOpen(false), []);
  const addLocalPlaylist = useCallback(
    (playlist: LocalPlaylist) => setLocalPlaylists((list) => [playlist, ...list.filter((p) => p.id !== playlist.id)]),
    [],
  );
  const findMissingSong = useCallback(
    (track: PlaylistTrack) => {
      closePlaylist();
      handleQueryChange(`${track.title} ${track.artist}`.trim());
    },
    [closePlaylist, handleQueryChange],
  );
  const importActions = useMemo(() => {
    if (!openLocal) return undefined;
    const saveToYouTube = async () => {
      const videoIds = [...new Set(openLocal.tracks.flatMap((t) => (t.match ? [t.match.videoId] : [])))];
      try {
        await createPlaylist(openLocal.title, "PRIVATE", videoIds);
        showToast(`Saved ${openLocal.title} to YouTube Music`);
        void fetchLibrary();
      } catch {
        showToast("Couldn't save to YouTube Music. Try again.");
      }
    };
    return {
      onSaveToYouTube: isLoggedIn ? () => void saveToYouTube() : undefined,
      onDelete: () => {
        deleteLocalPlaylist(openLocal.id).then(
          () => {
            setLocalPlaylists((list) => list.filter((p) => p.id !== openLocal.id));
            closePlaylist();
            showToast(`Deleted ${openLocal.title}`);
          },
          () => showToast("Couldn't delete the playlist. Try again."),
        );
      },
    };
  }, [openLocal, isLoggedIn, showToast, fetchLibrary, closePlaylist]);

  // What renderMainView shows, named, so a change of page can fade in.
  const page =
    isLoadingPlaylist || isLoadingArtist
      ? PAGE_LOADING
      : selectedPlaylist
        ? `playlist:${selectedPlaylist.id}`
        : selectedArtist || artistError
          ? `artist:${selectedArtist?.id}`
          : importOpen
            ? "import"
            : playlistError
              ? "error"
              : isSearchActive
                ? "search"
                : activeNav;
  usePageMotion(contentRef, page, wentBackRef);

  const renderMainView = () => {
    if (isLoadingPlaylist) {
      return (
        <div className="playlist-loading-view">
          <span className="loading-spinner large" />
          <p className="loading-label">Loading playlist tracks...</p>
        </div>
      );
    }
    if (selectedPlaylist) {
      return (
        <PlaylistView
          playlist={selectedPlaylist}
          currentVideoId={currentVideoId}
          onBack={goBack}
          onSelectTrack={selectTrack}
          onAppendToQueue={playback.handleAppendTracksToQueue}
          onPlayNext={playback.handlePlayNext}
          onAddToQueue={playback.handleAddToQueue}
          onContextMenu={handleContextMenu}
          onFindMissing={findMissingSong}
          importActions={importActions}
          onRemoveTracks={canRemoveFromPlaylist ? removeFromPlaylist : undefined}
          onToggleSaved={openPlaylistSaveId && selectedPlaylist.saved !== undefined ? togglePlaylistSaved : undefined}
          onStartRadio={openPlaylistRadioId ? startPlaylistRadio : undefined}
          onEdit={ownsOpenPlaylist ? () => setShowEditPlaylist(true) : undefined}
          onDelete={ownsOpenPlaylist ? deleteOpenPlaylist : undefined}
          onMoveTrack={canRemoveFromPlaylist ? moveInPlaylist : undefined}
          footer={
            isMoodPlaylistId(selectedPlaylist.id) && moodSources.length > 0 ? (
              <section className="content-section mood-more-section">
                <SectionHeader title="More playlists for this mood" />
                <CardGrid items={moodSources} keyPrefix="mood-source-" fallbackKind="playlist" {...browse} />
              </section>
            ) : undefined
          }
        />
      );
    }
    if (isLoadingArtist || selectedArtist || artistError) {
      return (
        <ArtistView
          {...browse}
          artist={selectedArtist}
          isLoading={isLoadingArtist}
          error={artistError}
          onBack={goBack}
          onSelectTrack={selectTrack}
          onPlayNext={playback.handlePlayNext}
          onAddToQueue={playback.handleAddToQueue}
          onToggleSubscribed={toggleArtistSubscribed}
          onStartRadio={startArtistRadio}
        />
      );
    }
    if (importOpen) {
      return (
        <ImportView
          onClose={closeImport}
          onOpenPlaylist={openCollection}
          onImported={addLocalPlaylist}
          onBusyChange={setImportBusy}
        />
      );
    }
    if (playlistError) {
      return (
        <div className="playlist-error-view">
          <p className="empty-message">{playlistError}</p>
          <button type="button" className="back-nav-btn" onClick={dismissPlaylistError}>
            <ArrowLeft size={16} strokeWidth={2} />
            <span>Back to Home</span>
          </button>
        </div>
      );
    }
    if (isSearchActive) {
      return (
        <SearchResultsView
          query={searchQuery}
          isSearching={search.isSearching}
          results={search.searchResults}
          filter={search.searchFilter}
          onFilterChange={search.setSearchFilter}
          canLoadMore={search.canLoadMore}
          isLoadingMore={search.isLoadingMore}
          onLoadMore={() => void search.loadMore()}
          onClear={clearSearch}
          {...browse}
        />
      );
    }
    if (activeNav === "stats") {
      return <StatsView history={historySections} />;
    }
    if (activeNav === "device") {
      return (
        <DeviceView
          onPlay={selectTrack}
          onContextMenu={handleContextMenu}
          currentVideoId={currentTrack?.videoId}
          isPlaying={playback.playerState === "playing"}
        />
      );
    }
    if (DOWNLOADS && activeNav === "downloads") {
      return (
        <DownloadsView
          onPlay={selectTrack}
          onContextMenu={handleContextMenu}
          currentVideoId={currentTrack?.videoId}
          isPlaying={playback.playerState === "playing"}
        />
      );
    }
    if (activeNav === "together") {
      return (
        <ListenTogetherView
          room={listenTogether}
          profile={account.userProfile}
          currentTrack={currentTrack}
          getSeed={getRoomSeed}
          onSelectUpcoming={playback.handleSelectUpcoming}
          onRemoveUpcoming={playback.handleRemoveUpcoming}
          onClearUpcoming={playback.clearUpcomingWithUndo}
        />
      );
    }
    if (activeNav === "history") {
      return (
        <HistoryView
          isLoggedIn={isLoggedIn}
          isLoggingIn={account.isLoggingIn}
          isLoading={account.isLoadingHistory}
          sections={historySections}
          onRefresh={fetchHistory}
          onSignIn={handleSignInFresh}
          {...browse}
        />
      );
    }
    if (activeNav === "library") {
      return (
        <LibraryView
          isLoggedIn={isLoggedIn}
          isLoggingIn={account.isLoggingIn}
          isLoading={account.isLoadingLibrary}
          sections={librarySections}
          featuredPlaylists={featuredPlaylists}
          onRefresh={fetchLibrary}
          onSignIn={handleSignInFresh}
          onNewPlaylist={() => setShowNewPlaylist(true)}
          importedPlaylists={importedCards}
          onImport={openImport}
          {...browse}
        />
      );
    }
    if (activeNav === "search") {
      return (
        <SearchLandingView
          recentlyPlayed={isLoggedIn && historySections.length > 0 ? historySections[0].items : null}
          {...browse}
        />
      );
    }
    return (
      <HomeView
        sections={homeSections}
        topPicksItems={homeTopPicks.items}
        topPicksShelfIndex={homeTopPicks.shelfIndex}
        isLoadingMore={account.isLoadingMore}
        isPlaying={playback.playerState === "playing"}
        onPlay={selectTrack}
        onOpenPlaylist={openCollection}
        moodTiles={moodTiles}
        onOpenMood={openMood}
        blockOrder={homeLayout.blocks}
        unavailable={account.homeUnavailable}
        isRetrying={account.isRetryingHome}
        onRetry={() => void account.retryHome()}
        {...browse}
      />
    );
  };

  // The queue list, shown inside whichever player the app's look uses.
  const queueList = (
    <SidebarQueue
      isOpen={showQueue}
      upcoming={playback.session.upcoming}
      history={recentHistory}
      onReorder={playback.handleUpcomingReorder}
      onSelect={handleSelectUpcoming}
      onRemove={playback.handleRemoveUpcoming}
      onClear={playback.clearUpcomingWithUndo}
      onSaveAsPlaylist={isLoggedIn ? saveQueueAsPlaylist : undefined}
      onPlayNext={playback.handlePlayNext}
      onAddToQueue={playback.handleAddToQueue}
      onContextMenu={handleContextMenu}
    />
  );

  return (
    <div className={`music-app-layout${artworkTheme ? " is-artwork-theme" : ""}`}>
      <ArtworkBackdrop active={artworkTheme} drifting={playback.playerState === "playing" && !showNowPlaying} />
      {/* One place to open an artist: rows, the mini player and Now Playing all reach it here. */}
      <ArtistNavigationContext.Provider value={openArtist}>
      <div className="app-body-container">
        <aside className="app-sidebar">
          <div className="sidebar-brand">
            <div className="brand-dot-logo">
              <span className="brand-red-dot" />
            </div>
            <div className="brand-title-wrap">
              <span className="brand-title">dot(.)music</span>
            </div>
          </div>

          <SidebarNav
            activeNav={activeNav}
            hasSearchQuery={searchQuery.length > 0}
            hasOpenPlaylist={hasOpenPlaylist}
            isSupportOpen={showSupportModal}
            isSettingsOpen={showSettingsModal}
            onNavigate={handleNavigate}
            onOpenSupport={openSupport}
            onOpenSettings={openSettings}
            openPlaylistId={selectedPlaylist?.id}
            onOpenPinned={openCollection}
            onPinnedContextMenu={handleContextMenu}
          />
          <ListenTogetherStatus room={listenTogether} onOpen={() => handleNavigate("together")} />

          {/* Glass: the player card at the bottom of the sidebar, with the queue inside it. */}
          {appSkin === "glass" && currentTrack && (
            <WithCurrentTime clock={playback.clock}>
              {(seconds) => (
                <SidebarPlayer
                  track={currentTrack}
                  isQueueOpen={showQueue}
                  isPlayerReady={playback.isPlayerReady}
                  playerState={playback.playerState}
                  currentTime={seconds}
                  duration={playback.duration}
                  playbackError={playback.playbackError}
                  isMuted={playback.isMuted}
                  onToggleQueue={toggleQueue}
                  onOpenNowPlaying={openNowPlaying}
                  onBeginScrub={playback.beginScrub}
                  onScrub={playback.scrubTo}
                  onEndScrub={playback.endScrub}
                  onToggleMute={playback.toggleMute}
                  onPrevious={playback.handlePreviousTrack}
                  onPlayPause={playback.togglePlayPause}
                  onNext={playback.handleNextTrack}
                  canLike={isLoggedIn}
                  onToggleLike={() => void toggleLike(currentTrack)}
                  onContextMenu={(e) => handleContextMenu(e, currentTrack, "card")}
                >
                  {queueList}
                </SidebarPlayer>
              )}
            </WithCurrentTime>
          )}

        </aside>

        <div className="app-main-area">
          <AccountCard
            profile={account.userProfile}
            isLoggedIn={isLoggedIn}
            isLoggingIn={account.isLoggingIn}
            authSyncError={account.authSyncError}
            isMenuOpen={showProfileMenu}
            onMenuOpenChange={setShowProfileMenu}
            onRetrySync={handleRetrySync}
            onSignIn={handleSignIn}
            onSignOut={handleSignOut}
          />
          <SearchBar
            ref={searchInputRef}
            query={searchQuery}
            onQueryChange={handleQueryChange}
            onClear={clearSearch}
            onFocus={handleSearchFocus}
            onSubmit={handleSearchSubmit}
            suggestions={search.suggestions}
            onPasteText={openMusicLink}
            recentSearches={search.recentSearches}
            onSelectRecent={handleSelectRecent}
            onDeleteRecent={search.deleteRecentSearch}
            onClearRecent={search.clearAllRecentSearches}
          />
          <main ref={contentRef} className="app-main-content">
            {renderMainView()}
          </main>
          {/* The player floats at the bottom of the page; the queue opens in a card above it. */}
          {appSkin === "signature" && currentTrack && (
            <WithCurrentTime clock={playback.clock}>
              {(seconds) => (
                <PlayerPill
                  track={currentTrack}
                  isQueueOpen={showQueue}
                  isPlayerReady={playback.isPlayerReady}
                  playerState={playback.playerState}
                  currentTime={seconds}
                  duration={playback.duration}
                  playbackError={playback.playbackError}
                  volume={playback.volume}
                  isMuted={playback.isMuted}
                  onToggleQueue={toggleQueue}
                  onOpenNowPlaying={openNowPlaying}
                  onBeginScrub={playback.beginScrub}
                  onScrub={playback.scrubTo}
                  onEndScrub={playback.endScrub}
                  onToggleMute={playback.toggleMute}
                  onVolumeChange={playback.changeVolume}
                  onPrevious={playback.handlePreviousTrack}
                  onPlayPause={playback.togglePlayPause}
                  onNext={playback.handleNextTrack}
                  canLike={isLoggedIn}
                  onToggleLike={() => void toggleLike(currentTrack)}
                  onContextMenu={(e) => handleContextMenu(e, currentTrack, "card")}
                >
                  {queueList}
                </PlayerPill>
              )}
            </WithCurrentTime>
          )}
        </div>
      </div>

      {/* Hidden audio engine */}
      {/* Two hidden players: the second cues the next song for crossfades (usePlayback). */}
      <PlaybackDecks slots={playback.deckSlots} />

      <AnimatePresence>
        {showSettingsModal && (
          <SettingsModal
            key="settings"
            feedbackPrefs={feedbackPrefs}
            onFeedbackChange={updateFeedbackPrefs}
            immersiveIdle={immersiveIdle}
            onImmersiveIdleChange={updateImmersiveIdle}
            isLoggedIn={isLoggedIn}
            accountEmail={account.userProfile?.email}
            homeShelfTitles={homeShelfTitles}
            onSignOut={handleSignOut}
            onClose={() => setShowSettingsModal(false)}
          />
        )}

        {showSupportModal && <SupportModal key="support" onClose={() => setShowSupportModal(false)} />}
        {showPalette && (
          <CommandPalette
            key="palette"
            commands={paletteCommands()}
            onSearch={handleQueryChange}
            onClose={() => setShowPalette(false)}
          />
        )}
        {listenTogether.pendingRejoin && listenTogether.status === "idle" && (
          <RejoinPrompt
            key="rejoin"
            onRejoin={() =>
              listenTogether.rejoin(identityFromProfile(account.userProfile) ?? { name: loadName() ?? "Listener" })
            }
            onDismiss={listenTogether.dismissRejoin}
          />
        )}
      </AnimatePresence>

      <PlaybackExtrasContext.Provider value={extrasContext}>
      <PlaybackRateContext.Provider value={playbackRate}>
      <WithCurrentTime clock={playback.clock}>
        {(seconds) => (
          <NowPlaying
            isOpen={showNowPlaying}
            onClose={closeNowPlaying}
            session={playback.session}
            history={recentHistory}
            isPlaying={playback.playerState === "playing"}
            isBuffering={playback.playerState === "buffering"}
            isReady={playback.isPlayerReady}
            currentTime={seconds}
            duration={playback.duration}
            playbackError={playback.playbackError}
            volume={playback.volume}
            isMuted={playback.isMuted}
            modes={playback.playbackModes}
            onPlayPause={playback.togglePlayPause}
            onNext={playback.handleNextTrack}
            onPrevious={playback.handlePreviousTrack}
            onSeek={playback.seekTo}
            onToggleMute={playback.toggleMute}
            onVolumeChange={playback.changeVolume}
            onCycleRepeat={playback.cycleRepeatMode}
            onToggleAutoplay={playback.toggleAutoplay}
            onToggleShuffle={playback.toggleShuffle}
            onSelectTrack={handleSelectUpcoming}
            onRewindTo={playback.handleRewindTo}
            onReorderUpcoming={playback.handleUpcomingReorder}
            onRemoveUpcoming={playback.handleRemoveUpcoming}
            onClearUpcoming={playback.clearUpcomingWithUndo}
            onPlayNext={playback.handlePlayNext}
            onAddToQueue={playback.handleAddToQueue}
            onContextMenu={handleContextMenu}
            canLike={isLoggedIn}
            onToggleLike={(track) => void toggleLike(track)}
            onSaveToPlaylist={openSaveToPlaylist}
            getDeckStats={playback.getDeckStats}
          />
        )}
      </WithCurrentTime>
      </PlaybackRateContext.Provider>
      </PlaybackExtrasContext.Provider>

      <MusicContextMenu
        target={contextTarget}
        onClose={closeContextMenu}
        onPlayNow={handleContextPlayNow}
        onPlayNext={playback.handlePlayNext}
        onAddToQueue={playback.handleAddToQueue}
        onRemoveFromQueue={handleContextRemove}
        onOpenPlaylist={openCollection}
        canLike={isLoggedIn}
        onToggleLike={(track) => void toggleLike(track)}
        onSaveToPlaylist={openSaveToPlaylist}
        onToggleDislike={(track) => void toggleDislike(track)}
        onStartRadio={(track) => void startRadio(track)}
        onGoToAlbum={(track) => void goToAlbum(track)}
        onCopyLink={(item) => void copyLink(item)}
        onShowInfo={setInfoTarget}
        onToggleArtistBlock={toggleArtistBlock}
        canRemoveFromPlaylist={canRemoveFromPlaylist}
        onRemoveFromPlaylist={(track) => void removeFromPlaylist([track])}
      />

      <AnimatePresence>
        {infoTarget && (
          <SongInfoModal
            key="info"
            track={infoTarget}
            onClose={() => setInfoTarget(null)}
            onCopyLink={(item) => void copyLink(item)}
          />
        )}

        {saveTarget && (
          <SaveToPlaylistModal
            key="save"
            track={saveTarget}
            onClose={() => setSaveTarget(null)}
            showToast={showToast}
            onPlaylistCreated={() => void fetchLibrary()}
          />
        )}

        {showEditPlaylist && selectedPlaylist && ownsOpenPlaylist && (
          <EditPlaylistModal
            key="edit"
            playlistId={selectedPlaylist.id}
            title={selectedPlaylist.title}
            description={selectedPlaylist.description}
            privacy={null}
            onClose={() => setShowEditPlaylist(false)}
            onSaved={applyPlaylistEdit}
          />
        )}
        {queueToSave && (
          <NewPlaylistModal
            key="save-queue"
            videoIds={queueToSave}
            onClose={() => setQueueToSave(null)}
            onCreated={(_playlistId, title) => {
              setQueueToSave(null);
              showToast(`Saved the queue as ${title}`);
              void fetchLibrary();
            }}
          />
        )}
        {showNewPlaylist && (
          <NewPlaylistModal
            key="new"
            onClose={() => setShowNewPlaylist(false)}
            onCreated={(playlistId, title) => {
              setShowNewPlaylist(false);
              showToast(`Created ${title}`);
              void fetchLibrary();
              void openPlaylist(playlistId);
            }}
          />
        )}

        {pairRequest && <RemotePairModal key="pair" request={pairRequest} onDone={() => setPairRequest(null)} />}
      </AnimatePresence>

      <Toast message={toastMessage} action={toastAction} onDismiss={dismissToast} />

      <UpdatePrompt />
      </ArtistNavigationContext.Provider>
    </div>
  );
}

export default App;
