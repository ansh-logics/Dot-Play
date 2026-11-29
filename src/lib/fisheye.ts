import type { KineticWord } from "./kineticWords";

// Pure maths for the "Lens" (fisheye) lyrics style. The WebGL view lives in
// src/immersive/FisheyeLyrics.tsx and only reads from here.

export const LENS = {
  RADIUS: 0.42, // x min(viewport w, h)
  SOFT: 0.15, // soft edge, x radius
  STRENGTH: 0.32, // centre magnification 1 / (1 - s), about 1.47x
  BARREL: 0.04,
  FRINGE_PX: 1.5,
  VIGNETTE: 0.25,
  SPRING_OMEGA: 9,
  MAX_LINES_PER_S: 2.5,
  BREATH: 0.06,
  BREATH_TAU: 0.16,
  IDLE_GAP: 2.5,
  IDLE_STRENGTH: 0.18,
  IDLE_FLOAT: 0.03,
  IDLE_PERIOD: 6,
  REDUCED_STRENGTH: 0.1,
} as const;

const MAX_STRENGTH = 0.5;
const BREATH_ATTACK = 0.03; // seconds; keeps the onset from stepping
const BREATH_LOOKBACK = 4; // earlier words whose breath still fades out
const IDLE_EDGE = 0.4;

export interface LensLine {
  line: number;
  from: number; // word indexes, inclusive
  to: number;
  text: string;
}

/** One entry per lyric line, in order. */
export function lensLines(words: KineticWord[]): LensLine[] {
  const lines: LensLine[] = [];
  let parts: string[] = [];
  for (let i = 0; i < words.length; i++) {
    const w = words[i];
    const prev = lines[lines.length - 1];
    if (prev && prev.line === w.line && prev.to === i - 1) {
      prev.to = i;
      parts.push(w.text);
      prev.text = parts.join(" ");
    } else {
      parts = [w.text];
      lines.push({ line: w.line, from: i, to: i, text: w.text });
    }
  }
  return lines;
}

/** Index into `lines` of the line holding a word; -1 before the first word. */
export function lineIndexAt(lines: LensLine[], wordIndex: number): number {
  if (wordIndex < 0 || lines.length === 0) return -1;
  let lo = 0;
  let hi = lines.length - 1;
  if (wordIndex >= lines[hi].from) return hi;
  while (lo < hi) {
    const mid = (lo + hi + 1) >> 1;
    if (lines[mid].from <= wordIndex) lo = mid;
    else hi = mid - 1;
  }
  return lo;
}

/**
 * Inverse lens mapping as a function of distance from the centre: a screen
 * point at d samples the source at the returned distance. 1 at the rim,
 * 1 / (1 - s) magnification at the centre.
 */
export function lensSample(d: number, R: number, s: number): number {
  if (R <= 0 || d >= R) return d;
  return d * (1 - s * (1 - (d * d) / (R * R)));
}

export interface Spring {
  pos: number;
  vel: number;
}

/** Critically damped spring step (exact solution, so any dt is stable). */
export function stepSpring(
  state: Spring,
  target: number,
  dt: number,
  omega: number = LENS.SPRING_OMEGA,
  maxSpeed: number = LENS.MAX_LINES_PER_S,
): Spring {
  if (!(dt > 0) || !Number.isFinite(dt)) return { pos: state.pos, vel: state.vel };
  const x0 = state.pos - target;
  const v0 = state.vel;
  const k = v0 + omega * x0;
  const e = Math.exp(-omega * dt);
  let x = (x0 + k * dt) * e;
  let vel = (v0 - omega * k * dt) * e;

  // Cap scroll speed: limit both the move this step and the carried velocity.
  const maxMove = maxSpeed * dt;
  if (Math.abs(x - x0) > maxMove) x = x0 + Math.sign(x - x0) * maxMove;
  if (Math.abs(vel) > maxSpeed) vel = Math.sign(vel) * maxSpeed;
  // Never cross the target.
  if (x0 !== 0 && Math.sign(x) === -Math.sign(x0)) {
    x = 0;
    vel = 0;
  }
  return { pos: target + x, vel };
}

/** Local words per second from onsets in i-4..i+4 (2 when unknown). */
export function wordsPerSecond(words: KineticWord[], i: number): number {
  const n = words.length;
  if (n < 2 || i < 0 || i >= n) return 2;
  const lo = Math.max(0, i - 4);
  const hi = Math.min(n - 1, i + 4);
  const span = words[hi].start - words[lo].start;
  if (hi <= lo || !(span > 0)) return 2;
  return (hi - lo) / span;
}

const clamp = (v: number, lo: number, hi: number) => Math.min(hi, Math.max(lo, v));
const smooth = (v: number) => {
  const x = clamp(v, 0, 1);
  return x * x * (3 - 2 * x);
};

function breathAt(words: KineticWord[], j: number, t: number): number {
  const dt = t - words[j].start;
  if (!(dt >= 0)) return 0;
  const scale = clamp(1.5 / wordsPerSecond(words, j), 0.3, 1);
  const attack = Math.min(1, dt / BREATH_ATTACK);
  return LENS.BREATH * scale * attack * Math.exp(-dt / LENS.BREATH_TAU);
}

/** Lens strength `s` for the shader at time t. Always finite, in [0, 0.5]. */
export function lensStrength(
  words: KineticWord[],
  active: number,
  t: number,
  amount: number,
  reduced: boolean,
): number {
  if (reduced) return LENS.REDUCED_STRENGTH;
  const amt = Number.isFinite(amount) ? clamp(amount, 0, 1) : 1;
  const base = LENS.STRENGTH * (0.5 + 0.5 * amt);
  if (!Number.isFinite(t)) return base;
  const n = words.length;
  const act = active >= n ? n - 1 : active;

  // Breath: the active word plus the tails of a few before it, so the
  // hand-over between words never steps.
  let breath = 0;
  if (act >= 0) {
    for (let j = Math.max(0, act - BREATH_LOOKBACK); j <= act; j++) breath += breathAt(words, j, t);
  }

  // Idle: long gaps relax the lens and let it float.
  let idle = 0;
  if (n > 0) {
    // Before the first word the gap runs from 0; after the last it never ends.
    const gapStart = act >= 0 ? words[act].end : 0;
    const gapEnd = act + 1 < n ? words[act + 1].start : Infinity;
    if (gapEnd - gapStart > LENS.IDLE_GAP) {
      const easeIn = smooth((t - gapStart - IDLE_EDGE) / IDLE_EDGE);
      const easeOut = smooth((gapEnd - IDLE_EDGE - t) / IDLE_EDGE);
      idle = Math.min(easeIn, easeOut);
    }
  }
  const float = LENS.IDLE_FLOAT * Math.sin((2 * Math.PI * t) / LENS.IDLE_PERIOD);
  const s = base * (1 - idle) + (LENS.IDLE_STRENGTH + float) * idle + breath;
  return Number.isFinite(s) ? clamp(s, 0, MAX_STRENGTH) : base;
}
