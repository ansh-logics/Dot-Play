import { useCallback, useEffect, useMemo, useRef, useState, type CSSProperties, type MouseEvent } from "react";
import { Pause, Play, SkipBack, SkipForward, X } from "lucide-react";
import { useReducedMotion } from "motion/react";
import { useLyricClock } from "../../components/now-playing/useLyricClock";
import { useLyricOffset } from "../../components/now-playing/lyricsPreferences";
import { closeImmersive, leaveToPlayer, setDisplayOn } from "../../lib/immersive";
import { defaultMode, loadModes, saveMode, SIGNATURE_MODES, type Needs, type SignatureMode } from "../../lib/signatureModes";
import { media, type NowPlaying } from "../../tray/types";
import { usePosition } from "../../tray/usePosition";
import { DisplayChips } from "../DisplayChips";
import { SCREEN, useControlsReveal, useDisplays, useFreshNowPlaying, useLyricRows } from "../hooks";
import { createShow, type Show } from "./show";
import { buildSong } from "./song";
import type { Layout } from "./stage";
import { useCover } from "./useCover";
import "./SignatureImmersive.css";

/** How long the names stay after V has changed the mode. */
const NAMES_MS = 1800;

/** The mode this display shows; picking one here is remembered for the display. */
function useMode(): [SignatureMode, (mode: SignatureMode) => void] {
  const [mode, setMode] = useState(() => loadModes()[SCREEN.screenKey] ?? defaultMode(SCREEN.index));
  const choose = useCallback((next: SignatureMode) => {
    setMode(next);
    saveMode(SCREEN.screenKey, next);
  }, []);
  return [mode, choose];
}

/**
 * Immersive mode for the Signature look: the cover fills the display, and one line opens, bends
 * or bounces with the words that are sung. Everything that moves is drawn in one picture (see
 * show.ts); the buttons on top of it are real ones, carried along by the line.
 */
export function SignatureImmersive({ np }: { np: NowPlaying | null }) {
  const [choice, choose] = useMode();
  const controls = useControlsReveal();
  const { visible, reveal } = controls;
  const displays = useDisplays();
  const still = useReducedMotion() ?? false;

  const track = np ? (np.videoId ?? `${np.title}::${np.artist}`) : null;
  const playing = np?.isPlaying ?? false;
  const position = usePosition(useFreshNowPlaying(np));
  const time = useLyricClock(position, playing);
  const [offset] = useLyricOffset(np?.videoId ?? undefined);
  const picture = useCover(np?.artworkUrl ?? null, np?.videoId ?? null);

  const lyrics = useLyricRows(np, true);
  const data = lyrics.status === "synced" ? lyrics.data : null;
  const title = np?.title ?? "";
  const artist = np?.artist ?? "";
  const song = useMemo(() => (data ? buildSong(data, { title, artist }) : null), [data, title, artist]);

  // A song without words, or without a time for every word, can't fill every mode.
  const loading = lyrics.status === "loading" && np !== null;
  const wordTimes = data?.hasWordTiming ?? false;
  const has = useCallback(
    (needs: Needs) => loading || needs === "nothing" || (song !== null && (needs === "lines" || wordTimes)),
    [loading, song, wordTimes],
  );
  const mode = useMemo(() => {
    const chosen = SIGNATURE_MODES.find((m) => m.id === choice);
    if (chosen && has(chosen.needs)) return chosen.id;
    return (SIGNATURE_MODES.find((m) => has(m.needs)) ?? SIGNATURE_MODES[0]).id;
  }, [choice, has]);

  const canvas = useRef<HTMLCanvasElement>(null);
  const below = useRef<HTMLCanvasElement>(null);
  const show = useRef<Show | null>(null);
  const buttons = useRef<Array<HTMLButtonElement | null>>([]);

  useEffect(() => {
    if (!canvas.current || !below.current) return;
    const place = (layout: Layout, hand: number, unit: number) => {
      buttons.current.forEach((button, i) => {
        if (!button) return;
        const [x, y] = layout.buttons[i];
        // The play button comes out first, the other two right after it.
        const out = Math.min(1, Math.max(0, hand * 1.35 - (i === 1 ? 0 : 0.35)));
        const size = out * out * (3 - 2 * out);
        button.style.transform = `translate(${(x * unit).toFixed(2)}px, ${(y * unit).toFixed(2)}px) translate(-50%, -50%) scale(${size.toFixed(3)})`;
      });
    };
    const running = createShow(canvas.current, below.current, place);
    show.current = running;
    return () => {
      show.current = null;
      running.stop();
    };
  }, []);

  useEffect(() => {
    show.current?.update({ track, picture, song, name: { title, artist }, mode, playing, hands: visible && np !== null, still, duration: np?.duration ?? 0, offset, time });
  });

  // The names of the modes show on their own for a moment when V steps through them.
  const [named, setNamed] = useState(0);
  useEffect(() => {
    if (!named) return;
    const timer = window.setTimeout(() => setNamed(0), NAMES_MS);
    return () => window.clearTimeout(timer);
  }, [named]);

  useEffect(() => {
    const onKey = (event: KeyboardEvent) => {
      if (event.metaKey || event.ctrlKey || event.altKey) return;
      if (event.key === "Escape") leaveToPlayer();
      else if (event.key === "Tab") reveal();
      else if (event.key === " ") {
        event.preventDefault();
        media({ action: "toggle" });
      } else if (event.key === "ArrowRight") media({ action: "next" });
      else if (event.key === "ArrowLeft") media({ action: "previous" });
      else if (event.key.toLowerCase() === "v") {
        const able = SIGNATURE_MODES.filter((m) => has(m.needs));
        const at = able.findIndex((m) => m.id === mode);
        choose(able[(at + 1) % able.length].id);
        setNamed((n) => n + 1);
      } else if (/^[1-9]$/.test(event.key)) {
        // Number keys match the display chips: show or hide on that display.
        const index = Number(event.key) - 1;
        const display = displays.displays[index];
        if (!display) return;
        const on = !displays.off.has(display.key);
        if (on && displays.count <= 1) return; // the last display stays on
        setDisplayOn(display.key, index, !on);
      }
    };
    window.addEventListener("keydown", onKey);
    return () => window.removeEventListener("keydown", onKey);
  }, [choose, displays, has, mode, reveal]);

  const seek = (event: MouseEvent) => {
    const at = np && visible ? show.current?.lineAt(event.clientX, event.clientY) : null;
    if (np && at !== null && at !== undefined && np.duration > 0) media({ action: "seek", position: at * np.duration });
  };

  return (
    <div
      className="sig-im"
      data-mode={mode}
      data-controls={visible || undefined}
      data-names={named > 0 || undefined}
      style={{ "--sig-im-accent": picture?.accent } as CSSProperties}
      onFocus={reveal}
    >
      <canvas ref={below} className="sig-im-picture" aria-hidden="true" />
      <canvas ref={canvas} className="sig-im-picture" aria-hidden="true" onClick={seek} />
      <div className="sig-im-shade" aria-hidden="true" />

      {np && (
        <div className="sig-im-song">
          <h1>{title}</h1>
          <p>{artist}</p>
        </div>
      )}

      {np && (
        <div className="sig-im-buttons" role="group" aria-label="Playback">
          <button ref={(el) => void (buttons.current[0] = el)} type="button" aria-label="Previous" onClick={() => media({ action: "previous" })}>
            <SkipBack fill="currentColor" strokeWidth={1.5} />
          </button>
          <button
            ref={(el) => void (buttons.current[1] = el)}
            type="button"
            className="sig-im-play"
            aria-label={playing ? "Pause" : "Play"}
            onClick={() => media({ action: "toggle" })}
          >
            {playing ? <Pause fill="currentColor" strokeWidth={0} /> : <Play fill="currentColor" strokeWidth={0} />}
          </button>
          <button ref={(el) => void (buttons.current[2] = el)} type="button" aria-label="Next" onClick={() => media({ action: "next" })}>
            <SkipForward fill="currentColor" strokeWidth={1.5} />
          </button>
        </div>
      )}

      <div className="sig-im-top">
        <div className="sig-im-names" role="radiogroup" aria-label="This display shows">
          {SIGNATURE_MODES.map(({ id, label, needs }) => (
            <button
              key={id}
              type="button"
              role="radio"
              aria-checked={mode === id}
              disabled={!has(needs)}
              title={has(needs) ? `${label} (V)` : song ? "Needs a time for every word" : "This song has no synced lyrics"}
              onClick={() => choose(id)}
            >
              {label}
            </button>
          ))}
        </div>
        <div className="sig-im-corner">
          {displays.displays.length > 1 && <DisplayChips state={displays} />}
          <button type="button" className="sig-im-close" aria-label="Leave immersive mode" title="Leave (Esc goes back to the player)" onClick={closeImmersive}>
            <X />
          </button>
        </div>
      </div>
    </div>
  );
}
