import { useCallback, useEffect, useRef, useState } from "react";
import type { KineticWord } from "../lib/kineticWords";
import type { MoodPreset } from "../lib/songMood";
import { useFrameLoop } from "../components/now-playing/useLyricClock";
import { interludeAt } from "../lib/interlude";
import "./Interlude.css";

/**
 * Fills the song's intro so the screen is never blank: the song name and singer, fading out just
 * before the first word. (In a break each style keeps its last line and fades it in place.)
 */
export function Interlude({
  words,
  now,
  isPlaying,
  title,
  artist,
  preset,
}: {
  words: KineticWord[];
  now: () => number;
  isPlaying: boolean;
  title: string;
  artist: string;
  preset: MoodPreset;
}) {
  const [shown, setShown] = useState(false);
  const shownRef = useRef(false);
  const rootRef = useRef<HTMLDivElement | null>(null);

  const draw = useCallback(() => {
    const it = interludeAt(words, now());
    const intro = it?.kind === "intro";
    // React only hears when the intro starts or ends, never the per-frame progress.
    if (intro !== shownRef.current) {
      shownRef.current = intro;
      setShown(intro);
    }
    const el = rootRef.current;
    if (el) el.style.setProperty("--il-p", it && intro ? Math.max(0, Math.min(1, it.progress)).toFixed(3) : "0");
  }, [now, words]);

  useFrameLoop(draw, isPlaying);

  useEffect(() => {
    if (!isPlaying) draw();
  }, [draw, isPlaying, now]);

  useEffect(() => {
    draw();
  }, [shown, draw]);

  if (!shown) return null;

  const font = {
    fontFamily: preset.font,
    fontWeight: preset.heavy,
    fontStyle: preset.italic ? "italic" : "normal",
  } as const;

  return (
    <div ref={rootRef} className="il-root il-intro" aria-hidden="true">
      <p className="il-title" style={font}>
        {title}
      </p>
      <p className="il-artist">{artist}</p>
    </div>
  );
}
