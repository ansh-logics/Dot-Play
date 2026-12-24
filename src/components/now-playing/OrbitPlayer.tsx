import { useLayoutEffect, useMemo, useRef, useState, type KeyboardEvent, type MouseEvent, type PointerEvent } from "react";
import { AnimatePresence, motion } from "motion/react";
import { SkipBack, SkipForward } from "lucide-react";
import "./orbit-player.css";
import { cleanDisplayTitle } from "../../lib/displayText";
import { ArtistWithSource, HiResTag } from "../PlaybackSourceBadge";
import { formatTime } from "../../lib/formatTime";
import { ArtistLinks } from "../ArtistLinks";
import { LikeButton } from "../LikeButton";
import { SettledArt } from "./SettledArt";
import type { SignaturePlayerProps } from "./SignaturePlayer";
import { PlayGlyph, SigCornerNotches, SigDock, SigQueueLyricsPanel, slideTransition } from "./sigPlayerParts";
import { bendAround } from "./curveGeometry";
import { artAccentStyle } from "../../lib/artAccent";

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

/** A point at `turn` (share of a full turn, clockwise from 12 o'clock) and `radius`, in %. */
export function ringPoint(turn: number, radius = R): { x: number; y: number } {
  const a = turn * 2 * Math.PI;
  return { x: 50 + radius * Math.sin(a), y: 50 - radius * Math.cos(a) };
}

/** The cover's radius in the ring's box, and where the controls sit: just past its edge. */
const COVER = 41;
const CONTROLS = 43.5;
const PLAY_AT = ringPoint(0.5, CONTROLS);
const PREV_AT = ringPoint(0.585, CONTROLS);
const NEXT_AT = ringPoint(0.415, CONTROLS);
/** Button sizes, the space the cover keeps round them, and how round its bends are. */
const PLAY = 76;
const STEP = 50;
const CLEAR = 10;
const FILLET = 22;

/** The filled part of the gauge, from its start to `progress`, as an arc. */
export function fillArc(progress: number): string {
  const p = Math.min(1, Math.max(0, progress));
  if (p <= 0) return "";
  const end = ringPoint(START + p * SPAN);
  const large = p * SPAN > 0.5 ? 1 : 0;
  return `M ${r2(A.x)},${r2(A.y)} A ${R},${R} 0 ${large} 1 ${r2(end.x)},${r2(end.y)}`;
}

function r2(n: number) {
  return Math.round(n * 100) / 100;
}
const A = { x: 50 + R * Math.sin(START * 2 * Math.PI), y: 50 - R * Math.cos(START * 2 * Math.PI) };
const B = { x: 50 + R * Math.sin((START + SPAN) * 2 * Math.PI), y: 50 - R * Math.cos((START + SPAN) * 2 * Math.PI) };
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

  // The cover is a circle bent smoothly round the three controls, worked out from the ring's
  // measured size so it follows the screen.
  const [d, setD] = useState(0);
  useLayoutEffect(() => {
    const el = ringRef.current;
    if (!el) return;
    const update = () => setD(el.getBoundingClientRect().width);
    update();
    const ro = new ResizeObserver(update);
    ro.observe(el);
    return () => ro.disconnect();
  }, []);
  const coverClip = useMemo(() => {
    if (d <= 0) return undefined;
    const c = (COVER / 50) * d; // the cover box's side in px
    const off = (50 - COVER) / 100 * d; // the cover box's offset inside the ring box
    const at = (p: { x: number; y: number }, size: number) => ({ x: (p.x / 100) * d - off, y: (p.y / 100) * d - off, radius: size / 2 + CLEAR });
    const circle = Array.from({ length: 360 }, (_, i) => {
      const a = (i / 360) * 2 * Math.PI;
      return { x: c / 2 + (c / 2) * Math.sin(a), y: c / 2 - (c / 2) * Math.cos(a) };
    });
    const bent = bendAround(circle, [at(PLAY_AT, PLAY), at(PREV_AT, STEP), at(NEXT_AT, STEP)], FILLET);
    return `path("M ${bent.map((p) => `${r2(p.x)} ${r2(p.y)}`).join(" L ")} Z")`;
  }, [d]);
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
    <div className="scp orb" style={artAccentStyle(props.art?.palette)}>
      <div className="scp-frame">
        <SigCornerNotches {...props} />
        <section className="scp-stage orb-stage">
          <div className="orb-left">
            <span className="scp-kicker">Now playing</span>
            <div className="orb-ring" ref={ringRef}>
              <div className="orb-cover" style={{ clipPath: coverClip }} onClick={onCoverClick} title={isPlaying ? "Pause" : "Play"}>
                <SettledArt art={props.art} alt={`${track.title} artwork`} />
              </div>
              <svg className="orb-svg" viewBox="0 0 100 100" aria-hidden="true">
                <path className="orb-rail" d={RING} vectorEffect="non-scaling-stroke" />
                <path className="orb-fill" d={fillArc(progress)} vectorEffect="non-scaling-stroke" />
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
              <div className="orb-socket is-play" style={{ left: `${PLAY_AT.x}%`, top: `${PLAY_AT.y}%` }}>
                <button type="button" className="orb-play" onClick={props.onPlayPause} disabled={!isReady} aria-label={isPlaying ? "Pause" : "Play"}>
                  <PlayGlyph props={props} size={26} />
                </button>
              </div>
              <div className="orb-socket is-prev" style={{ left: `${PREV_AT.x}%`, top: `${PREV_AT.y}%` }}>
                <button type="button" className="orb-step" onClick={props.onPrevious} disabled={!isReady} aria-label="Previous">
                  <SkipBack size={19} fill="currentColor" strokeWidth={1.5} />
                </button>
              </div>
              <div className="orb-socket is-next" style={{ left: `${NEXT_AT.x}%`, top: `${NEXT_AT.y}%` }}>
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
                    <HiResTag videoId={track.videoId} />
                    {cleanDisplayTitle(track.title)}
                  </h1>
                  <p className={`scp-artist orb-artist ${props.playbackError ? "is-error" : "has-source"}`} title={props.playbackError ?? track.artist}>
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
