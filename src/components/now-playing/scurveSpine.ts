/**
 * The S-curve player's progress spine, as numbers: the curve that runs down the cover's cut
 * edge, in a 1000 x 1000 box (stretched to the cover). The spine fills by arc length (the
 * SVG path uses pathLength=1), so positions here are measured the same way.
 */

type Pt = { x: number; y: number };

/** Two cubic curves: a lobe out at the top, a bay, back out at the foot. */
const SEGMENTS: [Pt, Pt, Pt, Pt][] = [
  [{ x: 950, y: 20 }, { x: 1060, y: 280 }, { x: 810, y: 480 }, { x: 910, y: 740 }],
  [{ x: 910, y: 740 }, { x: 970, y: 880 }, { x: 1010, y: 960 }, { x: 950, y: 985 }],
];

/** The same curve as an SVG path. */
export const SPINE_PATH = `M ${SEGMENTS[0][0].x},${SEGMENTS[0][0].y} ${SEGMENTS.map(
  ([, c1, c2, p]) => `C ${c1.x},${c1.y} ${c2.x},${c2.y} ${p.x},${p.y}`,
).join(" ")}`;

function bezier([p0, c1, c2, p1]: [Pt, Pt, Pt, Pt], t: number): Pt {
  const u = 1 - t;
  const a = u * u * u;
  const b = 3 * u * u * t;
  const c = 3 * u * t * t;
  const d = t * t * t;
  return { x: a * p0.x + b * c1.x + c * c2.x + d * p1.x, y: a * p0.y + b * c1.y + c * c2.y + d * p1.y };
}

const STEPS = 120;

/** Points along the spine with the share of its length reached at each, 0 to 1. */
export const SPINE_SAMPLES: (Pt & { at: number })[] = (() => {
  const pts: Pt[] = [];
  SEGMENTS.forEach((seg, i) => {
    for (let k = i === 0 ? 0 : 1; k <= STEPS; k++) pts.push(bezier(seg, k / STEPS));
  });
  const lengths = [0];
  for (let i = 1; i < pts.length; i++) {
    lengths.push(lengths[i - 1] + Math.hypot(pts[i].x - pts[i - 1].x, pts[i].y - pts[i - 1].y));
  }
  const total = lengths[lengths.length - 1];
  return pts.map((p, i) => ({ ...p, at: lengths[i] / total }));
})();

/** The point on the spine at `fraction` of its length (box units). */
export function spinePointAt(fraction: number): Pt {
  const f = Math.min(1, Math.max(0, fraction));
  const i = SPINE_SAMPLES.findIndex((p) => p.at >= f);
  if (i <= 0) return { x: SPINE_SAMPLES[0].x, y: SPINE_SAMPLES[0].y };
  const a = SPINE_SAMPLES[i - 1];
  const b = SPINE_SAMPLES[i];
  const t = b.at === a.at ? 0 : (f - a.at) / (b.at - a.at);
  return { x: a.x + (b.x - a.x) * t, y: a.y + (b.y - a.y) * t };
}

/**
 * The share of the spine's length nearest a pointer. `x`/`y` are box units; `sx`/`sy` are the
 * box's on-screen pixels per unit, so "nearest" is judged on screen, not in the stretched box.
 */
export function spineFractionNear(x: number, y: number, sx = 1, sy = 1): number {
  let best = 0;
  let bestD = Infinity;
  for (const p of SPINE_SAMPLES) {
    const d = ((p.x - x) * sx) ** 2 + ((p.y - y) * sy) ** 2;
    if (d < bestD) {
      bestD = d;
      best = p.at;
    }
  }
  return best;
}

/** The cover's cut edge, in the cover's own box (0..1): the S-curve's two cubic pieces. */
const EDGE: [Pt, Pt, Pt, Pt][] = [
  [{ x: 0.92, y: 0 }, { x: 1.03, y: 0.28 }, { x: 0.78, y: 0.48 }, { x: 0.88, y: 0.74 }],
  [{ x: 0.88, y: 0.74 }, { x: 0.94, y: 0.88 }, { x: 0.98, y: 0.96 }, { x: 0.92, y: 1 }],
];

/** The deepest point of the curve's dip (its leftmost point below the top lobe), 0..1. */
export const EDGE_DIP: Pt = (() => {
  let best = { x: Infinity, y: 0 };
  EDGE.forEach((seg) => {
    for (let k = 0; k <= 400; k++) {
      const p = bezier(seg, k / 400);
      if (p.y > 0.2 && p.x < best.x) best = p;
    }
  });
  return best;
})();

/**
 * Where the play button sits: at the dip, on the spine (which runs 0.03 of the width outside
 * the edge). The edge stands upright there, so the cover bends round the button evenly.
 */
export const ORB_AT = { x: EDGE_DIP.x + 0.03, y: EDGE_DIP.y };

/** Smooth maximum: max(a, b) with the corner rounded over `k`. */
function smoothMax(a: number, b: number, k: number): number {
  const h = Math.min(1, Math.max(0, 0.5 + (0.5 * (b - a)) / k));
  return a + (b - a) * h + k * h * (1 - h);
}

/**
 * The cover's clip in pixels for a `w` x `h` cover: the S-curve edge, bent smoothly around a
 * circle of `radius` at the play button (`cx`, `cy`), with the bends rounded over `fillet`, so
 * the cover flows round the button instead of the button sitting on top of it.
 */
export function coverClipPath(w: number, h: number, cx: number, cy: number, radius: number, fillet: number): string {
  const pts: Pt[] = [];
  EDGE.forEach((seg, i) => {
    for (let k = i === 0 ? 0 : 1; k <= 200; k++) {
      const p = bezier(seg, k / 200);
      let x = p.x * w;
      let y = p.y * h;
      const dx = x - cx;
      const dy = y - cy;
      const d = Math.hypot(dx, dy);
      if (d > 0 && d < radius + fillet) {
        const pushed = smoothMax(d, radius, fillet);
        x = cx + (dx / d) * pushed;
        y = cy + (dy / d) * pushed;
      }
      pts.push({ x, y });
    }
  });
  const r = (n: number) => Math.round(n * 10) / 10;
  return `M 0 0 ${pts.map((p) => `L ${r(p.x)} ${r(p.y)}`).join(" ")} L 0 ${r(h)} Z`;
}

/**
 * The spine from its start up to `fraction` of its length, as an SVG path. The filled part is
 * drawn from this rather than with a dash, so it ends exactly where the knob (spinePointAt)
 * sits however the box is stretched.
 */
export function spinePathUpTo(fraction: number): string {
  const f = Math.min(1, Math.max(0, fraction));
  const end = spinePointAt(f);
  const r = (n: number) => Math.round(n * 10) / 10;
  const pts = SPINE_SAMPLES.filter((p) => p.at < f).map((p) => `${r(p.x)},${r(p.y)}`);
  return `M ${pts.length ? pts.join(" L ") + " L " : `${r(end.x)},${r(end.y)} L `}${r(end.x)},${r(end.y)}`;
}
