import type { KineticWord } from "./kineticWords";

// Pure maths for the "Dust" lyrics style: words built from particles that
// fly in, hold, then lift away as dust over a calm field of album-colour dust.
// The WebGL view lives in src/immersive/DustLyrics.tsx. Its shaders copy the
// formulas below (and read these constants), so keep the two in step.

export const DUST = {
  STEP: 2.2, // sampling grid, device px
  WORD_CAP: 9000, // particles per word
  GROUP_CAP: 12000, // per group; two groups on screen keep the total at 24,000
  THRESHOLD: 128, // mask alpha that counts as "inside a letter"

  // Arrival
  DELAY_MAX: 0.14, // s
  DUR_MIN: 0.3,
  DUR_MAX: 0.42,
  SIZE_MIN: 1.0, // CSS px
  SIZE_MAX: 1.6,
  SCATTER_MIN: 0.25, // start distance, x screen width
  SCATTER_MAX: 0.55,
  SCATTER_SQUASH: 0.75, // flatter vertically
  SCATTER_DROP: 0.3, // x distance: starts sit a little lower
  OVERSHOOT: 1.25,
  FADE_IN: 0.4, // share of the flight spent fading in

  // Fast lyrics
  // Fast lyrics: timing scales with the gap to the next word, so nothing lags the singing.
  FLIGHT_SHARE: 0.55, // the slowest particle lands within this share of the gap
  MIN_SCALE: 0.2, // flights never shrink below this
  READ_BY: 0.42, // crisp text starts by this long after the onset (slow words)
  READ_SHARE: 0.7, // ...and within this share of the gap
  READ_BY_MIN: 0.1,
  SHARE_GAP: 0.5, // words closer than this get fewer particles (cheaper, crisper)
  SHARE_MIN: 0.4,

  // Crisp text
  CROSSFADE: 0.18, // particles -> crisp text
  UNFADE: 0.12, // crisp text -> particles before the lift

  // Dissolve
  LIFT: 1.6, // s
  LAG_MAX: 0.2, // per-particle start offset, edges first
  RISE_MIN: 60, // px/s
  RISE_MAX: 140,
  RISE_ACCEL: 0.5, // 1/s: speed grows gently
  SWIRL: 36, // px, at the end of the lift
  SHRINK: 0.4, // size falls to 60%

  // Line end
  GAP_S: 2.5, // a pause this long after a line dissolves it
  GAP_HOLD: 0.3, // s after the last word ends
  GAP_MIN_SHOW: 1.2, // s after its onset, at least

  // Field
  FIELD_N: 5000,
  FIELD_MIN: 1200,
  FIELD_MAX: 7000,
  FIELD_REF_AREA: 1600 * 900, // CSS px² that gets FIELD_N points
  FIELD_ALPHA_MIN: 0.18,
  FIELD_ALPHA_MAX: 0.55,
  FIELD_SIZE_MIN: 0.6,
  FIELD_SIZE_MAX: 1.8,
  DRIFT_P_MIN: 20, // s
  DRIFT_P_MAX: 40,
  DRIFT_A_MIN: 6, // px
  DRIFT_A_MAX: 14,

  // Ripples
  RIPPLE_SPEED: 700, // px/s
  RIPPLE_PUSH: 18, // px, at amount 1
  RIPPLE_WIDTH: 60, // px
  RIPPLE_LIFE: 1.2, // s
  RIPPLE_GAP: 1 / 3, // at most three ripples a second
  RIPPLES: 4,

  // Held-note well
  WELL_MIN: 0.6, // s: shorter words make no well
  WELL_RADIUS: 0.45, // x min(w, h)
  WELL_PULL: 20, // px
  WELL_SPIN: 0.25, // rad per held second, at the centre
  WELL_HOLD_MAX: 4, // s
  WELL_IN: 0.3,
  WELL_OUT: 0.6,

  // Mouse
  MOUSE_RADIUS: 140, // px
  MOUSE_PUSH: 24,
  MOUSE_IDLE: 2, // s without moving before it fades
} as const;

export const TAU = Math.PI * 2;

/** Floats per particle in the vertex buffer. */
export const PARTICLE_STRIDE = 9;
/** Floats per field point in the vertex buffer. */
export const FIELD_STRIDE = 8;

export interface Vec {
  x: number;
  y: number;
}

/** One particle, in CSS px and seconds. */
export interface DustParticle {
  tx: number; // target
  ty: number;
  sx: number; // start
  sy: number;
  delay: number;
  dur: number;
  lag: number; // dissolve start offset
  seed: number; // 0..1
  size: number;
}

/** A ripple source: onset time and centre. */
export interface Onset {
  t: number;
  x: number;
  y: number;
}

const clamp01 = (v: number) => Math.min(1, Math.max(0, v));
const smoothstep = (v: number) => {
  const x = clamp01(v);
  return x * x * (3 - 2 * x);
};
const fract = (v: number) => v - Math.floor(v);

/** Small seeded generator (mulberry32): the same seed always gives the same numbers. */
export function rng(seed: number): () => number {
  let s = seed >>> 0;
  return () => {
    s = (s + 0x6d2b79f5) >>> 0;
    let x = s;
    x = Math.imul(x ^ (x >>> 15), x | 1);
    x ^= x + Math.imul(x ^ (x >>> 7), x | 61);
    return ((x ^ (x >>> 14)) >>> 0) / 4294967296;
  };
}

/** Two extra randoms from a particle's seed, the way the shader derives them. */
export const hashA = (seed: number) => fract(seed * 7.13 + 0.31);
export const hashB = (seed: number) => fract(seed * 13.7 + 0.71);

/** Ease out with an overshoot of strength `s`; 0 at 0 and exactly 1 at 1. */
export function easeOutBack(x: number, s: number): number {
  const y = x - 1;
  return 1 + (s + 1) * y * y * y + s * y * y;
}

/**
 * A particle's flight in. `t` is seconds since the word's onset; `scale`
 * shortens delay and duration for fast lyrics.
 */
export function arrival(p: DustParticle, t: number, scale = 1): { x: number; y: number; a: number } {
  const k = clamp01((t - p.delay * scale) / (p.dur * scale));
  const e = easeOutBack(k, DUST.OVERSHOOT);
  // Written as a mix so k = 1 lands exactly on the target.
  return { x: p.sx * (1 - e) + p.tx * e, y: p.sy * (1 - e) + p.ty * e, a: clamp01(k / DUST.FADE_IN) };
}

/**
 * A landed particle lifting away as dust. `start` is when the lift began
 * (after the crisp text has faded back to particles), in the same clock as `t`.
 * Returns the position, opacity and size multiplier.
 */
export function dissolve(p: DustParticle, t: number, start: number): { x: number; y: number; a: number; size: number } {
  const u = Math.max(0, t - start - p.lag);
  const s = Math.min(1, u / DUST.LIFT);
  const h1 = hashA(p.seed);
  const h2 = hashB(p.seed);
  // Upward drift that speeds up gently.
  const rise = (DUST.RISE_MIN + (DUST.RISE_MAX - DUST.RISE_MIN) * h1) * u * (1 + DUST.RISE_ACCEL * u);
  // Curl-like swirl from layered sines of position and time, growing with time.
  const amp = DUST.SWIRL * s * Math.sqrt(s);
  const dx = amp * (Math.sin(p.ty * 0.021 + u * 1.9 + h2 * TAU) + 0.5 * Math.sin(p.ty * 0.047 - p.tx * 0.013 + u * 3.1));
  const dy = amp * 0.6 * (Math.cos(p.tx * 0.017 + u * 1.4 + h1 * TAU) + 0.5 * Math.cos(p.tx * 0.039 + u * 2.6));
  return { x: p.tx + dx, y: p.ty + dy - rise, a: 1 - smoothstep(s), size: 1 - DUST.SHRINK * s };
}

/**
 * Seconds from word `i`'s onset to the next word's (Infinity for the last word).
 * Rows of a whole line measure from the line's first row to the next line, so they
 * all share one calm flight instead of following the small row cascade.
 */
function onsetGap(words: KineticWord[], i: number): number {
  const w = words[i];
  if (w?.unit === "line") {
    let from = i;
    while (from > 0 && words[from - 1].line === w.line) from--;
    let j = i + 1;
    while (j < words.length && words[j].line === w.line) j++;
    return j < words.length ? Math.max(0, words[j].start - words[from].start) : Infinity;
  }
  const next = words[i + 1];
  return w && next ? Math.max(0, next.start - w.start) : Infinity;
}

/**
 * Delay and duration scale for word `i`, and when its crisp text must be showing: the whole
 * flight fits in FLIGHT_SHARE of the gap to the next word, so fast lines never fall behind.
 */
export function wordTiming(words: KineticWord[], i: number): { scale: number; readBy: number } {
  const gap = onsetGap(words, i);
  const flight = DUST.DELAY_MAX + DUST.DUR_MAX;
  const scale = Math.min(1, Math.max(DUST.MIN_SCALE, (DUST.FLIGHT_SHARE * gap) / flight));
  const readBy = Math.min(DUST.READ_BY, Math.max(DUST.READ_BY_MIN, DUST.READ_SHARE * gap));
  return { scale, readBy };
}

/** Share of the particle budget for word `i`: fast words get fewer (cheaper to build, crisper). */
export function particleShare(words: KineticWord[], i: number): number {
  return Math.min(1, Math.max(DUST.SHARE_MIN, onsetGap(words, i) / DUST.SHARE_GAP));
}

/**
 * When the group ending at word `j` dissolves on its own, because its line
 * ends before a long pause (or the song ends). Infinity otherwise: the next
 * group's onset dissolves it instead.
 */
export function gapDissolveAt(words: KineticWord[], j: number): number {
  const w = words[j];
  if (!w) return Infinity;
  const next = words[j + 1];
  if (!w.last && next) return Infinity;
  const gap = next ? next.start - w.end : Infinity;
  if (!(gap > DUST.GAP_S)) return Infinity;
  return Math.max(w.end + DUST.GAP_HOLD, w.start + DUST.GAP_MIN_SHOW);
}

/** Which word onsets send a ripple: never two within RIPPLE_GAP, so at most three a second. */
export function rippleFires(words: KineticWord[]): boolean[] {
  const out: boolean[] = [];
  let last = -Infinity;
  for (const w of words) {
    const fire = w.start - last >= DUST.RIPPLE_GAP;
    if (fire) last = w.start;
    out.push(fire);
  }
  return out;
}

/** Field push from the expanding rings of recent onsets, scaled by the motion amount. */
export function rippleOffset(point: Vec, onsets: Onset[], t: number, amount: number): Vec {
  const push = DUST.RIPPLE_PUSH * clamp01(amount);
  let x = 0;
  let y = 0;
  for (const o of onsets) {
    const age = t - o.t;
    if (age < 0 || age > DUST.RIPPLE_LIFE) continue;
    const dx = point.x - o.x;
    const dy = point.y - o.y;
    const r = Math.hypot(dx, dy);
    if (r < 1) continue;
    const band = (r - age * DUST.RIPPLE_SPEED) / DUST.RIPPLE_WIDTH;
    const fade = 1 - smoothstep(age / DUST.RIPPLE_LIFE);
    const k = push * Math.exp(-band * band) * fade;
    x += (dx / r) * k;
    y += (dy / r) * k;
  }
  return { x, y };
}

/** How strongly a held word bends the field: eases in over WELL_IN, out over WELL_OUT after it ends. */
export function wellEnvelope(w: KineticWord, t: number): { held: number; strength: number } {
  if (w.end - w.start <= DUST.WELL_MIN || t < w.start) return { held: 0, strength: 0 };
  const held = Math.min(t, w.end) - w.start;
  const fadeIn = smoothstep((t - w.start) / DUST.WELL_IN);
  const fadeOut = t > w.end ? 1 - smoothstep((t - w.end) / DUST.WELL_OUT) : 1;
  return { held, strength: fadeIn * fadeOut };
}

/**
 * Field offset around a held note: points within `radius` turn slowly around
 * the centre (more the longer it is held) and are drawn in a little.
 */
export function wellOffset(point: Vec, centre: Vec, held: number, strength: number, radius: number): Vec {
  const dx = point.x - centre.x;
  const dy = point.y - centre.y;
  const r = Math.hypot(dx, dy);
  if (!(strength > 0) || r >= radius || r < 0.5) return { x: 0, y: 0 };
  const f = smoothstep(1 - r / radius);
  const ang = DUST.WELL_SPIN * Math.min(held, DUST.WELL_HOLD_MAX) * f * strength;
  const c = Math.cos(ang);
  const s = Math.sin(ang);
  const pull = Math.min(DUST.WELL_PULL * f * strength, r * 0.5);
  const k = 1 - pull / r;
  return { x: (dx * c - dy * s) * k - dx, y: (dx * s + dy * c) * k - dy };
}

/** Field push away from the cursor; `strength` fades it out when the cursor rests. */
export function mouseOffset(point: Vec, mouse: Vec, strength: number): Vec {
  const dx = point.x - mouse.x;
  const dy = point.y - mouse.y;
  const r = Math.hypot(dx, dy);
  if (!(strength > 0) || r >= DUST.MOUSE_RADIUS || r < 0.5) return { x: 0, y: 0 };
  const f = 1 - r / DUST.MOUSE_RADIUS;
  const k = DUST.MOUSE_PUSH * strength * f * f;
  return { x: (dx / r) * k, y: (dy / r) * k };
}

/** Slow idle drift of a field point (h1..h3 are its seeds, 0..1). */
export function fieldDrift(h1: number, h2: number, h3: number, t: number): Vec {
  const P = DUST.DRIFT_P_MIN + (DUST.DRIFT_P_MAX - DUST.DRIFT_P_MIN) * h1;
  const A = DUST.DRIFT_A_MIN + (DUST.DRIFT_A_MAX - DUST.DRIFT_A_MIN) * h2;
  const ph = h3 * TAU;
  return {
    x: A * (0.7 * Math.sin((TAU * t) / P + ph) + 0.3 * Math.sin((TAU * t) / (P * 0.57) + ph * 1.7)),
    y: A * (0.7 * Math.cos((TAU * t) / (P * 1.21) + ph * 1.3) + 0.3 * Math.cos((TAU * t) / (P * 0.71) + ph * 2.3)),
  };
}

/** Field size for a view: about FIELD_N points on a 1600x900 view, scaled by area. */
export function fieldCount(w: number, h: number): number {
  const n = Math.round((DUST.FIELD_N * Math.max(0, w * h)) / DUST.FIELD_REF_AREA);
  return Math.min(DUST.FIELD_MAX, Math.max(DUST.FIELD_MIN, n));
}

/**
 * The field's vertex data: per point x, y (0..1 of the view), alpha, size,
 * colour index (0..2), then three seeds.
 */
export function buildField(n: number, seed: number): Float32Array {
  const r = rng(seed);
  const out = new Float32Array(n * FIELD_STRIDE);
  for (let i = 0; i < n; i++) {
    const o = i * FIELD_STRIDE;
    out[o] = r();
    out[o + 1] = r();
    out[o + 2] = DUST.FIELD_ALPHA_MIN + (DUST.FIELD_ALPHA_MAX - DUST.FIELD_ALPHA_MIN) * r();
    out[o + 3] = DUST.FIELD_SIZE_MIN + (DUST.FIELD_SIZE_MAX - DUST.FIELD_SIZE_MIN) * r();
    out[o + 4] = i % 3;
    out[o + 5] = r();
    out[o + 6] = r();
    out[o + 7] = r();
  }
  return out;
}

/**
 * Jittered-grid points inside a mask: one candidate per `step` cell, kept if
 * the mask is opaque there. `alpha` is either one byte per pixel or RGBA
 * (as from getImageData). Above `cap`, the grid is widened and then trimmed
 * by a seeded shuffle, so the result is always the same for a seed.
 * Returns x, y pairs in mask pixels.
 */
export function sampleMask(alpha: Uint8ClampedArray, w: number, h: number, step: number, seed: number, cap: number): Float32Array {
  if (!(cap > 0) || w <= 0 || h <= 0) return new Float32Array(0);
  const stride = alpha.length >= w * h * 4 ? 4 : 1;
  const off = stride === 4 ? 3 : 0;
  const grid = (st: number): number[] => {
    const r = rng(seed);
    const out: number[] = [];
    for (let gy = 0; gy * st < h; gy++) {
      for (let gx = 0; gx * st < w; gx++) {
        const x = (gx + r()) * st;
        const y = (gy + r()) * st;
        const xi = Math.floor(x);
        const yi = Math.floor(y);
        if (xi >= w || yi >= h) continue;
        if (alpha[(yi * w + xi) * stride + off] >= DUST.THRESHOLD) out.push(x, y);
      }
    }
    return out;
  };

  let st = Math.max(0.5, step);
  let pts = grid(st);
  for (let k = 0; k < 3 && pts.length / 2 > cap; k++) {
    st *= Math.sqrt(pts.length / 2 / cap) * 1.02;
    const wider = grid(st);
    // Too sparse now (tiny caps): trim the denser set instead.
    if (wider.length / 2 < cap) break;
    pts = wider;
  }
  const n = pts.length / 2;
  if (n <= cap) return Float32Array.from(pts);

  // Still too many: keep a seeded random `cap` of them.
  const r = rng(seed ^ 0x9e3779b9);
  const order = Array.from({ length: n }, (_, i) => i);
  for (let i = 0; i < cap; i++) {
    const j = i + Math.floor(r() * (n - i));
    const tmp = order[i];
    order[i] = order[j];
    order[j] = tmp;
  }
  const out = new Float32Array(cap * 2);
  for (let i = 0; i < cap; i++) {
    out[i * 2] = pts[order[i] * 2];
    out[i * 2 + 1] = pts[order[i] * 2 + 1];
  }
  return out;
}

/** Where a word's mask sits on screen, and its seed. */
export interface WordFrame {
  ox: number; // mask origin on screen, device px
  oy: number;
  scale: number; // device px per CSS px
  cx: number; // word centre and half size, CSS px
  cy: number;
  halfW: number;
  halfH: number;
  screenW: number; // CSS px
  seed: number;
}

/** Reads one particle back out of a vertex buffer built by makeParticles. */
export function particleAt(data: Float32Array, i: number): DustParticle {
  const o = i * PARTICLE_STRIDE;
  return {
    tx: data[o],
    ty: data[o + 1],
    sx: data[o + 2],
    sy: data[o + 3],
    delay: data[o + 4],
    dur: data[o + 5],
    lag: data[o + 6],
    seed: data[o + 7],
    size: data[o + 8],
  };
}

/**
 * Particle records for sampled mask points, as vertex data: target x, y,
 * start x, y, delay, duration, lag, seed, size. `land90` is when 90% of them
 * have landed, in seconds after the onset at timing scale 1.
 */
export function makeParticles(points: Float32Array, f: WordFrame): { data: Float32Array; count: number; land90: number } {
  const count = Math.floor(points.length / 2);
  const data = new Float32Array(count * PARTICLE_STRIDE);
  const lands = new Float32Array(count);
  const r = rng(f.seed ^ 0x5bd1e995);
  for (let i = 0; i < count; i++) {
    const tx = (f.ox + points[i * 2]) / f.scale;
    const ty = (f.oy + points[i * 2 + 1]) / f.scale;
    // Scatter from below and around.
    const ang = r() * TAU;
    const dist = f.screenW * (DUST.SCATTER_MIN + (DUST.SCATTER_MAX - DUST.SCATTER_MIN) * r());
    const sx = tx + Math.cos(ang) * dist;
    const sy = ty + Math.sin(ang) * dist * DUST.SCATTER_SQUASH + dist * DUST.SCATTER_DROP;
    const d = r();
    const delay = DUST.DELAY_MAX * d * d; // most leave early
    const dur = DUST.DUR_MIN + (DUST.DUR_MAX - DUST.DUR_MIN) * r();
    // Edge particles lift first, so the word crumbles from the outside in.
    const edge = clamp01(Math.max(Math.abs(tx - f.cx) / Math.max(1, f.halfW), Math.abs(ty - f.cy) / Math.max(1, f.halfH)));
    const lag = DUST.LAG_MAX * (0.7 * (1 - edge) + 0.3 * r());
    const seed = r();
    const size = DUST.SIZE_MIN + (DUST.SIZE_MAX - DUST.SIZE_MIN) * r();
    data.set([tx, ty, sx, sy, delay, dur, lag, seed, size], i * PARTICLE_STRIDE);
    lands[i] = delay + dur;
  }
  lands.sort();
  const land90 = count > 0 ? lands[Math.min(count - 1, Math.floor(count * 0.9))] : 0;
  return { data, count, land90 };
}
