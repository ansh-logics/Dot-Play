import { useRef, useState, type KeyboardEvent, type MouseEvent, type PointerEvent } from "react";
import { AnimatePresence, motion } from "motion/react";
import { SkipBack, SkipForward } from "lucide-react";
import "./orbit-player.css";
import { cleanDisplayTitle } from "../../lib/displayText";
import { formatTime } from "../../lib/formatTime";
import { ArtistLinks } from "../ArtistLinks";
import { LikeButton } from "../LikeButton";
import { SettledArt } from "./SettledArt";
import type { SignaturePlayerProps } from "./SignaturePlayer";
import { PlayGlyph, SigCornerNotches, SigDock, SigQueueLyricsPanel, slideTransition } from "./sigPlayerParts";

/** The ring's radius in its 100 x 100 box. */
const R = 48;
/**
 * The ring is a gauge, open at the bottom: it starts at the bottom left, runs up over the top
 * and ends at the bottom right. GAP is half the opening, as a share of a full turn; the
 * controls sit in the opening, off the line.
 */
const GAP = 0.14;
const START = 0.5 + GAP;
const SPAN = 1 - 2 * GAP;

/** A point on the ring at `turn` (share of a full turn, clockwise from 12 o'clock), in %. */
export function ringPoint(turn: number): { x: number; y: number } {
  const a = turn * 2 * Math.PI;
  return { x: 50 + R * Math.sin(a), y: 50 - R * Math.cos(a) };
}

const r2 = (n: number) => Math.round(n * 100) / 100;
const A = ringPoint(START);
const B = ringPoint(START + SPAN);
/** The gauge as one arc, clockwise, so its dash fills from the start. */
const RING = `M ${r2(A.x)},${r2(A.y)} A ${R},${R} 0 1 1 ${r2(B.x)},${r2(B.y)}`;

/** The share of a full turn from 12 o'clock, clockwise, for a point relative to the centre. */
export function turnAt(dx: number, dy: number): number {
  const a = Math.atan2(dx, -dy);
  return (a < 0 ? a + 2 * Math.PI : a) / (2 * Math.PI);
}

/** Progress (0..1) along the gauge for a turn; a turn in the opening goes to the nearer end. */
export function gaugeAt(turn: number): number {
  const along = (((turn - START) % 1) + 1) % 1;
  if (along <= SPAN) return along / SPAN;
  return along - SPAN < (1 - SPAN) / 2 ? 1 : 0;
}

/**
 * The Orbit player, a Signature style. A round cover inside a gauge: a ring open at the
 * bottom that fills clockwise from its left end as the song plays (drag along it to seek),
 * with the elapsed time at its start and the length at its end. Previous, play/pause and next
 * sit together in the opening at the bottom. Tapping the
 * cover plays or pauses. The queue or lyrics on the right; corner and transport notches as in
 * the other Signature styles.
 */
export function OrbitPlayer(props: SignaturePlayerProps) {
  const { isPlaying, isReady, currentTime, duration, reduceMotion } = props;
  const track = props.session.currentTrack!;
  const [scrubTime, setScrubTime] = useState<number | null>(null);
  const shownTime = scrubTime ?? currentTime;
  const progress = duration > 0 ? Math.min(1, Math.max(0, shownTime / duration)) : 0;
  const canSeek = isReady && duration > 0;
  const head = ringPoint(START + progress * SPAN);
  const knob = { left: `${head.x}%`, top: `${head.y}%` };

  const ringRef = useRef<HTMLDivElement>(null);
  const timeAt = (e: PointerEvent) => {
    const rect = ringRef.current!.getBoundingClientRect();
    return gaugeAt(turnAt(e.clientX - (rect.left + rect.width / 2), e.clientY - (rect.top + rect.height / 2))) * duration;
  };
  const onRingDown = (e: PointerEvent<SVGPathElement>) => {
    if (!canSeek || e.button !== 0) return;
    e.stopPropagation();
    e.currentTarget.setPointerCapture(e.pointerId);
    setScrubTime(timeAt(e));
  };
  const onRingMove = (e: PointerEvent<SVGPathElement>) => {
    if (scrubTime !== null) setScrubTime(timeAt(e));
  };
  const onRingUp = (e: PointerEvent<SVGPathElement>) => {
    if (scrubTime === null) return;
    const t = timeAt(e);
    setScrubTime(null);
    props.onSeek(t);
  };
  const onKnobKey = (e: KeyboardEvent) => {
    const step = e.key === "ArrowLeft" || e.key === "ArrowDown" ? -5 : e.key === "ArrowRight" || e.key === "ArrowUp" ? 5 : 0;
    if (!step || !canSeek) return;
    e.preventDefault();
    props.onSeek(Math.min(duration, Math.max(0, currentTime + step)));
  };
  const onCoverClick = (e: MouseEvent) => {
    if ((e.target as HTMLElement).closest("button, a")) return;
    if (isReady) props.onPlayPause();
  };

  return (
    <div className="scp orb">
      <div className="scp-frame">
        <SigCornerNotches {...props} />
        <section className="scp-stage orb-stage">
          <div className="orb-left">
            <span className="scp-kicker">Now playing</span>
            <div className="orb-ring" ref={ringRef}>
              <div className="orb-cover" onClick={onCoverClick} title={isPlaying ? "Pause" : "Play"}>
                <SettledArt art={props.art} alt={`${track.title} artwork`} />
              </div>
              <svg className="orb-svg" viewBox="0 0 100 100" aria-hidden="true">
                <path className="orb-rail" d={RING} vectorEffect="non-scaling-stroke" />
                <path
                  className="orb-fill"
                  d={RING}
                  pathLength={100}
                  vectorEffect="non-scaling-stroke"
                  style={{ strokeDasharray: `${progress * 100} 100` }}
                />
                <path
                  className={`orb-hit ${canSeek ? "" : "is-disabled"}`}
                  d={RING}
                  onPointerDown={onRingDown}
                  onPointerMove={onRingMove}
                  onPointerUp={onRingUp}
                  onPointerCancel={() => setScrubTime(null)}
                />
              </svg>
              <div
                className={`scp-knob ${scrubTime !== null ? "is-dragging" : ""}`}
                style={knob}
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
              <span className="orb-end is-start" style={{ left: `${A.x}%`, top: `${A.y}%` }}>
                {formatTime(shownTime)}
              </span>
              <span className="orb-end is-end" style={{ left: `${B.x}%`, top: `${B.y}%` }}>
                {formatTime(duration)}
              </span>
              <div className="orb-socket is-play">
                <button type="button" className="orb-play" onClick={props.onPlayPause} disabled={!isReady} aria-label={isPlaying ? "Pause" : "Play"}>
                  <PlayGlyph props={props} size={26} />
                </button>
              </div>
              <div className="orb-socket is-prev">
                <button type="button" className="orb-step" onClick={props.onPrevious} disabled={!isReady} aria-label="Previous">
                  <SkipBack size={19} fill="currentColor" strokeWidth={1.5} />
                </button>
              </div>
              <div className="orb-socket is-next">
                <button type="button" className="orb-step" onClick={props.onNext} disabled={!isReady} aria-label="Next">
                  <SkipForward size={19} fill="currentColor" strokeWidth={1.5} />
                </button>
              </div>
            </div>

            <div className="orb-song">
              <AnimatePresence mode="popLayout" initial={false}>
                <motion.div
                  key={track.videoId}
                  className="orb-song-text"
                  initial={{ opacity: 0, y: 10 }}
                  animate={{ opacity: 1, y: 0 }}
                  exit={{ opacity: 0, y: -10 }}
                  transition={slideTransition(reduceMotion)}
                >
                  <h1 className="scp-title orb-title" title={track.title}>
                    {cleanDisplayTitle(track.title)}
                  </h1>
                  <p className={`scp-artist orb-artist ${props.playbackError ? "is-error" : ""}`} title={props.playbackError ?? track.artist}>
                    {props.playbackError ?? <ArtistLinks artist={track.artist} artists={track.artists} />}
                  </p>
                </motion.div>
              </AnimatePresence>
              {props.onToggleLike && (
                <LikeButton
                  className="scp-icon orb-like"
                  size={18}
                  videoId={track.videoId}
                  enabled={props.canLike ?? false}
                  onToggle={() => props.onToggleLike!(track)}
                />
              )}
            </div>
          </div>

          <div className="scp-side orb-side">
            <SigQueueLyricsPanel props={props} shownTime={shownTime} />
          </div>
        </section>
        <SigDock {...props} />
      </div>
    </div>
  );
}
