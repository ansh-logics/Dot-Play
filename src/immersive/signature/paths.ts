import { clamp } from "./ease";

/** Curves as plain lists of points: what the line, the shapes' edges and the words follow. */
export type Point = [x: number, y: number];

export interface Track {
  points: Point[];
  /** The length of the curve up to each point. */
  lengths: number[];
  total: number;
}

export function measure(points: Point[]): Track {
  const lengths = [0];
  for (let i = 1; i < points.length; i++) {
    lengths.push(lengths[i - 1] + Math.hypot(points[i][0] - points[i - 1][0], points[i][1] - points[i - 1][1]));
  }
  return { points, lengths, total: lengths[lengths.length - 1] };
}

export interface Spot {
  x: number;
  y: number;
  /** The way the curve runs there, in radians. */
  angle: number;
}

/** The place `s` along the curve. */
export function spotOn({ points, lengths, total }: Track, s: number): Spot {
  const at = clamp(s, 0, total);
  let lo = 1;
  let hi = points.length - 1;
  while (lo < hi) {
    const middle = (lo + hi) >> 1;
    if (lengths[middle] < at) lo = middle + 1;
    else hi = middle;
  }
  const a = points[lo - 1];
  const b = points[lo];
  const u = (at - lengths[lo - 1]) / (lengths[lo] - lengths[lo - 1] || 1);
  return { x: a[0] + (b[0] - a[0]) * u, y: a[1] + (b[1] - a[1]) * u, angle: Math.atan2(b[1] - a[1], b[0] - a[0]) };
}

/** The same curve moved sideways: to the right of its direction when positive (down, for a line running right). */
export function beside(points: Point[], offset: (i: number) => number): Point[] {
  const last = points.length - 1;
  return points.map((p, i) => {
    const a = points[Math.max(0, i - 2)];
    const b = points[Math.min(last, i + 2)];
    const dx = b[0] - a[0];
    const dy = b[1] - a[1];
    const length = Math.hypot(dx, dy) || 1;
    const k = offset(i);
    return [p[0] - (dy / length) * k, p[1] + (dx / length) * k];
  });
}

/** One curve on its way to another with as many points. */
export const between = (a: Point[], b: Point[], t: number): Point[] =>
  t <= 0 ? a : t >= 1 ? b : a.map((p, i) => [p[0] + (b[i][0] - p[0]) * t, p[1] + (b[i][1] - p[1]) * t]);

/** Adds the points to the current path. */
export function trace(g: CanvasRenderingContext2D, points: Point[], start: "move" | "line" = "move"): void {
  points.forEach(([x, y], i) => (i === 0 && start === "move" ? g.moveTo(x, y) : g.lineTo(x, y)));
}

/**
 * A smooth value through (time, value) pairs that never runs backwards while the values rise
 * (monotone cubic, Fritsch–Carlson). Times have to rise from pair to pair.
 */
export function smoothThrough(keys: Array<[time: number, value: number]>): (t: number) => number {
  const n = keys.length;
  if (n === 0) return () => 0;
  if (n === 1) return () => keys[0][1];
  const slope = (i: number) => (keys[i + 1][1] - keys[i][1]) / (keys[i + 1][0] - keys[i][0]);
  const m = keys.map((_, i) => {
    if (i === 0) return slope(0);
    if (i === n - 1) return 0;
    const before = slope(i - 1);
    const after = slope(i);
    return before * after <= 0 ? 0 : (before + after) / 2;
  });
  for (let i = 0; i < n - 1; i++) {
    const d = slope(i);
    if (d === 0) {
      m[i] = m[i + 1] = 0;
      continue;
    }
    const size = Math.hypot(m[i] / d, m[i + 1] / d);
    if (size > 3) {
      m[i] *= 3 / size;
      m[i + 1] *= 3 / size;
    }
  }
  return (t) => {
    if (t <= keys[0][0]) return keys[0][1];
    if (t >= keys[n - 1][0]) return keys[n - 1][1];
    let lo = 0;
    let hi = n - 1;
    while (hi - lo > 1) {
      const middle = (lo + hi) >> 1;
      if (keys[middle][0] <= t) lo = middle;
      else hi = middle;
    }
    const [t0, a] = keys[lo];
    const [t1, b] = keys[lo + 1];
    const h = t1 - t0;
    const u = (t - t0) / h;
    const u2 = u * u;
    const u3 = u2 * u;
    return (2 * u3 - 3 * u2 + 1) * a + (u3 - 2 * u2 + u) * h * m[lo] + (3 * u2 - 2 * u3) * b + (u3 - u2) * h * m[lo + 1];
  };
}
