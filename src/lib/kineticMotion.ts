import type { KineticWord } from "./kineticWords";

export type Entrance = "cut" | "slam" | "punch" | "rise" | "snap" | "soft" | "drop" | "zoom" | "skew" | "flip" | "stretch";
export type Align = 0 | 1 | 2; // left, centre, right
export type Layout = "stack" | "hero" | "ladder" | "stair" | "split" | "side";
export type CameraMove = "sway" | "push" | "pull" | "rise" | "dutch";

export interface CardRow {
  from: number;
  to: number;
  chars: number;
  tier: "hero" | "main" | "small";
  heavy: boolean;
}

export interface MotionCard {
  from: number; // word indexes, inclusive
  to: number;
  start: number; // seconds: first word start, last word end
  end: number;
  layout: Layout;
  move: CameraMove;
  align: Align;
  shift: 0 | 1 | 2; // vertical placement: up, middle, down
  tilt: boolean; // card sits rotated
  hero: number; // word index, or -1
  ghost: number; // word index shown as the back ghost (hero, else longest word)
  whip: boolean; // card-in whip plays
  rows: CardRow[];
}

export interface WordMotion {
  entrance: Entrance;
  dur: number;
  lead: number; // seconds before the onset that the entrance starts, so it lands on the onset
  dir: 1 | -1;
  hold: number; // seconds, 0 = none
}

export interface MotionTrack {
  n: number;
  start: Float64Array; // n
  gap: Float64Array; // n, raw onset gap to the next word
  energy: Float32Array; // n, 0..1
  half: Float32Array; // n, swing half-period in seconds at each word onset
  vel: Float64Array; // n + 1, phase speed (1 / half) at each onset; the last entry is the idle speed
  nudge: Float64Array; // n, extra phase eased in over the gap so a new line lands on a reversal
  phase: Float64Array; // n + 1, cumulative
  accent: Float32Array; // n, score
  cardOf: Int32Array; // n
  cards: MotionCard[];
  motion: WordMotion[]; // n
  amount: number;
}

export interface MotionOptions {
  amount?: number;
  entrances?: Entrance[];
  layouts?: Layout[]; // preferred card layouts, used whenever one fits
}

/** Tuning values, shared with the tests. All times are seconds. */
export const MOTION = {
  D_MIN: 0.12,
  D_MAX: 1.5,
  SIMUL: 0.03,
  EMA: 0.35,
  RATE_LO: 1.0,
  RATE_HI: 4.0,
  SWING_WORDS: 4,
  HALF_LO: 0.5,
  HALF_HI: 3.2,
  VEL_EASE: 0.4,
  RAMP: 0.75,
  IDLE_HALF: 4.0,
  AMP_SLOW: 1,
  AMP_FAST: 0.5,
  SNAP_EXP: 0.75,
  TILT_DEG: 3.5,
  PUSH: 0.05,
  KICK: 0.03,
  KICK_TAU: 0.09,
  CUT_HIT: 0.6,
  PAUSE_BREAK: 0.6,
  LAND: 0.45,
  LEAD_MIN: 0.03,
  LEAD_MAX: 0.12,
} as const;

const FILLERS = new Set(
  "the a an and or but i to of in on at it is my me you we so oh la na yeah uh im i'm ka ki ke ko se hai ho toh bhi".split(" "),
);

const clamp = (v: number, lo: number, hi: number) => Math.min(hi, Math.max(lo, v));
const lerp = (a: number, b: number, u: number) => a + (b - a) * u;

function smoothstep(a: number, b: number, v: number): number {
  const x = clamp((v - a) / (b - a), 0, 1);
  return x * x * (3 - 2 * x);
}

function median(values: number[]): number {
  if (values.length === 0) return 0;
  const sorted = [...values].sort((x, y) => x - y);
  const mid = sorted.length >> 1;
  return sorted.length % 2 ? sorted[mid] : (sorted[mid - 1] + sorted[mid]) / 2;
}

/** FNV-1a, so layouts vary without Math.random. */
export function hash32(i: number, text: string): number {
  let h = 0x811c9dc5 ^ i;
  for (let k = 0; k < text.length; k++) {
    h ^= text.charCodeAt(k);
    h = Math.imul(h, 0x01000193);
  }
  return h >>> 0;
}

export function letterCount(text: string): number {
  return (text.match(/[\p{L}\p{N}\p{M}]/gu) ?? []).length;
}

/** Small connecting words that should never be the big word on a card. */
export function isFiller(text: string): boolean {
  const bare = text.toLowerCase().replace(/[^\p{L}\p{N}\p{M}']/gu, "");
  return letterCount(bare) <= 2 || FILLERS.has(bare);
}

// Hangul, kana, CJK and full-width forms: glyphs about one em wide.
const WIDE = /[\u1100-\u11ff\u2e80-\ua4cf\uac00-\ud7af\uf900-\ufaff\ufe30-\ufe4f\uff00-\uff60\uffe0-\uffe6]/;

/** Row width in Latin-letter units, so wide scripts are sized to fit too. */
export function glyphUnits(text: string): number {
  let units = 0;
  for (const ch of text) units += WIDE.test(ch) ? 1.55 : 1;
  return units;
}

/**
 * Swing half-period for a local word interval: one swing every SWING_WORDS words.
 * A fixed multiple keeps the camera turning on word onsets and makes faster words always sway faster.
 */
export function swingHalf(interval: number): number {
  return clamp(MOTION.SWING_WORDS * interval, MOTION.HALF_LO, MOTION.HALF_HI);
}

/**
 * Phase covered `tau` seconds into a gap of `g` seconds, entering at speed v0 and leaving at v1.
 * Speed ramps in a straight line; a long gap eases down to the idle drift and back up.
 */
function sweep(v0: number, v1: number, g: number, tau: number): number {
  if (!(g > 0)) return 0;
  const s = clamp(tau, 0, g);
  if (g <= MOTION.D_MAX) return s * (v0 + ((v1 - v0) * s) / (2 * g));
  const r = MOTION.RAMP;
  const idle = 1 / MOTION.IDLE_HALF;
  if (s <= r) return s * (v0 + ((idle - v0) * s) / (2 * r));
  let p = (r * (v0 + idle)) / 2;
  if (s <= g - r) return p + (s - r) * idle;
  p += (g - 2 * r) * idle;
  const q = s - (g - r);
  return p + q * (idle + ((v1 - idle) * q) / (2 * r));
}

function buildRows(words: KineticWord[], from: number, to: number, hero: number, layout: Layout): CardRow[] {
  if (layout === "ladder" || layout === "stair") {
    const rows: CardRow[] = [];
    for (let i = from; i <= to; i++) {
      const isHero = i === hero;
      const filler = isFiller(words[i].text);
      const tier: "hero" | "main" | "small" = isHero ? "hero" : filler ? "small" : "main";
      const heavy = isHero ? true : tier === "main" && hash32(i, words[i].text) % 2 === 0;
      rows.push({
        from: i,
        to: i,
        chars: Math.max(1, glyphUnits(words[i].text)),
        tier,
        heavy,
      });
    }
    return rows;
  }

  const rows: CardRow[] = [];
  const maxPerRow = to - from + 1 <= 4 ? 2 : 3;
  const len = (i: number) => glyphUnits(words[i].text);

  const close = (a: number, b: number, chars: number) => {
    let allFiller = true;
    for (let i = a; i <= b; i++) if (!isFiller(words[i].text)) allFiller = false;
    const tier = layout === "hero" ? "small" : allFiller ? "small" : "main";
    rows.push({
      from: a,
      to: b,
      chars: Math.max(1, chars),
      tier,
      heavy: tier === "main" && hash32(a, words[a].text) % 2 === 0,
    });
  };

  let open = -1;
  let chars = 0;
  for (let i = from; i <= to; i++) {
    if (i === hero) {
      if (open >= 0) close(open, i - 1, chars);
      open = -1;
      rows.push({ from: i, to: i, chars: Math.max(1, len(i)), tier: "hero", heavy: true });
      continue;
    }
    if (open >= 0 && (i - open >= maxPerRow || chars + 1 + len(i) > 14)) {
      close(open, i - 1, chars);
      open = -1;
    }
    if (open < 0) {
      open = i;
      chars = len(i);
    } else {
      chars += 1 + len(i);
    }
  }
  if (open >= 0) close(open, to, chars);
  return rows;
}

/** Turns word timings into everything the edit view needs: tempo, camera phase, cards, entrances. */
export function buildMotionTrack(words: KineticWord[], options: MotionOptions = {}): MotionTrack {
  const n = words.length;
  const start = new Float64Array(n);
  const gap = new Float64Array(n);
  const energy = new Float32Array(n);
  const half = new Float32Array(n);
  const vel = new Float64Array(n + 1);
  const nudge = new Float64Array(n);
  const phase = new Float64Array(n + 1);
  const accent = new Float32Array(n);
  const cardOf = new Int32Array(n);
  const cards: MotionCard[] = [];
  const motion: WordMotion[] = [];
  const rawAmount = options.amount;
  const amount = typeof rawAmount === "number" && !Number.isNaN(rawAmount) ? clamp(rawAmount, 0, 1) : 1;
  if (n === 0) return { n, start, gap, energy, half, vel, nudge, phase, accent, cardOf, cards, motion, amount };

  // a. raw onset gaps
  for (let i = 0; i < n; i++) {
    start[i] = words[i].start;
    gap[i] = i + 1 < n ? words[i + 1].start - words[i].start : Math.max(words[i].end - words[i].start, 0.3);
  }

  // b. lines that were split evenly carry no real tempo
  const byLine = new Map<number, number[]>();
  for (let i = 0; i < n; i++) {
    const list = byLine.get(words[i].line);
    if (list) list.push(i);
    else byLine.set(words[i].line, [i]);
  }
  const synthetic = new Set<number>();
  for (const [line, idx] of byLine) {
    if (idx.length < 2) continue;
    const d0 = words[idx[0]].end - words[idx[0]].start;
    let even = true;
    for (let k = 0; k < idx.length && even; k++) {
      const w = words[idx[k]];
      if (Math.abs(w.end - w.start - d0) > 0.001) even = false;
      if (k + 1 < idx.length && Math.abs(words[idx[k + 1]].start - w.end) > 0.001) even = false;
    }
    if (even) synthetic.add(line);
  }

  // c + d. valid samples and the held interval
  const valid = new Uint8Array(n);
  const d = new Float64Array(n);
  for (let i = 0; i < n; i++) {
    valid[i] = !synthetic.has(words[i].line) && gap[i] >= MOTION.SIMUL && gap[i] <= MOTION.D_MAX ? 1 : 0;
    d[i] = valid[i] ? clamp(gap[i], MOTION.D_MIN, MOTION.D_MAX) : i > 0 ? d[i - 1] : 0.5;
  }

  // e. energy from a smoothed words-per-second rate
  let rate = 1 / d[0];
  for (let i = 0; i < n; i++) {
    if (i > 0) rate += MOTION.EMA * (1 / d[i] - rate);
    energy[i] = smoothstep(MOTION.RATE_LO, MOTION.RATE_HI, rate);
  }

  // f. swing speed from the local word interval (looks ahead so the camera anticipates),
  // eased in log space so the speed never steps
  const idle = 1 / MOTION.IDLE_HALF;
  let interval = 0.5;
  let logVel = 0;
  const window: number[] = [];
  for (let i = 0; i < n; i++) {
    window.length = 0;
    for (let k = Math.max(0, i - 3); k <= Math.min(n - 1, i + 4); k++) {
      if (valid[k]) window.push(gap[k]);
    }
    if (window.length >= 3) interval = median(window);
    const target = -Math.log(swingHalf(interval));
    if (i === 0) logVel = target;
    // words sung together share one speed
    else if (gap[i - 1] >= MOTION.SIMUL) logVel += MOTION.VEL_EASE * (target - logVel);
    vel[i] = Math.exp(logVel);
    half[i] = 1 / vel[i];
  }
  vel[n] = idle;

  // g. cumulative phase: speed ramps between onsets, long gaps drift at the idle rate
  for (let i = 0; i < n; i++) {
    let adv = sweep(vel[i], vel[i + 1], gap[i], gap[i]);
    if (i + 1 < n && words[i + 1].first && gap[i] >= 0.5) {
      // land the next line on a camera reversal when that costs little speed change
      const target = Math.round(phase[i] + adv - 0.5) + 0.5;
      const up = Math.min(0.5, 0.4 * adv);
      // the nudge is eased in as a bump of speed; this keeps the camera from backing up
      const slowest = Math.min(vel[i], vel[i + 1], gap[i] > MOTION.D_MAX ? idle : Infinity);
      const down = Math.min(up, 0.5 * slowest * gap[i]);
      nudge[i] = clamp(target - (phase[i] + adv), -down, up);
      adv += nudge[i];
    }
    phase[i + 1] = phase[i] + adv;
  }

  // j. accent score
  const songRef = median(words.map((w) => w.end - w.start));
  const lineRef = new Map<number, number>();
  for (const [line, idx] of byLine) {
    lineRef.set(line, idx.length < 3 ? songRef : median(idx.map((i) => words[i].end - words[i].start)));
  }
  for (let i = 0; i < n; i++) {
    const w = words[i];
    if (isFiller(w.text)) continue;
    const dur = w.end - w.start;
    const ref = lineRef.get(w.line) ?? songRef;
    let score = 0;
    if (dur >= 1.6 * ref && dur >= 0.45) score += 0.5;
    if (w.first) score += 0.3;
    if (w.last) score += 0.2;
    if (letterCount(w.text) >= 7) score += 0.15;
    if (i > 0 && gap[i - 1] > 1.5) score += 0.3;
    accent[i] = score;
  }
  const isAccent = (i: number) => accent[i] >= 0.5;

  // k + l. cards and their rows
  const recentLayouts: Layout[] = [];
  const recentMoves: CameraMove[] = [];
  let prevAlign: Align = 1;

  const closeCard = (from: number, to: number) => {
    let hero = -1;
    let ghost = from;
    for (let i = from; i <= to; i++) {
      if (isAccent(i)) {
        const better =
          hero < 0 ||
          accent[i] > accent[hero] ||
          (accent[i] === accent[hero] && words[i].end - words[i].start > words[hero].end - words[hero].start);
        if (better) hero = i;
      }
      if (letterCount(words[i].text) > letterCount(words[ghost].text)) ghost = i;
    }
    const h = hash32(from, words[from].text);
    const count = to - from + 1;

    // 1. Candidate layouts
    const candidates: Layout[] = ["stack"];
    if (hero >= 0 && count <= 3) candidates.push("hero");
    if (count >= 3 && count <= 5) candidates.push("ladder", "stair");
    if (count >= 4) candidates.push("split");
    if (hero >= 0 && count >= 3 && glyphUnits(words[hero].text) <= 10) candidates.push("side");

    const preferred = options.layouts && options.layouts.length > 0 ? options.layouts : null;
    let layout: Layout;
    if (hero >= 0 && count <= 2 && !recentLayouts.includes("hero") && (!preferred || preferred.includes("hero"))) {
      layout = "hero";
    } else {
      const pool = candidates.filter((c) => !recentLayouts.includes(c));
      let effective = pool.length > 0 ? pool : candidates;
      if (preferred) {
        // stay inside the mood's layouts, repeating one rather than leaving them
        const fresh = effective.filter((c) => preferred.includes(c));
        const any = candidates.filter((c) => preferred.includes(c));
        if (fresh.length > 0) effective = fresh;
        else if (any.length > 0) effective = any;
      }
      layout = effective[h % effective.length];
    }
    recentLayouts.push(layout);
    if (recentLayouts.length > 2) recentLayouts.shift();

    let align = ((prevAlign + 1 + (h % 2)) % 3) as Align;
    if (layout === "side" && align === 1) {
      align = ((h >>> 7) % 2 ? 0 : 2) as Align;
    }
    prevAlign = align;

    // 3. Camera move selection
    const e = energy[from];
    const moveCandidates: CameraMove[] =
      e < 0.35
        ? ["push", "pull", "rise", "sway"]
        : e < 0.7
          ? ["sway", "push", "pull", "dutch"]
          : ["sway", "dutch", "pull", "push"];

    const heroHeld = hero >= 0 && words[hero].end - words[hero].start >= 0.6;
    const lastMove = recentMoves.length > 0 ? recentMoves[recentMoves.length - 1] : null;
    let move: CameraMove;
    if ((layout === "hero" || heroHeld) && lastMove !== "push") {
      move = "push";
    } else {
      const pool = moveCandidates.filter((m) => m !== lastMove);
      const effective = pool.length > 0 ? pool : moveCandidates;
      move = effective[(h >>> 9) % effective.length];
    }
    recentMoves.push(move);
    if (recentMoves.length > 1) recentMoves.shift();

    for (let i = from; i <= to; i++) cardOf[i] = cards.length;
    cards.push({
      from,
      to,
      start: start[from],
      end: words[to].end,
      layout,
      move,
      align,
      shift: ((h >>> 3) % 3) as 0 | 1 | 2,
      tilt: hero >= 0 && (h >>> 5) % 4 === 0,
      hero,
      ghost: hero >= 0 ? hero : ghost,
      whip: energy[from] >= 0.3,
      rows: buildRows(words, from, to, hero, layout),
    });
  };
  const capFor = (i: number) => (energy[i] < 0.35 ? 3 : energy[i] < 0.7 ? 4 : 6);

  let from = 0;
  let cap = capFor(0);
  for (let i = 1; i < n; i++) {
    const size = i - from;
    const full = size >= cap && !(size === cap && words[i].last && !isAccent(i));
    if (
      words[i].line !== words[i - 1].line ||
      start[i] - words[i - 1].end > MOTION.PAUSE_BREAK ||
      (isAccent(i - 1) && size >= 2) ||
      full
    ) {
      closeCard(from, i - 1);
      from = i;
      cap = capFor(i);
    }
  }
  closeCard(from, n - 1);

  // m. how each word arrives
  for (let i = 0; i < n; i++) {
    const card = cards[cardOf[i]];
    const e = energy[i];
    const dd = d[i];
    const dur = words[i].end - words[i].start;
    const prev = i > 0 ? motion[i - 1].entrance : null;

    let entrance: Entrance;
    if (i === card.hero) {
      entrance = "snap";
    } else if (e < 0.3) {
      entrance = "soft";
    } else {
      const basePool: readonly Entrance[] =
        options.entrances && options.entrances.length > 0
          ? options.entrances
          : dd < 0.16 || e > 0.75
            ? (["cut", "stretch", "zoom"] as const)
            : i === card.from
              ? (["slam", "drop", "zoom"] as const)
              : (["punch", "rise", "slam", "drop", "skew", "flip", "stretch"] as const);
      let pool: readonly Entrance[] = basePool.filter((cand) => cand !== prev);
      if (pool.length === 0) pool = basePool;
      entrance = pool[hash32(i, words[i].text) % pool.length];
    }

    const time =
      entrance === "cut"
        ? 0.06
        : entrance === "snap"
          ? clamp(0.4 * dd, 0.14, 0.36)
          : entrance === "soft"
            ? clamp(0.5 * dd, 0.35, 0.6)
            : entrance === "stretch" || entrance === "zoom"
              ? clamp(0.3 * dd, 0.07, 0.22)
              : clamp(0.35 * dd, 0.09, 0.32);

    // the entrance lands (hits its pose) LAND of the way through, so start it that much early;
    // never more than half the gap since the previous word, so that word is not cut short
    let lead = entrance === "cut" ? MOTION.LEAD_MIN : clamp(MOTION.LAND * time, MOTION.LEAD_MIN, MOTION.LEAD_MAX);
    if (i > 0) lead = Math.min(lead, Math.max(0, 0.5 * gap[i - 1]));

    motion.push({
      entrance,
      dur: time,
      lead,
      // words enter from the side the camera is leaving
      dir: Math.cos(Math.PI * phase[i]) >= 0 ? -1 : 1,
      hold: i === card.hero && dur >= 0.6 ? Math.min(dur, gap[i]) : 0,
    });
  }

  return { n, start, gap, energy, half, vel, nudge, phase, accent, cardOf, cards, motion, amount };
}

/** Finds the word playing at t (or -1 before the first) and the camera phase there. */
function locate(track: MotionTrack, t: number): { i: number; u: number; phi: number } {
  const { n, start, gap, phase, vel, nudge } = track;
  const idle = 1 / MOTION.IDLE_HALF;
  if (t < start[0]) {
    // drift at the idle rate, then ramp up to the first word's speed
    const dt = start[0] - t;
    const r = Math.min(dt, MOTION.RAMP);
    return { i: -1, u: 0, phi: phase[0] - r * (vel[0] + ((idle - vel[0]) * r) / (2 * MOTION.RAMP)) - (dt - r) * idle };
  }
  let lo = 0;
  let hi = n - 1;
  while (lo < hi) {
    const mid = (lo + hi + 1) >> 1;
    if (start[mid] <= t) lo = mid;
    else hi = mid - 1;
  }
  const i = lo;
  const tau = t - start[i];
  const u = gap[i] > 0 ? clamp(tau / gap[i], 0, 1) : 1;
  let phi = phase[i] + sweep(vel[i], vel[i + 1], gap[i], tau) + nudge[i] * u * u * (3 - 2 * u);
  if (i === n - 1) phi += Math.max(0, tau - gap[i]) * idle;
  return { i, u, phi };
}

/** Camera phase at song time t: the sway is sin(pi * phase). */
export function phaseAt(track: MotionTrack, t: number): number {
  return track.n === 0 ? 0 : locate(track, t).phi;
}

/** The word to show at song time t: like the playing word, but each word arrives `lead` early. -1 before the first. */
export function leadIndex(track: MotionTrack, t: number): number {
  const { n, start, motion } = track;
  if (n === 0) return -1;
  let lo = -1;
  let hi = n - 1;
  // last i with start[i] - lead[i] <= t (that value never decreases with i)
  while (lo < hi) {
    const mid = (lo + hi + 1) >> 1;
    if (start[mid] - motion[mid].lead <= t) lo = mid;
    else hi = mid - 1;
  }
  return lo;
}

/**
 * A camera hit taken from the words alone, 0..1: a full hit when a card's hero word lands and a
 * lighter one at each card cut (scaled by how fast the words are coming). Used when no live beat
 * is driving the camera.
 */
export function wordHit(track: MotionTrack, t: number): number {
  const { n, start, energy, cards, cardOf } = track;
  if (n === 0 || t < start[0]) return 0;
  const c = cards[cardOf[locate(track, t).i]];
  const cut = MOTION.CUT_HIT * energy[c.from] * Math.exp(-Math.max(0, t - c.start) / MOTION.KICK_TAU);
  const hero = c.hero >= 0 && t >= start[c.hero] ? Math.exp(-(t - start[c.hero]) / MOTION.KICK_TAU) : 0;
  return Math.max(cut, hero);
}

/** Camera pose at song time t. Pure, so pausing and seeking just work. */
export function cameraAt(
  track: MotionTrack,
  t: number,
): { x: number; y: number; tilt: number; roll: number; scale: number } {
  const { n, start, energy, cards, cardOf } = track;
  if (n === 0) return { x: 0, y: 0, tilt: 0, roll: 0, scale: 1 };

  const a = typeof track.amount === "number" ? track.amount : 1;

  const { i, u, phi } = locate(track, t);
  const e = i < 0 ? energy[0] : lerp(energy[i], energy[Math.min(i + 1, n - 1)], u);

  const s = Math.sin(Math.PI * phi);
  let x = Math.sign(s) * Math.pow(Math.abs(s), lerp(1, MOTION.SNAP_EXP, e)) * lerp(MOTION.AMP_SLOW, MOTION.AMP_FAST, e);
  const tilt = -x * MOTION.TILT_DEG;

  let y = 0;
  let roll = 0;
  let scale = 1;

  if (i >= 0) {
    const c = cards[cardOf[i]];
    const p = clamp((t - c.start) / Math.max(c.end - c.start, 0.4), 0, 1);
    const ease = p * p * (3 - 2 * p);
    const kick = c.hero >= 0 && t >= start[c.hero] ? Math.exp(-(t - start[c.hero]) / MOTION.KICK_TAU) : 0;

    switch (c.move) {
      case "sway":
        scale = 1 + MOTION.PUSH * p + MOTION.KICK * kick;
        y = 0;
        roll = 0;
        break;
      // x stays the plain sway in every move, so the camera never jumps sideways at a cut
      case "push":
        scale = 1 + 0.08 * ease + MOTION.KICK * kick;
        break;
      case "pull":
        scale = 1.08 - 0.08 * ease + MOTION.KICK * kick;
        break;
      case "rise":
        y = 2 - 4 * ease;
        scale = 1 + MOTION.PUSH * p;
        break;
      case "dutch":
        roll = (c.align === 2 ? -1 : 1) * 2.5 * ease;
        scale = 1 + MOTION.PUSH * p + MOTION.KICK * kick;
        break;
    }

    if (a >= 0.5 && c.hero >= 0 && t >= start[c.hero] && energy[c.hero] >= 0.75) {
      const dt = t - start[c.hero];
      const sh = Math.exp(-dt / 0.1);
      x += 0.05 * sh * Math.sin(dt * 70);
      y += 0.3 * sh * Math.sin(dt * 53);
    }
  }

  return {
    x: x * a,
    y: y * a,
    tilt: tilt * a,
    roll: roll * a,
    scale: 1 + (scale - 1) * a,
  };
}
