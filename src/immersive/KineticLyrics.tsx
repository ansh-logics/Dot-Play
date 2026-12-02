import { Fragment, useCallback, useEffect, useMemo, useRef, useState, type CSSProperties, type RefObject } from "react";
import { activeWordIndex, buildKineticWords, buildLineUnits, wordProgress, type KineticWord } from "../lib/kineticWords";
import { buildMotionTrack, cameraAt, glyphUnits, leadIndex, wordHit, type MotionCard, type MotionTrack } from "../lib/kineticMotion";
import { MOODS, heroFontFor, isIndic, type Mood, type MoodPreset } from "../lib/songMood";
import type { KineticStyle } from "../lib/songMood";
import type { TrackLyrics } from "../lib/lyrics";
import { cameraHit, type BeatLive } from "../lib/beatSync";
import { useFrameLoop, useLyricClock } from "../components/now-playing/useLyricClock";
import { useLyricOffset } from "../components/now-playing/lyricsPreferences";
import { FisheyeLyrics } from "./FisheyeLyrics";
import { DustLyrics } from "./DustLyrics";
import { FadeView } from "./FadeLyrics";
import { CascadeView, buildCubeTrack, cubeFaceAt } from "./CascadeLyrics";
import { Interlude } from "./Interlude";
import { BREAK_MIN_S, interludeAt } from "../lib/interlude";
import { flushSync } from "react-dom";
import "./KineticLyrics.css";

export type { KineticStyle };
export type StyleChoice = "auto" | KineticStyle;

export const KINETIC_STYLES: Array<{ id: StyleChoice; label: string }> = [
  { id: "auto", label: "Auto" },
  { id: "edit", label: "Edit" },
  { id: "lens", label: "Lens" },
  { id: "dust", label: "Dust" },
  { id: "typewriter", label: "Typewriter" },
  { id: "fade", label: "Fade" },
  { id: "cascade", label: "Cascade" },
];

const KINETIC_STYLE_KEY = "dot_immersive_kinetic_style_v1";

function readKineticStyle(): StyleChoice {
  try {
    const saved = localStorage.getItem(KINETIC_STYLE_KEY);
    if (saved === "auto" || saved === "edit" || saved === "lens" || saved === "dust" || saved === "typewriter" || saved === "fade" || saved === "cascade") return saved;
  } catch {
    // localStorage unavailable
  }
  return "auto";
}

export function useKineticStyle(): [StyleChoice, (s: StyleChoice) => void] {
  const [style, setStyle] = useState<StyleChoice>(readKineticStyle);

  const set = useCallback((next: StyleChoice) => {
    setStyle(next);
    try {
      localStorage.setItem(KINETIC_STYLE_KEY, next);
    } catch {
      // localStorage unavailable
    }
  }, []);

  return [style, set];
}

export interface KineticLyricsProps {
  data: TrackLyrics;
  position: number; // seconds, as reported
  isPlaying: boolean;
  trackKey?: string;
  reduceMotion: boolean;
  kineticStyle: KineticStyle;
  mood: Mood;
  amount: number;
  accent: string; // CSS colour for hero words, the bar and the cursor
  beat: RefObject<BeatLive>; // the real beat: the grid while live, real kicks always
  title: string;
  artist: string;
}

interface KineticView {
  active: number;
  jump: boolean; // the active word was reached by a seek, so it must not animate in
  idle: boolean; // a long gap with nothing sung
  face: number; // Cascade: the lyric line on the cube's front face (-1: none)
}

// Edit starts each word early by its own lead, so the entrance lands on the sung onset. The other
// styles get the same treatment, sized to their own entrance (seconds):
/** Lens and Dust draw from a clock this far ahead: about the part of their entrance before it reads. */
const LENS_LEAD = 0.07;
const DUST_LEAD = 0.06;
/** Typewriter has no entrance; this only covers the frame it takes to show the first letter. */
const TYPE_LEAD = 0.03;

const VIEW_START: KineticView = { active: -1, jump: false, idle: false, face: -1 };

export function KineticLyrics({
  data,
  position,
  isPlaying,
  trackKey,
  reduceMotion,
  kineticStyle,
  mood,
  amount,
  accent,
  beat,
  title,
  artist,
}: KineticLyricsProps) {
  // Line-synced songs (no word timing) get whole-line rows, shown by Dust in line mode.
  const lineMode = !data.hasWordTiming;
  const words = useMemo(() => (data.hasWordTiming ? buildKineticWords(data.lines) : buildLineUnits(data.lines)), [data]);
  const preset = MOODS[mood];
  const heroFont = useMemo(() => heroFontFor(preset, title), [preset, title]);
  const track = useMemo(
    () => buildMotionTrack(words, { amount, entrances: preset.entrances, layouts: preset.layouts }),
    [words, amount, preset],
  );
  const cube = useMemo(() => buildCubeTrack(words, track), [words, track]);
  const [offset] = useLyricOffset(trackKey);
  const clockNow = useLyricClock(position, isPlaying);
  const now = useCallback(() => clockNow() + offset, [clockNow, offset]);
  const lensNow = useCallback(() => now() + LENS_LEAD, [now]);
  const dustNow = useCallback(() => now() + DUST_LEAD, [now]);

  const [view, setView] = useState<KineticView>(VIEW_START);
  const viewRef = useRef<KineticView>(VIEW_START);
  const elementsRef = useRef<Map<number, HTMLElement>>(new Map());
  const camRef = useRef<HTMLDivElement | null>(null);
  const backRef = useRef<HTMLDivElement | null>(null);
  const midRef = useRef<HTMLDivElement | null>(null);
  const frontRef = useRef<HTMLDivElement | null>(null);
  const rootRef = useRef<HTMLDivElement | null>(null);
  // The word whose line is fading through a break (-1 when none).
  const fadingIdx = useRef(-1);
  const foreRef = useRef<HTMLDivElement | null>(null);
  const lastCam = useRef({ x: NaN, y: NaN, roll: NaN, scale: NaN, camX: NaN, camY: NaN });

  // Typewriter only: the active word's element.
  const register = useCallback((i: number, el: HTMLElement | null) => {
    if (el) {
      elementsRef.current.set(i, el);
    } else {
      elementsRef.current.delete(i);
    }
  }, []);

  const draw = useCallback(() => {
    // Dust runs its own frame loop (its words dissolve on their own in a break).
    if (kineticStyle === "dust") return;
    const t = now();
    // Edit, Fade and Cascade start each word early by its own lead, so the entrance lands on the sung onset.
    const led = kineticStyle === "edit" || kineticStyle === "fade" || kineticStyle === "cascade";
    const idx = led ? leadIndex(track, t) : activeWordIndex(words, t + TYPE_LEAD);

    // In an instrumental break the last line stays where it is and fades slowly until the next line
    // comes in; it stays out once the break ends, until the next word replaces it.
    const it = interludeAt(words, t);
    let fade = 1;
    if (it?.kind === "break") {
      fade = 1 - it.progress;
      fadingIdx.current = idx;
    } else if (idx >= 0 && idx === fadingIdx.current) {
      fade = 0;
    } else {
      fadingIdx.current = -1;
    }
    const opacity = fade < 1 ? fade.toFixed(3) : "";
    const faded =
      kineticStyle === "edit"
        ? [frontRef.current, midRef.current]
        : [rootRef.current?.querySelector<HTMLElement>(".kl-lens-root, .kl-type, .kl-fade, .kl-cascade") ?? null];
    for (const el of faded) {
      if (el && el.style.opacity !== opacity) el.style.opacity = opacity;
    }

    // Lens draws its own words.
    if (kineticStyle === "lens") return;
    const prev = viewRef.current;
    // Active long after its onset means a seek or a mid-song start.
    const jump = idx >= 0 && (idx < prev.active || t - words[idx].start > 0.25);
    const nextStart = idx + 1 < words.length ? words[idx + 1].start : Infinity;
    const idle = idx >= 0 && t > words[idx].end + 1.2 && nextStart - t > 1.5;
    // Cascade: the lyric line on the cube's front face. It turns in just before its first word.
    const face = kineticStyle === "cascade" ? cubeFaceAt(cube, idx, t) : -1;
    if (idx !== prev.active || idle !== prev.idle || face !== prev.face) {
      const next = { active: idx, jump: idx !== prev.active ? jump : prev.jump, idle, face };
      viewRef.current = next;
      // Commit before this frame paints: a plain setState from a frame callback renders after the
      // paint, so the word would show a frame late. The microtask keeps flushSync out of React's
      // own effects, which also call draw().
      queueMicrotask(() => flushSync(() => setView(next)));
    }

    // Fade: the sung word's glow breathes gently with the bass (no hits).
    if (kineticStyle === "fade") {
      const b = beat.current;
      const fresh = !reduceMotion && (b.live || performance.now() - b.lastFrameAt < 1500);
      const breath = fresh ? Math.max(0, Math.min(1, b.bassSmooth)).toFixed(3) : "0";
      const root = rootRef.current;
      if (root && root.style.getPropertyValue("--fd-breath") !== breath) root.style.setProperty("--fd-breath", breath);
    }

    if (kineticStyle === "typewriter") {
      if (idx >= 0 && idx < words.length) {
        const word = words[idx];
        const p = wordProgress(word, t + TYPE_LEAD);
        const el = elementsRef.current.get(idx);
        const shown = String(Math.max(1, Math.ceil(p * word.text.length)));
        // only touch the DOM when another letter appears
        if (el && el.dataset.n !== shown) {
          el.dataset.n = shown;
          el.textContent = word.text.slice(0, Number(shown));
        }
      }
    }

    // Apple-style fill: the sung word brightens left to right (written straight to the element).
    if (kineticStyle === "edit" && idx >= 0) {
      const el = elementsRef.current.get(idx);
      const p = wordProgress(words[idx], t).toFixed(3);
      if (el && el.style.getPropertyValue("--p") !== p) el.style.setProperty("--p", p);
    }

    if (kineticStyle === "edit" && !reduceMotion) {
      const cam = camRef.current;
      const back = backRef.current;
      const mid = midRef.current;
      const fore = foreRef.current;
      if (!cam || !back || !mid || !fore) return;
      const c = cameraAt(track, t);
      let scale = c.scale;
      const b = beat.current;
      const ms = performance.now();
      // Rap: every kick hits, and harder in the loud parts (choruses, drops).
      const rap = mood === "hiphop";
      const hit = reduceMotion ? null : cameraHit(ms, b.kicks, { everyKick: rap });
      const loud = rap ? 0.7 + 0.6 * Math.max(0, Math.min(1, b.bassSmooth)) : 1;
      let camX = c.x * 4;
      let camY = c.y;
      if (hit) {
        scale += hit.zoom * amount * loud;
        const w = window.innerWidth || 1;
        const h = window.innerHeight || 1;
        const vmin = Math.min(w, h);
        camX += (hit.dx * amount * loud * vmin) / w;
        camY += (hit.dy * amount * loud * vmin) / h;
      }
      // No live beat (beat sync off, or nothing heard lately): the words themselves hit the camera.
      if (!b.live && ms - b.lastFrameAt >= 1500) scale += 0.03 * wordHit(track, t) * amount;
      const last = lastCam.current;
      if (
        Math.abs(c.x - last.x) < 0.0005 &&
        Math.abs(c.y - last.y) < 0.0005 &&
        Math.abs(c.roll - last.roll) < 0.001 &&
        Math.abs(scale - last.scale) < 0.0002 &&
        Math.abs(camX - last.camX) < 0.001 &&
        Math.abs(camY - last.camY) < 0.001
      ) return;
      last.x = c.x;
      last.y = c.y;
      last.roll = c.roll;
      last.scale = scale;
      last.camX = camX;
      last.camY = camY;
      // The layers counter-move inside the camera, so each ends up at its own depth.
      cam.style.transform = `translate3d(${camX.toFixed(3)}vw, ${camY.toFixed(3)}vh, 0) rotateY(${c.tilt.toFixed(3)}deg) rotateZ(${c.roll.toFixed(3)}deg) scale(${scale.toFixed(4)})`;
      back.style.transform = `translate3d(${(-c.x * 3).toFixed(3)}vw,0,0)`;
      mid.style.transform = `translate3d(${(-c.x * 1.6).toFixed(3)}vw,0,0)`;
      fore.style.transform = `translate3d(${(c.x * 2.4).toFixed(3)}vw,0,0)`;
    }
  }, [amount, beat, cube, kineticStyle, mood, now, reduceMotion, track, words]);

  // These two run before the frame loop's first draw.
  useEffect(() => {
    viewRef.current = VIEW_START;
    fadingIdx.current = -1;
    setView(VIEW_START);
  }, [words]);

  useEffect(() => {
    lastCam.current = { x: NaN, y: NaN, roll: NaN, scale: NaN, camX: NaN, camY: NaN };
    if (reduceMotion || kineticStyle !== "edit") {
      for (const ref of [camRef, backRef, midRef, foreRef]) {
        if (ref.current) ref.current.style.transform = "";
      }
    }
  }, [reduceMotion, kineticStyle]);

  useFrameLoop(draw, isPlaying && kineticStyle !== "dust");

  useEffect(() => {
    if (!isPlaying) draw();
  }, [draw, isPlaying, position]);

  useEffect(() => {
    draw();
  }, [view.active, draw]);

  return (
    <div
      ref={rootRef}
      className={`kl-root kl-${kineticStyle}${reduceMotion ? " is-still" : ""}`}
      aria-live="off"
      style={
        {
          "--kl-accent": accent,
          "--kl-font": preset.font,
          "--kl-hero-font": heroFont?.font,
          "--kl-hero-case": heroFont ? (heroFont.upper ? "uppercase" : "none") : undefined,
        } as CSSProperties
      }
    >
      {kineticStyle === "edit" ? (
        <EditView words={words} track={track} view={view} preset={preset} mood={mood} register={register} camRef={camRef} backRef={backRef} midRef={midRef} frontRef={frontRef} foreRef={foreRef} />
      ) : kineticStyle === "lens" ? (
        <FisheyeLyrics words={words} now={lensNow} isPlaying={isPlaying} reduceMotion={reduceMotion} preset={preset} accent={accent} amount={amount} />
      ) : kineticStyle === "dust" ? (
        <DustLyrics words={words} now={dustNow} isPlaying={isPlaying} reduceMotion={reduceMotion} preset={preset} accent={accent} amount={amount} lineMode={lineMode} beat={beat} />
      ) : kineticStyle === "fade" ? (
        <FadeView words={words} track={track} active={view.active} />
      ) : kineticStyle === "cascade" ? (
        <CascadeView words={words} cube={cube} active={view.active} face={view.face} jump={view.jump} />
      ) : (
        <TypewriterView words={words} active={view.active} register={register} />
      )}
      <Interlude words={words} now={now} isPlaying={isPlaying} title={title} artist={artist} preset={preset} />
    </div>
  );
}

type LayerRef = RefObject<HTMLDivElement | null>;

interface EditViewProps {
  words: KineticWord[];
  track: MotionTrack;
  view: KineticView;
  preset: MoodPreset;
  mood: Mood;
  register: (i: number, el: HTMLElement | null) => void;
  camRef: LayerRef;
  backRef: LayerRef;
  midRef: LayerRef;
  frontRef: LayerRef;
  foreRef: LayerRef;
}

function EditView({ words, track, view, preset, mood, register, camRef, backRef, midRef, frontRef, foreRef }: EditViewProps) {
  const ci = view.active >= 0 && view.active < track.n ? track.cardOf[view.active] : -1;
  const card = ci >= 0 ? track.cards[ci] : null;
  const ghostText = card ? words[card.ghost].text : "";
  // The card that was just cut stays mounted for its short exit (.kl-card.is-out). Not after a
  // seek, and not after a break, where it has already faded away.
  const prev = card && ci > 0 ? track.cards[ci - 1] : null;
  const leaving = prev !== null && card !== null && !view.jump && words[card.from].start - words[prev.to].end < BREAK_MIN_S ? prev : null;

  return (
    <div
      className={`kl-edit${view.idle ? " is-idle" : ""}`}
      data-mood={mood}
      data-texture={preset.texture}
      style={
        {
          fontFamily: preset.font,
          "--kl-weight": preset.weight,
          "--kl-heavy": preset.heavy,
          "--kl-italic": preset.italic ? "italic" : "normal",
          "--kl-case": preset.upper ? "uppercase" : "none",
          "--kl-track": preset.tracking,
        } as CSSProperties
      }
    >
      <div className="kl-cam" ref={camRef}>
        <div className="kl-back" ref={backRef}>
          {preset.texture === "halftone" && <div className="kl-texture" aria-hidden />}
          {card && (
            <span
              key={ci}
              className={`kl-ghost${isIndic(ghostText) ? " is-indic" : ""}`}
              aria-hidden
              data-align={2 - card.align}
              style={{ "--ch": glyphUnits(ghostText) } as CSSProperties}
            >
              {ghostText}
            </span>
          )}
        </div>
        <div className="kl-mid" ref={midRef} aria-hidden>
          {card && <Card key={ci} card={card} words={words} track={track} view={view} echo />}
        </div>
        <div className="kl-front" ref={frontRef}>
          {leaving && (
            <Card key={ci - 1} card={leaving} words={words} track={track} view={{ active: leaving.to + 1, jump: true, idle: false, face: -1 }} out />
          )}
          {card && <Card key={ci} card={card} words={words} track={track} view={view} register={register} />}
        </div>
        <div className="kl-fore" ref={foreRef} aria-hidden />
      </div>
    </div>
  );
}

interface CardProps {
  card: MotionCard;
  words: KineticWord[];
  track: MotionTrack;
  view: KineticView;
  echo?: boolean; // the outline copy on the mid layer
  out?: boolean; // the card that was just cut, playing its exit
  register?: (i: number, el: HTMLElement | null) => void; // front card: the sung word, for the fill
}

/** One group of words on screen. A new card replaces the old one outright: the hard cut. */
function Card({ card, words, track, view, echo = false, out = false, register }: CardProps) {
  const active = view.active;
  const animate = !echo && !view.jump;
  // Decided once per card (it remounts per card), so a seek into a card never whips it later.
  const [whip] = useState(() => !echo && !view.jump && card.whip);
  // A leaving card that was never on screen as the current card (it mounted already out) has
  // nothing to exit from, so it draws nothing.
  const [bornOut] = useState(out);
  if (out && bornOut) return null;
  return (
    <div
      className={`kl-card${echo ? " kl-echo" : ""}${card.tilt ? " is-tilt" : ""}${whip ? " is-whip" : ""}${out ? " is-out" : ""}`}
      data-layout={card.layout}
      data-align={card.align}
      data-shift={card.shift}
      style={{ "--dir": track.motion[card.from].dir } as CSSProperties}
    >
      {card.rows.map((row, k) => (
        <div
          key={row.from}
          className="kl-row"
          data-tier={row.tier}
          data-heavy={row.heavy || undefined}
          data-side={card.layout === "split" ? (k < card.rows.length / 2 ? 0 : 2) : undefined}
          style={{ "--ch": row.chars, "--k": k, "--n": card.rows.length } as CSSProperties}
        >
          {words.slice(row.from, row.to + 1).map((word, wi) => {
            const i = row.from + wi;
            const m = track.motion[i];
            const entering = animate && i === active;
            // The hero keeps its swell until the card is cut; after a seek it is simply set.
            const held = i === card.hero && i <= active && m.hold > 0;
            const hold = !held ? undefined : !view.jump && i === active ? "run" : "set";
            return (
              <span
                key={i}
                className={`kl-w${i <= active ? " is-on" : ""}${i < active ? " is-past" : ""}${i === card.hero ? " is-hero" : ""}${isIndic(word.text) ? " is-indic" : ""}`}
                data-in={entering ? m.entrance : undefined}
                data-hold={hold}
                style={i === active ? ({ "--dur": `${m.dur}s`, "--dir": m.dir, "--hold": `${m.hold}s` } as CSSProperties) : undefined}
              >
                {i === card.hero && !echo && <i className="kl-bar" />}
                <span className="kl-w-in" ref={register && i === active ? (el) => register(i, el) : undefined}>
                  {word.text}
                </span>
              </span>
            );
          })}
        </div>
      ))}
    </div>
  );
}

interface TypewriterViewProps {
  words: KineticWord[];
  active: number;
  register: (i: number, el: HTMLElement | null) => void;
}

function TypewriterView({ words, active, register }: TypewriterViewProps) {
  if (active < 0 || active >= words.length) {
    return (
      <div className="kl-type">
        <p className="kl-type-line">
          <span className="kl-cursor" aria-hidden="true" />
        </p>
      </div>
    );
  }

  const currentWord = words[active];
  const line = currentWord.line;
  const lineWords = words.filter((w) => w.line === line);
  const indic = lineWords.some((w) => isIndic(w.text));

  let prevLine: KineticWord[] | null = null;
  for (let i = active - 1; i >= 0; i--) {
    if (words[i].line < line) {
      const prevLineNum = words[i].line;
      prevLine = words.filter((w) => w.line === prevLineNum);
      break;
    }
  }

  const activeInLine = lineWords.indexOf(currentWord);
  const pastWords = activeInLine > 0 ? lineWords.slice(0, activeInLine) : [];

  return (
    <div className="kl-type">
      {prevLine && (
        <p className={`kl-type-prev${prevLine.some((w) => isIndic(w.text)) ? " is-indic" : ""}`}>
          {prevLine.map((w) => w.text).join(" ")}
        </p>
      )}
      <p className={`kl-type-line${indic ? " is-indic" : ""}`} key={line}>
        {pastWords.map((w, idx) => (
          <Fragment key={idx}>
            <span className="kl-type-word">{w.text}</span>{" "}
          </Fragment>
        ))}
        <span key={active} ref={(el) => register(active, el)} className="kl-type-word is-active" />
        <span className="kl-cursor" aria-hidden="true" />
      </p>
    </div>
  );
}
