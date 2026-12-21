/**
 * Shape maths for the Signature players that draw controls along a curve (Wave, and the
 * button bends). Everything is in pixels of the box it is drawn in, so the progress fill,
 * its knob and the seek target are measured the same way and can never drift apart.
 */

export type Pt = { x: number; y: number };
/** A cubic curve in the box's own units (0..1 on both axes). */
export type Cubic = [Pt, Pt, Pt, Pt];
export type Sample = Pt & { at: number };

function bezier([p0, c1, c2, p1]: Cubic, t: number): Pt {
  const u = 1 - t;
  const a = u * u * u;
  const b = 3 * u * u * t;
  const c = 3 * u * t * t;
  const d = t * t * t;
  return { x: a * p0.x + b * c1.x + c * c2.x + d * p1.x, y: a * p0.y + b * c1.y + c * c2.y + d * p1.y };
}

/**
 * Points along joined cubics, scaled to a `w` x `h` box and moved down by `dy` pixels, each
 * with the share of the whole length reached there (0 to 1).
 */
export function sampleCurve(segments: Cubic[], w: number, h: number, dy = 0, steps = 120): Sample[] {
  const pts: Pt[] = [];
  segments.forEach((seg, i) => {
    for (let k = i === 0 ? 0 : 1; k <= steps; k++) {
      const p = bezier(seg, k / steps);
      pts.push({ x: p.x * w, y: p.y * h + dy });
    }
  });
  const lengths = [0];
  for (let i = 1; i < pts.length; i++) lengths.push(lengths[i - 1] + Math.hypot(pts[i].x - pts[i - 1].x, pts[i].y - pts[i - 1].y));
  const total = lengths[lengths.length - 1] || 1;
  return pts.map((p, i) => ({ ...p, at: lengths[i] / total }));
}

/** The point at `fraction` of the curve's length. */
export function pointAt(samples: Sample[], fraction: number): Pt {
  const f = Math.min(1, Math.max(0, fraction));
  const i = samples.findIndex((p) => p.at >= f);
  if (i <= 0) return { x: samples[0].x, y: samples[0].y };
  const a = samples[i - 1];
  const b = samples[i];
  const t = b.at === a.at ? 0 : (f - a.at) / (b.at - a.at);
  return { x: a.x + (b.x - a.x) * t, y: a.y + (b.y - a.y) * t };
}

/** The share of the curve's length nearest a point. */
export function fractionNear(samples: Sample[], x: number, y: number): number {
  let best = 0;
  let bestD = Infinity;
  for (const p of samples) {
    const d = (p.x - x) ** 2 + (p.y - y) ** 2;
    if (d < bestD) {
      bestD = d;
      best = p.at;
    }
  }
  return best;
}

/** The point on the curve whose x is closest to `x` (for placing buttons along it). */
export function pointAtX(samples: Sample[], x: number): Sample {
  return samples.reduce((best, p) => (Math.abs(p.x - x) < Math.abs(best.x - x) ? p : best), samples[0]);
}

const r1 = (n: number) => Math.round(n * 10) / 10;

/** The whole curve as an SVG path. */
export function curvePath(samples: Pt[]): string {
  return `M ${samples.map((p) => `${r1(p.x)},${r1(p.y)}`).join(" L ")}`;
}

/** The curve from its start up to `fraction` of its length, ending exactly at pointAt(fraction). */
export function curvePathUpTo(samples: Sample[], fraction: number): string {
  const f = Math.min(1, Math.max(0, fraction));
  const end = pointAt(samples, f);
  const head = samples.filter((p) => p.at < f);
  return curvePath([...(head.length ? head : [end]), end]);
}

/** Smooth maximum: max(a, b) with the corner rounded over `k`. */
function smoothMax(a: number, b: number, k: number): number {
  const h = Math.min(1, Math.max(0, 0.5 + (0.5 * (b - a)) / k));
  return a + (b - a) * h + k * h * (1 - h);
}

/**
 * Bends a line of points smoothly round circles: any point within `radius + fillet` of a
 * centre is pushed out to at least `radius`, with the bend rounded over `fillet`.
 */
export function bendAround(points: Pt[], circles: { x: number; y: number; radius: number }[], fillet: number): Pt[] {
  return points.map((p) => {
    let { x, y } = p;
    for (const c of circles) {
      const dx = x - c.x;
      const dy = y - c.y;
      const d = Math.hypot(dx, dy);
      if (d > 0 && d < c.radius + fillet) {
        const pushed = smoothMax(d, c.radius, fillet);
        x = c.x + (dx / d) * pushed;
        y = c.y + (dy / d) * pushed;
      }
    }
    return { x, y };
  });
}
