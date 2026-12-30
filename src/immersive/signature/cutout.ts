import { ease, mix, TAU } from "./ease";
import { MOMENTS, pairsOf, pour, type Pair, type Shape, type Stand } from "./flow";
import { setType } from "./lettering";
import { BLACK, fit, lifted, type Box, type Cover, type Frame } from "./stage";

/** The cover alone on black, cut out by letters or by a drop. */
export interface Cut {
  from: Shape;
  to: Shape;
  /** The middle of the drop, and of all that draws together. */
  drop: [x: number, y: number];
  /** How it stood so many seconds ago. */
  at: (ago: number) => Stand;
  /** Seconds since `to` was reached: it still trembles a little. */
  since: number;
  zoom: number;
}

/** Seconds the shutter is open: what moves in that time is blurred. */
const SHUTTER = 0.06;

type Place = (picture: HTMLCanvasElement) => Box;

const copies = new WeakMap<HTMLCanvasElement, HTMLCanvasElement>();
/** The cover with its dark parts lifted, so letters made of it can be read on black. */
function readableCopy({ image, accent }: Cover): HTMLCanvasElement {
  let copy = copies.get(image);
  if (!copy) {
    copy = document.createElement("canvas");
    copy.width = image.width;
    copy.height = image.height;
    const c = copy.getContext("2d");
    if (c) {
      c.drawImage(image, 0, 0);
      c.globalCompositeOperation = "lighten";
      c.fillStyle = `rgb(${lifted(accent, 1).join(", ")})`;
      c.fillRect(0, 0, copy.width, copy.height);
    }
    copies.set(image, copy);
  }
  return copy;
}

/**
 * Letters the cover shows through, as sharp as any text. They have to be the first thing on an
 * empty picture: the cover sticks to whatever is there. (A pattern to write with would be
 * simpler, but WebKit paints it too slowly for a whole display.)
 */
function letters({ g, cover }: Frame, place: Place, shape: Shape, shown: number): void {
  if (shown <= 0 || !shape.length) return;
  g.save();
  setType(g, shape[0].size, shape[0].weight);
  g.globalAlpha = shown;
  g.fillStyle = "#fff";
  for (const { text, x, y } of shape) g.fillText(text, x, y);
  g.globalAlpha = 1;
  g.globalCompositeOperation = "source-atop";
  g.drawImage(readableCopy(cover), ...place(cover.image));
  g.restore();
}

let known: { from: Shape; to: Shape; pairs: Pair[] } | null = null;
function partners(from: Shape, to: Shape): Pair[] {
  if (known?.from !== from || known.to !== to) known = { from, to, pairs: pairsOf(from, to) };
  return known.pairs;
}

/** The letters flow into each other on the graphics chip. Where that isn't possible they fade. */
export function cutOut(f: Frame, { from, to, drop, at, since, zoom }: Cut): void {
  const { g, W, H, cover, life, melt } = f;
  const place: Place = (picture) => fit(picture, [0, 0, W, H], { zoom });
  const plain = cover.fade === 1;
  const open = SHUTTER * life * (1 - f.rest);
  const stands = Array.from({ length: MOMENTS }, (_, i) => at(open * (1 - i / (MOMENTS - 1))));
  const { u, born, radius } = stands[MOMENTS - 1];
  const nearest = u < 0.5 ? from : to;
  const size = (to[0] ?? from[0])?.size ?? 400;

  // How far it is from standing still, at any moment the shutter was open.
  const off = Math.max(...stands.map((stand) => Math.max(1 - stand.born, Math.min(stand.u, 1 - stand.u))));
  const hump = 4 * born * (1 - born);
  const bump = 4 * u * (1 - u);
  const drops = 1 - born * mix(from.length ? 1 : 0, to.length ? 1 : 0, ease(u));
  const tremble = since > 0 ? 0.013 * size * Math.exp(-since / 0.14) : 0;

  g.clearRect(0, 0, W, H);
  const still = off < 1e-4 && drops === 0 && tremble * life < 0.15 && plain;
  const look = {
    soft: (e: number) => Math.max(ease((1 - born) * 3.5), 0.9 * ease(4.6 * e * (1 - e))),
    goo: size * (0.008 + 0.05 * Math.max(bump, hump)),
    fat: 20 * hump + 0.02 * size * bump,
    wobble: life * (15 * drops + 0.012 * size * bump + tremble * Math.sin(since * 15)),
    wave: mix(370, 760, drops),
    time: f.flow * 0.3,
    // Large, the drop is the cover itself and keeps its own colours.
    lift: Math.max(ease((born - 0.5) / 0.45), 1 - ease((radius - 260) / (0.35 * Math.hypot(W, H)))),
  };
  if (!still && melt?.paint(cover, place, pour(partners(from, to), stands, drop, 0.3 * life), look)) {
    // As they come to a stand, sharp letters take over.
    if (plain) letters(f, place, nearest, ease(1 - off / 0.015) * ease(1 - (tremble * life) / 1.5));
    return;
  }
  letters(f, place, nearest, born * ease(Math.abs(u * 2 - 1)));
  g.save();
  g.globalCompositeOperation = "destination-over";
  if (drops > 0) {
    g.save();
    g.beginPath();
    g.arc(drop[0], drop[1], radius * ease(drops), 0, TAU);
    g.clip();
    g.drawImage(cover.image, ...place(cover.image));
    g.restore();
  }
  g.fillStyle = BLACK;
  g.fillRect(0, 0, W, H);
  g.restore();
}
