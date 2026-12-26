import { useCallback, useEffect, useLayoutEffect, useRef, useState, type PointerEvent, type WheelEvent } from "react";
import { useDialogFocus } from "../../lib/a11y";
import { actionForEvent, keyHint, useKeyOverrides } from "../../lib/keyBindings";
import { flushSync } from "react-dom";
import {
  AnimatePresence,
  LayoutGroup,
  animate,
  motion,
  useDragControls,
  useMotionValue,
  useReducedMotion,
  useTransform,
  type PanInfo,
} from "motion/react";
import { ChevronDown, Disc3, Expand, ListMusic, MessageSquareQuote, MonitorPlay, Shrink } from "lucide-react";
import { openImmersive } from "../../lib/immersive";
import { isTauriEnvironment } from "../../lib/search";
import "./NowPlaying.css";
import { cleanDisplayTitle } from "../../lib/displayText";
import type { SearchResult } from "../../lib/search";
import type { QueueSession } from "../../lib/queueManager";
import type { PlaybackModes } from "../../lib/playbackModes";
import { ArtistLinks } from "../ArtistLinks";
import { NowPlayingBackdrop } from "./NowPlayingBackdrop";
import { LyricsPanel } from "./LyricsPanel";
import { AmLyricsPanel } from "./AmLyricsPanel";
import { LyricsPicker } from "./LyricsPicker";
import { ControlDeck } from "./ControlDeck";
import { QueuePanel, type QueueContextMenuHandler } from "./QueuePanel";
import { useLyrics } from "./useLyrics";
import { SkinWheel } from "./SkinWheel";
import { ArtistWithSource, HiResTag, PlaybackSourceBadge } from "../PlaybackSourceBadge";
import { SCurvePlayer } from "./SCurvePlayer";
import { OrbitPlayer } from "./OrbitPlayer";
import { WavePlayer } from "./WavePlayer";
import { VinylRecord } from "./VinylRecord";
import { CassetteDeck } from "./CassetteDeck";
import { FlowStage } from "./FlowStage";
import { FlowBar } from "./FlowBar";
import { SignaturePlayer } from "./SignaturePlayer";
import { useWindowFullscreen } from "../../lib/useWindowFullscreen";
import { useSettledArtwork } from "./useSettledArtwork";
import { SettledArt } from "./SettledArt";
import { useGrow } from "./growPlayer";
import { PLAYER_LOOKS, getSkin, lookOf, nextSkin, saveSkin, type PlayerSkinId } from "../../lib/playerSkins";
import { useAppSkin } from "../../lib/appTheme";
import { StatsForNerds } from "./StatsForNerds";
import type { DeckStatsSnapshot } from "../../lib/usePlayback";

export interface NowPlayingProps {
  isOpen: boolean;
  onClose: () => void;
  session: QueueSession;
  /** Merged listening history for the queue's History tab, newest first. */
  history: SearchResult[];
  isPlaying: boolean;
  isBuffering: boolean;
  isReady: boolean;
  currentTime: number;
  duration: number;
  playbackError: string | null;
  volume: number;
  isMuted: boolean;
  modes: PlaybackModes;
  onPlayPause: () => void;
  onNext: () => void;
  onPrevious: () => void;
  onSeek: (seconds: number) => void;
  onToggleMute: () => void;
  onVolumeChange: (volume: number) => void;
  onCycleRepeat: () => void;
  onToggleAutoplay: () => void;
  onToggleShuffle: () => void;
  onSelectTrack: (track: SearchResult) => void;
  /** Steps back to a played song (the Flow fan's left cards). Falls back to onSelectTrack. */
  onRewindTo?: (track: SearchResult) => void;
  onReorderUpcoming: (upcoming: SearchResult[]) => void;
  onRemoveUpcoming: (index: number) => void;
  onClearUpcoming: () => void;
  onPlayNext: (track: SearchResult) => void;
  onAddToQueue: (track: SearchResult) => void;
  onContextMenu?: QueueContextMenuHandler;
  /** Signed in: the heart shows and changes the song's like. Left out (the website), no heart. */
  canLike?: boolean;
  onToggleLike?: (track: SearchResult) => void;
  onSaveToPlaylist?: (track: SearchResult) => void;
  /** Read by the "Stats for nerds" panel once a second while it is open. */
  getDeckStats?: () => DeckStatsSnapshot;
}

const SHEET_SPRING = { type: "spring", stiffness: 380, damping: 38, mass: 0.9 } as const;
const FLICK_VELOCITY = 500;
const NO_DRAG = "button, a, input, [role='slider'], [role='tab'], [data-no-sheet-drag]";

const isTyping = (el: EventTarget | null) =>
  el instanceof HTMLElement && (el.tagName === "INPUT" || el.tagName === "TEXTAREA" || el.isContentEditable);

function useMediaQuery(query: string) {
  const [matches, setMatches] = useState(() => window.matchMedia(query).matches);
  useEffect(() => {
    const mq = window.matchMedia(query);
    const onChange = () => setMatches(mq.matches);
    mq.addEventListener("change", onChange);
    return () => mq.removeEventListener("change", onChange);
  }, [query]);
  return matches;
}

export function NowPlaying(props: NowPlayingProps) {
  return <AnimatePresence>{props.isOpen && props.session.currentTrack && <NowPlayingScreen {...props} />}</AnimatePresence>;
}

function NowPlayingScreen(props: NowPlayingProps) {
  const keyOverrides = useKeyOverrides();
  const { session, onClose } = props;
  const track = session.currentTrack!;
  const reduceMotion = useReducedMotion() ?? false;
  const { isFullscreen, toggleFullscreen } = useWindowFullscreen();
  const compact = useMediaQuery("(max-width: 819px), (max-height: 599px)");

  const [lyricsOn, setLyricsOn] = useState(() => !window.matchMedia("(max-width: 819px), (max-height: 599px)").matches);
  const [sheetOpen, setSheetOpen] = useState(false);
  const [skin, setSkin] = useState<PlayerSkinId>(getSkin);
  const [wheelOpen, setWheelOpen] = useState(false);
  // Open state of the "Stats for nerds" panel; it lasts only as long as this view.
  const [statsOpen, setStatsOpen] = useState(false);
  const [lyricsPickerOpen, setLyricsPickerOpen] = useState(false);
  // Signature player: the lyrics card fills the right side and the controls fold into a line.
  const [lyricsExpanded, setLyricsExpanded] = useState(false);
  const edgeTimer = useRef<number | null>(null);
  // Theme switching. Reveals never overlap: if one is running, the latest choice waits and
  // plays when it finishes (overlapping view transitions get cancelled abruptly = flicker).
  const skinRef = useRef(skin);
  const switching = useRef(false);
  // WebKit runs the reveal's clip-path animation on the main thread, so the lyric letter
  // sweep (per-frame style writes) is paused for its ~0.65s to keep the circle smooth.
  const [revealing, setRevealing] = useState(false);
  const queuedSkin = useRef<PlayerSkinId | null>(null);

  const revealSkin = useCallback(
    (id: PlayerSkinId) => {
      const doc = document as Document & {
        startViewTransition?: (cb: () => Promise<void> | void) => { finished: Promise<void> };
      };
      if (id === skinRef.current) return;
      if (reduceMotion || typeof doc.startViewTransition !== "function") {
        skinRef.current = id;
        setSkin(id);
        return;
      }
      switching.current = true;
      setRevealing(true);
      const npRoot = rootRef.current;
      // The new style pours out of the wheel: a circle reveal centred on its disc.
      const disc = document.querySelector(".np-wheel-disc")?.getBoundingClientRect();
      const html = document.documentElement;
      html.style.setProperty("--np-reveal-x", `${disc ? disc.left + disc.width / 2 : 40}px`);
      html.style.setProperty("--np-reveal-y", `${disc ? disc.top + disc.height / 2 : window.innerHeight / 2}px`);
      // Freeze the skins' own CSS fades so the revealed area shows the final look, not a blend.
      npRoot?.classList.add("np-switching");
      const transition = doc.startViewTransition(async () => {
        flushSync(() => {
          skinRef.current = id;
          setSkin(id);
        });
        // The new skin may mount fresh <img>s (e.g. Vinyl's label). The old frame stays on
        // screen while this promise is pending, so wait briefly for them to decode.
        const imgs = Array.from(npRoot?.querySelectorAll("img") ?? []).filter((img) => !img.complete);
        await Promise.race([
          Promise.all(imgs.map((img) => img.decode().catch(() => undefined))),
          new Promise((r) => window.setTimeout(r, 300)),
        ]);
      });
      void transition.finished.finally(() => {
        npRoot?.classList.remove("np-switching");
        switching.current = false;
        setRevealing(false);
        const next = queuedSkin.current;
        queuedSkin.current = null;
        if (next && next !== skinRef.current) revealSkin(next);
      });
    },
    [reduceMotion],
  );

  const chooseSkin = useCallback(
    (id: PlayerSkinId) => {
      saveSkin(id);
      if (switching.current) {
        queuedSkin.current = id;
        return;
      }
      revealSkin(id);
    },
    [revealSkin],
  );

  // Each app look keeps its own player style: when the look changes, show that look's pick.
  const appSkin = useAppSkin();
  useEffect(() => {
    const id = getSkin();
    if (id !== skinRef.current) {
      skinRef.current = id;
      setSkin(id);
    }
  }, [appSkin]);
  const { data: lyrics, status: lyricsStatus } = useLyrics(track, props.duration);
  const hasLyrics = lyricsStatus === "synced" || lyricsStatus === "plain" || lyricsStatus === "loading";
  const showLyrics = lyricsOn && hasLyrics;
  // The Cassette deck fills the stage and shows lyrics on its own screen, not beside it.
  const onDeck = skin === "cassette";
  // The Signature player draws the whole screen itself: cover, controls and lyrics/queue cards.
  const sig = lookOf(skin) === "signature";
  // The Signature look's styles each draw the whole screen.
  const SigPlayer = skin === "scurve" ? SCurvePlayer : skin === "orbit" ? OrbitPlayer : skin === "wave" ? WavePlayer : SignaturePlayer;
  // Glass picks its style on the spinning wheel; Signature's style button steps to the next.
  const wheelPicker = PLAYER_LOOKS[lookOf(skin)].picker === "wheel";
  const openStyle = useCallback(() => {
    if (wheelPicker) setWheelOpen((v) => !v);
    else chooseSkin(nextSkin(skin));
  }, [wheelPicker, chooseSkin, skin]);
  const lyricsBeside = showLyrics && !onDeck;
  const layoutKey = `${lyricsBeside}-${compact}`;

  // The cover, its colours and its letterbox zoom, handed over together once fully loaded.
  const art = useSettledArtwork(track);
  const palette = art?.palette ?? null;

  // ---- Sheet geometry -------------------------------------------------------
  const rootRef = useRef<HTMLDivElement>(null);
  const leaving = useGrow(rootRef);
  const peekRef = useRef<HTMLDivElement>(null);
  const miniRef = useRef<HTMLDivElement>(null);
  const listScrollRef = useRef<HTMLDivElement>(null);
  const [geom, setGeom] = useState({ height: 0, closedY: 0, mini: 0 });
  const y = useMotionValue(10_000);
  const closedYMV = useMotionValue(1);
  const miniH = useMotionValue(0);
  // The stage behind the open sheet is faded out; pausing its per-frame lyric work while the
  // sheet moves or stays open keeps the main thread free for the sheet animation.
  const [stageLive, setStageLive] = useState(true);
  const sheetOpenRef = useRef(false);
  const dragControls = useDragControls();
  const measured = geom.height > 0;

  const measure = useCallback(() => {
    // The compact row has a fixed height and is always laid out; while collapsed the controls
    // slide up over it (transform only), so it isn't part of the visible peek. Nothing here
    // changes size during the sheet animation, so this only re-runs on real resizes.
    const mini = miniRef.current?.offsetHeight ?? 0;
    const peek = (peekRef.current?.offsetHeight ?? 140) - mini;
    const vh = window.innerHeight;
    const height = Math.round(Math.max(peek + 220, Math.min(vh * 0.8, 780)));
    const closedY = height - peek;
    setGeom((g) =>
      g.height === height && g.closedY === closedY && g.mini === mini ? g : { height, closedY, mini },
    );
  }, []);

  useLayoutEffect(() => {
    measure();
    const ro = new ResizeObserver(measure);
    if (peekRef.current) ro.observe(peekRef.current);
    window.addEventListener("resize", measure);
    return () => {
      ro.disconnect();
      window.removeEventListener("resize", measure);
    };
  }, [measure]);

  // Keep the card parked correctly when geometry changes.
  useLayoutEffect(() => {
    if (!measured) return;
    closedYMV.set(geom.closedY);
    miniH.set(geom.mini);
    const target = sheetOpen ? 0 : geom.closedY;
    if (y.isAnimating()) {
      // Never snap mid-animation (that reads as a jump); retarget the running spring instead.
      animate(y, target, { ...SHEET_SPRING, velocity: y.getVelocity() });
    } else {
      y.set(target);
    }
    // sheetOpen intentionally excluded: open/close animate via setSheet below.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [geom]);

  const setSheet = useCallback(
    (open: boolean, velocity = 0) => {
      setSheetOpen(open);
      sheetOpenRef.current = open;
      if (open) setStageLive(false);
      const target = open ? 0 : closedYMV.get();
      const controls = reduceMotion
        ? animate(y, target, { duration: 0.18 })
        : animate(y, target, { ...SHEET_SPRING, velocity });
      // Resume the stage's lyric animation only once the sheet has settled closed.
      if (!open) void controls.then(() => setStageLive(!sheetOpenRef.current));
    },
    [closedYMV, reduceMotion, y],
  );
  const toggleSheet = useCallback(() => setSheet(!sheetOpenRef.current), [setSheet]);

  const progress = useTransform([y, closedYMV], ([v, c]: number[]) => (c > 0 ? Math.min(1, Math.max(0, 1 - v / c)) : 0));
  const stageOpacity = useTransform(progress, [0, 1], [1, 0.14]);
  const stageScale = useTransform(progress, [0, 1], [1, 0.94]);
  const stageY = useTransform(progress, [0, 1], [0, -28]);
  const miniOpacity = useTransform(progress, [0.45, 1], [0, 1]);
  // Collapsed, the controls and queue sit one mini-row higher (over the hidden mini row).
  // Animated with transforms only: animating the row's height re-laid-out the card each frame.
  const contentShift = useTransform([progress, miniH], ([p, m]: number[]) => -(1 - p) * m);
  const queueOpacity = useTransform(progress, [0.25, 0.85], [0, 1]);

  const closeWheel = useCallback(() => setWheelOpen(false), []);
  // Stable: the stats panel lives through the view's 10×/s time updates.
  const closeStats = useCallback(() => setStatsOpen(false), []);
  const openLyricsPicker = useCallback(() => setLyricsPickerOpen(true), []);
  const closeLyricsPicker = useCallback(() => setLyricsPickerOpen(false), []);

  const grabStart = useRef(0);
  const onCardPointerDown = (e: PointerEvent<HTMLDivElement>) => {
    if (e.button !== 0 || (e.target as HTMLElement).closest(NO_DRAG)) return;
    dragControls.start(e);
  };

  const onDragEnd = (_: unknown, info: PanInfo) => {
    const c = closedYMV.get();
    if (info.velocity.y < -FLICK_VELOCITY) setSheet(true, info.velocity.y);
    else if (info.velocity.y > FLICK_VELOCITY) setSheet(false, info.velocity.y);
    else setSheet(y.get() < c / 2, info.velocity.y);
  };

  // Trackpad: two-finger swipe up on the collapsed card opens it; overscrolling
  // the top of the open list closes it.
  const wheelAccum = useRef(0);
  const wheelTimer = useRef<number | null>(null);
  const onCardWheel = (e: WheelEvent<HTMLDivElement>) => {
    const list = (e.target as HTMLElement).closest<HTMLElement>(".np-queue-list");
    if (sheetOpen && list && list.scrollTop > 0) return;
    if (sheetOpen && list && e.deltaY > 0) return;
    wheelAccum.current += e.deltaY;
    if (wheelTimer.current) window.clearTimeout(wheelTimer.current);
    wheelTimer.current = window.setTimeout(() => (wheelAccum.current = 0), 180);
    if (!sheetOpen && wheelAccum.current > 40) {
      wheelAccum.current = 0;
      setSheet(true);
    } else if (sheetOpen && wheelAccum.current < -60) {
      wheelAccum.current = 0;
      setSheet(false);
    }
  };

  // ---- Keyboard ------------------------------------------------------------
  // The player has the focus while it covers the app, and gives it back when closing starts.
  const focusedBefore = useRef<HTMLElement | null>(null);
  useEffect(() => {
    const root = rootRef.current;
    if (leaving) {
      root?.blur();
      focusedBefore.current?.focus({ preventScroll: true });
      return;
    }
    const focused = document.activeElement as HTMLElement | null;
    if (!root?.contains(focused)) focusedBefore.current = focused;
    root?.focus({ preventScroll: true });
  }, [leaving]);
  // Keeps Tab inside the player while it covers the app.
  useDialogFocus(rootRef, !leaving);

  useEffect(() => {
    if (leaving) return;
    // Capture phase so Esc is handled here before the app's global handler.
    const onKey = (e: KeyboardEvent) => {
      // Let open menus and dialogs close first (including the deck's "Play on" and speed menus).
      // The lyrics picker is closed below instead, so Esc stops here and never reaches the app.
      if (document.querySelector(":is(.music-context-menu, .nothing-modal-backdrop, .np-output-menu):not([data-leaving])")) return;
      if (e.key === "Escape") {
        e.preventDefault();
        e.stopPropagation();
        // Innermost first: lyrics picker, stats, style wheel, queue sheet, then the player itself (back to
        // the page underneath; full screen this view turned on ends with it). The steps
        // after this, Home and then minimise, are the app's.
        if (lyricsPickerOpen) setLyricsPickerOpen(false);
        else if (statsOpen) setStatsOpen(false);
        else if (wheelOpen) setWheelOpen(false);
        else if (sig && lyricsExpanded) setLyricsExpanded(false);
        else if (sheetOpen) setSheet(false);
        else onClose();
        return;
      }
      if (isTyping(e.target)) return;
      const action = actionForEvent(e, "nowPlaying");
      if (action === "npQueue") {
        e.preventDefault();
        setSheet(!sheetOpen);
      } else if (action === "npLyrics") {
        e.preventDefault();
        // The Signature player's lyrics are a tab, so the shortcut expands them instead.
        if (sig) setLyricsExpanded((v) => !v);
        else setLyricsOn((v) => !v);
      } else if (action === "npStyle") {
        e.preventDefault();
        openStyle();
      }
    };
    window.addEventListener("keydown", onKey, true);
    return () => window.removeEventListener("keydown", onKey, true);
  }, [leaving, sheetOpen, wheelOpen, statsOpen, lyricsPickerOpen, lyricsExpanded, sig, setSheet, onClose, openStyle]);

  useEffect(() => {
    if (sheetOpen) listScrollRef.current?.querySelector<HTMLElement>("[role='tab'][aria-selected='true']")?.focus({ preventScroll: true });
  }, [sheetOpen]);

  return (
    <div
      ref={rootRef}
      className="np-root"
      data-skin={sig ? "signature" : skin}
      data-style={skin}
      data-playing={props.isPlaying || undefined}
      data-leaving={leaving || undefined}
      role="dialog"
      aria-modal="true"
      aria-label={`Now playing: ${track.title} by ${track.artist}`}
      tabIndex={-1}
      style={{
        ["--np-sheet-peek" as string]: `${measured ? geom.height - geom.closedY : 140}px`,
        ["--np-art-zoom" as string]: palette?.zoom ?? 1,
      }}
    >
      {!sig && <NowPlayingBackdrop palette={palette} artworkUrl={art?.url} />}
      {sig && (
        <SigPlayer
          {...props}
          art={art}
          lyrics={lyrics}
          lyricsStatus={lyricsStatus}
          hasLyrics={hasLyrics}
          queueOpen={sheetOpen}
          onToggleQueue={toggleSheet}
          reduceMotion={reduceMotion}
          lyricsPaused={revealing}
          onOpenLyricsPicker={openLyricsPicker}
          onOpenStyle={openStyle}
          isFullscreen={isFullscreen}
          onToggleFullscreen={() => void toggleFullscreen()}
          expanded={lyricsExpanded}
          onToggleExpanded={() => setLyricsExpanded((v) => !v)}
        />
      )}

      {/* Hover the left edge to summon the style wheel. */}
      {wheelPicker && <div
        className="np-wheel-hotzone"
        aria-hidden="true"
        onPointerEnter={() => {
          edgeTimer.current = window.setTimeout(() => setWheelOpen(true), 250);
        }}
        onPointerLeave={() => {
          if (edgeTimer.current) window.clearTimeout(edgeTimer.current);
        }}
      />}
      {wheelPicker && <SkinWheel
        open={wheelOpen}
        skins={PLAYER_LOOKS[lookOf(skin)].styles}
        variant={sig ? "signature" : "glass"}
        skin={skin}
        onSelect={chooseSkin}
        onClose={closeWheel}
        reduceMotion={reduceMotion}
      />}
      <AnimatePresence>
        {statsOpen && props.getDeckStats && (
          <StatsForNerds
            key="stats"
            getStats={props.getDeckStats}
            lyrics={lyrics}
            lyricsStatus={lyricsStatus}
            onClose={closeStats}
          />
        )}
        {lyricsPickerOpen && track.videoId && (
          <LyricsPicker
            key="lyrics-picker"
            videoId={track.videoId}
            title={track.title}
            artist={track.artist}
            duration={props.duration || undefined}
            currentSource={lyrics?.source}
            onClose={closeLyricsPicker}
          />
        )}
      </AnimatePresence>

      {!sig && (
      <header className="np-topbar">
        {/* Flow and Cassette have no song block under the cover: their badge stays up here. */}
        {(skin === "flow" || onDeck) && <PlaybackSourceBadge videoId={track.videoId} className="np-source" />}
        {/* Flow only (shown by CSS): the song that is playing, in the top pill. */}
        <div className="np-topbar-song" aria-hidden="true">
          <span className="np-topbar-song-title">{cleanDisplayTitle(track.title)}</span>
          <span className="np-topbar-song-artist">{track.artist}</span>
        </div>
        <button
          type="button"
          className={`np-icon-btn ${wheelOpen ? "is-active" : ""}`}
          onClick={() => setWheelOpen((v) => !v)}
          aria-pressed={wheelOpen}
          aria-label="Player style"
          title={`Player style${keyHint("npStyle", keyOverrides)}`}
        >
          <Disc3 size={20} />
        </button>
        <button
          type="button"
          className={`np-icon-btn ${showLyrics ? "is-active" : ""}`}
          onClick={() => setLyricsOn((v) => !v)}
          disabled={!hasLyrics}
          aria-pressed={showLyrics}
          aria-label="Lyrics"
          title={hasLyrics ? `${showLyrics ? "Hide lyrics" : "Show lyrics"}${keyHint("npLyrics", keyOverrides)}` : "No lyrics for this track"}
        >
          <MessageSquareQuote size={20} />
        </button>
        {onDeck && (
          // The deck has no bottom card: the queue, like, shuffle and repeat live behind this.
          <button
            type="button"
            className={`np-icon-btn ${sheetOpen ? "is-active" : ""}`}
            onClick={toggleSheet}
            aria-pressed={sheetOpen}
            aria-label="Queue and controls"
            title="Queue, like, shuffle and repeat"
          >
            <ListMusic size={19} />
          </button>
        )}
        <button
          type="button"
          // No "active" glass: the icon already shows the state; only hover gets a background.
          className="np-icon-btn"
          onClick={() => void toggleFullscreen()}
          aria-pressed={isFullscreen}
          aria-label="Full screen"
          title={isFullscreen ? "Exit full screen (Esc)" : "Full screen"}
        >
          {isFullscreen ? <Shrink size={19} /> : <Expand size={19} />}
        </button>
        {isTauriEnvironment() && (
          <button
            type="button"
            className="np-icon-btn"
            onClick={openImmersive}
            aria-label="Immersive mode"
            title={`Immersive mode: clock and song on every display${keyHint("immersive", keyOverrides)}`}
          >
            <MonitorPlay size={19} />
          </button>
        )}
      </header>
      )}

      {!sig && (
      <motion.main
        className={`np-stage ${lyricsBeside ? "has-lyrics" : "art-only"} ${compact && lyricsBeside ? "lyrics-only" : ""}`}
        style={{ opacity: stageOpacity, scale: stageScale, y: stageY }}
        aria-hidden={sheetOpen}
      >
        <LayoutGroup>
          <div className="np-stage-row">
            <motion.div
              // Flow places its fan with a CSS transform and its stage never changes size, so
              // it needs no scripted layout animation (which stutters while a song loads).
              layout={!reduceMotion && skin !== "flow"}
              // Only re-measure when the arrangement really changes. Without this, Motion
              // measured on every render (10×/s from the time updates) and "corrected" for the
              // stage's own scale while the sheet moved, which jittered.
              layoutDependency={layoutKey}
              className="np-art-wrap"
              transition={{ type: "spring", stiffness: 300, damping: 34 }}
            >
              {skin === "vinyl" ? (
                <VinylRecord
                  track={track}
                  art={art}
                  isPlaying={props.isPlaying}
                  currentTime={props.currentTime}
                  duration={props.duration}
                  reduceMotion={reduceMotion}
                />
              ) : skin === "cassette" ? (
                <CassetteDeck
                  track={track}
                  art={art}
                  isPlaying={props.isPlaying}
                  isReady={props.isReady}
                  currentTime={props.currentTime}
                  duration={props.duration}
                  reduceMotion={reduceMotion}
                  onPlayPause={props.onPlayPause}
                  onNext={props.onNext}
                  onPrevious={props.onPrevious}
                  onSeek={props.onSeek}
                  volume={props.volume}
                  isMuted={props.isMuted}
                  onVolumeChange={props.onVolumeChange}
                  onToggleMute={props.onToggleMute}
                  upcoming={session.upcoming}
                  onPlayTrack={props.onSelectTrack}
                  screen={
                    showLyrics ? (
                      <LyricsPanel
                        data={lyrics}
                        status={lyricsStatus}
                        currentTime={props.currentTime}
                        isPlaying={props.isPlaying}
                        onSeek={props.onSeek}
                        reduceMotion={reduceMotion}
                        paused={!stageLive || revealing}
                        trackKey={track?.videoId}
                        onOpenLyricsPicker={openLyricsPicker}
                      />
                    ) : null
                  }
                />
              ) : skin === "flow" ? (
                <FlowStage
                  history={session.history}
                  track={track}
                  upcoming={session.upcoming}
                  isPlaying={props.isPlaying}
                  reduceMotion={reduceMotion}
                  onPlayTrack={props.onSelectTrack}
                  onRewindTo={props.onRewindTo ?? props.onSelectTrack}
                  onPlayPause={props.onPlayPause}
                  compact={lyricsBeside}
                />
              ) : (
                <SettledArt art={art} alt={`${track.title} artwork`} />
              )}
            </motion.div>
            <AnimatePresence mode="popLayout">
              {lyricsBeside && (
                <motion.section
                  key="lyrics"
                  className="np-lyrics-col"
                  initial={{ opacity: 0, x: 24 }}
                  animate={{ opacity: 1, x: 0 }}
                  exit={{ opacity: 0, x: 24 }}
                  transition={{ duration: 0.35, ease: [0.22, 1, 0.36, 1] }}
                >
                  <AmLyricsPanel
                    data={lyrics}
                    status={lyricsStatus}
                    currentTime={props.currentTime}
                    isPlaying={props.isPlaying}
                    onSeek={props.onSeek}
                    reduceMotion={reduceMotion}
                    paused={!stageLive || revealing}
                    trackKey={track?.videoId}
                    onOpenLyricsPicker={openLyricsPicker}
                  />
                </motion.section>
              )}
            </AnimatePresence>
          </div>
          <motion.div layout={!reduceMotion} layoutDependency={layoutKey} className="np-meta">
            <h1 className="np-title" title={track.title}>
              <HiResTag videoId={track.videoId} />
              {cleanDisplayTitle(track.title)}
            </h1>
            <p className={`np-artist ${props.playbackError ? "is-error" : "has-source"}`} title={props.playbackError ?? track.artist}>
              {props.playbackError ?? (
                <ArtistWithSource videoId={track.videoId}>
                  <ArtistLinks artist={track.artist} artists={track.artists} />
                </ArtistWithSource>
              )}
            </p>
          </motion.div>
        </LayoutGroup>
      </motion.main>
      )}

      {skin === "flow" && (
        <FlowBar
          track={track}
          artUrl={art?.url}
          isPlaying={props.isPlaying}
          currentTime={props.currentTime}
          duration={props.duration}
          volume={props.volume}
          isMuted={props.isMuted}
          lyricsOn={showLyrics}
          hasLyrics={hasLyrics}
          hidden={sheetOpen}
          onPrevious={props.onPrevious}
          onPlayPause={props.onPlayPause}
          onNext={props.onNext}
          onSeek={props.onSeek}
          onToggleMute={props.onToggleMute}
          onVolumeChange={props.onVolumeChange}
          onToggleLyrics={() => setLyricsOn((v) => !v)}
          onOpenQueue={toggleSheet}
        />
      )}

      {!sig && (
      <div className="np-card-dock">
        <motion.div
          id="np-card"
          className={`np-card ${sheetOpen ? "is-open" : ""}`}
          role="region"
          aria-label="Player controls and queue"
          style={{ y, height: measured ? geom.height : undefined, visibility: measured ? "visible" : "hidden" }}
          drag="y"
          dragListener={false}
          dragControls={dragControls}
          dragConstraints={{ top: 0, bottom: geom.closedY }}
          dragElastic={0.06}
          dragMomentum={false}
          onDragEnd={onDragEnd}
          onPointerDown={onCardPointerDown}
          onWheel={onCardWheel}
        >
          {/* Darkens the glass as the sheet opens. Fading this layer's opacity is compositor-only;
              animating the card's own background-color repainted its backdrop blur every frame. */}
          <motion.div className="np-card-shade" style={{ opacity: progress }} aria-hidden="true" />
          <div ref={peekRef} className="np-card-peek">
            <div
              className="np-grabber"
              aria-hidden="true"
              onPointerDown={(e) => (grabStart.current = e.clientY)}
              onClick={(e) => {
                // A tap toggles; the tail end of a drag doesn't.
                if (Math.abs(e.clientY - grabStart.current) < 4) setSheet(!sheetOpen);
              }}
            >
              <span />
            </div>
            <motion.div ref={miniRef} className="np-mini" style={{ opacity: miniOpacity }} aria-hidden={!sheetOpen}>
              <div className="np-mini-art">
                <SettledArt art={art} alt="" />
              </div>
              <div className="np-mini-text">
                <span className="np-mini-title">{cleanDisplayTitle(track.title)}</span>
                <span className="np-mini-artist">
                  <ArtistLinks artist={track.artist} artists={track.artists} />
                </span>
              </div>
            </motion.div>
            <motion.div style={{ y: contentShift }}>
            <ControlDeck
              currentTime={props.currentTime}
              duration={props.duration}
              isPlaying={props.isPlaying}
              isBuffering={props.isBuffering}
              isReady={props.isReady}
              volume={props.volume}
              isMuted={props.isMuted}
              modes={props.modes}
              onPlayPause={props.onPlayPause}
              onNext={props.onNext}
              onPrevious={props.onPrevious}
              onSeek={props.onSeek}
              onToggleMute={props.onToggleMute}
              onVolumeChange={props.onVolumeChange}
              onCycleRepeat={props.onCycleRepeat}
              onToggleAutoplay={props.onToggleAutoplay}
              onToggleShuffle={props.onToggleShuffle}
              queueOpen={sheetOpen}
              onToggleQueue={toggleSheet}
              statsOpen={statsOpen}
              onToggleStats={props.getDeckStats ? () => setStatsOpen((was) => !was) : undefined}
              like={
                props.onToggleLike
                  ? {
                      videoId: track.videoId,
                      enabled: props.canLike ?? false,
                      onToggle: () => props.onToggleLike!(track),
                      onSave: props.onSaveToPlaylist ? () => props.onSaveToPlaylist!(track) : undefined,
                    }
                  : undefined
              }
            />
            </motion.div>
          </div>
          <motion.div ref={listScrollRef} className="np-card-body" style={{ opacity: queueOpacity, y: contentShift }}>
            <QueuePanel
              session={session}
              history={props.history}
              autoplay={props.modes.autoplay}
              isOpen={sheetOpen}
              onSelectTrack={props.onSelectTrack}
              onReorderUpcoming={props.onReorderUpcoming}
              onRemoveUpcoming={props.onRemoveUpcoming}
              onClearUpcoming={props.onClearUpcoming}
              onPlayNext={props.onPlayNext}
              onAddToQueue={props.onAddToQueue}
              onContextMenu={props.onContextMenu}
            />
          </motion.div>
        </motion.div>
      </div>
      )}

      {/* A down chevron, not inward arrows: those read as "exit full screen", which is the
          top bar's button. Closing also leaves full screen if this view entered it. */}
      {!sig && (
      <button type="button" className="np-minimize" onClick={onClose} aria-label="Close now playing" title="Close player">
        <ChevronDown size={24} />
      </button>
      )}
    </div>
  );
}
