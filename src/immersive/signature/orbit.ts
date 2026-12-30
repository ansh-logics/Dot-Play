import { bell, clamp, ease, glide, mix, spring } from "./ease";
import { drawWord, layRow, setType, shapeOf, spaceWidth, type Placed } from "./lettering";
import { measure, trace, type Point } from "./paths";
import { knockAt, leadOf, litAt, splitEvenly, type Song, type SungWord } from "./song";
import { BLACK, drawLine, ink, paintGrown, type Mode } from "./stage";

const SIZE = 98;
const ROW = 104;
/** How small a line is while it waits. */
const FAR = 0.43;
/** The ring is drawn this far around on both sides, in radians. */
const AROUND = 1.9;

/** Every line in as few rows as keep it big, and when it takes over. */
function linesOf(song: Song, room: number, most: number) {
  return song.lines.map((line, i) => {
    const sizes = line.words.map((word) => shapeOf(word.text).width);
    let best: { rows: Array<{ places: Placed<SungWord>[]; width: number }>; scale: number; worth: number } | null = null;
    for (let n = 1; n <= Math.min(most, line.words.length); n++) {
      const rows = splitEvenly(line.words, sizes, n, spaceWidth()).map((words) => layRow(words, song.rtl));
      const scale = Math.min(1, room / (SIZE * Math.max(...rows.map((row) => row.width))));
      const worth = scale * (1 - 0.07 * n);
      if (!best || worth > best.worth) best = { rows, scale, worth };
    }
    const { rows, scale } = best!;
    const lead = leadOf(song.lines[i - 1], line, 0.42);
    return { rows, scale, width: SIZE * Math.max(...rows.map((row) => row.width)), start: line.start - lead, lead };
  });
}

/** The lines turn around the cover, and it leans towards the one being sung. */
export const orbit: Mode = (song, W, H) => {
  const tall = H > W;
  const radius = Math.min(540, W * 0.5);
  const side = W * 0.4475;
  const home = side - radius;
  const cy = H / 2;
  const lines = song ? linesOf(song, W - side - (tall ? 164 : 234), tall ? 4 : 3) : [];
  const box = 2 * (radius + 105);

  return (f) => {
    const { g, t, flow, life } = f;
    const hand = glide(f.hand);
    const flood = 1 - Math.max(glide(f.out), hand);
    const R = mix(radius, W * 1.32, flood);
    const cx = mix(home, W / 2, flood);

    // Which line is sung, as a number that swings from one to the next.
    let sung = 0;
    let rows = lines[0]?.rows.length ?? 1;
    for (const { start, lead, rows: next } of lines.slice(1)) {
      if (t <= start) break;
      const u = t - start > 3 ? 1 : spring(t - start, 1.25 * clamp(0.42 / lead, 1, 1.9), 0.74);
      sung += u;
      rows = mix(rows, next.length, clamp(u));
    }
    const open = 8.6 + 3.8 * Math.max(0, rows - 2);
    const places = lines.flatMap((line, i) => {
      const d = i - sung;
      if (Math.abs(d) > 5) return [];
      return [{ line, angle: ((12.2 * d + open * Math.tanh(1.5 * d)) * Math.PI) / 180, near: bell(d, 0.6) }];
    });
    const near = places.filter((place) => place.near > 0.01);
    const beat = song ? knockAt(song, t) * life : 0;
    const edge = (angle: number) => {
      let lean = 0;
      for (const place of near) lean += (44 + 13 * beat) * place.near * bell(angle - place.angle, 0.2);
      return R + life * (7 * Math.sin(angle * 5 + flow * 0.8) + 4 * Math.sin(angle * 9 - flow * 1.2)) + (1 - flood) * mix(lean, 50 * bell(angle, 0.3), hand);
    };
    const ring = (away: number): Point[] => {
      const points: Point[] = [];
      for (let i = -100; i <= 100; i++) {
        const angle = (i / 100) * AROUND;
        const r = edge(angle) + away;
        points.push([cx + Math.cos(angle) * r, cy + Math.sin(angle) * r]);
      }
      return points;
    };

    g.fillStyle = BLACK;
    g.fillRect(0, 0, W, H);
    g.save();
    if (flood < 1) {
      g.beginPath();
      trace(g, ring(0));
      g.lineTo(-400, H + 600);
      g.lineTo(-400, -600);
      g.closePath();
      g.clip();
    }
    const from = home + radius + 60;
    const grown = clamp((Math.min(W, cx + R + 60) - from) / (W - from));
    g.translate(home, cy);
    g.rotate(0.055 * Math.sin(flow * 0.21 - 1) * (1 - grown));
    g.translate(-home, -cy);
    paintGrown(f, [home - box / 2, cy - box / 2, box, box], grown);
    g.restore();

    const shown = (1 - ease(flood * 4)) * (1 - ease(f.hand * 2));
    // The big line comes last, when there is room for all of it.
    const last = ease((f.out - 0.8) / 0.2);
    setType(g, SIZE);
    for (const { line, angle, near: close } of shown > 0 ? places : []) {
      // Four rows, as on an upright display, only fit between their neighbours when they are smaller.
      const waiting = FAR * Math.min(1, line.scale * 1.25) * (line.rows.length > 3 ? 0.68 : 1);
      const scale = mix(waiting, line.scale, close);
      const start = edge(angle) + mix(62, 76, close);
      // A line that doesn't fit on the display is not there yet, or not any more.
      const end = cy + Math.sin(angle) * (start + line.width * scale) + Math.sign(angle) * (line.rows.length / 2) * ROW * scale * Math.cos(angle);
      const right = cx + Math.cos(angle) * (start + line.width * scale);
      const seen = shown * ease((Math.min(end, H - end) - 14) / 70) * ease((W - right + 12) / 30) * mix(1, last, close);
      if (seen <= 0.004) continue;
      g.save();
      g.translate(cx, cy);
      g.rotate(angle);
      g.translate(start, 0);
      g.scale(scale, scale);
      line.rows.forEach(({ places: words, width }, i) => {
        const y = (i - (line.rows.length - 1) / 2) * ROW + 35;
        const indent = song?.rtl ? line.width - width * SIZE : 0;
        for (const { word, x } of words) {
          g.fillStyle = ink(litAt(word, t) * close, mix(0.27, 0.34, close), seen);
          drawWord(g, word.text, indent + x * SIZE, y, SIZE);
        }
      });
      g.restore();
    }

    const line = ring(24);
    const inside = ([x, y]: Point) => x > 36 && y > 36 && y < H - 36;
    const { lengths } = measure(line);
    const first = line.findIndex(inside);
    const button = (d: number): Point => {
      const angle = d / (radius + 152);
      const r = edge(angle) + 104;
      return [cx + Math.cos(angle) * r, cy + Math.sin(angle) * r];
    };
    return {
      ...drawLine(f, line, { ends: first < 0 ? undefined : [lengths[first], lengths[line.findLastIndex(inside)]], seen: 1 - ease(flood * 3) }),
      buttons: [button(-128), button(0), button(128)],
    };
  };
};
