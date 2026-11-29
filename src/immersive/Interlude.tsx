import { useCallback, useEffect, useRef, useState, type CSSProperties, type RefObject } from "react";
import type { KineticWord } from "../lib/kineticWords";
import type { MoodPreset } from "../lib/songMood";
import type { BeatLive } from "../lib/beatSync";
import { useFrameLoop } from "../components/now-playing/useLyricClock";
import { interludeAt, type Interlude as InterludeData } from "../lib/interlude";
import "./Interlude.css";

export interface InterludeProps {
  words: KineticWord[];
  now: () => number;
  isPlaying: boolean;
  reduceMotion: boolean;
  title: string;
  artist: string;
  preset: MoodPreset;
  beat: RefObject<BeatLive>;
}

type CurrentInterlude = Pick<InterludeData, "kind" | "nextLine">;

export function Interlude({
  words,
  now,
  isPlaying,
  reduceMotion,
  title,
  artist,
  preset,
  beat,
}: {
  words: KineticWord[];
  now: () => number;
  isPlaying: boolean;
  reduceMotion: boolean;
  title: string;
  artist: string;
  preset: MoodPreset;
  beat: RefObject<BeatLive>;
}) {
  const [current, setCurrent] = useState<CurrentInterlude | null>(null);
  const currentRef = useRef<CurrentInterlude | null>(null);
  const rootRef = useRef<HTMLDivElement | null>(null);

  const draw = useCallback(() => {
    const it = interludeAt(words, now());
    const prev = currentRef.current;
    const next: CurrentInterlude | null = it ? { kind: it.kind, nextLine: it.nextLine } : null;
    const changed =
      (prev === null && next !== null) ||
      (prev !== null && next === null) ||
      (prev !== null && next !== null && (prev.kind !== next.kind || prev.nextLine !== next.nextLine));

    if (changed) {
      currentRef.current = next;
      setCurrent(next);
    }

    const el = rootRef.current;
    if (el) {
      const p = it ? Math.max(0, Math.min(1, it.progress)).toFixed(3) : "0";
      const b = beat.current;
      const pulse =
        !reduceMotion && b && (b.live || performance.now() - b.lastFrameAt < 1500)
          ? Math.max(0, Math.min(1, b.bassSmooth)).toFixed(3)
          : "0";
      el.style.setProperty("--il-p", p);
      el.style.setProperty("--il-pulse", pulse);
    }
  }, [beat, now, reduceMotion, words]);

  useFrameLoop(draw, isPlaying);

  useEffect(() => {
    if (!isPlaying) draw();
  }, [draw, isPlaying, now]);

  useEffect(() => {
    draw();
  }, [current, draw]);

  if (!current) return null;

  return (
    <div ref={rootRef} className={`il-root il-${current.kind}`} aria-hidden="true">
      <p
        className="il-title"
        style={{
          fontFamily: preset.font,
          fontWeight: preset.heavy,
          fontStyle: preset.italic ? "italic" : "normal",
        }}
      >
        {title}
      </p>
      <p className="il-artist">{artist}</p>
      <div className="il-dots">
        <span style={{ "--i": 0 } as CSSProperties} />
        <span style={{ "--i": 1 } as CSSProperties} />
        <span style={{ "--i": 2 } as CSSProperties} />
      </div>
      {current.nextLine && <p className="il-next">{current.nextLine}</p>}
    </div>
  );
}
