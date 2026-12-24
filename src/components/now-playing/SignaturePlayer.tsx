import { useEffect, useRef, useState } from "react";
import { AnimatePresence, motion } from "motion/react";
import {
  ChevronDown,
  Disc3,
  Expand,
  Infinity as InfinityIcon,
  ListPlus,
  Loader2,
  MonitorPlay,
  Pause,
  Play,
  Repeat,
  Repeat1,
  Shrink,
  Shuffle,
  SkipBack,
  SkipForward,
  Volume,
  Volume1,
  Volume2,
  VolumeX,
} from "lucide-react";
import "./signature-player.css";
import { cleanDisplayTitle } from "../../lib/displayText";
import { ArtistWithSource, HiResTag } from "../PlaybackSourceBadge";
import { formatTime } from "../../lib/formatTime";
import { formatRemaining, useTimeDisplay } from "../../lib/timeDisplay";
import { openImmersive } from "../../lib/immersive";
import { isTauriEnvironment } from "../../lib/search";
import { ArtistLinks } from "../ArtistLinks";
import { LikeButton } from "../LikeButton";
import { AmLyricsPanel } from "./AmLyricsPanel";
import { Slider } from "./ControlDeck";
import { QueuePanel } from "./QueuePanel";
import { SettledArt } from "./SettledArt";
import type { NowPlayingProps } from "./NowPlaying";
import type { SettledArtwork } from "./useSettledArtwork";
import type { LyricsStatus, useLyrics } from "./useLyrics";

export interface SignaturePlayerProps extends NowPlayingProps {
  art: SettledArtwork | null;
  lyrics: ReturnType<typeof useLyrics>["data"];
  lyricsStatus: LyricsStatus;
  hasLyrics: boolean;
  /** The lower card shows the queue instead of the lyrics. */
  queueOpen: boolean;
  onToggleQueue: () => void;
  reduceMotion: boolean;
  /** A style change is being revealed: stop feeding the lyrics time. */
  lyricsPaused: boolean;
  onOpenLyricsPicker: () => void;
  onOpenStyle: () => void;
  isFullscreen: boolean;
  onToggleFullscreen: () => void;
  /** Keeps the full controls open even when the pointer is away from the cover. */
  expanded: boolean;
  onToggleExpanded: () => void;
}

const EASE = [0.22, 1, 0.36, 1] as const;

/** Lyrics sized for the card, not for the full-screen stage. */
const CARD_LYRICS_CSS = `
.lyrics-container {
  --lyplus-font-size-base: clamp(19px, 1.9vw, 28px);
  --am-lyrics-line-spacing: calc(clamp(19px, 1.9vw, 28px) * 0.6);
  --lyrics-scroll-padding-top: 26%;
}
`;

/**
 * The Signature player. The cover fills the left, with the controls in an island cut into
 * its bottom edge; the right is one card with the lyrics or the queue. Plain colours on the
 * dark base: no glass and no album wash.
 */
export function SignaturePlayer(props: SignaturePlayerProps) {
  const { session, modes, isPlaying, isBuffering, isReady, currentTime, duration, volume, isMuted } = props;
  const track = session.currentTrack!;
  const [scrubTime, setScrubTime] = useState<number | null>(null);
  const shownTime = scrubTime ?? currentTime;
  const [timeDisplay, toggleTimeDisplay] = useTimeDisplay();
  const timeDisplayLabel = timeDisplay === "total" ? "Show time left" : "Show total time";
  const effectiveVolume = isMuted ? 0 : volume;
  const VolumeIcon = effectiveVolume === 0 ? VolumeX : effectiveVolume < 34 ? Volume : effectiveVolume < 67 ? Volume1 : Volume2;
  const repeatLabel = { off: "Repeat off", all: "Repeat all", one: "Repeat one" }[modes.repeat];
  // No lyrics for this song: the lower card is the queue.
  const showQueue = props.queueOpen || !props.hasLyrics;
  const { expanded, reduceMotion } = props;
  const quick = reduceMotion ? { duration: 0 } : { duration: 0.22, ease: EASE };
  const slide = reduceMotion ? { duration: 0 } : { duration: 0.32, ease: EASE };

  // The player is a thin strip with the progress line, fixed to the cover's bottom edge. It
  // grows into the full controls while the pointer is over the cover or keyboard focus is in
  // it, or while they are pinned open (the lyrics shortcut).
  const [overCover, setOverCover] = useState(false);
  const [focusInIsland, setFocusInIsland] = useState(false);
  // The speaker opens a volume pill floating just above the player (mute and the slider),
  // as on the bar under the app. A press anywhere else closes it; while it is open the
  // player stays grown.
  const [volumeOpen, setVolumeOpen] = useState(false);
  const volumeRef = useRef<HTMLDivElement>(null);
  const volumePopRef = useRef<HTMLDivElement>(null);
  useEffect(() => {
    if (!volumeOpen) return;
    const onDown = (e: PointerEvent) => {
      const target = e.target as Node;
      if (!volumeRef.current?.contains(target) && !volumePopRef.current?.contains(target)) setVolumeOpen(false);
    };
    document.addEventListener("pointerdown", onDown);
    return () => document.removeEventListener("pointerdown", onDown);
  }, [volumeOpen]);
  const compact = !(overCover || focusInIsland || expanded || volumeOpen);

  return (
    <div className="sigp">
      <section className="sigp-cover" aria-label="Cover" onPointerEnter={() => setOverCover(true)} onPointerLeave={() => setOverCover(false)}>
        {/* Only the artwork is clipped to the rounded shape; the notches and the player sit
            above it, unclipped, reaching a pixel past its edge so no artwork shows there. */}
        <div className="sigp-cover-clip">
          <SettledArt art={props.art} alt={`${track.title} artwork`} />
        </div>
        {/* Notches cut into the cover's corners, in the base colour, with inward-curving
            edges. Close sits in the left one; the right one opens over the cover on hover. */}
        <div className="sigp-notch is-left">
          <button type="button" className="sigp-float" onClick={props.onClose} aria-label="Close now playing" title="Close player">
            <ChevronDown size={20} />
          </button>
        </div>
        <div className="sigp-notch is-right">
          <button type="button" className="sigp-float" onClick={props.onOpenStyle} aria-label="Player style" title="Player style">
            <Disc3 size={18} />
          </button>
          {isTauriEnvironment() && (
            <button type="button" className="sigp-float" onClick={openImmersive} aria-label="Immersive mode" title="Immersive mode">
              <MonitorPlay size={18} />
            </button>
          )}
          <button
            type="button"
            className="sigp-float"
            onClick={props.onToggleFullscreen}
            aria-pressed={props.isFullscreen}
            aria-label="Full screen"
            title={props.isFullscreen ? "Exit full screen (Esc)" : "Full screen"}
          >
            {props.isFullscreen ? <Shrink size={18} /> : <Expand size={18} />}
          </button>
        </div>
        {/* The player, fixed to the cover's bottom edge across its full width. */}
        <section
          className={`sigp-controls sigp-island ${compact ? "is-compact" : ""}`}
          aria-label="Player controls"
          onFocus={() => setFocusInIsland(true)}
          onBlur={(e) => {
            if (!e.currentTarget.contains(e.relatedTarget as Node | null)) setFocusInIsland(false);
          }}
        >
          {/* The volume pill, above the player's right end. A child of the player itself, not of
              the folding rows, so their clipping never cuts it. */}
          <div
            ref={volumePopRef}
            className={`sigp-volume-pop ${volumeOpen ? "is-open" : ""}`}
            role="group"
            aria-label="Volume"
            inert={!volumeOpen}
          >
            <button type="button" className="sigp-quiet" onClick={props.onToggleMute} aria-label={isMuted ? "Unmute" : "Mute"} title={isMuted ? "Unmute" : "Mute"}>
              <VolumeIcon size={17} />
            </button>
            <Slider
              className="sigp-volume-slider"
              value={effectiveVolume}
              max={100}
              step={5}
              label="Volume"
              valueText={`${Math.round(effectiveVolume)}%`}
              onScrub={props.onVolumeChange}
              onCommit={props.onVolumeChange}
            />
          </div>
          {/* Top: the progress line, with the times at its ends. Folded, only the line stays. */}
          <div className="sigp-progress">
            <div className="sigp-fold is-side">
              <div className="sigp-fold-in" inert={compact}>
                <span className="sigp-time" aria-hidden="true">{formatTime(shownTime)}</span>
              </div>
            </div>
            <Slider
              value={currentTime}
              max={duration}
              step={5}
              label="Seek"
              valueText={`${formatTime(shownTime)} of ${formatTime(duration)}`}
              disabled={!isReady || duration <= 0}
              onScrub={setScrubTime}
              onCommit={(t) => {
                setScrubTime(null);
                props.onSeek(t);
              }}
            />
            <div className="sigp-fold is-side">
              <div className="sigp-fold-in" inert={compact}>
                <button type="button" className="time-toggle sigp-time" onClick={toggleTimeDisplay} aria-label={timeDisplayLabel} title={timeDisplayLabel}>
                  {timeDisplay === "total" ? formatTime(duration) : formatRemaining(duration, shownTime)}
                </button>
              </div>
            </div>
          </div>

          {/* One row: the song on the left, the transport centred, modes and volume right. */}
          <div className="sigp-fold">
          <div className="sigp-fold-in is-bottom" inert={compact}>
          <div className="sigp-transport">
            <div className="sigp-group is-start sigp-song">
              {props.onToggleLike && (
                <LikeButton
                  className="sigp-quiet"
                  size={18}
                  videoId={track.videoId}
                  enabled={props.canLike ?? false}
                  onToggle={() => props.onToggleLike!(track)}
                />
              )}
            {/* A new song slides its name in; the old one slides out. */}
            <AnimatePresence mode="popLayout" initial={false}>
              <motion.div
                key={track.videoId}
                className="sigp-song-text"
                initial={{ opacity: 0, y: 10 }}
                animate={{ opacity: 1, y: 0 }}
                exit={{ opacity: 0, y: -10 }}
                transition={slide}
              >
                <h1 className="sigp-title" title={track.title}>
                  <HiResTag videoId={track.videoId} />
                  {cleanDisplayTitle(track.title)}
                </h1>
                <p className={`sigp-artist ${props.playbackError ? "is-error" : "has-source"}`} title={props.playbackError ?? track.artist}>
                  {props.playbackError ?? (
                    <ArtistWithSource videoId={track.videoId}>
                      <ArtistLinks artist={track.artist} artists={track.artists} />
                    </ArtistWithSource>
                  )}
                </p>
              </motion.div>
            </AnimatePresence>
            </div>
            <div className="sigp-group is-center">
              <button type="button" className="sigp-round" onClick={props.onPrevious} disabled={!isReady} aria-label="Previous">
                <SkipBack size={20} fill="currentColor" strokeWidth={1.5} />
              </button>
              <button
                type="button"
                className="sigp-play"
                onClick={props.onPlayPause}
                disabled={!isReady}
                aria-label={isPlaying ? "Pause" : "Play"}
              >
                {/* The icons morph into each other: one shrinks and fades as the other grows in. */}
                <AnimatePresence initial={false}>
                  <motion.span
                    key={!isReady || isBuffering ? "wait" : isPlaying ? "pause" : "play"}
                    className="sigp-play-icon"
                    initial={{ opacity: 0, scale: 0.5, rotate: -45 }}
                    animate={{ opacity: 1, scale: 1, rotate: 0 }}
                    exit={{ opacity: 0, scale: 0.5, rotate: 45 }}
                    transition={quick}
                  >
                    {!isReady || isBuffering ? (
                      <Loader2 size={20} className="np-spin" />
                    ) : isPlaying ? (
                      <Pause size={20} fill="currentColor" strokeWidth={0} />
                    ) : (
                      <Play size={20} fill="currentColor" strokeWidth={0} style={{ marginLeft: 2 }} />
                    )}
                  </motion.span>
                </AnimatePresence>
              </button>
              <button type="button" className="sigp-round" onClick={props.onNext} disabled={!isReady} aria-label="Next">
                <SkipForward size={20} fill="currentColor" strokeWidth={1.5} />
              </button>
            </div>
            <div className="sigp-group is-end">
              <button
                type="button"
                className={`sigp-quiet ${modes.shuffle ? "is-on" : ""}`}
                onClick={props.onToggleShuffle}
                aria-label="Shuffle"
                aria-pressed={modes.shuffle}
                title={modes.shuffle ? "Shuffle on" : "Shuffle off"}
              >
                <Shuffle size={18} />
              </button>
              <button
                type="button"
                className={`sigp-quiet ${modes.repeat !== "off" ? "is-on" : ""}`}
                onClick={props.onCycleRepeat}
                aria-label={repeatLabel}
                aria-pressed={modes.repeat !== "off"}
                title={repeatLabel}
              >
                {modes.repeat === "one" ? <Repeat1 size={18} /> : <Repeat size={18} />}
              </button>
              <button
                type="button"
                className={`sigp-quiet ${modes.autoplay ? "is-on" : ""}`}
                onClick={props.onToggleAutoplay}
                aria-label="Autoplay"
                aria-pressed={modes.autoplay}
                title={modes.autoplay ? "Autoplay on: keeps playing similar songs" : "Autoplay off"}
              >
                <InfinityIcon size={18} />
              </button>
              {props.onSaveToPlaylist && (
                <button
                  type="button"
                  className="sigp-quiet"
                  onClick={() => props.onSaveToPlaylist!(track)}
                  aria-label="Save to playlist"
                  title="Save to playlist"
                >
                  <ListPlus size={19} />
                </button>
              )}
              <div className="sigp-volume" ref={volumeRef}>
                <button
                  type="button"
                  className={`sigp-quiet ${volumeOpen ? "is-on" : ""}`}
                  onClick={() => setVolumeOpen((open) => !open)}
                  aria-label="Volume"
                  aria-expanded={volumeOpen}
                  title="Volume"
                >
                  <VolumeIcon size={18} />
                </button>
              </div>
            </div>
          </div>
          </div>
          </div>
        </section>
      </section>

      <div className="sigp-side">

        <section className="sigp-card sigp-lower" aria-label={showQueue ? "Queue" : "Lyrics"}>
          <div className="sigp-lower-head">
          <div className="sigp-tabs" role="tablist" aria-label="Lyrics or queue">
            <button
              type="button"
              role="tab"
              aria-selected={!showQueue}
              className={`sigp-tab ${!showQueue ? "is-active" : ""}`}
              disabled={!props.hasLyrics}
              title={props.hasLyrics ? undefined : "No lyrics for this track"}
              onClick={() => showQueue && props.onToggleQueue()}
            >
              {!showQueue && <motion.span layoutId="sigp-tab-pill" className="sigp-tab-pill" transition={slide} />}
              <span className="sigp-tab-label">Lyrics</span>
            </button>
            <button
              type="button"
              role="tab"
              aria-selected={showQueue}
              className={`sigp-tab ${showQueue ? "is-active" : ""}`}
              onClick={() => !showQueue && props.onToggleQueue()}
            >
              {showQueue && <motion.span layoutId="sigp-tab-pill" className="sigp-tab-pill" transition={slide} />}
              <span className="sigp-tab-label">Up next</span>
            </button>
          </div>
          </div>
          <AnimatePresence mode="wait" initial={false}>
          <motion.div
            key={showQueue ? "queue" : "lyrics"}
            className="sigp-lower-body"
            initial={{ opacity: 0, y: 12 }}
            animate={{ opacity: 1, y: 0 }}
            exit={{ opacity: 0, y: -8 }}
            transition={quick}
          >
            {showQueue ? (
              <QueuePanel
                session={session}
                history={props.history}
                autoplay={modes.autoplay}
                isOpen
                onSelectTrack={props.onSelectTrack}
                onReorderUpcoming={props.onReorderUpcoming}
                onRemoveUpcoming={props.onRemoveUpcoming}
                onClearUpcoming={props.onClearUpcoming}
                onPlayNext={props.onPlayNext}
                onAddToQueue={props.onAddToQueue}
                onContextMenu={props.onContextMenu}
              />
            ) : (
              <AmLyricsPanel
                data={props.lyrics}
                status={props.lyricsStatus}
                currentTime={currentTime}
                isPlaying={isPlaying}
                onSeek={props.onSeek}
                reduceMotion={props.reduceMotion}
                paused={props.lyricsPaused}
                trackKey={track.videoId}
                shadowCss={CARD_LYRICS_CSS}
                onOpenLyricsPicker={props.onOpenLyricsPicker}
              />
            )}
          </motion.div>
          </AnimatePresence>
        </section>
      </div>
    </div>
  );
}
