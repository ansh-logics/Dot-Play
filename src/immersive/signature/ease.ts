/** Small maths shared by the Signature immersive modes. Times are seconds. */

export const TAU = Math.PI * 2;
export const clamp = (x: number, lo = 0, hi = 1) => (x < lo ? lo : x > hi ? hi : x);
export const mix = (a: number, b: number, t: number) => a + (b - a) * t;

/** 0 to 1 with a soft start and a soft end. */
export function ease(t: number): number {
  const x = clamp(t);
  return x * x * (3 - 2 * x);
}

/** Softer still: neither the speed nor the push behind it ever jumps. */
export function glide(t: number): number {
  const x = clamp(t);
  return x * x * x * (x * (6 * x - 15) + 10);
}

/** A spring let go at t = 0: starts at 0, goes a little past 1 and settles there. */
export function spring(t: number, freq = 1.5, damping = 0.66): number {
  if (t <= 0) return 0;
  const w = TAU * freq;
  const d = w * Math.sqrt(1 - damping * damping);
  return 1 - Math.exp(-damping * w * t) * (Math.cos(d * t) + ((damping * w) / d) * Math.sin(d * t));
}

/** A knock at t = 0 that rings out around 0. */
export function knock(t: number, freq = 2.2, damping = 0.3): number {
  if (t <= 0) return 0;
  const w = TAU * freq;
  return Math.exp(-damping * w * t) * Math.sin(w * t);
}

/** A bell: 1 in the middle, next to nothing at twice its width. */
export const bell = (x: number, width: number) => Math.exp(-(x * x) / (width * width));

function erf(x: number): number {
  const t = 1 / (1 + 0.3275911 * Math.abs(x));
  const y = 1 - ((((1.061405429 * t - 1.453152027) * t + 1.421413741) * t - 0.284496736) * t + 0.254829592) * t * Math.exp(-x * x);
  return x < 0 ? -y : y;
}

/** How far a magnifying `bell` pushes a letter at distance `d` outwards, so grown letters never overlap. */
export const spread = (d: number, amount: number, width: number) => amount * width * (Math.sqrt(Math.PI) / 2) * erf(d / width);
