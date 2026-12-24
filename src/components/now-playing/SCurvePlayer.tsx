import { useLayoutEffect, useMemo, useRef, useState, type KeyboardEvent, type MouseEvent, type PointerEvent } from "react";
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
import { artAccentStyle } from "../../lib/artAccent";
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
import type { SignaturePlayerProps } from "./SignaturePlayer";
import { ORB_AT, SPINE_PATH, coverClipPath, spineFractionNear, spinePathUpTo, spinePointAt } from "./scurveSpine";

const EASE = [0.22, 1, 0.36, 1] as const;

/** The gap between the play button and the cover, and how round the cover's bend is. */
const ORB_GAP = 10;
const ORB_FILLET = 26;

/** The play button's size for a window width, as in the CSS: clamp(56px, 5vw, 72px). */
const orbSize = (vw: number) => Math.min(72, Math.max(56, vw * 0.05));

const CARD_LYRICS_CSS = `
.lyrics-container {
  --lyplus-font-size-base: clamp(19px, 1.8vw, 26px);
  --am-lyrics-line-spacing: calc(clamp(19px, 1.8vw, 26px) * 0.6);
  --lyrics-scroll-padding-top: 24%;
}
`;

/**
 * The S-curve player, a second Signature style. One card fills the window: the cover on the
 * left is cut by an S-shaped edge and a spine along that edge is the progress line (drag it to
 * seek), and the play button rides the curve with the cover bending round it. Tapping the
 * cover also plays or pauses. The right holds the queue or the lyrics and the
 * transport. The corner buttons sit in notches cut into the card, as in the Signature player.
 * Same colours as Signature, in light and dark.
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
  const knob = spinePointAt(progress);
  const canSeek = isReady && duration > 0;

  // Seeking along the spine: the nearest point on the curve to the pointer, by length.
  const spineRef = useRef<SVGSVGElement>(null);

  // The cover's clip: the S-curve edge bent round the play button. Only the cover's size is
  // measured; the clip itself is worked out while drawing, from the same button position the
  // button uses, so the two always agree.
  const wingRef = useRef<HTMLDivElement>(null);
  const [box, setBox] = useState<{ w: number; h: number; vw: number } | null>(null);
  useLayoutEffect(() => {
    const wing = wingRef.current;
    if (!wing) return;
    const update = () => {
      const { width: w, height: h } = wing.getBoundingClientRect();
      if (w > 0 && h > 0) setBox({ w, h, vw: window.innerWidth });
    };
    update();
    const ro = new ResizeObserver(update);
    ro.observe(wing);
    return () => ro.disconnect();
  }, []);
  const clip = useMemo(() => {
    if (!box) return undefined;
    const r = orbSize(box.vw) / 2 + ORB_GAP;
    return `path("${coverClipPath(box.w, box.h, ORB_AT.x * box.w, ORB_AT.y * box.h, r, ORB_FILLET)}")`;
  }, [box]);
  const timeAt = (e: PointerEvent) => {
    const rect = spineRef.current!.getBoundingClientRect();
    const x = ((e.clientX - rect.left) / rect.width) * 1000;
    const y = ((e.clientY - rect.top) / rect.height) * 1000;
    return spineFractionNear(x, y, rect.width / 1000, rect.height / 1000) * duration;
  };
  const onSpineDown = (e: PointerEvent<SVGPathElement>) => {
    if (!canSeek || e.button !== 0) return;
    e.stopPropagation();
    e.currentTarget.setPointerCapture(e.pointerId);
    setScrubTime(timeAt(e));
  };
  const onSpineMove = (e: PointerEvent<SVGPathElement>) => {
    if (scrubTime !== null) setScrubTime(timeAt(e));
  };
  const onSpineUp = (e: PointerEvent<SVGPathElement>) => {
    if (scrubTime === null) return;
    const t = timeAt(e);
    setScrubTime(null);
    props.onSeek(t);
  };
  const onKnobKey = (e: KeyboardEvent) => {
    const step = e.key === "ArrowUp" || e.key === "ArrowLeft" ? -5 : e.key === "ArrowDown" || e.key === "ArrowRight" ? 5 : 0;
    if (!step || !canSeek) return;
    e.preventDefault();
    props.onSeek(Math.min(duration, Math.max(0, currentTime + step)));
  };
  // Tapping the cover plays or pauses; its own buttons and links keep their jobs.
  const onCoverClick = (e: MouseEvent) => {
    if ((e.target as HTMLElement).closest("button, a, [role='slider']")) return;
    if (isReady) props.onPlayPause();
  };
  const playIcon = (size: number) => (
    <AnimatePresence initial={false}>
      <motion.span
        key={!isReady || isBuffering ? "wait" : isPlaying ? "pause" : "play"}
        className="scp-play-icon"
        initial={{ opacity: 0, scale: 0.5, rotate: -45 }}
        animate={{ opacity: 1, scale: 1, rotate: 0 }}
        exit={{ opacity: 0, scale: 0.5, rotate: 45 }}
        transition={quick}
      >
        {!isReady || isBuffering ? (
          <Loader2 size={size} className="np-spin" />
        ) : isPlaying ? (
          <Pause size={size} fill="currentColor" strokeWidth={0} />
        ) : (
          <Play size={size} fill="currentColor" strokeWidth={0} style={{ marginLeft: 2 }} />
        )}
      </motion.span>
    </AnimatePresence>
  );

  return (
    <div className="scp" style={artAccentStyle(props.art?.palette)}>
      <div className="scp-frame">
        {/* Notches cut into the card's top corners, in the base colour: close on the left;
            style, immersive and full screen on the right, growing out when the card is hovered. */}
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

      {/* The card. The notches above sit outside its clip so they cover its round corners. */}
      <section className="scp-stage">
        {/* Left wing: the cover cut by the S-curve and bent round the play button. */}
        <div className="scp-wing" ref={wingRef} onClick={onCoverClick} title={isPlaying ? "Pause" : "Play"}>
          <div className="scp-art" style={{ clipPath: clip }}>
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
                  <HiResTag videoId={track.videoId} />
                  {cleanDisplayTitle(track.title)}
                </h1>
                <p className={`scp-artist ${props.playbackError ? "is-error" : "has-source"}`} title={props.playbackError ?? track.artist}>
                  {props.playbackError ?? (
                    <ArtistWithSource videoId={track.videoId}>
                      <ArtistLinks artist={track.artist} artists={track.artists} />
                    </ArtistWithSource>
                  )}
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

          {/* The spine along the curve: its filled part is the song's progress; drag it to seek. */}
          <svg ref={spineRef} className="scp-spine" viewBox="0 0 1000 1000" preserveAspectRatio="none" aria-hidden="true">
            <path className="scp-spine-rail" d={SPINE_PATH} vectorEffect="non-scaling-stroke" />
            <path className="scp-spine-fill" d={spinePathUpTo(progress)} vectorEffect="non-scaling-stroke" />
            <path
              className={`scp-spine-hit ${canSeek ? "" : "is-disabled"}`}
              d={SPINE_PATH}
              vectorEffect="non-scaling-stroke"
              onPointerDown={onSpineDown}
              onPointerMove={onSpineMove}
              onPointerUp={onSpineUp}
              onPointerCancel={() => setScrubTime(null)}
            />
          </svg>
          <div
            className={`scp-knob ${scrubTime !== null ? "is-dragging" : ""}`}
            style={{ left: `${knob.x / 10}%`, top: `${knob.y / 10}%` }}
            role="slider"
            tabIndex={canSeek ? 0 : -1}
            aria-label="Seek"
            aria-valuemin={0}
            aria-valuemax={Math.round(duration)}
            aria-valuenow={Math.round(shownTime)}
            aria-valuetext={`${formatTime(shownTime)} of ${formatTime(duration)}`}
            aria-disabled={!canSeek}
            onKeyDown={onKnobKey}
          />

          {/* Play and pause, on the curve's turn; the cover bends round it. */}
          <button
            type="button"
            className="scp-orb"
            style={{ left: `${ORB_AT.x * 100}%`, top: `${ORB_AT.y * 100}%` }}
            onClick={props.onPlayPause}
            disabled={!isReady}
            aria-label={isPlaying ? "Pause" : "Play"}
          >
            {playIcon(24)}
          </button>
        </div>

        {/* Right wing: queue or lyrics, then the transport. */}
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

        </div>
      </section>
      {/* The transport, in a notch rising out of the card's bottom-right corner (frame colour,
          curved into the card's bottom and right edges), like the corner buttons above. */}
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
            <button type="button" className="sigp-float is-strong" onClick={props.onPrevious} disabled={!isReady} aria-label="Previous">
              <SkipBack size={19} fill="currentColor" strokeWidth={1.5} />
            </button>
            <button type="button" className="sigp-float is-strong" onClick={props.onNext} disabled={!isReady} aria-label="Next">
              <SkipForward size={19} fill="currentColor" strokeWidth={1.5} />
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
              <button
                type="button"
                className="sigp-float"
                onClick={() => props.onSaveToPlaylist!(track)}
                aria-label="Save to playlist"
                title="Save to playlist"
              >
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
      </div>
    </div>
  );
}
