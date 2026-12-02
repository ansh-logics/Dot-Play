import { useEffect, useLayoutEffect, useRef, useState, type CSSProperties } from "react";
import type { KineticWord } from "../lib/kineticWords";
import type { CardRow, MotionTrack } from "../lib/kineticMotion";
import { isIndic } from "../lib/songMood";
import { BREAK_MIN_S } from "../lib/interlude";
import "./CascadeLyrics.css";

/** A face's side, in vmin. */
const SIDE_VMIN = 58;
/** Degrees the line just sung is folded back from the sung one, about the edge they share. */
const FOLD = 68;
/** How far the viewer is from the faces, in face sides: smaller makes a folded face narrow more. */
const DEPTH = 2.4;
/** The empty margin inside a face, as a share of its side. */
const FACE_PAD = 0.03;
/** Largest font size per row tier, in vmin. */
const MAX_VMIN = { hero: 20, main: 10, small: 4.6 } as const;
/** A turn takes this share of the incoming line's length, within these limits (seconds). */
const TURN_SHARE = 0.22;
const TURN_MIN = 0.16;
const TURN_MAX = 0.5;

/** A way a face leaves the front: ax / ay are the signs of the turn about the x and y axes. */
interface Dir {
  ax: number;
  ay: number;
}

// Faces leave left, then up, then left, then up: the cube climbs like a staircase. A positive turn
// about y moves a face right; a positive turn about x moves it up. Two turns in a row are never
// the same or opposite ways, so a face's two shared edges (with the line before and the line
// after) meet at a corner.
const DIRS: Dir[] = [
  { ax: 0, ay: -1 },
  { ax: 1, ay: 0 },
];

/** The way a line's face leaves the front. */
const outOf = (line: number) => DIRS[((line % DIRS.length) + DIRS.length) % DIRS.length];

const turnBy = (dir: Dir, deg: number) => `rotateX(${dir.ax * deg}deg) rotateY(${dir.ay * deg}deg)`;

/** The way a face moves on screen when it leaves in `dir`: x to the right, y down. */
const stepOf = (dir: Dir) => ({ x: dir.ay, y: -dir.ax });

/**
 * The point a face twists about, as a transform origin: the middle of the edge on its `dir` side.
 * It is also the point the face narrows toward as it folds back.
 */
function edgeOf(dir: Dir): string {
  const { x, y } = stepOf(dir);
  return `${50 + 50 * x}% ${50 + 50 * y}%`;
}

interface CubeRow extends CardRow {
  hero: number; // the line's one hollow word (or -1)
}

/** One lyric line: one face of the cube. */
export interface CubeLine {
  from: number; // first word
  to: number; // last word
  start: number;
  end: number;
  rows: CubeRow[];
  turn: number; // seconds the turn that brings this line to the front takes: short for a fast line
}

export interface CubeTrack {
  lines: CubeLine[];
  lineOf: Int32Array; // per word: its line in `lines`
  lead: Float32Array; // per word: seconds before its sung onset that it starts to arrive (as Edit)
}

/** Groups the Edit style's cards into lyric lines (a card never crosses a line). */
export function buildCubeTrack(words: KineticWord[], track: MotionTrack): CubeTrack {
  const lines: CubeLine[] = [];
  const lineOf = new Int32Array(words.length);
  for (const card of track.cards) {
    const rows = card.rows.map((row) => ({ ...row, hero: card.hero }));
    const last = lines[lines.length - 1];
    if (last && words[last.from].line === words[card.from].line) {
      last.to = card.to;
      last.end = words[card.to].end;
      last.rows.push(...rows);
    } else {
      lines.push({ from: card.from, to: card.to, start: words[card.from].start, end: words[card.to].end, rows, turn: 0 });
    }
    for (let i = card.from; i <= card.to; i++) lineOf[i] = lines.length - 1;
  }
  for (const line of lines) {
    line.turn = clamp(TURN_SHARE * (line.end - line.start), TURN_MIN, TURN_MAX);
    // One hollow word per line: of the hero words its cards chose, the one with the strongest accent.
    let hero = -1;
    for (const row of line.rows) {
      if (row.hero >= 0 && (hero < 0 || track.accent[row.hero] > track.accent[hero])) hero = row.hero;
    }
    for (const row of line.rows) row.hero = hero;
  }
  return { lines, lineOf, lead: Float32Array.from(track.motion, (m) => m.lead) };
}

/**
 * The line whose face is at the front at time `t`, when word `active` is being sung (-1: none).
 * A line stays until it ends; the next one turns in just before its first word (as early as the
 * gap between the two allows), so it is flat when sung.
 */
export function cubeFaceAt(cube: CubeTrack, active: number, t: number): number {
  const cur = active >= 0 && active < cube.lineOf.length ? cube.lineOf[active] : -1;
  const next = cube.lines[cur + 1];
  if (!next) return cur;
  const gap = cur >= 0 ? Math.max(0, next.start - cube.lines[cur].end) : Infinity;
  return t >= next.start - Math.min(next.turn, gap) ? cur + 1 : cur;
}

// Shaped scripts join their letters, so splitting them into spans would break the shapes:
// their words arrive whole.
const SHAPED_SCRIPT =
  /[\p{Script=Arabic}\p{Script=Hebrew}\p{Script=Devanagari}\p{Script=Bengali}\p{Script=Gurmukhi}\p{Script=Gujarati}\p{Script=Oriya}\p{Script=Tamil}\p{Script=Telugu}\p{Script=Kannada}\p{Script=Malayalam}\p{Script=Sinhala}\p{Script=Thai}\p{Script=Lao}\p{Script=Tibetan}\p{Script=Myanmar}\p{Script=Khmer}]/u;

const graphemes =
  typeof Intl !== "undefined" && "Segmenter" in Intl ? new Intl.Segmenter(undefined, { granularity: "grapheme" }) : null;

/** Visible letters (grapheme clusters), so accents and emoji stay whole. */
function splitLetters(text: string): string[] {
  if (SHAPED_SCRIPT.test(text)) return [text];
  return graphemes ? Array.from(graphemes.segment(text), (s) => s.segment) : Array.from(text);
}

const clamp = (v: number, lo: number, hi: number) => Math.min(hi, Math.max(lo, v));

function useViewport(): { w: number; h: number } {
  const [size, setSize] = useState(() => ({ w: window.innerWidth || 1, h: window.innerHeight || 1 }));
  useEffect(() => {
    const onResize = () => setSize({ w: window.innerWidth || 1, h: window.innerHeight || 1 });
    window.addEventListener("resize", onResize);
    return () => window.removeEventListener("resize", onResize);
  }, []);
  return size;
}

/**
 * Cascade style: the lyric lines sit on the faces of a cube that is twisted line by line. The
 * line being sung faces the front and stays still for as long as it is sung, its words arriving
 * one by one (letters pop in one after another). The line just sung hangs beside it, folded back
 * about the edge the two share and a little out of focus, with both texts set against that edge
 * and lined up along it, so they read as joined. At the next line the pair twists about that edge: the new line swings
 * to the front and the old one folds away. A fast line twists in fast. Faces leave left and
 * up in turn, so the cube climbs. The hero word is hollow, with a small handwritten copy beside it.
 */
export function CascadeView({ words, cube, active, face, jump }: { words: KineticWord[]; cube: CubeTrack; active: number; face: number; jump: boolean }) {
  const view = useViewport();
  // A line reached by a seek has no line before it to twist from, for as long as it is shown.
  const [seeked, setSeeked] = useState(-1);
  const li = face >= 0 && face < cube.lines.length ? face : -1;
  if (jump && li >= 0 && seeked !== li) setSeeked(li);
  if (li < 0) return <div className="kl-cascade" />;

  const line = cube.lines[li];
  // The line before hangs on the side; not after a seek, and not after a break (it has faded away
  // by then). The one before that fades out as it folds further back.
  const joined = (k: number) => k > 0 && cube.lines[k].start - cube.lines[k - 1].end < BREAK_MIN_S;
  const prev = !jump && seeked !== li && joined(li) ? cube.lines[li - 1] : null;
  const gone = prev && seeked !== li - 1 && joined(li - 1) ? cube.lines[li - 2] : null;

  const side = (SIDE_VMIN * Math.min(view.w, view.h)) / 100;
  const came = outOf(li - 1); // the way the line before left
  const step = stepOf(came);
  const depth = `perspective(${(side * DEPTH).toFixed(0)}px)`;
  // The line before, at rest: one side over, folded back about the shared edge.
  const hung = (dir: Dir) => {
    const { x, y } = stepOf(dir);
    return `${depth} translate(0px, 0px) ${turnBy(dir, FOLD)} translate(${(x * side).toFixed(1)}px, ${(y * side).toFixed(1)}px)`;
  };
  // The animations are named by the line's parity, so they start again at every line.
  const par = li % 2;

  // Every face is drawn on its own, with the viewer's distance inside its own transform. (A shared
  // 3D scene, with `perspective` on a parent and `preserve-3d`, came out flat in the app's WebKit.)
  // The sung face and the one before it twist about the same point, so they stay joined.
  return (
    <div className="kl-cascade">
      <div
        className="cc-cube"
        style={
          {
            "--s": `${side.toFixed(1)}px`,
            "--p": `${(side * DEPTH).toFixed(0)}px`,
            "--fold": `${FOLD}deg`,
            "--turn": `${line.turn.toFixed(2)}s`,
            "--cax": came.ax,
            "--cay": came.ay,
            "--ex": step.x,
            "--ey": step.y,
          } as CSSProperties
        }
      >
        {/* the line before the last one fades out where it hung */}
        {gone && <CubeFace key={li - 2} line={gone} li={li - 2} words={words} lead={cube.lead} active={gone.to + 1} jump side={side} state="gone" origin={edgeOf(outOf(li - 2))} transform={hung(outOf(li - 2))} />}
        {prev && <CubeFace key={li - 1} line={prev} li={li - 1} words={words} lead={cube.lead} active={prev.to + 1} jump side={side} state="side" twist={`cc-side-${par}`} origin={edgeOf(came)} transform={hung(came)} />}
        <CubeFace key={li} line={line} li={li} words={words} lead={cube.lead} active={active} jump={jump} side={side} state="front" twist={prev ? `cc-front-${par}` : undefined} origin={edgeOf(came)} transform={depth} />
      </div>
    </div>
  );
}

interface FaceProps {
  line: CubeLine;
  li: number; // the line's index: it sets which way the line leaves
  words: KineticWord[];
  lead: Float32Array; // per word, as CubeTrack.lead
  active: number;
  jump: boolean;
  side: number; // the face's side, in px
  state: "front" | "side" | "gone";
  twist?: string; // the animation class that twists this face in or away
  origin: string; // the point it twists about
  transform: string; // where it rests
}

const FLEX = { "-1": "flex-start", "1": "flex-end" } as const;

function CubeFace({ line, li, words, lead, active, jump, side, state, twist, origin, transform }: FaceProps) {
  const blockRef = useRef<HTMLDivElement | null>(null);
  const vmin = side / SIDE_VMIN;
  const sizes = line.rows.map((row) => Math.min(MAX_VMIN[row.tier] * vmin, (0.9 * side) / (row.chars * 0.56)));
  // A long line has many rows: shrink them all so the block fits the face.
  const tall = sizes.reduce((sum, size) => sum + size * 1.05, 0);
  const fit = Math.min(1, (0.88 * side) / tall);
  // While it is sung, a line's text sits in the top left corner of its face. When the line leaves,
  // the text slides along one axis to the edge it shares with the next line: to the right edge when
  // it leaves left, to the bottom edge when it leaves up. So the old and the new text always meet
  // at the shared edge and line up along it (both at the top, or both at the left).
  const out = stepOf(outOf(li));
  const left = state !== "front";
  const x = left && out.x !== 0 ? 1 : -1;
  const y = left && out.y !== 0 ? 1 : -1;

  // The slide starts where the text sat while it was sung: back by the room left on that axis.
  useLayoutEffect(() => {
    const block = blockRef.current;
    if (!block || state !== "side") return;
    const room = side * (1 - 2 * FACE_PAD);
    block.style.setProperty("--mx", `${out.x !== 0 ? -(room - block.offsetWidth) : 0}px`);
    block.style.setProperty("--my", `${out.y !== 0 ? -(room - block.offsetHeight) : 0}px`);
  }, [state, side, out.x, out.y]);

  return (
    <div
      className={`cc-face is-${state}${twist ? ` ${twist}` : ""}`}
      style={{ alignItems: FLEX[x], justifyContent: FLEX[y], padding: `${FACE_PAD * side}px`, transformOrigin: origin, transform }}
    >
      <div ref={blockRef} className="cc-block">
        {line.rows.map((row, r) => (
          <div
            key={row.from}
            className={`cc-row${row.from > active ? " is-future" : ""}`}
            data-tier={row.tier}
            data-heavy={row.heavy || undefined}
            style={{ fontSize: `${(sizes[r] * fit).toFixed(1)}px` }}
          >
            {words.slice(row.from, row.to + 1).map((word, k) => {
              const i = row.from + k;
              return <CascadeWord key={i} word={word} i={i} active={active} jump={jump} hero={i === row.hero} lead={lead[i]} />;
            })}
          </div>
        ))}
      </div>
    </div>
  );
}

/** Seconds after the sung onset by which a word's last letter has started to pop in. */
const LETTERS_LATE = 0.05;

function CascadeWord({ word, i, active, jump, hero, lead }: { word: KineticWord; i: number; active: number; jump: boolean; hero: boolean; lead: number }) {
  const indic = isIndic(word.text);
  const state = i < active || (i === active && jump) ? "is-past" : i === active ? "is-on" : "is-future";
  const cls = `cc-w ${state}${hero ? " is-hero" : ""}${indic ? " is-indic" : ""}`;
  const echo = hero && !indic && state !== "is-future" ? <span className="cc-echo" aria-hidden>{word.text}</span> : null;

  if (state !== "is-on") {
    return (
      <span className={cls}>
        {word.text}
        {echo}
      </span>
    );
  }

  // The word starts `lead` before it is sung (as Edit's words do). Its letters pop in across that
  // lead and a moment more, so the whole word is there as it is sung, not partway through it.
  const letters = splitLetters(word.text);
  const step = clamp((lead + LETTERS_LATE) / letters.length, 0.006, 0.035);
  return (
    <span className={cls}>
      {letters.map((ch, k) => (
        <span key={k} className="cc-l" style={{ "--d": `${(k * step).toFixed(3)}s` } as CSSProperties}>
          {ch}
        </span>
      ))}
      {echo}
    </span>
  );
}
