import { clamp, glide, mix, TAU } from "./ease";
import type { Melter } from "./melt";
import { measure, spotOn, trace, type Point, type Track } from "./paths";
import type { Song } from "./song";

/**
 * What every Signature immersive mode shares. A mode is drawn from one cover, one line (how far
 * the song has played) and one dot at its end. The short side of the display is always 1000
 * units, so a mode looks the same on every display.
 */

export const INK = "#f3f0e8";
export const BLACK = "#050506";
const RAIL = "rgba(237, 234, 226, 0.24)";

/**
 * The ink of a word on the black: `lit` 0 is waiting, 1 is being sung. It is mixed to a solid
 * colour, because joined letters (Hindi, Urdu) would show through each other at their seams.
 */
export function ink(lit: number, waiting = 0.34, seen = 1): string {
  const a = mix(waiting, 1, lit) * seen;
  return `rgb(${Math.round(mix(5, 243, a))}, ${Math.round(mix(5, 240, a))}, ${Math.round(mix(6, 232, a))})`;
}

/** The cover, and what it still fades over (its first, softer copy). */
export interface Cover {
  image: HTMLCanvasElement;
  under: HTMLCanvasElement | null;
  /** 0 to 1 as `image` fades in over `under`. */
  fade: number;
  accent: string;
  /** Whether its pixels may be read, which the melting shapes need. */
  readable: boolean;
}

export interface Frame {
  g: CanvasRenderingContext2D;
  W: number;
  H: number;
  /** Song time in seconds. */
  t: number;
  /** Runs while the music plays, for everything that sways by itself. */
  flow: number;
  /** How far the mode's shape is out of the cover, 0 to 1 at an even pace. */
  out: number;
  /** 0 while this mode comes or goes, 1 while it stays. */
  here: number;
  /** How fast `here` changes, a second. */
  rush: number;
  /** How far the buttons are out, 0 to 1 at an even pace. */
  hand: number;
  /** 0 when the system asks for less motion: nothing sways or bounces. */
  life: number;
  /** 0 while the music plays, 1 while it is paused: what is between two shapes comes to rest. */
  rest: number;
  /** How much of the song has played. */
  played: number;
  cover: Cover;
  /** Melts shapes on the graphics chip; null where that isn't possible. */
  melt: Melter | null;
}

export interface Layout {
  /** The progress line, and where on it the song starts and ends (for clicks). */
  line: Track;
  ends: [start: number, end: number];
  /** The middles of the previous, play and next buttons. */
  buttons: [Point, Point, Point];
}

export type Draw = (frame: Frame) => Layout;
/** Prepares a mode for a song (null: no words) on a display of this size. */
export type Mode = (song: Song | null, W: number, H: number, name: { title: string; artist: string }) => Draw;

/** Every mode shows the cover like this while its shape is not out, so one can follow the other. */
export const restZoom = (flow: number) => 1.04 + 0.02 * Math.sin(flow * 0.3);
export const REST_Y = 0.4;

export type Box = [left: number, top: number, width: number, height: number];

/** Where a picture lies when it fills the box. `x` and `y` say which part of it is in the middle. */
export function fit({ width: pw, height: ph }: HTMLCanvasElement, [left, top, width, height]: Box, { zoom = 1, x = 0.5, y = REST_Y } = {}): Box {
  const scale = Math.max(width / pw, height / ph) * zoom;
  const w = pw * scale;
  const h = ph * scale;
  return [left + clamp(width / 2 - w * x, width - w, 0), top + clamp(height / 2 - h * y, height - h, 0), w, h];
}

const smaller = new WeakMap<HTMLCanvasElement, HTMLCanvasElement>();
/** A small copy, so a cover shown small stays calm and sharp. */
function smallCopy(picture: HTMLCanvasElement): HTMLCanvasElement {
  let copy = smaller.get(picture);
  if (!copy) {
    copy = document.createElement("canvas");
    copy.width = 480;
    copy.height = Math.round((480 * picture.height) / picture.width);
    const g = copy.getContext("2d");
    if (g) {
      g.imageSmoothingQuality = "high";
      g.drawImage(picture, 0, 0, copy.width, copy.height);
    }
    smaller.set(picture, copy);
  }
  return copy;
}

/** Lays the cover on the canvas, where `place` says. */
function lay(g: CanvasRenderingContext2D, { image, under, fade }: Cover, place: (picture: HTMLCanvasElement) => Box): void {
  const paint = (picture: HTMLCanvasElement) => {
    const box = place(picture);
    g.drawImage(box[2] < 400 && picture.width > 960 ? smallCopy(picture) : picture, ...box);
  };
  if (!under || fade >= 1) return paint(image);
  const alpha = g.globalAlpha;
  paint(under);
  g.globalAlpha = alpha * fade;
  paint(image);
  g.globalAlpha = alpha;
}

/**
 * The darkest a cover may be where it stands alone on black: a dim shade of its accent. Parts
 * that are darker are lifted to it, so a black cover still makes a word one can read.
 */
export function lifted(accent: string, lift: number): [red: number, green: number, blue: number] {
  let rgb = colours.get(accent);
  if (!rgb) {
    // A canvas gives every colour back as #rrggbb.
    reader ??= document.createElement("canvas").getContext("2d");
    if (reader) reader.fillStyle = accent;
    const hex = /^#([0-9a-f]{6})$/i.exec(String(reader?.fillStyle))?.[1] ?? "f3f0e8";
    rgb = [0, 2, 4].map((i) => parseInt(hex.slice(i, i + 2), 16)) as [number, number, number];
    colours.set(accent, rgb);
  }
  return rgb.map((v) => v * 0.6 * lift) as [number, number, number];
}
const colours = new Map<string, [number, number, number]>();
let reader: CanvasRenderingContext2D | null | undefined;

/** Fills the box with the cover. */
export const paintCover = (g: CanvasRenderingContext2D, cover: Cover, box: Box, part?: { zoom?: number; x?: number; y?: number }): void =>
  lay(g, cover, (picture) => fit(picture, box, part));

/** The cover on its way from filling the box (0) to filling the display as it does at rest (1). */
export const paintGrown = ({ g, W, H, flow, cover }: Frame, box: Box, grown: number): void =>
  lay(g, cover, (picture) => {
    const small = fit(picture, box, { y: 0.5 });
    const full = fit(picture, [0, 0, W, H], { zoom: restZoom(flow) });
    return [0, 1, 2, 3].map((i) => mix(small[i], full[i], grown)) as Box;
  });

/** The progress line with its dot. */
export function drawLine(
  { g, played, cover }: Frame,
  points: Point[],
  { ends, seen = 1, dot = 11 }: { ends?: [number, number]; seen?: number; dot?: number } = {},
): Pick<Layout, "line" | "ends"> {
  const line = measure(points);
  const reach = ends ?? [0, line.total];
  if (seen > 0) {
    const now = mix(reach[0], reach[1], played);
    const end = spotOn(line, now);
    g.save();
    g.globalAlpha *= seen;
    g.lineCap = g.lineJoin = "round";
    g.lineWidth = 5;
    g.strokeStyle = RAIL;
    g.beginPath();
    trace(g, points);
    g.stroke();
    g.strokeStyle = g.fillStyle = cover.accent;
    g.beginPath();
    g.moveTo(points[0][0], points[0][1]);
    for (let i = 1; i < points.length && line.lengths[i] < now; i++) g.lineTo(points[i][0], points[i][1]);
    g.lineTo(end.x, end.y);
    g.stroke();
    g.beginPath();
    g.arc(end.x, end.y, dot, 0, TAU);
    g.fill();
    g.restore();
  }
  return { line, ends: reach };
}

/** How far previous and next sit from the play button, along the line. */
const SIDE = 128;
/** Half the height of the shape around the buttons, at distance `d` from their middle. */
export const swell = (d: number) => 73 * Math.exp(-((Math.abs(d) / 225) ** 2.7));

/** The places of the buttons on a curve, around the place `s`. */
export function buttonsOn(track: Track, s: number): Layout["buttons"] {
  const at = (d: number): Point => {
    const { x, y } = spotOn(track, s + d);
    return [x, y];
  };
  return [at(-SIDE), at(0), at(SIDE)];
}

/** A straight progress line near the bottom. It gives a little under the buttons it carries. */
export function levelLine(f: Frame, y: number, reach: number, seen: number): Layout {
  const { g, W, H } = f;
  const hand = glide(f.hand);
  const middle = W / 2;
  if (hand > 0 && seen < 1) {
    // The cover is behind the line right now: a little shade keeps line and buttons readable.
    const shade = g.createLinearGradient(0, H * 0.66, 0, H);
    shade.addColorStop(0, "rgba(5, 5, 6, 0)");
    shade.addColorStop(0.55, "rgba(5, 5, 6, 0.5)");
    shade.addColorStop(1, "rgba(5, 5, 6, 0.8)");
    g.save();
    g.globalAlpha = hand * (1 - seen);
    g.fillStyle = shade;
    g.fillRect(0, H * 0.66, W, H * 0.34);
    g.restore();
  }
  const points: Point[] = [];
  for (let i = -48; i <= 48; i++) points.push([middle + (reach * i) / 48, y + 0.18 * hand * swell((reach * i) / 48)]);
  return {
    ...drawLine(f, points, { seen: Math.max(seen, hand), dot: 10 }),
    buttons: [
      [middle - SIDE, y - 62],
      [middle, y - 62],
      [middle + SIDE, y - 62],
    ],
  };
}
