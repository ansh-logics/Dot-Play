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
  Volume,
  Volume1,
  Volume2,
  VolumeX,
} from "lucide-react";
import "./scurve-player.css";
import { formatTime } from "../../lib/formatTime";
import { formatRemaining, useTimeDisplay } from "../../lib/timeDisplay";
import { openImmersive } from "../../lib/immersive";
import { isTauriEnvironment } from "../../lib/search";
import { AmLyricsPanel } from "./AmLyricsPanel";
import { Slider } from "./ControlDeck";
import { QueuePanel } from "./QueuePanel";
import type { SignaturePlayerProps } from "./SignaturePlayer";

/*
 * Pieces shared by the Signature player styles that fill the window (S-Curve, Orbit, Wave):
 * the corner notches, the transport notch at the bottom right, and the queue / lyrics panel.
 * Their look is in scurve-player.css (the scp- classes) and the .sigp-notch rules.
 */

const EASE = [0.22, 1, 0.36, 1] as const;

export const quickTransition = (reduceMotion: boolean) => (reduceMotion ? { duration: 0 } : { duration: 0.22, ease: EASE });
export const slideTransition = (reduceMotion: boolean) => (reduceMotion ? { duration: 0 } : { duration: 0.32, ease: EASE });

/** Lyrics sized for a panel, not for the full-screen stage. */
export const PANEL_LYRICS_CSS = `
.lyrics-container {
  --lyplus-font-size-base: clamp(19px, 1.8vw, 26px);
  --am-lyrics-line-spacing: calc(clamp(19px, 1.8vw, 26px) * 0.6);
  --lyrics-scroll-padding-top: 24%;
}
`;

/** Close on the top left; style, immersive and full screen on the top right. */
export function SigCornerNotches(props: SignaturePlayerProps) {
  return (
    <>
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
    </>
  );
}

/** The play/pause icon, morphing between states. */
export function PlayGlyph({ props, size }: { props: SignaturePlayerProps; size: number }) {
  const { isReady, isBuffering, isPlaying, reduceMotion } = props;
  return (
    <AnimatePresence initial={false}>
      <motion.span
        key={!isReady || isBuffering ? "wait" : isPlaying ? "pause" : "play"}
        className="scp-play-icon"
        initial={{ opacity: 0, scale: 0.5, rotate: -45 }}
        animate={{ opacity: 1, scale: 1, rotate: 0 }}
        exit={{ opacity: 0, scale: 0.5, rotate: 45 }}
        transition={quickTransition(reduceMotion)}
      >
        {!isReady || isBuffering ? (
          <Loader2 size={size} className="np-spin" />
        ) : isPlaying ? (
          <Pause size={size} fill="currentColor" strokeWidth={0} />
        ) : (
          <Play size={size} fill="currentColor" strokeWidth={0} style={{ marginLeft: size / 9 }} />
        )}
      </motion.span>
    </AnimatePresence>
  );
}

/** The transport notch rising from the card's bottom-right corner: modes, save and volume. */
export function SigDock(props: SignaturePlayerProps) {
  const { modes, volume, isMuted } = props;
  const track = props.session.currentTrack!;
  const effectiveVolume = isMuted ? 0 : volume;
  const VolumeIcon = effectiveVolume === 0 ? VolumeX : effectiveVolume < 34 ? Volume : effectiveVolume < 67 ? Volume1 : Volume2;
  const repeatLabel = { off: "Repeat off", all: "Repeat all", one: "Repeat one" }[modes.repeat];
  return (
    <div className="sigp-notch scp-dock" role="group" aria-label="Playback">
      <div className="scp-group">
        <button
          type="button"
          className={`sigp-float ${modes.shuffle ? "is-on" : ""}`}
          onClick={props.onToggleShuffle}
          aria-label="Shuffle"
          aria-pressed={modes.shuffle}
          title={modes.shuffle ? "Shuffle on" : "Shuffle off"}
        >
          <Shuffle size={18} />
        </button>
        <button
          type="button"
          className={`sigp-float ${modes.repeat !== "off" ? "is-on" : ""}`}
          onClick={props.onCycleRepeat}
          aria-label={repeatLabel}
          aria-pressed={modes.repeat !== "off"}
          title={repeatLabel}
        >
          {modes.repeat === "one" ? <Repeat1 size={18} /> : <Repeat size={18} />}
        </button>
        <button
          type="button"
          className={`sigp-float ${modes.autoplay ? "is-on" : ""}`}
          onClick={props.onToggleAutoplay}
          aria-label="Autoplay"
          aria-pressed={modes.autoplay}
          title={modes.autoplay ? "Autoplay on: keeps playing similar songs" : "Autoplay off"}
        >
          <InfinityIcon size={18} />
        </button>
      </div>
      <div className="scp-group">
        {props.onSaveToPlaylist && (
          <button type="button" className="sigp-float" onClick={() => props.onSaveToPlaylist!(track)} aria-label="Save to playlist" title="Save to playlist">
            <ListPlus size={19} />
          </button>
        )}
        <button type="button" className="sigp-float" onClick={props.onToggleMute} aria-label={isMuted ? "Unmute" : "Mute"} title={isMuted ? "Unmute" : "Mute"}>
          <VolumeIcon size={18} />
        </button>
        <Slider
          className="scp-volume"
          value={effectiveVolume}
          max={100}
          step={5}
          label="Volume"
          valueText={`${Math.round(effectiveVolume)}%`}
          onScrub={props.onVolumeChange}
          onCommit={props.onVolumeChange}
        />
      </div>
    </div>
  );
}

/** The time, as "elapsed / total" (or time left); clicking switches. */
export function SigTime({ props, shownTime }: { props: SignaturePlayerProps; shownTime: number }) {
  const [timeDisplay, toggleTimeDisplay] = useTimeDisplay();
  const label = timeDisplay === "total" ? "Show time left" : "Show total time";
  return (
    <button type="button" className="scp-time" onClick={toggleTimeDisplay} aria-label={label} title={label}>
      {formatTime(shownTime)} / {timeDisplay === "total" ? formatTime(props.duration) : formatRemaining(props.duration, shownTime)}
    </button>
  );
}

export function SigQueue(props: SignaturePlayerProps) {
  return (
    <QueuePanel
      session={props.session}
      history={props.history}
      autoplay={props.modes.autoplay}
      isOpen
      onSelectTrack={props.onSelectTrack}
      onReorderUpcoming={props.onReorderUpcoming}
      onRemoveUpcoming={props.onRemoveUpcoming}
      onClearUpcoming={props.onClearUpcoming}
      onPlayNext={props.onPlayNext}
      onAddToQueue={props.onAddToQueue}
      onContextMenu={props.onContextMenu}
    />
  );
}

export function SigLyrics(props: SignaturePlayerProps) {
  return (
    <AmLyricsPanel
      data={props.lyrics}
      status={props.lyricsStatus}
      currentTime={props.currentTime}
      isPlaying={props.isPlaying}
      onSeek={props.onSeek}
      reduceMotion={props.reduceMotion}
      paused={props.lyricsPaused}
      trackKey={props.session.currentTrack!.videoId}
      shadowCss={PANEL_LYRICS_CSS}
      onOpenLyricsPicker={props.onOpenLyricsPicker}
    />
  );
}

/** Tabs (Queue / Lyrics) and the time, then the chosen one. */
export function SigQueueLyricsPanel({ props, shownTime }: { props: SignaturePlayerProps; shownTime: number }) {
  const showQueue = props.queueOpen || !props.hasLyrics;
  const slide = slideTransition(props.reduceMotion);
  return (
    <>
      <div className="scp-side-head">
        <div className="scp-tabs" role="tablist" aria-label="Queue or lyrics">
          <button
            type="button"
            role="tab"
            aria-selected={showQueue}
            className={`scp-tab ${showQueue ? "is-active" : ""}`}
            onClick={() => !showQueue && props.onToggleQueue()}
          >
            {showQueue && <motion.span layoutId="sigx-tab-pill" className="scp-tab-pill" transition={slide} />}
            <span className="scp-tab-label">Queue</span>
          </button>
          <button
            type="button"
            role="tab"
            aria-selected={!showQueue}
            className={`scp-tab ${!showQueue ? "is-active" : ""}`}
            disabled={!props.hasLyrics}
            title={props.hasLyrics ? undefined : "No lyrics for this track"}
            onClick={() => showQueue && props.onToggleQueue()}
          >
            {!showQueue && <motion.span layoutId="sigx-tab-pill" className="scp-tab-pill" transition={slide} />}
            <span className="scp-tab-label">Lyrics</span>
          </button>
        </div>
        <SigTime props={props} shownTime={shownTime} />
      </div>
      <AnimatePresence mode="wait" initial={false}>
        <motion.div
          key={showQueue ? "queue" : "lyrics"}
          className="scp-body"
          initial={{ opacity: 0, y: 12 }}
          animate={{ opacity: 1, y: 0 }}
          exit={{ opacity: 0, y: -8 }}
          transition={quickTransition(props.reduceMotion)}
        >
          {showQueue ? <SigQueue {...props} /> : <SigLyrics {...props} />}
        </motion.div>
      </AnimatePresence>
    </>
  );
}
