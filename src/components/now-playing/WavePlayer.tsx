import { useLayoutEffect, useMemo, useRef, useState, type KeyboardEvent, type MouseEvent, type PointerEvent } from "react";
import { AnimatePresence, motion } from "motion/react";
import { SkipBack, SkipForward } from "lucide-react";
import "./wave-player.css";
import { artAccentStyle } from "../../lib/artAccent";
import { cleanDisplayTitle } from "../../lib/displayText";
import { ArtistWithSource, HiResTag } from "../PlaybackSourceBadge";
import { formatTime } from "../../lib/formatTime";
import { ArtistLinks } from "../ArtistLinks";
import { LikeButton } from "../LikeButton";
import { SettledArt } from "./SettledArt";
import type { SignaturePlayerProps } from "./SignaturePlayer";
import { bendAround, curvePath, curvePathUpTo, fractionNear, pointAt, pointAtX, sampleCurve, type Cubic } from "./curveGeometry";
import { PlayGlyph, SigCornerNotches, SigDock, SigLyrics, SigQueue, SigTime, slideTransition } from "./sigPlayerParts";

/** The cover's bottom edge, left to right in its own box: a crest at 25%, a trough at 75%. */
export const WAVE_EDGE: Cubic[] = [
  [{ x: 0, y: 0.84 }, { x: 0.125, y: 0.74 }, { x: 0.375, y: 0.74 }, { x: 0.5, y: 0.84 }],
  [{ x: 0.5, y: 0.84 }, { x: 0.625, y: 0.94 }, { x: 0.875, y: 0.94 }, { x: 1, y: 0.84 }],
];
/** How far below the cover's edge the progress line runs. */
const LINE_GAP = 22;
/** Button sizes and the space the cover keeps round them. */
const PLAY = 78;
const STEP = 50;
const CLEAR = 10;
const FILLET = 26;

/**
 * The Wave player, a Signature style. The cover fills the top with a wave for its bottom
 * edge; the progress line follows the wave just under it (drag along it to seek), with
 * play/pause in the trough and previous/next beside it, the cover bending round each. Tapping
 * the cover plays or pauses. Under the wave: the lyrics on the left, up next on the right.
 */
export function WavePlayer(props: SignaturePlayerProps) {
  const { isPlaying, isReady, currentTime, duration, reduceMotion } = props;
  const track = props.session.currentTrack!;
  const [scrubTime, setScrubTime] = useState<number | null>(null);
  const shownTime = scrubTime ?? currentTime;
  const progress = duration > 0 ? Math.min(1, Math.max(0, shownTime / duration)) : 0;
  const canSeek = isReady && duration > 0;

  // Only the cover's size is measured; the curve, the buttons and the clip are worked out
  // from it while drawing, so they always agree.
  const topRef = useRef<HTMLDivElement>(null);
  const [box, setBox] = useState<{ w: number; h: number } | null>(null);
  useLayoutEffect(() => {
    const el = topRef.current;
    if (!el) return;
    const update = () => {
      const { width: w, height: h } = el.getBoundingClientRect();
      if (w > 0 && h > 0) setBox({ w, h });
    };
    update();
    const ro = new ResizeObserver(update);
    ro.observe(el);
    return () => ro.disconnect();
  }, []);

  const geo = useMemo(() => {
    if (!box) return null;
    const { w, h } = box;
    const line = sampleCurve(WAVE_EDGE, w, h, LINE_GAP);
    const play = pointAtX(line, w * 0.75);
    const prev = pointAtX(line, w * 0.62);
    const next = pointAtX(line, w * 0.88);
    const edge = bendAround(
      sampleCurve(WAVE_EDGE, w, h, 0, 200),
      [
        { x: play.x, y: play.y, radius: PLAY / 2 + CLEAR },
        { x: prev.x, y: prev.y, radius: STEP / 2 + CLEAR },
        { x: next.x, y: next.y, radius: STEP / 2 + CLEAR },
      ],
      FILLET,
    );
    const r = (n: number) => Math.round(n * 10) / 10;
    const clip = `path("M 0 0 L ${r(w)} 0 ${[...edge].reverse().map((p) => `L ${r(p.x)} ${r(p.y)}`).join(" ")} Z")`;
    return { line, play, prev, next, clip, rail: curvePath(line) };
  }, [box]);

  const knob = geo ? pointAt(geo.line, progress) : null;

  const timeAt = (e: PointerEvent) => {
    const rect = topRef.current!.getBoundingClientRect();
    return fractionNear(geo!.line, e.clientX - rect.left, e.clientY - rect.top) * duration;
  };
  const onLineDown = (e: PointerEvent<SVGPathElement>) => {
    if (!canSeek || !geo || e.button !== 0) return;
    e.stopPropagation();
    e.currentTarget.setPointerCapture(e.pointerId);
    setScrubTime(timeAt(e));
  };
  const onLineMove = (e: PointerEvent<SVGPathElement>) => {
    if (scrubTime !== null) setScrubTime(timeAt(e));
  };
  const onLineUp = (e: PointerEvent<SVGPathElement>) => {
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
  const at = (p: { x: number; y: number }) => ({ left: p.x, top: p.y });

  return (
    <div className="scp wav" style={artAccentStyle(props.art?.palette)}>
      <div className="scp-frame">
        <SigCornerNotches {...props} />
        <section className="scp-stage wav-stage">
          <div className="wav-top" ref={topRef}>
            <div className="wav-cover" style={{ clipPath: geo?.clip }} onClick={onCoverClick} title={isPlaying ? "Pause" : "Play"}>
              <SettledArt art={props.art} alt={`${track.title} artwork`} />
              <div className="wav-shade" />
            </div>

            <div className="wav-song">
              <span className="scp-kicker">Now playing</span>
              <AnimatePresence mode="popLayout" initial={false}>
                <motion.div
                  key={track.videoId}
                  initial={{ opacity: 0, y: 10 }}
                  animate={{ opacity: 1, y: 0 }}
                  exit={{ opacity: 0, y: -10 }}
                  transition={slideTransition(reduceMotion)}
                >
                  <h1 className="scp-title wav-title" title={track.title}>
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
            </div>

            {geo && (
              <>
                <svg className="wav-svg" width={box!.w} height={box!.h} viewBox={`0 0 ${box!.w} ${box!.h}`} aria-hidden="true">
                  <path className="wav-rail" d={geo.rail} />
                  <path className="wav-fill" d={curvePathUpTo(geo.line, progress)} />
                  <path
                    className={`wav-hit ${canSeek ? "" : "is-disabled"}`}
                    d={geo.rail}
                    onPointerDown={onLineDown}
                    onPointerMove={onLineMove}
                    onPointerUp={onLineUp}
                    onPointerCancel={() => setScrubTime(null)}
                  />
                </svg>
                <div
                  className={`scp-knob ${scrubTime !== null ? "is-dragging" : ""}`}
                  style={at(knob!)}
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
                <button type="button" className="wav-play" style={at(geo.play)} onClick={props.onPlayPause} disabled={!isReady} aria-label={isPlaying ? "Pause" : "Play"}>
                  <PlayGlyph props={props} size={26} />
                </button>
                <button type="button" className="wav-step" style={at(geo.prev)} onClick={props.onPrevious} disabled={!isReady} aria-label="Previous">
                  <SkipBack size={18} fill="currentColor" strokeWidth={1.5} />
                </button>
                <button type="button" className="wav-step" style={at(geo.next)} onClick={props.onNext} disabled={!isReady} aria-label="Next">
                  <SkipForward size={18} fill="currentColor" strokeWidth={1.5} />
                </button>
              </>
            )}
          </div>

          <div className="wav-lower">
            <div className="wav-col">
              <div className="wav-col-head">
                <span className="wav-col-title">Lyrics</span>
                <SigTime props={props} shownTime={shownTime} />
                {props.onToggleLike && (
                  <LikeButton
                    className="scp-icon wav-like"
                    size={17}
                    videoId={track.videoId}
                    enabled={props.canLike ?? false}
                    onToggle={() => props.onToggleLike!(track)}
                  />
                )}
              </div>
              <div className="scp-body">
                {props.hasLyrics ? <SigLyrics {...props} /> : <p className="wav-empty">No lyrics for this song.</p>}
              </div>
            </div>
            <div className="wav-col">
              <div className="scp-body">
                <SigQueue {...props} />
              </div>
            </div>
          </div>
        </section>
        <SigDock {...props} />
      </div>
    </div>
  );
}
