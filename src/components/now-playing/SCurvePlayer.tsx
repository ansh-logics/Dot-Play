import { useState } from "react";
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
import "./scurve-player.css";
import { cleanDisplayTitle } from "../../lib/displayText";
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
import type { SignaturePlayerProps } from "./SignaturePlayer";

const EASE = [0.22, 1, 0.36, 1] as const;

/**
 * The S-curve: the cover's right edge in the cover's own box (0..1 on both axes). A convex
 * lobe at the top, a bay below it, back out at the foot. The cover is clipped to it and the
 * progress spine is drawn along it, a little outside.
 */
export const SCURVE_CLIP = "M 0,0 L 0.92,0 C 1.03,0.28 0.78,0.48 0.88,0.74 C 0.94,0.88 0.98,0.96 0.92,1 L 0,1 Z";
/** The same edge in a 1000-unit box, nudged right, for the progress spine. */
const SPINE = "M 950,20 C 1060,280 810,480 910,740 C 970,880 1010,960 950,985";
/** Where the play button sits on the spine: the curve's inflection, as % of the cover box. */
const ORB = { left: "93.4%", top: "37.8%" };

const CARD_LYRICS_CSS = `
.lyrics-container {
  --lyplus-font-size-base: clamp(19px, 1.8vw, 26px);
  --am-lyrics-line-spacing: calc(clamp(19px, 1.8vw, 26px) * 0.6);
  --lyrics-scroll-padding-top: 24%;
}
`;

/**
 * The S-curve player, a second Signature style. One card: the cover on the left is cut by an
 * S-shaped edge, the play button rides that edge where it turns, and a thin spine along the
 * edge fills with the song's progress. The right holds the queue or the lyrics and, under
 * them, the seek line and the transport. Same colours as Signature, in light and dark.
 */
export function SCurvePlayer(props: SignaturePlayerProps) {
  const { session, modes, isPlaying, isBuffering, isReady, currentTime, duration, volume, isMuted, reduceMotion } = props;
  const track = session.currentTrack!;
  const [scrubTime, setScrubTime] = useState<number | null>(null);
  const shownTime = scrubTime ?? currentTime;
  const [timeDisplay, toggleTimeDisplay] = useTimeDisplay();
  const timeDisplayLabel = timeDisplay === "total" ? "Show time left" : "Show total time";
  const effectiveVolume = isMuted ? 0 : volume;
  const VolumeIcon = effectiveVolume === 0 ? VolumeX : effectiveVolume < 34 ? Volume : effectiveVolume < 67 ? Volume1 : Volume2;
  const repeatLabel = { off: "Repeat off", all: "Repeat all", one: "Repeat one" }[modes.repeat];
  const showQueue = props.queueOpen || !props.hasLyrics;
  const quick = reduceMotion ? { duration: 0 } : { duration: 0.22, ease: EASE };
  const slide = reduceMotion ? { duration: 0 } : { duration: 0.32, ease: EASE };
  const progress = duration > 0 ? Math.min(1, Math.max(0, shownTime / duration)) : 0;

  return (
    <div className="scp">
      <svg className="scp-defs" aria-hidden="true" width="0" height="0">
        <defs>
          <clipPath id="scp-clip" clipPathUnits="objectBoundingBox">
            <path d={SCURVE_CLIP} />
          </clipPath>
        </defs>
      </svg>

      <header className="scp-bar">
        <button type="button" className="scp-icon" onClick={props.onClose} aria-label="Close now playing" title="Close player">
          <ChevronDown size={20} />
        </button>
        <div className="scp-bar-end">
          <button type="button" className="scp-icon" onClick={props.onOpenStyle} aria-label="Player style" title="Player style">
            <Disc3 size={18} />
          </button>
          {isTauriEnvironment() && (
            <button type="button" className="scp-icon" onClick={openImmersive} aria-label="Immersive mode" title="Immersive mode">
              <MonitorPlay size={18} />
            </button>
          )}
          <button
            type="button"
            className="scp-icon"
            onClick={props.onToggleFullscreen}
            aria-pressed={props.isFullscreen}
            aria-label="Full screen"
            title={props.isFullscreen ? "Exit full screen (Esc)" : "Full screen"}
          >
            {props.isFullscreen ? <Shrink size={18} /> : <Expand size={18} />}
          </button>
        </div>
      </header>

      <section className="scp-stage">
        {/* Left wing: the cover cut by the S-curve, the song over its foot. */}
        <div className="scp-wing">
          <div className="scp-art" style={{ clipPath: "url(#scp-clip)" }}>
            <SettledArt art={props.art} alt={`${track.title} artwork`} />
            <div className="scp-art-shade" />
          </div>

          <div className="scp-song">
            <AnimatePresence mode="popLayout" initial={false}>
              <motion.div
                key={track.videoId}
                className="scp-song-text"
                initial={{ opacity: 0, y: 10 }}
                animate={{ opacity: 1, y: 0 }}
                exit={{ opacity: 0, y: -10 }}
                transition={slide}
              >
                <span className="scp-kicker">Now playing</span>
                <h1 className="scp-title" title={track.title}>
                  {cleanDisplayTitle(track.title)}
                </h1>
                <p className={`scp-artist ${props.playbackError ? "is-error" : ""}`} title={props.playbackError ?? track.artist}>
                  {props.playbackError ?? <ArtistLinks artist={track.artist} artists={track.artists} />}
                </p>
              </motion.div>
            </AnimatePresence>
            {props.onToggleLike && (
              <LikeButton
                className="scp-icon is-soft"
                size={18}
                videoId={track.videoId}
                enabled={props.canLike ?? false}
                onToggle={() => props.onToggleLike!(track)}
              />
            )}
          </div>

          {/* The spine along the curve: its filled part is the song's progress. */}
          <svg className="scp-spine" viewBox="0 0 1000 1000" preserveAspectRatio="none" aria-hidden="true">
            <path className="scp-spine-rail" d={SPINE} pathLength={1} vectorEffect="non-scaling-stroke" />
            <path
              className="scp-spine-fill"
              d={SPINE}
              pathLength={1}
              vectorEffect="non-scaling-stroke"
              style={{ strokeDashoffset: 1 - progress }}
            />
          </svg>

          <button
            type="button"
            className="scp-orb"
            style={ORB}
            onClick={props.onPlayPause}
            disabled={!isReady}
            aria-label={isPlaying ? "Pause" : "Play"}
          >
            <AnimatePresence initial={false}>
              <motion.span
                key={!isReady || isBuffering ? "wait" : isPlaying ? "pause" : "play"}
                className="scp-orb-icon"
                initial={{ opacity: 0, scale: 0.5, rotate: -45 }}
                animate={{ opacity: 1, scale: 1, rotate: 0 }}
                exit={{ opacity: 0, scale: 0.5, rotate: 45 }}
                transition={quick}
              >
                {!isReady || isBuffering ? (
                  <Loader2 size={24} className="np-spin" />
                ) : isPlaying ? (
                  <Pause size={24} fill="currentColor" strokeWidth={0} />
                ) : (
                  <Play size={24} fill="currentColor" strokeWidth={0} style={{ marginLeft: 3 }} />
                )}
              </motion.span>
            </AnimatePresence>
          </button>
        </div>

        {/* Right wing: queue or lyrics, then the seek line and the transport. */}
        <div className="scp-side">
          <div className="scp-side-head">
            <div className="scp-tabs" role="tablist" aria-label="Queue or lyrics">
              <button
                type="button"
                role="tab"
                aria-selected={showQueue}
                className={`scp-tab ${showQueue ? "is-active" : ""}`}
                onClick={() => !showQueue && props.onToggleQueue()}
              >
                {showQueue && <motion.span layoutId="scp-tab-pill" className="scp-tab-pill" transition={slide} />}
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
                {!showQueue && <motion.span layoutId="scp-tab-pill" className="scp-tab-pill" transition={slide} />}
                <span className="scp-tab-label">Lyrics</span>
              </button>
            </div>
            <button type="button" className="scp-time" onClick={toggleTimeDisplay} aria-label={timeDisplayLabel} title={timeDisplayLabel}>
              {formatTime(shownTime)} / {timeDisplay === "total" ? formatTime(duration) : formatRemaining(duration, shownTime)}
            </button>
          </div>

          <AnimatePresence mode="wait" initial={false}>
            <motion.div
              key={showQueue ? "queue" : "lyrics"}
              className="scp-body"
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
                  reduceMotion={reduceMotion}
                  paused={props.lyricsPaused}
                  trackKey={track.videoId}
                  shadowCss={CARD_LYRICS_CSS}
                  onOpenLyricsPicker={props.onOpenLyricsPicker}
                />
              )}
            </motion.div>
          </AnimatePresence>

          <div className="scp-deck">
            <Slider
              className="scp-seek"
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
            <div className="scp-transport">
              <div className="scp-group">
                <button
                  type="button"
                  className={`scp-icon is-bare ${modes.shuffle ? "is-on" : ""}`}
                  onClick={props.onToggleShuffle}
                  aria-label="Shuffle"
                  aria-pressed={modes.shuffle}
                  title={modes.shuffle ? "Shuffle on" : "Shuffle off"}
                >
                  <Shuffle size={18} />
                </button>
                <button type="button" className="scp-icon is-bare is-strong" onClick={props.onPrevious} disabled={!isReady} aria-label="Previous">
                  <SkipBack size={19} fill="currentColor" strokeWidth={1.5} />
                </button>
                <button type="button" className="scp-icon is-bare is-strong" onClick={props.onNext} disabled={!isReady} aria-label="Next">
                  <SkipForward size={19} fill="currentColor" strokeWidth={1.5} />
                </button>
                <button
                  type="button"
                  className={`scp-icon is-bare ${modes.repeat !== "off" ? "is-on" : ""}`}
                  onClick={props.onCycleRepeat}
                  aria-label={repeatLabel}
                  aria-pressed={modes.repeat !== "off"}
                  title={repeatLabel}
                >
                  {modes.repeat === "one" ? <Repeat1 size={18} /> : <Repeat size={18} />}
                </button>
                <button
                  type="button"
                  className={`scp-icon is-bare ${modes.autoplay ? "is-on" : ""}`}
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
                  <button
                    type="button"
                    className="scp-icon is-bare"
                    onClick={() => props.onSaveToPlaylist!(track)}
                    aria-label="Save to playlist"
                    title="Save to playlist"
                  >
                    <ListPlus size={19} />
                  </button>
                )}
                <button type="button" className="scp-icon is-bare" onClick={props.onToggleMute} aria-label={isMuted ? "Unmute" : "Mute"} title={isMuted ? "Unmute" : "Mute"}>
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
          </div>
        </div>
      </section>
    </div>
  );
}
